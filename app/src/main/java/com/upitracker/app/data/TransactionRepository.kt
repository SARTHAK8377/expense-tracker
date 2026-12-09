package com.upitracker.app.data

import androidx.room.withTransaction
import com.upitracker.app.categorize.Categories
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.categorize.PayeeKind
import com.upitracker.app.ingest.TxnSource
import com.upitracker.app.parse.TxnType
import com.upitracker.app.ui.zone
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Everything the screens and notification actions do to stored payments. */
class TransactionRepository(private val db: AppDatabase) {

    private val transactions = db.transactionDao()
    private val categories = db.categoryDao()
    private val rules = db.ruleDao()

    fun observeRange(from: Long, to: Long): Flow<List<TransactionEntity>> = transactions.observeRange(from, to)
    fun observeAll(): Flow<List<TransactionEntity>> = transactions.observeAll()
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = transactions.observeRecent(limit)
    fun observeReview(): Flow<List<TransactionEntity>> = transactions.observeReview()
    fun observeReviewCount(): Flow<Int> = transactions.observeReviewCount()
    fun observeCategories(): Flow<List<CategoryEntity>> = categories.observeAll()
    fun observeRules(): Flow<List<RuleEntity>> = rules.observeAll()

    suspend fun get(id: Long): TransactionEntity? = transactions.get(id)
    fun observe(id: Long): Flow<TransactionEntity?> = transactions.observe(id)
    fun observeCategoryRange(category: String, from: Long, to: Long): Flow<List<TransactionEntity>> =
        transactions.observeCategoryRange(category, from, to)

    /** Everything a tag changed, so the swipe-review screen can offer Undo. */
    data class UndoToken(val snapshots: List<TransactionEntity>, val ruleKey: String?, val previousRule: RuleEntity?)

    suspend fun tagWithUndo(id: Long, category: String, note: String?, alwaysForPayee: Boolean): UndoToken? = db.withTransaction {
        val txn = transactions.get(id) ?: return@withTransaction null
        // Even without "always", this tag may teach the app the payee (see learn), so Undo covers the rule too.
        val key = Categorizer.payeeKey(txn.payeeName, txn.payeeVpa)
        val samePayee = if (key == null) emptyList()
        else transactions.reviewList().filter { it.id != id && Categorizer.payeeKey(it.payeeName, it.payeeVpa) == key }
        val token = UndoToken(listOf(txn) + samePayee, key, key?.let { rules.get(it) })
        tag(id, category, note, alwaysForPayee)
        token
    }

    suspend fun undo(token: UndoToken) = db.withTransaction {
        token.snapshots.forEach { transactions.update(it) }
        token.ruleKey?.let { key -> token.previousRule?.let { rules.upsert(it) } ?: rules.delete(key) }
    }

    suspend fun seedCategories() {
        if (categories.count() > 0) return
        categories.insertAll(
            Categories.defaults.mapIndexed { i, c -> CategoryEntity(c.name, c.emoji, i, isDefault = true) },
        )
    }

    /**
     * Sets the category (and note) of one payment. With [alwaysForPayee], remembers the choice
     * and applies it to every other payment to the same payee still waiting for review.
     */
    suspend fun tag(id: Long, category: String, note: String?, alwaysForPayee: Boolean) = db.withTransaction {
        val txn = transactions.get(id) ?: return@withTransaction
        transactions.update(
            txn.copy(category = category, note = note?.trim()?.ifEmpty { null }, needsReview = false, categorySource = USER),
        )
        if (alwaysForPayee) remember(txn, category) else learn(txn, category)
    }

    /**
     * You've now sorted this payee the same way at least twice, and never differently: remember
     * it, as if you'd ticked "Remember payee" (marked learned). Sorting a learned payee
     * differently forgets the rule, so it never keeps filing them wrong.
     */
    private suspend fun learn(txn: TransactionEntity, category: String) {
        val key = Categorizer.payeeKey(txn.payeeName, txn.payeeVpa) ?: return
        val existing = rules.get(key)
        if (existing != null) {
            if (existing.learned && existing.category != category) rules.delete(key)
            return
        }
        val yours = transactions.sortedByYouFor(txn.payeeVpa, txn.payeeName)
            .filter { Categorizer.payeeKey(it.payeeName, it.payeeVpa) == key }
        if (yours.size >= 2 && yours.all { it.category == category }) remember(txn, category, learned = true)
    }

    suspend fun tagMany(ids: List<Long>, category: String) = transactions.setCategory(ids, category, USER)

    /**
     * Note typed into the notification's reply box. If the note names a category
     * ("chai with friends" -> Food) the payment is categorized too; otherwise it stays in review
     * and the on-device model (if installed) gets a look at the note. Returns true if categorized.
     */
    suspend fun addNote(id: Long, note: String): Boolean {
        val txn = transactions.get(id) ?: return false
        val category = Categorizer.categorizeNote(note)
        transactions.update(
            txn.copy(
                note = note.trim(),
                category = category ?: txn.category,
                needsReview = if (category != null) false else txn.needsReview,
                categorySource = if (category != null) USER else txn.categorySource,
                aiChecked = if (category != null) txn.aiChecked else false,
            ),
        )
        return category != null
    }

