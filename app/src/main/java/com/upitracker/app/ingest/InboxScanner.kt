package com.upitracker.app.ingest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Catches up on bank SMS already in the inbox: the first 90 days on first run, then
 * anything that arrived while the app wasn't running. Never posts prompts; those
 * payments wait in To Review instead.
 */
class InboxScanner(private val context: Context, private val pipeline: IngestPipeline) {

    private val prefs = context.getSharedPreferences("inbox_scan", Context.MODE_PRIVATE)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    // Granting SMS access both resumes the app and calls back, so two catch-up scans can start at
    // once; the second would redo the whole 90 days.
    private val catchingUp = Mutex()

    /** Scans since the last scan (with an hour of overlap; duplicates are ignored). Returns payments added. */
    suspend fun scanNew(): Int {
        if (!catchingUp.tryLock()) return 0
        try {
            val now = System.currentTimeMillis()
            val last = prefs.getLong(KEY_LAST_SCAN, 0L)
            val since = if (last == 0L) now - FIRST_SCAN_DAYS * DAY_MS else last - HOUR_MS
            return scan(since).also { if (hasPermission()) prefs.edit { putLong(KEY_LAST_SCAN, now) } }
        } finally {
            catchingUp.unlock()
        }
    }

    suspend fun rescan(days: Int): Int = scan(System.currentTimeMillis() - days * DAY_MS)

    /** Scans SMS received in [from, until) (epoch millis). Returns payments added. */
    suspend fun scanRange(from: Long, until: Long): Int = scan(from, until)

    // On IO: reading and parsing thousands of SMS must not freeze the screen that started it.
    private suspend fun scan(since: Long, until: Long = Long.MAX_VALUE): Int = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext 0
        val rows = mutableListOf<Triple<String, String, Long>>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ?",
            arrayOf(since.toString(), until.toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            val address = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (c.moveToNext()) {
                rows += Triple(c.getString(address).orEmpty(), c.getString(body).orEmpty(), c.getLong(date))
            }
        }
        rows.count { (sender, body, date) -> pipeline.ingestSms(sender, body, date, prompt = false) }
            .also { if (it > 0) pipeline.afterScan() }
    }

    private companion object {
        const val KEY_LAST_SCAN = "last_scan"
        const val FIRST_SCAN_DAYS = 90L
        const val DAY_MS = 24 * 3600 * 1000L
        const val HOUR_MS = 3600 * 1000L
    }
}
