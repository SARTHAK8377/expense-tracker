package com.upitracker.app.planning

import com.upitracker.app.AppSettings
import com.upitracker.app.budget.BudgetRepository
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import com.upitracker.app.events.EventRepository
import com.upitracker.app.notify.PlanningNotifier
import com.upitracker.app.recurring.RecurringRepository
import com.upitracker.app.ui.zone
import java.time.LocalDate

/** What happens after every new payment and in the daily check: recurring matching and budget alerts. */
class PlanningHooks(
    private val budget: BudgetRepository,
    private val recurring: RecurringRepository,
    private val notifier: PlanningNotifier,
    private val settings: AppSettings,
    private val events: EventRepository,
) {
    suspend fun onNewPayment(t: TransactionEntity) {
        if (t.spendPaise <= 0) return // money in, card bills, own transfers, refunds
        // Into the live event, or the calendar event happening now, before the budget check.
        events.fileNew(t)
        val today = LocalDate.now(zone)
        refreshRecurring(today)
        if (!t.excludeFromBudget) checkBudget(today)
    }

    /** Looks for repeating payments; notifies about ones found for the first time. */
    suspend fun refreshRecurring(today: LocalDate) {
        notifier.recurringFound(recurring.refresh(today))
    }

    /** Notifies once per budget per month at 80% and once at 100%. */
    suspend fun checkBudget(today: LocalDate) {
        val upcoming = RecurringRepository.upcoming(recurring.active(), budget.currentPeriod(today), today).sumOf { it.amountPaise }
        val status = budget.currentStatus(today, upcoming) ?: return
        for (line in status.lines) {
            if (line.budgetPaise <= 0) continue
            val percent = when {
                line.fraction >= 1f -> 100
                line.fraction >= 0.8f -> 80
                else -> continue
            }
            val flag = "alert:${status.period.key}:${line.id}:$percent"
            if (settings.hasFlag(flag)) continue
            settings.setFlag(flag)
            // Jumping straight past 100% shouldn't also send the 80% alert later.
            if (percent == 100) settings.setFlag("alert:${status.period.key}:${line.id}:80")
            notifier.budget(line, percent)
        }
    }
}
