package com.upitracker.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.upitracker.app.MainActivity
import com.upitracker.app.R
import com.upitracker.app.budget.BudgetLine
import com.upitracker.app.data.RecurringEntity
import com.upitracker.app.ui.formatRupeesWhole
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Budget alerts, payment reminders and coach notifications. Each opens the Budget tab. */
class PlanningNotifier(private val context: Context) {

    fun ensureChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BUDGET, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When a budget reaches 80% and when it runs out"
        })
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, "Payment reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Reminders for rent, subscriptions and other repeating payments"
        })
        nm.createNotificationChannel(NotificationChannel(CH_COACH, "Money coach", NotificationManager.IMPORTANCE_LOW).apply {
            description = "New repeating payments found and monthly reviews"
        })
    }

    private val dayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    fun budget(line: BudgetLine, percent: Int) {
        val name = if (line.name == "Total") "your monthly budget" else "your ${line.name} budget"
        val title = if (percent >= 100) "You've used all of $name" else "$percent% of $name used"
        val text = "${formatRupeesWhole(line.spentPaise)} of ${formatRupeesWhole(line.budgetPaise)}" +
            if (line.remainingPaise < 0) ", ${formatRupeesWhole(-line.remainingPaise)} over." else ", ${formatRupeesWhole(line.remainingPaise)} left."
        post(CH_BUDGET, "budget:${line.id}".hashCode(), title, text)
    }

    fun recurringFound(found: List<RecurringEntity>) {
        if (found.isEmpty()) return
        val (title, text) = if (found.size == 1) {
            val r = found.single()
            "Repeating payment found" to "You pay ${r.label} about ${formatRupeesWhole(r.amountPaise)} ${cadenceText(r)}. Set a reminder?"
        } else {
            "${found.size} repeating payments found" to found.take(3).joinToString(", ") { it.label } + ". Set reminders for them?"
        }
        post(CH_COACH, "recurring-found".hashCode(), title, text)
    }

    fun reminder(r: RecurringEntity, due: LocalDate, daysLeft: Int) {
        val whenText = when (val days = daysLeft) {
            0 -> "today"
            1 -> "tomorrow"
            else -> "in $days days, on ${due.format(dayMonth)}"
        }
        post(CH_REMIND, "remind:${r.id}".hashCode(), "${r.label}: ${formatRupeesWhole(r.amountPaise)} due $whenText", "Your ${cadenceWord(r)} payment.")
    }

    fun missed(r: RecurringEntity, due: LocalDate) =
        post(CH_REMIND, "missed:${r.id}".hashCode(), "${r.label} hasn't been paid yet",
            "${formatRupeesWhole(r.amountPaise)} was due on ${due.format(dayMonth)}.")

    fun review(month: String) =
        post(CH_COACH, "review".hashCode(), "Your $month review is ready", "See how the month went and what to budget next.")

    private fun cadenceWord(r: RecurringEntity) = if (r.cadence == "WEEKLY") "weekly" else "monthly"
    private fun cadenceText(r: RecurringEntity) =
        if (r.cadence == "WEEKLY") "every week" else "around the ${ordinal(r.anchorDay)} every month"

    private fun ordinal(n: Int) = n.toString() + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    private fun post(channel: String, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_BUDGET)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            // Amounts and payees stay off a locked screen that hides sensitive content.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_stat_rupee)
                    .setContentTitle("Expense Tracker").setContentText("Unlock to see this update").build(),
            )
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post.
        }
    }

    companion object {
        const val CH_BUDGET = "budget_alerts"
        const val CH_REMIND = "payment_reminders"
        const val CH_COACH = "money_coach"
    }
}
