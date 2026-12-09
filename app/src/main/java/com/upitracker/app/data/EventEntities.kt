package com.upitracker.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Where an event came from. */
object EventSource {
    /** Started with "Start event"; payments join while it runs. */
    const val LIVE = "LIVE"
    /** Made from chosen days or chosen payments. */
    const val MANUAL = "MANUAL"
    /** From the phone's calendar. */
    const val CALENDAR = "CALENDAR"
    /** From one of your own yearly dates in the app. */
    const val YEARLY = "YEARLY"
}

/**
 * A folder of payments: a fest, a trip, Diwali 2026, Mom's birthday 2026. Payments in it keep
 * their own category; the event adds one combined view on top.
 */
@Entity(tableName = "event", indices = [Index(value = ["calendarKey"], unique = true)])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    val startMillis: Long,
    /** Null while a live event is still running. Exclusive. */
    val endMillis: Long?,
    /** Yearly occasion it belongs to ("Diwali"), so years can be compared. */
    val occasion: String? = null,
    @ColumnInfo(defaultValue = "1") val countsTowardBudget: Boolean = true,
    /** [EventSource] name. */
    val source: String,
    /** Calendar instance ("cal:…") or yearly date ("yearly:…") it was made from, so syncing doesn't duplicate it. */
    val calendarKey: String? = null,
    val allDay: Boolean = false,
    /** Deleted by you: a calendar sync won't bring it back. */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
)

/** A date of yours that repeats every year (a birthday not in your calendar). */
@Entity(tableName = "yearly_date")
data class YearlyDateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    val month: Int,
    val day: Int,
    /** How many days it covers, from that date. */
    val days: Int,
)
