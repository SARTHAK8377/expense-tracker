package com.upitracker.app.ingest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.upitracker.app.ExpenseApp
import kotlinx.coroutines.launch

/** Live bank SMS. Runs even if the SMS app's own notifications are muted. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val container = (context.applicationContext as ExpenseApp).container

        // Long SMS arrive as several parts from the same sender.
        val bySender = messages.groupBy { it.originatingAddress.orEmpty() }
        val pending = goAsync()
        container.appScope.launch {
            try {
                for ((sender, parts) in bySender) {
                    val body = parts.joinToString("") { it.messageBody.orEmpty() }
                    container.pipeline.ingestSms(sender, body, parts.first().timestampMillis, prompt = true)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
