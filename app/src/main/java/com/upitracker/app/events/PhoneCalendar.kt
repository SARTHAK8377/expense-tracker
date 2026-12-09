package com.upitracker.app.events

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat

/** Reads (never writes) the phone's calendars and their events, with the user's permission. */
class PhoneCalendar(private val context: Context) {

    /**
     * What a calendar holds, which is all the user chooses between: no calendar names or
     * accounts (a phone with three Google accounts has "Holidays in India" three times).
     */
    enum class Kind { HOLIDAYS, BIRTHDAYS, PLANS }

    data class Calendar(val id: Long, val name: String, val account: String, val visible: Boolean) {
        /** A holiday calendar holds only holidays; any other may hold birthdays and plans side by side. */
        val isHolidays: Boolean get() = HOLIDAYS.containsMatchIn(name)
    }

    /** One occurrence of a calendar event (a repeating birthday gives one per year). */
    data class Occurrence(
        val eventId: Long, val begin: Long, val end: Long, val title: String,
        val allDay: Boolean, val calendarId: Long, val repeats: Boolean,
    )

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(): List<Calendar> {
        if (!hasPermission()) return emptyList()
        val out = mutableListOf<Calendar>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.VISIBLE,
                ),
                null, null, CalendarContract.Calendars._ID,
            )?.use { c ->
                while (c.moveToNext()) out += Calendar(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3) == 1)
            }
        }
        return out
    }

    /**
     * The calendars that can hold the chosen kinds. Only ones shown in the calendar app: hidden
     * ones are extra copies or subscriptions you switched off there (a class timetable).
     */
    fun idsFor(kinds: Set<Kind>, calendars: List<Calendar> = calendars()): Set<Long> =
        calendars.filter { cal ->
            cal.visible && (if (cal.isHolidays) Kind.HOLIDAYS in kinds else Kind.BIRTHDAYS in kinds || Kind.PLANS in kinds)
        }.map { it.id }.toSet()

    /**
     * Events of the chosen kinds between [from] and [to], each with its kind. Google keeps
     * birthdays in your main calendar ("Mom's birthday", repeating yearly), so the kind comes from
     * the event, not the calendar. Null when the calendar couldn't be read.
     */
    fun eventsOf(kinds: Set<Kind>, from: Long, to: Long, calendars: List<Calendar> = calendars()): List<Pair<Occurrence, Kind>>? {
        val byId = calendars.associateBy { it.id }
        return occurrences(from, to, idsFor(kinds, calendars))
            ?.map { it to kindOf(it, byId[it.calendarId]) }
            ?.filter { it.second in kinds }
    }

    /**
     * Events between [from] and [to] in those calendars. The same event in two calendars (Diwali
     * in two "Holidays in India") comes once. Null when the calendar couldn't be read, so a
     * failed read never looks like "everything was deleted".
     */
    fun occurrences(from: Long, to: Long, calendarIds: Set<Long>): List<Occurrence>? {
        if (!hasPermission()) return null
        if (calendarIds.isEmpty()) return emptyList()
        val out = mutableListOf<Occurrence>()
        return runCatching {
            CalendarContract.Instances.query(
                context.contentResolver,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                    CalendarContract.Instances.TITLE, CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.RRULE,
                ),
                from, to,
            )?.use { c ->
                while (c.moveToNext()) {
                    val calendarId = c.getLong(5)
                    if (calendarId !in calendarIds) continue
                    val title = c.getString(3)?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    out += Occurrence(c.getLong(0), c.getLong(1), c.getLong(2), title, c.getInt(4) == 1, calendarId, !c.getString(6).isNullOrBlank())
                }
            } ?: return null
            dedupe(out)
        }.getOrNull()
    }

    /** The next event of [kind] in the coming year, for "Next: Diwali · 8 Nov"; null when there's none. */
    fun next(kind: Kind, calendars: List<Calendar>): Occurrence? {
        val now = System.currentTimeMillis()
        return eventsOf(setOf(kind), now - DAY_MS, now + 400 * DAY_MS, calendars)
            ?.map { it.first }?.filter { it.end > now }?.minByOrNull { it.begin }
    }

    companion object {
        private const val DAY_MS = 24 * 3600 * 1000L
        private val BIRTHDAY = Regex("(?i)birthday|\\bbday\\b")
        private val HOLIDAYS = Regex("(?i)holiday|festival")
        /** "Ananya Birthday's birthday": a contact saved as "Ananya Birthday" gets the word twice. */
        private val DOUBLED = Regex("(?i)\\s+(?:birthday|bday)'s\\s+birthday$")

        /** Holiday calendar → holiday; otherwise a birthday by its title (or a birthdays calendar); else your plans. */
        fun kindOf(o: Occurrence, cal: Calendar?): Kind = when {
            cal?.isHolidays == true -> Kind.HOLIDAYS
            BIRTHDAY.containsMatchIn(o.title) || cal?.name?.let { BIRTHDAY.containsMatchIn(it) } == true -> Kind.BIRTHDAYS
            else -> Kind.PLANS
        }

        /** "Ananya Birthday's birthday" → "Ananya's birthday". */
        fun cleanTitle(title: String): String = title.replace(DOUBLED, "'s birthday")

        /** Same title at the same time is one event, whichever calendar it came from (lowest calendar wins). */
        fun dedupe(list: List<Occurrence>): List<Occurrence> =
            list.sortedWith(compareBy({ it.calendarId }, { it.eventId }))
                .distinctBy { Triple(it.title.lowercase(), it.begin, it.end) }
    }
}
