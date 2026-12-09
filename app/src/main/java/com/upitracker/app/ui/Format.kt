package com.upitracker.app.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val indiaLocale: Locale = Locale.Builder().setLanguage("en").setRegion("IN").build()

// NumberFormat is slow to build and not thread-safe, so each thread keeps its own pair.
private fun rupeeFormat(decimals: Int) = ThreadLocal.withInitial {
    NumberFormat.getCurrencyInstance(indiaLocale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }
}
private val wholeRupees = rupeeFormat(0)
private val rupeesAndPaise = rupeeFormat(2)

/** 12345650 -> "₹1,23,456.50"; whole rupees drop the paise ("₹250"). */
fun formatRupees(paise: Long): String =
    (if (paise % 100 != 0L) rupeesAndPaise else wholeRupees).get()!!.format(paise / 100.0)

/** Rounded to whole rupees ("₹52,771") for the big headline numbers, where paise are just noise. */
fun formatRupeesWhole(paise: Long): String = formatRupees(Math.round(paise / 100.0) * 100)

/** "RAMESH KUMAR" -> "Ramesh Kumar"; falls back to the UPI ID. */
fun payeeLabel(name: String?, vpa: String?): String {
    if (!name.isNullOrBlank()) {
        val letters = name.filter { it.isLetter() }
        return if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) {
            name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(indiaLocale) } }
        } else {
            name
        }
    }
    return vpa ?: "Unknown payee"
}

val zone: ZoneId get() = ZoneId.systemDefault()

fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

fun LocalDate.startMillis(): Long = atStartOfDay(zone).toInstant().toEpochMilli()

/**
 * Today's date, and again just after each midnight, so a screen left open rolls over to the new
 * day. Screens restart this when they come back to the front, which also covers the phone sleeping.
 */
fun todayFlow(): Flow<LocalDate> = flow {
    while (true) {
        val today = LocalDate.now(zone)
        emit(today)
        delay(today.plusDays(1).startMillis() - System.currentTimeMillis() + 1_000)
    }
}

private val dayHeader = DateTimeFormatter.ofPattern("EEE, d MMM", indiaLocale)
private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", indiaLocale)
private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", indiaLocale)
private val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy", indiaLocale)

fun formatShortDate(date: LocalDate): String = date.format(shortDate)

fun formatDayHeader(date: LocalDate): String {
    val today = LocalDate.now(zone)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(dayHeader)
    }
}

fun formatTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).format(timeFormat)

fun formatDayAndTime(millis: Long): String = "${formatDayHeader(millis.toLocalDate())}, ${formatTime(millis)}"

fun formatMonth(date: LocalDate): String = date.format(monthTitle)
