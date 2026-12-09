package com.upitracker.app.ingest

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.upitracker.app.ExpenseApp
import com.upitracker.app.parse.NotificationParser
import com.upitracker.app.parse.sha1
import kotlinx.coroutines.launch

/**
 * Backup source: "Paid ₹250 to Swiggy" notifications from UPI apps. Catches payments with
 * no bank SMS (UPI Lite, small-amount thresholds). Sees nothing if the user has blocked
 * that app's notifications in system settings.
 */
class PaymentNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (NotificationParser.appName(sbn.packageName) == null) return
        // A group's summary repeats the payment already shown in its own notification.
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        val parsed = NotificationParser.parse(sbn.packageName, title, text) ?: return

        val container = (applicationContext as ExpenseApp).container
        // `when` stays the same when an app updates its notification, so re-posts don't double count.
        val key = "notif:" + sha1("${sbn.packageName}|${sbn.notification.`when`}|$title|$text")
        container.appScope.launch {
            container.pipeline.ingest(parsed, TxnSource.NOTIFICATION, key, sbn.postTime, "$title\n$text", prompt = true)
        }
    }
}
