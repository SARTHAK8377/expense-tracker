package com.upitracker.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class CategoryCount(val category: String, val count: Int)

data class TagHistory(val category: String, val amountPaise: Long)

data class IdTotal(val id: Long, val total: Long)

@Dao
interface TransactionDao {
    /** Returns -1 when the sourceKey already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(transaction: TransactionEntity): Long

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    /** Fills in what the first copy of a payment lacked, without touching anything you changed. */
    @Query(
        """UPDATE transactions SET payeeName = COALESCE(payeeName, :name), payeeVpa = COALESCE(payeeVpa, :vpa),
        accountLast4 = COALESCE(accountLast4, :account), reference = COALESCE(reference, :reference), institution = :institution
        WHERE id = :id""",
    )
    suspend fun fillGaps(id: Long, name: String?, vpa: String?, account: String?, reference: String?, institution: String?)

    /** Files a payment that is still waiting in To Review; does nothing if it was tagged meanwhile. */
    @Query("UPDATE transactions SET category = :category, categorySource = :source, payeeKind = :kind, needsReview = 0 WHERE id = :id AND needsReview = 1")
    suspend fun categorizeIfPending(id: Long, category: String, source: String, kind: String): Int

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observe(id: Long): Flow<TransactionEntity?>

    @Query("SELECT * FROM transactions WHERE category = :category AND timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    fun observeCategoryRange(category: String, from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    fun observeRange(from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE needsReview = 1 ORDER BY timestamp DESC")
    fun observeReview(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE needsReview = 1")
    suspend fun reviewList(): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE needsReview = 1")
    fun observeReviewCount(): Flow<Int>

    /**
     * Within a few days only: some "references" are really account or consumer numbers that
     * repeat every month (an electricity bill's consumer no.), and next month's bill isn't a copy.
     */
    @Query("SELECT * FROM transactions WHERE reference = :reference AND type = :type AND timestamp BETWEEN :from AND :to LIMIT 1")
    suspend fun findByReference(reference: String, type: String, from: Long, to: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE amountPaise = :amountPaise AND type = :type AND timestamp BETWEEN :from AND :to")
    suspend fun findCandidates(amountPaise: Long, type: String, from: Long, to: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET category = :category, needsReview = 0, categorySource = :source WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<Long>, category: String, source: String)

    /** Payments still in review that the on-device model hasn't seen. */
    @Query("SELECT * FROM transactions WHERE needsReview = 1 AND aiChecked = 0 AND type = 'DEBIT' ORDER BY timestamp DESC LIMIT :limit")
    suspend fun aiPending(limit: Int): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id IN (:ids)")
    suspend fun getMany(ids: List<Long>): List<TransactionEntity>

    @Query("UPDATE transactions SET aiChecked = 1 WHERE id = :id")
    suspend fun markAiChecked(id: Long)

    @Query("UPDATE transactions SET aiSuggestion = :category, aiChecked = 1 WHERE id = :id AND needsReview = 1")
    suspend fun setAiSuggestion(id: Long, category: String)

    /** Sends the model's guesses back to review and lets it look at every review item again. */
    @Query(
        """UPDATE transactions SET needsReview = 1, category = :misc, categorySource = 'NONE', aiChecked = 0
           WHERE categorySource = 'AI'""",
    )
    suspend fun resetAiGuesses(misc: String)

    @Query("UPDATE transactions SET aiChecked = 0 WHERE needsReview = 1")
    suspend fun resetAiChecked()

    /** What the user picked for payments to people, for amount-based suggestions. */
    @Query("SELECT category, amountPaise FROM transactions WHERE categorySource = 'USER' AND payeeKind = 'PERSON' AND type = 'DEBIT'")
    suspend fun personTagHistory(): List<TagHistory>

    @Query("UPDATE transactions SET category = :to WHERE category = :from")
    suspend fun moveCategory(from: String, to: String)

    @Query("DELETE FROM transactions WHERE id = :id AND source = 'CASH'")
    suspend fun deleteCash(id: Long)

    @Query("UPDATE transactions SET excludeFromBudget = :exclude WHERE id IN (:ids)")
    suspend fun setExcludeFromBudget(ids: List<Long>, exclude: Boolean)

    @Query("SELECT * FROM transactions WHERE type = 'DEBIT' AND timestamp >= :from ORDER BY timestamp")
    suspend fun debitsSince(from: Long): List<TransactionEntity>

    /** Purchases and refunds of them since [from]: everything [spendPaise] counts. */
    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND ((type = 'DEBIT' AND flow IS NULL) OR flow = 'REFUND') ORDER BY timestamp")
    suspend fun spendingSince(from: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND ((type = 'DEBIT' AND flow IS NULL) OR flow = 'REFUND') ORDER BY timestamp")
    fun observeSpendingSince(from: Long): Flow<List<TransactionEntity>>

    // ---- Card bills, own transfers, refunds ----

    @Query("SELECT * FROM transactions ORDER BY timestamp")
    suspend fun allChronological(): List<TransactionEntity>

    @Query("UPDATE transactions SET flow = :flow, needsReview = 0 WHERE id = :id")
    suspend fun setFlow(id: Long, flow: String)

    @Query("UPDATE transactions SET flow = 'SELF', linkedId = :other, needsReview = 0 WHERE id = :id")
    suspend fun setSelfTransfer(id: Long, other: Long)

    @Query("UPDATE transactions SET flow = 'CARD_BILL', linkedId = :other, needsReview = 0 WHERE id = :id")
    suspend fun setCardBillHalf(id: Long, other: Long)

    /** Same-amount payments of [type] around a card-bill payment: possible other halves. */
    @Query("SELECT * FROM transactions WHERE amountPaise = :amountPaise AND type = :type AND timestamp BETWEEN :from AND :to ORDER BY timestamp")
    suspend fun sameAmount(amountPaise: Long, type: String, from: Long, to: Long): List<TransactionEntity>

    /** How much has already been refunded against each purchase. */
    @Query("SELECT linkedId AS id, SUM(amountPaise) AS total FROM transactions WHERE flow = 'REFUND' AND linkedId IN (:ids) GROUP BY linkedId")
    suspend fun refundedSoFar(ids: List<Long>): List<IdTotal>

    /** Possible other half of a transfer between your own accounts. */
    @Query(
        """SELECT * FROM transactions WHERE amountPaise = :amountPaise AND type = :type AND timestamp BETWEEN :from AND :to
           AND flow IS NULL AND accountLast4 IS NOT NULL AND accountLast4 != :account AND source != 'CASH'""",
    )
    suspend fun selfTransferCandidates(amountPaise: Long, type: String, account: String, from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE type = 'DEBIT' AND flow IS NULL AND timestamp BETWEEN :from AND :to ORDER BY timestamp DESC")
    suspend fun purchasesBetween(from: Long, to: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET flow = 'REFUND', linkedId = :purchaseId, category = :category, excludeFromBudget = :exclude, eventId = :eventId, eventPinned = :eventPinned, needsReview = 0 WHERE id = :id")
    suspend fun linkRefund(id: Long, purchaseId: Long, category: String, exclude: Boolean, eventId: Long?, eventPinned: Boolean)

    @Query("SELECT * FROM transactions WHERE linkedId = :id AND flow = 'REFUND'")
    fun observeRefundsOf(id: Long): Flow<List<TransactionEntity>>

    /** "This is spending": undoes a card-bill / own-transfer / refund tag. Unsorted debits go back to review. */
    @Query(
        """UPDATE transactions SET flow = NULL, linkedId = NULL,
           category = CASE WHEN type = 'CREDIT' THEN :moneyIn ELSE category END,
           needsReview = CASE WHEN type = 'DEBIT' AND categorySource = 'NONE' THEN 1 ELSE 0 END
           WHERE id IN (:ids)""",
    )
    suspend fun clearFlow(ids: List<Long>, moneyIn: String)

    // ---- Events ----

    @Query("UPDATE transactions SET eventId = :eventId, eventPinned = :pinned WHERE id IN (:ids)")
    suspend fun setEvent(ids: List<Long>, eventId: Long?, pinned: Boolean)

    /** Empties an event (when it's deleted): its payments can be filed again by the calendar. */
    @Query("UPDATE transactions SET eventId = NULL, eventPinned = 0 WHERE eventId = :eventId")
    suspend fun clearEvent(eventId: Long)

    /** Spending the calendar may file into an event: not chosen by you, since [from]. */
    @Query("SELECT * FROM transactions WHERE eventPinned = 0 AND type = 'DEBIT' AND flow IS NULL AND timestamp >= :from")
    suspend fun unpinnedSince(from: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE eventId IS NOT NULL ORDER BY timestamp DESC")
    fun observeInEvents(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE eventId = :eventId ORDER BY timestamp DESC")
    fun observeOfEvent(eventId: Long): Flow<List<TransactionEntity>>

    /** Spending between two moments, for "make an event from these days". */
    @Query("SELECT * FROM transactions WHERE type = 'DEBIT' AND flow IS NULL AND timestamp >= :from AND timestamp < :to ORDER BY timestamp")
    suspend fun spendingBetween(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT MIN(timestamp) FROM transactions")
    suspend fun earliest(): Long?

    // ---- Auto-sort ----

    /** Your own sorts of one payee (by UPI ID or name), to notice when you've sorted them the same way twice. */
    @Query("SELECT * FROM transactions WHERE categorySource = 'USER' AND type = 'DEBIT' AND flow IS NULL AND (payeeVpa = :vpa OR payeeName = :name)")
    suspend fun sortedByYouFor(vpa: String?, name: String?): List<TransactionEntity>

    /** Payments you sorted yourself: what auto-sort learns from. */
    @Query("SELECT * FROM transactions WHERE type = 'DEBIT' AND flow IS NULL AND categorySource = 'USER'")
    suspend fun sortedByYou(): List<TransactionEntity>

    @Query("UPDATE transactions SET category = :category, categorySource = 'AUTO', needsReview = 0, reviewNote = NULL WHERE id = :id AND needsReview = 1")
    suspend fun autoSort(id: Long, category: String): Int

    @Query("UPDATE transactions SET reviewNote = :note WHERE id = :id AND needsReview = 1")
    suspend fun setReviewNote(id: Long, note: String?)

    @Query("UPDATE transactions SET category = :misc, categorySource = 'NONE', needsReview = 1 WHERE categorySource = 'AUTO'")
    suspend fun undoAutoSort(misc: String): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE categorySource = 'AUTO'")
    fun observeAutoSortedCount(): Flow<Int>

    @Query(
        """SELECT category, COUNT(*) AS count FROM transactions
           WHERE type = 'DEBIT' AND needsReview = 0 AND category != :exclude AND timestamp >= :since
           GROUP BY category ORDER BY count DESC LIMIT :limit""",
    )
    suspend fun topCategories(since: Long, exclude: String, limit: Int): List<CategoryCount>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT name FROM categories ORDER BY sortOrder, name")
    suspend fun names(): List<String>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Query("SELECT MAX(sortOrder) FROM categories")
    suspend fun maxSortOrder(): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE name = :name AND isDefault = 0")
    suspend fun deleteCustom(name: String)
}

@Dao
interface RuleDao {
    @Upsert
    suspend fun upsert(rule: RuleEntity)

    @Query("SELECT * FROM rules")
    suspend fun getAll(): List<RuleEntity>

    @Query("SELECT * FROM rules WHERE payeeKey = :payeeKey")
    suspend fun get(payeeKey: String): RuleEntity?

    @Query("SELECT * FROM rules ORDER BY label")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("DELETE FROM rules WHERE payeeKey = :payeeKey")
    suspend fun delete(payeeKey: String)

    @Query("UPDATE rules SET category = :to WHERE category = :from")
    suspend fun moveCategory(from: String, to: String)
}
