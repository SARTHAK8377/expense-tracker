package com.upitracker.app.ingest

import androidx.room.withTransaction
import com.upitracker.app.AppSettings
import com.upitracker.app.categorize.Categories
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.notify.TagNotifier
import kotlin.math.abs

/** Tags card bills, own transfers and refunds (see [MoneyFlow]) so no total counts them as spending. */
class FlowTagger(private val db: AppDatabase, private val settings: AppSettings, private val notifier: TagNotifier) {
    private val dao = db.transactionDao()

    /**
     * Tags one newly stored payment (and the other half of an own transfer). Returns true when it
     * isn't spending, so the caller skips prompts, AI and budget alerts.
     */
    suspend fun tag(t: TransactionEntity): Boolean {
        if (t.flow != null || t.source == TxnSource.CASH.name) return t.flow != null
        val payee = Categorizer.payeeKey(t.payeeName, t.payeeVpa)

        val window = MoneyFlow.CARD_BILL_WINDOW_MS
        if (!(payee != null && settings.hasFlag(spendingFlag(payee))) && MoneyFlow.isCardBill(t)) {
            dao.setFlow(t.id, FlowKind.CARD_BILL)
            notifier.cancel(t.id)
            // The card company confirmed a payment: the bank debit for it (same amount, another of
            // your accounts, within a few days) is the same bill, even if its wording didn't say so.
            if (!t.isDebit) {
                dao.sameAmount(t.amountPaise, "DEBIT", t.timestamp - window, t.timestamp + window)
                    .filter { MoneyFlow.canBeBillDebit(it, t) }
                    .minByOrNull { abs(it.timestamp - t.timestamp) }
                    ?.let { debit -> pairCardBill(debit, t) }
            }
            return true
        }
        // The other order: the card company's confirmation arrived before this bank debit.
        if (t.isDebit) {
            dao.sameAmount(t.amountPaise, "CREDIT", t.timestamp - window, t.timestamp + window)
                .firstOrNull { it.flow == FlowKind.CARD_BILL && it.linkedId == null && MoneyFlow.canBeBillDebit(t, it) }
                ?.let { credit ->
                    pairCardBill(t, credit)
                    return true
                }
        }

        t.accountLast4?.let { account ->
            val otherType = if (t.type == "DEBIT") "CREDIT" else "DEBIT"
            val other = dao.selfTransferCandidates(
                t.amountPaise, otherType, account, t.timestamp - MoneyFlow.SELF_WINDOW_MS, t.timestamp + MoneyFlow.SELF_WINDOW_MS,
            ).firstOrNull { MoneyFlow.isSelfTransfer(t, it) }
            if (other != null) {
                db.withTransaction {
                    dao.setSelfTransfer(t.id, other.id)
                    dao.setSelfTransfer(other.id, t.id)
                }
                notifier.cancel(t.id)
                notifier.cancel(other.id) // the first half may already have asked "What was this for?"
                return true
            }
        }

        if (MoneyFlow.isRefund(t)) {
            val purchases = dao.purchasesBetween(t.timestamp - MoneyFlow.REFUND_WINDOW_MS, t.timestamp)
            // A purchase can't be refunded more than it cost: count what's already come back.
            val refunded = dao.refundedSoFar(purchases.map { it.id }).associate { it.id to it.total }
            MoneyFlow.refundTarget(t, purchases, refunded)?.let { p ->
                // Nets against the purchase: same category, and out of the budget if the purchase was.
                dao.linkRefund(t.id, p.id, p.category, p.excludeFromBudget, p.eventId, p.eventPinned)
                return true
            }
        }
        return false
    }

    private suspend fun pairCardBill(debit: TransactionEntity, credit: TransactionEntity) {
        db.withTransaction {
            dao.setCardBillHalf(debit.id, credit.id)
            dao.setCardBillHalf(credit.id, debit.id)
        }
        notifier.cancel(debit.id)
    }

    /** Checks everything already stored, once, so history is right too (not just new payments). */
    suspend fun backfillOnce() {
        if (settings.hasFlag(BACKFILL_FLAG)) return
        for (t in dao.allChronological()) {
            dao.get(t.id)?.let { tag(it) } // re-read: an earlier own-transfer match may have tagged it
        }
        settings.setFlag(BACKFILL_FLAG)
    }

    /**
     * "This is spending": undoes the tag (both halves of an own transfer). For a card bill the
     * payee is remembered, so their future payments count too (rent paid through CRED, say).
     */
    suspend fun countAsSpending(t: TransactionEntity) {
        val ids = listOfNotNull(t.id, t.linkedId.takeIf { t.flow == FlowKind.SELF })
        dao.clearFlow(ids, Categories.MONEY_IN)
        if (t.flow == FlowKind.CARD_BILL) {
            Categorizer.payeeKey(t.payeeName, t.payeeVpa)?.let { settings.setFlag(spendingFlag(it)) }
        }
    }

    private fun spendingFlag(payeeKey: String) = "spending:$payeeKey"

    private companion object {
        const val BACKFILL_FLAG = "flows-backfill:v1"
    }
}
