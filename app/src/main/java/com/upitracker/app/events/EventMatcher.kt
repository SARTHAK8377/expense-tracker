package com.upitracker.app.events

import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import java.time.Instant
import java.time.ZoneId

/** Which calendar or yearly event a payment falls in. Pure, so it's tested without a phone. */
object EventMatcher {
    /** A timed calendar event (a dinner, 8–10 pm) also takes the bill that comes a bit after it. */
    const val AFTER_TIMED_MS = 60 * 60 * 1000L

    private val SYNCED = setOf(EventSource.CALENDAR, EventSource.YEARLY)

    /** When [e] stops collecting payments. A running event has no end yet. */
    fun windowEnd(e: EventEntity): Long = when {
        e.endMillis == null -> Long.MAX_VALUE
        e.source == EventSource.CALENDAR && !e.allDay -> e.endMillis + AFTER_TIMED_MS
        else -> e.endMillis
    }

    fun covers(e: EventEntity, at: Long): Boolean = at >= e.startMillis && at < windowEnd(e)

    /**
     * The event a payment at [at] goes into, among the calendar's and your yearly dates. One per
     * payment: a timed event beats an all-day one, then the shortest wins, so a dinner on Diwali
     * night goes into the dinner. Your own events aren't here: you put payments in those yourself.
     */
    fun pick(at: Long, events: List<EventEntity>): EventEntity? =
        events.filter { it.source in SYNCED && !it.hidden && covers(it, at) }
            .minWithOrNull(compareBy({ if (it.allDay) 1 else 0 }, { windowEnd(it) - it.startMillis }))
}

/** One year of an occasion: what was spent in it. */
data class OccasionYear(val year: Int, val eventId: Long, val spentPaise: Long)

/** Diwali across the years: 2025 ₹20,000 → 2026 ₹30,000 (+50%). */
data class OccasionSummary(val name: String, val emoji: String, val years: List<OccasionYear>) {
    val latest: OccasionYear get() = years.last()
    /** Change from the year before the latest, in percent; null without two years of spending. */
    val changePercent: Int?
        get() {
            if (years.size < 2) return null
            val before = years[years.size - 2].spentPaise
            if (before <= 0) return null
            return (((latest.spentPaise - before) * 100) / before).toInt()
        }
}

object OccasionStats {
    /**
     * Groups events by occasion (same name, any letter case) into a year-by-year history.
     * Occasions with no spending in any year are left out; within one, years with none are kept
     * so a quiet year shows as ₹0.
     */
    fun summaries(events: List<EventEntity>, spentByEvent: Map<Long, Long>, zone: ZoneId): List<OccasionSummary> =
        events.filter { it.occasion != null && !it.hidden }
            .groupBy { it.occasion!!.trim().lowercase() }
            .mapNotNull { (_, list) ->
                val years = list.groupBy { Instant.ofEpochMilli(it.startMillis).atZone(zone).year }
                    .map { (year, inYear) ->
                        val e = inYear.maxBy { spentByEvent[it.id] ?: 0 }
                        OccasionYear(year, e.id, inYear.sumOf { spentByEvent[it.id] ?: 0 })
                    }
                    .sortedBy { it.year }
                if (years.none { it.spentPaise > 0 }) return@mapNotNull null
                val first = list.maxBy { it.startMillis }
                OccasionSummary(first.occasion!!.trim(), first.emoji, years)
            }
            .sortedByDescending { it.latest.spentPaise }
}
