package com.upitracker.app.ingest

import android.content.Context
import com.upitracker.app.budget.BudgetRepository
import com.upitracker.app.categorize.CategorySource
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.planning.PlanningHooks
import com.upitracker.app.data.spendPaise
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.upitracker.app.categorize.PayeeKind
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.TransactionRepository
import com.upitracker.app.llm.AiCategorizeWorker
import com.upitracker.app.llm.ModelManager
import com.upitracker.app.notify.TagNotifier
import com.upitracker.app.parse.BankSmsParser
import com.upitracker.app.parse.Banks
import com.upitracker.app.parse.ParsedTransaction
import com.upitracker.app.parse.TxnType
import com.upitracker.app.parse.sha1
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Single entry point for every payment source: dedupe, categorize, store, maybe prompt. */
class IngestPipeline(
    private val context: Context,
    private val db: AppDatabase,
    private val repository: TransactionRepository,
    private val notifier: TagNotifier,
    private val models: ModelManager,
    private val budget: BudgetRepository,
    private val hooks: PlanningHooks,
    private val flows: FlowTagger,
    private val scope: CoroutineScope,
) {
    // SMS receiver, notification listener and inbox scan can fire together; dedupe needs one at a time.
    private val mutex = Mutex()

    suspend fun ingestSms(sender: String, body: String, timestamp: Long, prompt: Boolean): Boolean {
        val parsed = BankSmsParser.parse(sender, body) ?: return false
        // Money "credited" by a sender that isn't a bank is a broker's or wallet's message ("free
        // brokerage of Rs 1,179 credited"): it isn't money in, and it isn't spending.
        if (!parsed.trustedSender && parsed.type == TxnType.CREDIT) return false
        val key = "sms:" + sha1(Banks.normalizeSender(sender) + "|" + body.trim())
        // A sender that isn't a known bank could be a scammer's look-alike alert ("A/c XX1234
        // debited Rs 49,999… Not you? call…"): keep it in To Review, but don't pop up a prompt
        // that makes it look genuine.
        return ingest(parsed, TxnSource.SMS, key, timestamp, body, prompt && parsed.trustedSender)
    }

    suspend fun ingest(
        parsed: ParsedTransaction,
        source: TxnSource,
        sourceKey: String,
        timestamp: Long,
        rawText: String,
        prompt: Boolean,
    ): Boolean = mutex.withLock {
        val dao = db.transactionDao()
        val incoming = Fingerprint(parsed.amountPaise, parsed.type.name, parsed.reference, source, timestamp)

        val existing = parsed.reference?.let { dao.findByReference(it, parsed.type.name, timestamp - REFERENCE_WINDOW_MS, timestamp + REFERENCE_WINDOW_MS) }
            ?: dao.findCandidates(
                parsed.amountPaise, parsed.type.name,
                timestamp - Deduplicator.WINDOW_MS, timestamp + Deduplicator.WINDOW_MS,
            ).firstOrNull { Deduplicator.isSamePayment(it.fingerprint(), incoming) }

        if (existing != null) {
            val merged = existing.mergedWith(parsed, source)
            // Seen this exact payment before (a rescan overlaps the last hour): nothing to write,
            // and a write would wake every screen for nothing.
            if (merged == existing) return@withLock false
            // Only fill gaps: a whole-row write could undo a tag you made a moment ago.
            dao.fillGaps(existing.id, merged.payeeName, merged.payeeVpa, merged.accountLast4, merged.reference, merged.institution)
            // The second copy's wording and account number can show it's a card bill or one half
            // of an own transfer ("…towards HDFC Credit Card XX5678 payment").
            if (existing.flow == null && parsed.trustedSender &&
                flows.tag(merged.copy(rawText = existing.rawText + "\n" + rawText))
            ) {
                return@withLock false
            }
            // The second copy (usually the bank SMS) can bring the UPI ID that a rule or the shop
            // list knows, so a payment still waiting for you gets another look.
            val newPayee = merged.payeeVpa != existing.payeeVpa || merged.payeeName != existing.payeeName
            if (newPayee && existing.needsReview && existing.categorySource == CategorySource.NONE.name) {
                val r = categorizer().categorize(merged.payeeName, merged.payeeVpa, parsed.type)
                if (!r.needsReview && dao.categorizeIfPending(existing.id, r.category, r.source.name, r.payeeKind.name) > 0) {
                    notifier.cancel(existing.id) // no need to ask any more
                }
                if (!existing.excludeFromBudget && budget.isAlwaysExcluded(merged.payeeName, merged.payeeVpa)) {
                    dao.setExcludeFromBudget(listOf(existing.id), true)
                }
            }
            return@withLock false
        }

        val result = categorizer().categorize(parsed.payeeName, parsed.payeeVpa, parsed.type)
        val entity = TransactionEntity(
            amountPaise = parsed.amountPaise,
            type = parsed.type.name,
            payeeName = parsed.payeeName,
            payeeVpa = parsed.payeeVpa,
            payeeKind = result.payeeKind.name,
            accountLast4 = parsed.accountLast4,
            reference = parsed.reference,
            institution = parsed.institution,
            source = source.name,
            sourceKey = sourceKey,
            timestamp = timestamp,
            category = result.category,
            note = null,
            needsReview = result.needsReview,
            rawText = rawText,
            categorySource = result.source.name,
            excludeFromBudget = budget.isAlwaysExcluded(parsed.payeeName, parsed.payeeVpa),
        )
        val id = dao.insert(entity)
        if (id == -1L) return@withLock false
        // Card bills, own transfers and refunds aren't spending: no prompt, no AI, no budget alert.
        // (Only for known senders: a fake "refund credited" SMS mustn't quietly lower a real purchase.)
        if (parsed.trustedSender && flows.tag(entity.copy(id = id))) return@withLock true
        // Recurring matching and budget alerts, outside the lock so ingest stays quick. A bank debit
        // may be the first half of an own transfer whose other half is minutes away: wait, then
        // re-read it, so moving money between your accounts never fires a budget alert.
        if (prompt) scope.launch {
            if (entity.accountLast4 != null) delay(MoneyFlow.SELF_WINDOW_MS / 2)
            dao.get(id)?.takeIf { it.spendPaise > 0 }?.let { hooks.onNewPayment(it) }
        }

        if (entity.needsReview) {
            val person = result.payeeKind == PayeeKind.PERSON
            // Unknown shop: the model tries first and posts the prompt itself if it can't tell.
            // A person gets the prompt now; the model still looks in case the name was a shop's.
            // An inbox scan queues one pass at the end instead (see afterScan).
            if (prompt && models.isReady()) AiCategorizeWorker.enqueue(context, promptIfUnsure = id.takeIf { !person })
            if (prompt && (person || !models.isReady())) {
                notifier.promptForTag(entity.copy(id = id), repository.suggestedCategories(timestamp))
            }
        }
        true
    }

    /** After an inbox scan added payments: one AI pass over all of them, not one job per payment. */
    fun afterScan() {
        if (models.isReady()) AiCategorizeWorker.enqueue(context)
    }

    private suspend fun categorizer() = Categorizer(db.ruleDao().getAll().associate { it.payeeKey to it.category })

    private companion object {
        /** Copies of one payment (SMS + app notification) share a reference within days, not months. */
        const val REFERENCE_WINDOW_MS = 3 * 24 * 3600 * 1000L
    }

    private fun TransactionEntity.fingerprint() =
        Fingerprint(amountPaise, type, reference, TxnSource.valueOf(source), timestamp)

    /** Fill gaps from the second copy; the bank SMS is the more trusted source for ids. */
    private fun TransactionEntity.mergedWith(p: ParsedTransaction, source: TxnSource): TransactionEntity {
        val smsWins = source == TxnSource.SMS
        return copy(
            payeeName = payeeName ?: p.payeeName,
            payeeVpa = payeeVpa ?: p.payeeVpa,
            accountLast4 = accountLast4 ?: p.accountLast4,
            reference = reference ?: p.reference,
            institution = if (smsWins && p.institution != null) p.institution else institution ?: p.institution,
        )
    }
}
