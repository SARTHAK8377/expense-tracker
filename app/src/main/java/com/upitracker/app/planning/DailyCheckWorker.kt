package com.upitracker.app.planning

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.upitracker.app.ExpenseApp
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.zone
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/**
 * Once a day, around 9 AM: payment reminders and missed-payment nudges, new repeating payments,
 * budget alerts, the monthly review notice, and (if the on-device model is installed) friendlier
 * wording for coach tips.
 */
class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as ExpenseApp).container
        val today = LocalDate.now(zone)

        c.hooks.refreshRecurring(today)
        for (r in c.recurring.active()) {
            val due = LocalDate.parse(r.nextDue)
            val remindOn = due.minusDays(r.remindDaysBefore.toLong())
            // Any day from the reminder day to the due day: Android can skip a day's run, and the
            // flag still makes it one reminder per due date.
            if (!today.isBefore(remindOn) && !today.isAfter(due) && flagOnce(c.settings, "remind:${r.id}:$due")) {
                c.planningNotifier.reminder(r, due, ChronoUnit.DAYS.between(today, due).toInt())
            }
            val late = ChronoUnit.DAYS.between(due, today)
            if (late in 2..9 && flagOnce(c.settings, "missed:${r.id}:$due")) c.planningNotifier.missed(r, due)
        }

        // Birthdays and festivals from the calendar, and your yearly dates, before the budget check.
        runCatching { c.events.sync() }
        c.hooks.checkBudget(today)

        val period = c.budget.currentPeriod(today)
        if (period.daysElapsed(today) <= 3) {
            val previous = period.previous(c.settings.budgetStartDay.value)
            val hadSpending = c.database.transactionDao().spendingSince(previous.start.startMillis())
                .any { it.timestamp < period.start.startMillis() }
            if (hadSpending && flagOnce(c.settings, "reviewnote:${previous.key}")) {
                c.planningNotifier.review(PlanningEngine.monthName(previous))
            }
        }

        if (c.models.isReady()) {
            runCatching { c.coach.rewordTips(c.planning.snapshot().allTips, c.repository.categoryNames()) }
        }
        return Result.success()
    }

    private fun flagOnce(settings: com.upitracker.app.AppSettings, key: String): Boolean {
        if (settings.hasFlag(key)) return false
        settings.setFlag(key)
        return true
    }

    companion object {
        private const val NAME = "daily-check"

        fun schedule(context: Context) {
            val now = LocalDateTime.now(zone)
            var next = now.toLocalDate().atTime(9, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<DailyCheckWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