    suspend fun categoryNames(): List<String> = categories.names()

    /** A payment with no SMS (cash, or anything typed in by hand). Returns the stored entry. */
    suspend fun addCash(amountPaise: Long, label: String, category: String, note: String?, date: LocalDate): TransactionEntity {
        val now = LocalDateTime.now(zone)
        val time = if (date == now.toLocalDate()) now else date.atTime(12, 0)
        val entry = TransactionEntity(
            amountPaise = amountPaise, type = TxnType.DEBIT.name,
            payeeName = label.trim().ifEmpty { "Cash" }, payeeVpa = null, payeeKind = PayeeKind.UNKNOWN.name,
            accountLast4 = null, reference = null, institution = "Cash",
            source = TxnSource.CASH.name, sourceKey = "cash:" + UUID.randomUUID(),
            timestamp = time.atZone(zone).toInstant().toEpochMilli(),
            category = category, note = note?.trim()?.ifEmpty { null }, needsReview = false,
            rawText = "Added by hand", categorySource = USER,
        )
        return entry.copy(id = transactions.insert(entry))
    }

    /** Only entries typed in by hand can be deleted; bank payments stay. */
    suspend fun deleteCash(id: Long) = transactions.deleteCash(id)

    /**
     * Re-runs the rules on everything still waiting for review, so improvements to the shop-name
     * rules also sort older payments. Returns how many left review.
     */
    suspend fun recategorizePending(): Int = db.withTransaction {
        val categorizer = Categorizer(rules.getAll().associate { it.payeeKey to it.category })
        transactions.reviewList().count { t ->
            val r = categorizer.categorize(t.payeeName, t.payeeVpa, TxnType.valueOf(t.type))
            when {
                !r.needsReview -> {
                    transactions.update(t.copy(category = r.category, needsReview = false, categorySource = r.source.name, payeeKind = r.payeeKind.name))
                    true
                }
                r.payeeKind.name != t.payeeKind -> { transactions.update(t.copy(payeeKind = r.payeeKind.name)); false }
                else -> false
            }
        }
    }

    /** Sends everything the one-time auto-sort filed (and you haven't changed since) back to To Review. */
    suspend fun undoAutoSort(): Int = transactions.undoAutoSort(Categories.MISC)

    fun observeAutoSortedCount(): Flow<Int> = transactions.observeAutoSortedCount()

    /** Undo every AI guess (sent back to review) so a better prompt can redo them. */
    suspend fun resetAiGuesses() = db.withTransaction {
        transactions.resetAiGuesses(Categories.MISC)
        transactions.resetAiChecked()
    }

    /**
     * Swipe-right suggestion for a payment to a person, learned from how you tagged people before:
     * the category you used most for amounts in the same range (half to double). Null if no history.
     */
    suspend fun suggestFromHistory(): (Long) -> String? {
        val history = transactions.personTagHistory().filter { it.category != Categories.MISC }
        return { amount ->
            history.filter { it.amountPaise in (amount / 2)..(amount * 2) }
                .groupingBy { it.category }.eachCount()
                .maxByOrNull { it.value }?.key
        }
    }

    suspend fun addCategory(name: String, emoji: String) {
        val order = (categories.maxSortOrder() ?: 0) + 1
        categories.insertAll(listOf(CategoryEntity(name.trim(), emoji.ifBlank { "🏷️" }, order, isDefault = false)))
    }

    suspend fun deleteCategory(name: String) = db.withTransaction {
        categories.deleteCustom(name)
        transactions.moveCategory(name, Categories.MISC)
        rules.moveCategory(name, Categories.MISC)
        // Its budget line would otherwise stay on the Budget page at ₹0, still using up the total.
        db.budgetDao().deleteCategoryBudget(name)
        db.recurringDao().moveCategory(name, Categories.MISC)
    }

    suspend fun deleteRule(payeeKey: String) = rules.delete(payeeKey)

    /** The categories you use most, for the quick buttons on the tag notification. */
    suspend fun suggestedCategories(now: Long): List<String> {
        val recent = transactions.topCategories(now - 60L * 24 * 3600 * 1000, Categories.MISC, 3).map { it.category }
        return (recent + listOf("Personal Transfers", "Food", "Groceries")).distinct().take(3)
    }

    private suspend fun remember(txn: TransactionEntity, category: String, learned: Boolean = false) {
        val key = Categorizer.payeeKey(txn.payeeName, txn.payeeVpa) ?: return
        rules.upsert(RuleEntity(key, category, txn.payeeName ?: txn.payeeVpa ?: key, learned))
        val samePayee = transactions.reviewList()
            .filter { Categorizer.payeeKey(it.payeeName, it.payeeVpa) == key }
            .map { it.id }
        if (samePayee.isNotEmpty()) transactions.setCategory(samePayee, category, USER)
    }

    companion object {
        const val USER = "USER"
        const val AI = "AI"
        /** Filed by the one-time auto-sort; "Undo auto-sort" sends these back to review. */
        const val AUTO = "AUTO"
    }
}
