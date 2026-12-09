package com.upitracker.app.events

import com.upitracker.app.budget.BudgetRepository.Companion.toSpends
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.data.TransactionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class EventsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun event(
        id: Long, start: Long, end: Long?, source: String = EventSource.CALENDAR, allDay: Boolean = false,
        occasion: String? = null, hidden: Boolean = false, name: String = "E$id",
    ) = EventEntity(
        id = id, name = name, emoji = "📅", startMillis = start, endMillis = end, occasion = occasion,
        source = source, calendarKey = "k$id", allDay = allDay, hidden = hidden,
    )

    // ---- Which event a payment goes in ----

    @Test fun dinnerOnDiwaliGoesIntoTheDinner() {
        val diwali = event(1, day(2026, 11, 8), day(2026, 11, 9), allDay = true)
        val dinner = event(2, at(2026, 11, 8, 20), at(2026, 11, 8, 22))
        assertEquals(2L, EventMatcher.pick(at(2026, 11, 8, 21), listOf(diwali, dinner))?.id)
        // The morning of Diwali: only the festival covers it.
        assertEquals(1L, EventMatcher.pick(at(2026, 11, 8, 10), listOf(diwali, dinner))?.id)
    }

    @Test fun theBillAfterATimedEventStillCounts() {
        val dinner = event(2, at(2026, 11, 8, 20), at(2026, 11, 8, 22))
        assertEquals(2L, EventMatcher.pick(at(2026, 11, 8, 22, 40), listOf(dinner))?.id)
        assertNull(EventMatcher.pick(at(2026, 11, 8, 23, 30), listOf(dinner)))
    }

    @Test fun anAllDayEventEndsAtMidnight() {
        val birthday = event(1, day(2026, 3, 12), day(2026, 3, 13), allDay = true)
        assertEquals(1L, EventMatcher.pick(at(2026, 3, 12, 23, 59), listOf(birthday))?.id)
        assertNull(EventMatcher.pick(day(2026, 3, 13), listOf(birthday)))
        assertNull(EventMatcher.pick(day(2026, 3, 12) - 1, listOf(birthday)))
    }

    @Test fun theShorterAllDayEventWins() {
        val navratri = event(1, day(2026, 10, 11), day(2026, 10, 20), allDay = true)
        val dussehra = event(2, day(2026, 10, 19), day(2026, 10, 20), allDay = true)
        assertEquals(2L, EventMatcher.pick(at(2026, 10, 19, 18), listOf(navratri, dussehra))?.id)
        assertEquals(1L, EventMatcher.pick(at(2026, 10, 15, 18), listOf(navratri, dussehra))?.id)
    }

    @Test fun hiddenAndYourOwnEventsAreNeverPickedAutomatically() {
        val hidden = event(1, day(2026, 1, 1), day(2026, 1, 2), allDay = true, hidden = true)
        val live = event(2, day(2026, 1, 1), null, source = EventSource.LIVE)
        val manual = event(3, day(2026, 1, 1), day(2026, 1, 2), source = EventSource.MANUAL, allDay = true)
        assertNull(EventMatcher.pick(at(2026, 1, 1, 12), listOf(hidden, live, manual)))
        val yearly = event(4, day(2026, 1, 1), day(2026, 1, 2), source = EventSource.YEARLY, allDay = true)
        assertEquals(4L, EventMatcher.pick(at(2026, 1, 1, 12), listOf(hidden, live, manual, yearly))?.id)
    }

    // ---- Year to year ----

    @Test fun diwaliAcrossYears() {
        val events = listOf(
            event(1, day(2025, 10, 20), day(2025, 10, 21), allDay = true, occasion = "Diwali"),
            event(2, day(2026, 11, 8), day(2026, 11, 9), allDay = true, occasion = "diwali "),
            event(3, day(2026, 3, 4), day(2026, 3, 5), allDay = true, occasion = "Holi"), // nothing spent
            event(4, day(2026, 5, 1), day(2026, 5, 2), source = EventSource.MANUAL, allDay = true), // not yearly
        )
        val spent = mapOf(1L to 20_000_00L, 2L to 30_000_00L, 4L to 5_000_00L)
        val result = OccasionStats.summaries(events, spent, zone)
        assertEquals(1, result.size)
        val diwali = result.single()
        assertEquals(listOf(2025, 2026), diwali.years.map { it.year })
        assertEquals(30_000_00L, diwali.latest.spentPaise)
        assertEquals(2L, diwali.latest.eventId)
        assertEquals(50, diwali.changePercent)
    }

    @Test fun aQuietYearShowsAsZeroAndHasNoPercent() {
        val events = listOf(
            event(1, day(2025, 3, 12), day(2025, 3, 13), allDay = true, occasion = "Riya's birthday"),
            event(2, day(2026, 3, 12), day(2026, 3, 13), allDay = true, occasion = "Riya's birthday"),
        )
        val s = OccasionStats.summaries(events, mapOf(2L to 1_500_00L), zone).single()
        assertEquals(listOf(0L, 1_500_00L), s.years.map { it.spentPaise })
        assertNull(s.changePercent)
    }

    // ---- Phone calendars ----

    @Test fun diwaliInTwoHolidayCalendarsComesOnce() {
        fun occ(event: Long, cal: Long, title: String, begin: Long) =
            PhoneCalendar.Occurrence(event, begin, begin + 86_400_000, title, allDay = true, calendarId = cal, repeats = false)
        val list = listOf(occ(90, 6, "Diwali", 1000), occ(10, 2, "Diwali", 1000), occ(11, 2, "Holi", 5000), occ(91, 6, "diwali", 1000))
        val merged = PhoneCalendar.dedupe(list)
        assertEquals(listOf("Diwali", "Holi"), merged.map { it.title })
        assertEquals(10L, merged.first().eventId) // the lowest calendar's copy, so its key stays the same
    }

    @Test fun eventsAreSortedIntoKinds() {
        fun cal(name: String) = PhoneCalendar.Calendar(1, name, "me@example.com", visible = true)
        fun occ(title: String) = PhoneCalendar.Occurrence(1, 0, 1, title, allDay = true, calendarId = 1, repeats = true)
        val main = cal("me@example.com")
        // Google keeps contacts' birthdays in your main calendar.
        assertEquals(PhoneCalendar.Kind.BIRTHDAYS, PhoneCalendar.kindOf(occ("Mom's birthday"), main))
        assertEquals(PhoneCalendar.Kind.BIRTHDAYS, PhoneCalendar.kindOf(occ("Happy birthday!"), main))
        assertEquals(PhoneCalendar.Kind.PLANS, PhoneCalendar.kindOf(occ("Dinner with Riya"), main))
        // A festival named after a birthday is still a holiday.
        assertEquals(PhoneCalendar.Kind.HOLIDAYS, PhoneCalendar.kindOf(occ("Birthday of Rabindranath"), cal("Holidays in India")))
        assertEquals(PhoneCalendar.Kind.BIRTHDAYS, PhoneCalendar.kindOf(occ("Riya"), cal("Birthdays")))
    }

    @Test fun aDoubledBirthdayTitleIsTidied() {
        assertEquals("Ananya's birthday", PhoneCalendar.cleanTitle("Ananya Birthday's birthday"))
        assertEquals("Anshvi's birthday", PhoneCalendar.cleanTitle("Anshvi Bday's birthday"))
        assertEquals("Mom's birthday", PhoneCalendar.cleanTitle("Mom's birthday"))
    }

    // ---- Budget ----

    private fun txn(id: Long, rupees: Long, eventId: Long?, exclude: Boolean = false) = TransactionEntity(
        id = id, amountPaise = rupees * 100, type = "DEBIT", payeeName = "Shop", payeeVpa = null, payeeKind = "MERCHANT",
        accountLast4 = null, reference = null, institution = "HDFC", source = "SMS", sourceKey = "k$id",
        timestamp = at(2026, 11, 8, 12), category = "Food & Dining", note = null, needsReview = false, rawText = "",
        excludeFromBudget = exclude, eventId = eventId,
    )

    @Test fun anEventLeftOutOfTheBudgetIsLeftOut() {
        val payments = listOf(txn(1, 2_000, eventId = 7), txn(2, 500, eventId = 8), txn(3, 300, eventId = null), txn(4, 100, null, exclude = true))
        assertEquals(2, payments.toSpends(eventsOut = setOf(7L)).size)
        assertEquals(800_00L, payments.toSpends(eventsOut = setOf(7L)).sumOf { it.amountPaise })
        assertEquals(2_800_00L, payments.toSpends().sumOf { it.amountPaise })
    }
}
