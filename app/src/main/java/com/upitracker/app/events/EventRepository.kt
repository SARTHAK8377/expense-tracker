package com.upitracker.app.events

import androidx.room.withTransaction
import com.upitracker.app.AppSettings
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.YearlyDateEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Events: live ones you start and stop, ones you make from days or payments, and the calendar's. */
class EventRepository(private val db: AppDatabase, private val settings: AppSettings, val calendar: PhoneCalendar) {
    private val events = db.eventDao()
    private val transactions = db.transactionDao()
    private val syncing = Mutex()

    fun observeAll(): Flow<List<EventEntity>> = events.observeAll()
    fun observeLive(): Flow<EventEntity?> = events.observeLive()
    fun observe(id: Long): Flow<EventEntity?> = events.observe(id)
    fun observePaymentsInEvents(): Flow<List<TransactionEntity>> = transactions.observeInEvents()
    fun observePayments(eventId: Long): Flow<List<TransactionEntity>> = transactions.observeOfEvent(eventId)
    fun observeYearly(): Flow<List<YearlyDateEntity>> = events.observeYearly()
    fun observeOutOfBudget(): Flow<List<Long>> = events.observeOutOfBudget()

    // ---- Your own events ----

    /** Starts a live event: every payment from now until you stop it goes in. Stops any other. */
    suspend fun start(name: String, emoji: String, yearly: Boolean): Long = db.withTransaction {
        events.live()?.let { events.update(it.copy(endMillis = System.currentTimeMillis())) }
        events.insert(
            EventEntity(
                name = name.trim(), emoji = emoji, startMillis = System.currentTimeMillis(), endMillis = null,
                occasion = name.trim().takeIf { yearly }, source = EventSource.LIVE,
            ),
        )
    }

    suspend fun stop(id: Long) {
        events.get(id)?.takeIf { it.endMillis == null }?.let { events.update(it.copy(endMillis = System.currentTimeMillis())) }
    }

    /** Spending on those days (inclusive), for you to untick what doesn't belong before saving. */
    suspend fun paymentsOn(first: LocalDate, last: LocalDate): List<TransactionEntity> =
        transactions.spendingBetween(first.startMillis(), last.plusDays(1).startMillis())

    /** An event over those days with the payments you kept ticked. */
    suspend fun createFromDays(name: String, emoji: String, yearly: Boolean, first: LocalDate, last: LocalDate, paymentIds: List<Long>): Long =
        db.withTransaction {
            val id = events.insert(
                EventEntity(
                    name = name.trim(), emoji = emoji, startMillis = first.startMillis(), endMillis = last.plusDays(1).startMillis(),
                    occasion = name.trim().takeIf { yearly }, source = EventSource.MANUAL, allDay = true,
                ),
            )
            if (paymentIds.isNotEmpty()) transactions.setEvent(paymentIds, id, pinned = true)
            id
        }

    /** A new event holding just these payments; its dates are theirs. */
    suspend fun createFromPayments(name: String, emoji: String, payments: List<TransactionEntity>): Long = db.withTransaction {
        val id = events.insert(
            EventEntity(
                name = name.trim(), emoji = emoji,
                startMillis = payments.minOfOrNull { it.timestamp } ?: System.currentTimeMillis(),
                endMillis = (payments.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()) + 1,
                source = EventSource.MANUAL,
            ),
        )
        transactions.setEvent(payments.map { it.id }, id, pinned = true)
        id
    }

    suspend fun add(paymentIds: List<Long>, eventId: Long) = transactions.setEvent(paymentIds, eventId, pinned = true)

    /** Takes payments out of their event, for good: the calendar won't put them back. */
    suspend fun remove(paymentIds: List<Long>) = transactions.setEvent(paymentIds, null, pinned = true)

    suspend fun rename(id: Long, name: String) {
        events.get(id)?.let { events.update(it.copy(name = name.trim())) }
    }

    suspend fun setCountsTowardBudget(id: Long, counts: Boolean) {
        events.get(id)?.let { events.update(it.copy(countsTowardBudget = counts)) }
    }

    /**
     * Deletes the folder, never the payments. One from the calendar is hidden instead, so the
     * next sync doesn't bring it back.
     */
    suspend fun delete(id: Long) = db.withTransaction {
        val e = events.get(id) ?: return@withTransaction
        transactions.clearEvent(id)
        if (e.source == EventSource.CALENDAR || e.source == EventSource.YEARLY) events.update(e.copy(hidden = true))
        else events.delete(id)
    }

    // ---- Your yearly dates ----

    suspend fun addYearly(name: String, emoji: String, month: Int, day: Int, days: Int) {
        events.insertYearly(YearlyDateEntity(name = name.trim(), emoji = emoji, month = month, day = day, days = days.coerceIn(1, 14)))
        sync()
    }

    suspend fun deleteYearly(date: YearlyDateEntity) = db.withTransaction {
        events.byKeyPrefix("yearly:${date.id}:").forEach { transactions.clearEvent(it.id); events.delete(it.id) }
        events.deleteYearly(date)
    }

    // ---- New payments ----

