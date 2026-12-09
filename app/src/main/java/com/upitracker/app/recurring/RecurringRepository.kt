package com.upitracker.app.recurring

import com.upitracker.app.budget.BudgetPeriod
import com.upitracker.app.categorize.Categories
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.RecurringEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.toLocalDate
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class RecurringRepository(private val db: AppDatabase) {
    private val dao = db.recurringDao()
    private val transactions = db.transactionDao()

    fun observeVisible(): Flow<List<RecurringEntity>> = dao.observeVisible()

    private fun TransactionEntity.toPast(): PastPayment? {
        val key = Categorizer.payeeKey(payeeName, payeeVpa) ?: return null
        return PastPayment(key, payeeLabel(payeeName, payeeVpa), category, amountPaise, timestamp.toLocalDate())
    }

    /**
     * Looks for new repeating payments and moves confirmed ones along as they're paid.
     * Returns patterns found for the first time, for the suggestion notification.
     */
    suspend fun refresh(today: LocalDate): List<RecurringEntity> {
        val payments = transactions.debitsSince(today.minusDays(200).startMillis())
            .filter { it.category != Categories.MONEY_IN && it.flow == null } // card bills aren't subscriptions
            .mapNotNull { it.toPast() }
        val existing = dao.all().associateBy { it.payeeKey }
        val found = mutableListOf<RecurringEntity>()
        for (c in RecurringDetector.detect(payments, today)) {
            val row = existing[c.payeeKey]
            if (row == null) {
                val entity = RecurringEntity(
                    payeeKey = c.payeeKey, label = c.label, category = c.category, amountPaise = c.amountPaise,
                    cadence = c.cadence.name, anchorDay = c.anchorDay, status = RecurringEntity.SUGGESTED,
                    nextDue = c.nextDue.toString(), remindDaysBefore = 1, lastPaidOn = c.lastPaid.toString(),
                )
                val id = dao.insert(entity)
                if (id > 0) found += entity.copy(id = id)
            } else if (row.status == RecurringEntity.SUGGESTED) {
                val updated = row.copy(amountPaise = c.amountPaise, anchorDay = c.anchorDay, nextDue = c.nextDue.toString(), lastPaidOn = c.lastPaid.toString())
                if (updated != row) dao.update(updated) // an unchanged write would still refresh every screen
            }
        }
        advanceActive(payments, today)
        return found
    }

    /** Marks instalments paid when a matching payment arrived, and skips ones missed long ago. */
    private suspend fun advanceActive(payments: List<PastPayment>, today: LocalDate) {
        val byPayee = payments.groupBy { it.payeeKey }
        for (r in dao.active()) {
            val cadence = Cadence.valueOf(r.cadence)
            var due = LocalDate.parse(r.nextDue)
            var lastPaid = r.lastPaidOn?.let(LocalDate::parse)
            var amount = r.amountPaise
            val mine = byPayee[r.payeeKey].orEmpty().filter { p -> lastPaid == null || p.date.isAfter(lastPaid) }.sortedBy { it.date }
            for (p in mine) {
                val settles = RecurringDetector.settles(cadence, amount, due, p.amountPaise, p.date)
                // Same payee, on time, but a new price (a subscription going from ₹199 to ₹249):
                // count it as paid and remember the new amount, instead of nagging every month.
                val repriced = !settles && p.amountPaise in amount / 2..amount * 3 / 2 &&
                    RecurringDetector.settles(cadence, p.amountPaise, due, p.amountPaise, p.date)
                if (settles || repriced) {
                    lastPaid = p.date
                    due = RecurringDetector.nextDue(cadence, r.anchorDay, p.date)
                    if (repriced) amount = p.amountPaise
                }
            }
            // Not paid at all and well past due: move on to the next instalment.
            val grace = if (cadence == Cadence.MONTHLY) 10L else 3L
            while (ChronoUnit.DAYS.between(due, today) > grace) {
                due = RecurringDetector.nextDue(cadence, r.anchorDay, due)
            }
            if (due.toString() != r.nextDue || lastPaid?.toString() != r.lastPaidOn || amount != r.amountPaise) {
                dao.update(r.copy(nextDue = due.toString(), lastPaidOn = lastPaid?.toString(), amountPaise = amount))
            }
        }
    }

    suspend fun confirm(id: Long) = dao.get(id)?.let { dao.update(it.copy(status = RecurringEntity.ACTIVE)) }
    suspend fun dismiss(id: Long) = dao.get(id)?.let { dao.update(it.copy(status = RecurringEntity.DISMISSED)) }
    suspend fun setRemindDays(id: Long, days: Int) = dao.get(id)?.let { dao.update(it.copy(remindDaysBefore = days.coerceIn(0, 3))) }
    suspend fun active(): List<RecurringEntity> = dao.active()

    companion object {
        /** Confirmed payments still to come in [period] (due today or later, not yet paid). */
        fun upcoming(all: List<RecurringEntity>, period: BudgetPeriod, today: LocalDate): List<RecurringEntity> =
            all.filter { it.status == RecurringEntity.ACTIVE }
                .filter { val d = LocalDate.parse(it.nextDue); d in period && !d.isBefore(today) }
                .sortedBy { it.nextDue }
    }
}
