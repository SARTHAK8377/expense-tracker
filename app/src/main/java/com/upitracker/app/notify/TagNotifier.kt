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
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.upitracker.app.MainActivity
import com.upitracker.app.R
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.payeeLabel

/** "₹250 paid to Ramesh Kumar. What was this for?" with category buttons and a note box. */
class TagNotifier(private val context: Context) {

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_tag_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_tag_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canPost(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun promptForTag(txn: TransactionEntity, suggestions: List<String>) {
        if (!canPost()) return
        val id = txn.id
        val openApp = PendingIntent.getActivity(
            context, id.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_REVIEW)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("${formatRupees(txn.amountPaise)} paid to ${payeeLabel(txn.payeeName, txn.payeeVpa)}")
            .setContentText("What was this for?")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // On a locked screen that hides sensitive content, show no amount or payee.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_rupee)
                    .setContentTitle("New payment")
                    .setContentText("Unlock to sort it")
                    .build(),
            )

        // Inline reply for a note; RemoteInput needs a mutable PendingIntent.
        val noteIntent = PendingIntent.getBroadcast(
            context, requestCode(id, 9),
            TagActionReceiver.noteIntent(context, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val remoteInput = RemoteInput.Builder(TagActionReceiver.KEY_NOTE).setLabel("e.g. chai with friends").build()
        // Actions ask for the phone to be unlocked first (Android 12+): someone holding a locked
        // phone can't tag your payments.
        builder.addAction(
            NotificationCompat.Action.Builder(0, "✏️ Note", noteIntent).addRemoteInput(remoteInput)
                .setAuthenticationRequired(true).build(),
        )

        // Android shows at most 3 actions: the note plus the two most-used categories.
        suggestions.take(2).forEachIndexed { i, category ->
            val pending = PendingIntent.getBroadcast(
                context, requestCode(id, i),
                TagActionReceiver.categoryIntent(context, id, category),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(NotificationCompat.Action.Builder(0, category, pending).setAuthenticationRequired(true).build())
        }

        try {
            NotificationManagerCompat.from(context).notify(id.toInt(), builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post; the payment is still in To Review.
        }
    }

    fun cancel(id: Long) = NotificationManagerCompat.from(context).cancel(id.toInt())

    private fun requestCode(id: Long, slot: Int) = (id * 10 + slot).toInt()

    companion object {
        const val CHANNEL_ID = "tag_prompts"
    }
}
