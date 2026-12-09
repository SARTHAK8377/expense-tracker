package com.upitracker.app.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.budget.PrimaryPill
import com.upitracker.app.ui.budget.TextInput
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.formatShortDate
import com.upitracker.app.ui.formatTime
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val eventEmojis = listOf("🎪", "🎉", "🎂", "🪔", "🎨", "🧳", "💍", "🎓", "🏏", "🍽️", "🎁", "📅")

/** An event's total: purchases less refunds, never below zero. */
internal fun List<TransactionEntity>.eventTotal(): Long = sumOf { it.spendPaise }.coerceAtLeast(0)

/** Payments only (refunds ride along with their purchase), for "3 payments". */
internal fun List<TransactionEntity>.paymentCount(): Int = count { it.spendPaise > 0 }

internal fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "Live since 3:40 pm", "14 Nov 2026", "12 – 14 Mar 2026", "8 Nov 2026, 8:00 pm". */
internal fun eventDates(e: EventEntity): String {
    val start = e.startMillis.toLocalDate()
    if (e.endMillis == null) {
        return if (start == LocalDate.now(zone)) "Live since ${formatTime(e.startMillis)}" else "Live since ${formatShortDate(start)}"
    }
    if (!e.allDay && e.source == EventSource.CALENDAR) return "${formatShortDate(start)}, ${formatTime(e.startMillis)}"
    // An all-day or day-based event ends at the next midnight: its last day is the one before.
    val last = if (e.allDay) (e.endMillis - 1).toLocalDate() else e.endMillis.toLocalDate()
    return when {
        last <= start -> formatShortDate(start)
        last.year == start.year -> "${start.format(dayMonth)} – ${formatShortDate(last)}"
        else -> "${formatShortDate(start)} – ${formatShortDate(last)}"
    }
}

internal fun sourceLabel(e: EventEntity): String = when (e.source) {
    EventSource.CALENDAR -> "From your calendar"
    EventSource.YEARLY -> "Your yearly date"
    EventSource.LIVE -> if (e.endMillis == null) "Running" else "Started and stopped by you"
    else -> "Made by you"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmojiChoice(selected: String, onPick: (String) -> Unit) {
    val c = Neon.colors
    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        eventEmojis.forEach { e ->
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (e == selected) c.accent.copy(alpha = 0.25f) else c.surfaceHigh)
                    .border(if (e == selected) 2.dp else 0.dp, c.accent, CircleShape).squishClickable { onPick(e) },
                contentAlignment = Alignment.Center,
            ) { Text(e, style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
internal fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(body, style = MaterialTheme.typography.bodySmall, color = c.textDim)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Start a live event: everything you pay until you stop it goes in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartEventSheet(onDismiss: () -> Unit, onStart: (name: String, emoji: String, yearly: Boolean) -> Unit) {
    val c = Neon.colors
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf(eventEmojis.first()) }
    var yearly by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Start an event", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Text(
                "Every payment from now until you stop it goes in. You can take any out later.",
                style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(top = 4.dp),
            )
            TextInput(name, { name = it }, "Name (e.g. NSUT Fest)", Modifier.fillMaxWidth().padding(top = 14.dp))
            EmojiChoice(emoji) { emoji = it }
            SwitchRow(
                "Happens every year", "Compare what you spend on it, year to year",
                yearly, { yearly = it }, Modifier.padding(top = 18.dp),
            )
            Row(Modifier.padding(top = 24.dp, bottom = 24.dp)) {
                PrimaryPill("Start", enabled = name.isNotBlank()) { onStart(name, emoji, yearly) }
            }
        }
    }
}

