package com.upitracker.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.WorkManager
import com.upitracker.app.ui.zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

/** Your data, out of the app: a spreadsheet copy, or wiping everything. */
class YourData(private val context: Context, private val db: AppDatabase) {

    /** Writes every payment to [uri] as CSV (opens in Excel / Google Sheets). Returns how many rows. */
    suspend fun exportCsv(uri: Uri): Int = withContext(Dispatchers.IO) {
        val rows = db.transactionDao().allChronological()
        val events = db.eventDao().all().associateBy { it.id }
        context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { out ->
            out.write("﻿") // tells Excel the file is UTF-8, so ₹ and Hindi names show correctly
            out.write(HEADER.joinToString(",") + "\r\n")
            for (t in rows) {
                val at = Instant.ofEpochMilli(t.timestamp).atZone(zone)
                val line = listOf(
                    at.format(DATE), at.format(TIME),
                    if (t.isDebit) "Paid" else "Received",
                    "%.2f".format(java.util.Locale.US, t.amountPaise / 100.0),
                    t.payeeName.orEmpty(), t.payeeVpa.orEmpty(), t.category, t.note.orEmpty(),
                    t.eventId?.let { events[it]?.name }.orEmpty(),
                    when (t.flow) {
                        FlowKind.CARD_BILL -> "Card bill"
                        FlowKind.SELF -> "Own transfer"
                        FlowKind.REFUND -> "Refund"
                        else -> ""
                    },
                    if (t.spendPaise > 0 && !t.excludeFromBudget && t.eventId?.let { events[it]?.countsTowardBudget } != false) "Yes" else "No",
                    t.institution.orEmpty(), t.accountLast4?.let { "XX$it" }.orEmpty(), t.reference.orEmpty(),
                    when (t.source) { "SMS" -> "Bank SMS"; "CASH" -> "Added by hand"; else -> "App notification" },
                )
                out.write(line.joinToString(",") { cell(it) } + "\r\n")
            }
        }
        rows.size
    }

    /**
     * Deletes every payment, budget, goal, rule and setting, then restarts the app at its welcome
     * screen. Bank SMS on the phone and the downloaded AI model are left alone.
     */
    suspend fun deleteEverythingAndRestart() {
        withContext(Dispatchers.IO) {
            WorkManager.getInstance(context).apply {
                cancelUniqueWork("ai-categorize")
                cancelUniqueWork("auto-sort")
            }
            db.clearAllTables()
            listOf("app", "planning_flags", "inbox_scan").forEach {
                context.getSharedPreferences(it, Context.MODE_PRIVATE).edit(commit = true) { clear() }
            }
            NotificationManagerCompat.from(context).cancelAll()
        }
        // Everything in memory still holds the old data: start the app afresh.
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        exitProcess(0)
    }

    private companion object {
        val HEADER = listOf(
            "Date", "Time", "Type", "Amount (₹)", "Paid to / from", "UPI ID", "Category", "Note", "Event",
            "Not spending", "Counts toward budget", "Bank / app", "Account", "Reference", "Source",
        )
        val DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /**
         * One CSV cell. Text a spreadsheet would run as a formula ("=HYPERLINK(...)" in a payee
         * name from an SMS) gets a leading apostrophe; commas, quotes and line breaks are quoted.
         */
        fun cell(value: String): String {
            val safe = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