    /**
     * Files a new payment: into your live event if one is running, else into a calendar or yearly
     * event happening at that moment. Card bills and own transfers aren't spending, so never.
     */
    suspend fun fileNew(t: TransactionEntity) {
        if (!t.isDebit || t.flow != null) return
        val live = events.live()
        if (live != null && t.timestamp >= live.startMillis) {
            transactions.setEvent(listOf(t.id), live.id, pinned = true)
            return
        }
        EventMatcher.pick(t.timestamp, events.syncedBetween(t.timestamp - DAY_MS, t.timestamp + DAY_MS))
            ?.let { transactions.setEvent(listOf(t.id), it.id, pinned = false) }
    }

    // ---- Calendar and yearly dates → events ----

    /**
     * Brings events in from the phone calendar (the calendars you ticked) and your yearly dates,
     * for the whole time the app has payments, then files every payment you haven't placed
     * yourself. Safe to run often; it changes only what changed.
     */
    suspend fun sync() = syncing.withLock {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val from = (transactions.earliest() ?: now) - DAY_MS
            val to = now + DAY_MS
            val seen = mutableSetOf<String>()
            // Off: the calendar's events go. On but unreadable (permission taken away, a provider
            // error): leave them as they are rather than empty everything.
            var calendarRead = !settings.calendarOn.value

            if (settings.calendarOn.value && calendar.hasPermission()) {
                val calendars = calendar.calendars()
                val found = calendar.eventsOf(settings.calendarKinds, from, to, calendars)
                calendarRead = found != null
                for ((o, kind) in found.orEmpty()) {
                    val (start, end) = if (o.allDay) utcDay(o.begin) to utcDay(o.end).coerceAtLeast(utcDay(o.begin) + DAY_MS) else o.begin to o.end
                    val yearly = o.repeats || kind != PhoneCalendar.Kind.PLANS
                    val title = PhoneCalendar.cleanTitle(o.title)
                    val key = "cal:${o.eventId}:${o.begin}"
                    seen += key
                    upsert(key, title, emojiFor(title, kind), start, end, o.allDay, title.takeIf { yearly }, EventSource.CALENDAR)
                }
            }

            val fromYear = Instant.ofEpochMilli(from).atZone(zone).year
            val toYear = Instant.ofEpochMilli(to).atZone(zone).year
            for (d in events.yearly()) for (year in fromYear..toYear) {
                val date = runCatching { LocalDate.of(year, d.month, d.day) }.getOrNull() ?: continue // 29 Feb
                val key = "yearly:${d.id}:$year"
                seen += key
                upsert(key, d.name, d.emoji, date.startMillis(), date.plusDays(d.days.toLong()).startMillis(), true, d.name, EventSource.YEARLY)
            }

            // Gone from the calendar (or no longer ticked): drop it, unless you've hidden it.
            events.syncedBetween(from, to).filter {
                it.calendarKey !in seen && !it.hidden && (calendarRead || it.source == EventSource.YEARLY)
            }.forEach {
                transactions.clearEvent(it.id)
                events.delete(it.id)
            }

            val synced = events.syncedBetween(from, to)
            for (t in transactions.unpinnedSince(from)) {
                val target = EventMatcher.pick(t.timestamp, synced)?.id
                if (target != t.eventId) transactions.setEvent(listOf(t.id), target, pinned = false)
            }
        }
    }

    private suspend fun upsert(
        key: String, name: String, emoji: String, start: Long, end: Long, allDay: Boolean, occasion: String?, source: String,
    ) {
        val existing = events.byKey(key)
        if (existing == null) {
            events.insert(
                EventEntity(
                    name = name, emoji = emoji, startMillis = start, endMillis = end, occasion = occasion,
                    source = source, calendarKey = key, allDay = allDay,
                ),
            )
        } else if (existing.startMillis != start || existing.endMillis != end || existing.occasion != occasion) {
            // Keep your renaming, budget choice and hiding; take the calendar's new times.
            events.update(existing.copy(startMillis = start, endMillis = end, occasion = occasion, allDay = allDay))
        }
    }

    /** An all-day event's date is stored at UTC midnight: the same date, at local midnight. */
    private fun utcDay(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().startMillis()

    private fun emojiFor(title: String, kind: PhoneCalendar.Kind): String = when {
        kind == PhoneCalendar.Kind.BIRTHDAYS -> "🎂" // a festival like "Birthday of Rabindranath" stays a holiday
        ANNIVERSARY.containsMatchIn(title) -> "💍"
        WEDDING.containsMatchIn(title) -> "💒"
        DIWALI.containsMatchIn(title) -> "🪔"
        HOLI.containsMatchIn(title) -> "🎨"
        TRIP.containsMatchIn(title) -> "🧳"
        kind == PhoneCalendar.Kind.HOLIDAYS -> "🎉"
        else -> "📅"
    }

    private companion object {
        const val DAY_MS = 24 * 3600 * 1000L
        val ANNIVERSARY = Regex("(?i)anniversary")
        val WEDDING = Regex("(?i)wedding|shaadi|marriage")
        val DIWALI = Regex("(?i)diwali|deepavali")
        val HOLI = Regex("(?i)\\bholi\\b")
        val TRIP = Regex("(?i)trip|travel|vacation|holiday to|tour")
    }
}