/**
 * Make an event from days in the past: name it, pick the days, then untick anything that
 * wasn't part of it (a rent transfer that happened that week) before saving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventFromDaysSheet(
    load: suspend (LocalDate, LocalDate) -> List<TransactionEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, emoji: String, yearly: Boolean, first: LocalDate, last: LocalDate, ids: List<Long>) -> Unit,
) {
    val c = Neon.colors
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf(eventEmojis.first()) }
    var yearly by rememberSaveable { mutableStateOf(false) }
    var range by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var picking by remember { mutableStateOf(false) }
    var payments by remember { mutableStateOf<List<TransactionEntity>?>(null) }
    var unticked by remember { mutableStateOf(setOf<Long>()) }

    androidx.compose.runtime.LaunchedEffect(range) {
        val r = range ?: return@LaunchedEffect
        payments = null
        unticked = emptySet()
        payments = load(r.first, r.second)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Event from dates", style = MaterialTheme.typography.headlineSmall, color = c.text)
            TextInput(name, { name = it }, "Name (e.g. Diwali, Goa trip)", Modifier.fillMaxWidth().padding(top = 14.dp))
            EmojiChoice(emoji) { emoji = it }
            SwitchRow("Happens every year", "Compare what you spend on it, year to year", yearly, { yearly = it }, Modifier.padding(top = 14.dp))
            Text("DAYS", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            Text(
                range?.let { (a, b) -> if (a == b) formatShortDate(a) else "${formatShortDate(a)} – ${formatShortDate(b)}" } ?: "Pick the days",
                style = MaterialTheme.typography.titleMedium, color = if (range == null) c.accentText else c.text,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh).squishClickable { picking = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
            val list = payments
            if (range != null) {
                val kept = list.orEmpty().filter { it.id !in unticked }
                Text(
                    if (list == null) "Looking…" else if (list.isEmpty()) "No spending on those days" else "${plural(kept.size, "payment")} · ${formatRupeesWhole(kept.eventTotal())}  ·  untick what isn't part of it",
                    style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(list.orEmpty(), key = { it.id }) { t ->
                        val ticked = t.id !in unticked
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).squishClickable(pressedScale = 0.98f) {
                                unticked = if (ticked) unticked + t.id else unticked - t.id
                            }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = ticked, onCheckedChange = { unticked = if (it) unticked - t.id else unticked + t.id },
                                colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(payeeLabel(t.payeeName, t.payeeVpa), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${formatShortDate(t.timestamp.toLocalDate())}, ${formatTime(t.timestamp)} · ${t.category}", style = MaterialTheme.typography.bodySmall, color = c.textDim, maxLines = 1)
                            }
                            Text(formatRupeesWhole(t.amountPaise), style = MaterialTheme.typography.titleSmall, color = if (ticked) c.text else c.textDim)
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 18.dp, bottom = 24.dp)) {
                val r = range
                PrimaryPill("Save event", enabled = name.isNotBlank() && r != null && list != null) {
                    if (r != null && list != null) onSave(name, emoji, yearly, r.first, r.second, list.map { it.id }.filter { it !in unticked })
                }
            }
        }
    }
    if (picking) DaysDialog(onDismiss = { picking = false }) { a, b -> range = a to b; picking = false }
}

/** Material date range picker, up to today. A single tapped day is that one day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaysDialog(onDismiss: () -> Unit, onConfirm: (LocalDate, LocalDate) -> Unit) {
    val today = LocalDate.now(zone)
    val todayUtc = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    val state = rememberDateRangePickerState(
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                val start = state.selectedStartDateMillis ?: return@TextButton
                onConfirm(start.utcDate(), (state.selectedEndDateMillis ?: start).utcDate())
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state = state, title = { Text("The event's days", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) }, modifier = Modifier.weight(1f))
    }
}

/** A date the app marks every year by itself (a friend's birthday that isn't in your calendar). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YearlyDateSheet(onDismiss: () -> Unit, onAdd: (name: String, emoji: String, month: Int, day: Int, days: Int) -> Unit) {
    val c = Neon.colors
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf("🎂") }
    var date by remember { mutableStateOf<LocalDate?>(null) }
    var days by rememberSaveable { mutableStateOf(1) }
    var picking by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("A yearly date", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Text(
                "Every year on this date, what you spend goes into it, so you can compare years.",
                style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(top = 4.dp),
            )
            TextInput(name, { name = it }, "Name (e.g. Riya's birthday)", Modifier.fillMaxWidth().padding(top = 14.dp))
            EmojiChoice(emoji) { emoji = it }
            Text("DATE", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            Text(
                date?.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)) ?: "Pick the date",
                style = MaterialTheme.typography.titleMedium, color = if (date == null) c.accentText else c.text,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh).squishClickable { picking = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
            Text("LASTS", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3, 5, 7).forEach { d ->
                    val selected = days == d
                    Text(
                        plural(d, "day"), style = MaterialTheme.typography.labelLarge, color = if (selected) c.onAccent else c.text,
                        modifier = Modifier.clip(CircleShape).background(if (selected) c.accent else c.surfaceHigh).squishClickable { days = d }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            Row(Modifier.padding(top = 24.dp, bottom = 24.dp)) {
                val d = date
                PrimaryPill("Add", enabled = name.isNotBlank() && d != null) { if (d != null) onAdd(name, emoji, d.monthValue, d.dayOfMonth, days) }
            }
        }
    }
    if (picking) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    picking = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state = state, title = { Text("Any year: only the day counts", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) }) }
    }
}

/**
 * Put payments in an event: one of yours, or a new one. Calendar events you've spent in show
 * too. The newest come first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventPickerSheet(
    events: List<EventEntity>,
    count: Int,
    onDismiss: () -> Unit,
    onPick: (EventEntity) -> Unit,
    onNew: (name: String, emoji: String) -> Unit,
) {
    val c = Neon.colors
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf(eventEmojis.first()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Add ${plural(count, "payment")} to…", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Text("NEW EVENT", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            TextInput(name, { name = it }, "Name (e.g. NSUT Fest)", Modifier.fillMaxWidth())
            EmojiChoice(emoji) { emoji = it }
            Row(Modifier.padding(top = 12.dp)) { PrimaryPill("Create and add", enabled = name.isNotBlank()) { onNew(name, emoji) } }
            if (events.isNotEmpty()) {
                Text("OR AN EVENT YOU HAVE", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(events, key = { it.id }) { e ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceHigh).squishClickable(pressedScale = 0.98f) { onPick(e) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(e.emoji, style = MaterialTheme.typography.titleLarge)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(e.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(eventDates(e), style = MaterialTheme.typography.bodySmall, color = c.textDim)
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(bottom = 24.dp))
        }
    }
}

/** Calendar events stay on the timeline only once you've spent in them; yours always do. */
internal fun EventEntity.worthShowing(spent: Long): Boolean =
    spent > 0 || source == EventSource.LIVE || source == EventSource.MANUAL

internal fun EventEntity.isLive(): Boolean = source == EventSource.LIVE && endMillis == null
