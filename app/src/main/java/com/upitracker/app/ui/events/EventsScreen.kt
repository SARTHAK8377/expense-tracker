package com.upitracker.app.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.YearlyDateEntity
import com.upitracker.app.events.OccasionStats
import com.upitracker.app.events.OccasionSummary
import com.upitracker.app.ui.budget.GhostPill
import com.upitracker.app.ui.budget.PrimaryPill
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.ScreenTitle
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import com.upitracker.app.ui.zone
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

data class EventRow(val event: EventEntity, val spentPaise: Long, val payments: Int)

data class EventsState(
    val loaded: Boolean = false,
    val live: EventRow? = null,
    val rows: List<EventRow> = emptyList(),
    val occasions: List<OccasionSummary> = emptyList(),
    val yearly: List<YearlyDateEntity> = emptyList(),
    val calendarOn: Boolean = false,
)

class EventsViewModel(container: AppContainer) : ViewModel() {
    private val events = container.events

    val state: StateFlow<EventsState> = combine(
        events.observeAll(), events.observePaymentsInEvents(), events.observeYearly(), container.settings.calendarOn,
    ) { all, inEvents, yearly, calendarOn ->
        val byEvent: Map<Long, List<TransactionEntity>> = inEvents.groupBy { it.eventId!! }
        val spent = byEvent.mapValues { (_, list) -> list.eventTotal() }
        val rows = all.map { EventRow(it, spent[it.id] ?: 0, byEvent[it.id].orEmpty().paymentCount()) }
        EventsState(
            loaded = true,
            live = rows.firstOrNull { it.event.isLive() },
            rows = rows.filter { !it.event.isLive() && it.event.worthShowing(it.spentPaise) },
            occasions = OccasionStats.summaries(all, spent, zone),
            yearly = yearly,
            calendarOn = calendarOn,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventsState())

    init {
        // Pick up calendar changes (a birthday you just added) whenever the page opens.
        viewModelScope.launch { runCatching { events.sync() } }
    }

    fun start(name: String, emoji: String, yearly: Boolean) = viewModelScope.launch { events.start(name, emoji, yearly) }
    fun stop(id: Long) = viewModelScope.launch { events.stop(id) }
    suspend fun paymentsOn(first: LocalDate, last: LocalDate) = events.paymentsOn(first, last)
    fun createFromDays(name: String, emoji: String, yearly: Boolean, first: LocalDate, last: LocalDate, ids: List<Long>) =
        viewModelScope.launch { events.createFromDays(name, emoji, yearly, first, last, ids) }
    fun addYearly(name: String, emoji: String, month: Int, day: Int, days: Int) =
        viewModelScope.launch { events.addYearly(name, emoji, month, day, days) }
    fun deleteYearly(d: YearlyDateEntity) = viewModelScope.launch { events.deleteYearly(d) }
}

/** Fests, trips, birthdays and festivals: each a folder of the payments made in it. */
@Composable
fun EventsScreen(onBack: () -> Unit, onOpenEvent: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val vm = appViewModel { EventsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Neon.colors
    val haptics = rememberHaptics()
    var starting by rememberSaveable { mutableStateOf(false) }
    var fromDays by rememberSaveable { mutableStateOf(false) }
    var addingYearly by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(c.background)) {
        LazyColumn(contentPadding = screenPadding(top = 8.dp, bottom = 32.dp)) {
            item { Row(Modifier.padding(horizontal = 16.dp)) { GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack) } }
            item { ScreenTitle("Events", subtitle = "Fests, trips, birthdays") }

            item {
                val live = state.live
                if (live != null) {
                    LiveCard(live, onOpen = { onOpenEvent(live.event.id) }, onStop = { haptics.confirm(); vm.stop(live.event.id) })
                } else {
                    NeonCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Column {
                            Text("Going to a fest or on a trip?", style = MaterialTheme.typography.titleMedium, color = c.text)
                            Text(
                                "Start an event and everything you pay goes into it until you stop it. Or make one from days that are over.",
                                style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 4.dp),
                            )
                            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryPill("Start an event") { starting = true }
                                GhostPill("From dates") { fromDays = true }
                            }
                        }
                    }
                }
            }

            if (!state.calendarOn) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
                            .background(c.accent.copy(alpha = 0.10f)).squishClickable(pressedScale = 0.98f, onClick = onOpenSettings).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("📅", style = MaterialTheme.typography.titleLarge)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("Use your phone's calendar", style = MaterialTheme.typography.titleSmall, color = c.text)
                            Text("Birthdays and festivals file their own payments. Settings → Phone calendar", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                        }
                    }
                }
            }

            if (state.occasions.isNotEmpty()) {
                item { SectionHeader("Year to year") }
                items(state.occasions, key = { "occ-" + it.name.lowercase() }) { o ->
                    OccasionCard(o, onOpen = { onOpenEvent(o.latest.eventId) }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp))
                }
            }

            item { SectionHeader("Events") }
            if (state.loaded && state.rows.isEmpty()) {
                item {
                    Text(
                        "None yet. Calendar events show here once you've spent in them.",
                        style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
            items(state.rows, key = { it.event.id }) { row -> EventListRow(row, onClick = { onOpenEvent(row.event.id) }, modifier = Modifier.animateItem()) }

            item { SectionHeader("Yearly dates", action = "Add", onAction = { addingYearly = true }) }
            if (state.yearly.isEmpty()) {
                item {
                    Text(
                        "Birthdays or anniversaries that aren't in your calendar. Each year, what you spend that day is kept together.",
                        style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
            items(state.yearly, key = { "y-${it.id}" }) { d ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(d.emoji, style = MaterialTheme.typography.titleLarge)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(d.name, style = MaterialTheme.typography.titleSmall, color = c.text)
                        val month = Month.of(d.month).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                        Text("Every ${d.day} $month" + if (d.days > 1) " · ${plural(d.days, "day")}" else "", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).squishClickable { vm.deleteYearly(d) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, "Remove ${d.name}", tint = c.textDim, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (starting) StartEventSheet(onDismiss = { starting = false }) { name, emoji, yearly ->
        haptics.confirm()
        vm.start(name, emoji, yearly)
        starting = false
    }
    if (fromDays) EventFromDaysSheet(load = vm::paymentsOn, onDismiss = { fromDays = false }) { name, emoji, yearly, a, b, ids ->
        haptics.confirm()
        vm.createFromDays(name, emoji, yearly, a, b, ids)
        fromDays = false
    }
    if (addingYearly) YearlyDateSheet(onDismiss = { addingYearly = false }) { name, emoji, m, d, days ->
        vm.addYearly(name, emoji, m, d, days)
        addingYearly = false
    }
}

@Composable
internal fun LiveCard(live: EventRow, onOpen: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    NeonCard(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Column(Modifier.squishClickable(pressedScale = 0.98f, onClick = onOpen)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c.negative))
                Text("LIVE", style = Eyebrow, color = c.negative, modifier = Modifier.padding(start = 6.dp))
                Text("  ·  ${eventDates(live.event)}", style = Eyebrow, color = c.textDim)
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(live.event.emoji, style = MaterialTheme.typography.headlineMedium)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(live.event.name, style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${formatRupeesWhole(live.spentPaise)} · ${plural(live.payments, "payment")}", style = MaterialTheme.typography.bodyMedium, color = c.textDim)
                }
                GhostPill("Stop", onClick = onStop)
            }
        }
    }
}

@Composable
private fun EventListRow(row: EventRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).squishClickable(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
            Text(row.event.emoji, style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(row.event.name, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val extra = if (!row.event.countsTowardBudget) "  ·  ⊘ not in budget" else ""
            Text("${eventDates(row.event)} · ${plural(row.payments, "payment")}$extra", style = MaterialTheme.typography.bodySmall, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatRupeesWhole(row.spentPaise), style = MaterialTheme.typography.titleLarge, color = c.text)
    }
}

/** Diwali 2024 · 2025 · 2026 as bars, with the change from last year. */
@Composable
internal fun OccasionCard(o: OccasionSummary, onOpen: (() -> Unit)?, modifier: Modifier = Modifier, highlightYear: Int? = null) {
    val c = Neon.colors
    val years = o.years.takeLast(5)
    val max = years.maxOf { it.spentPaise }.coerceAtLeast(1)
    NeonCard(modifier.fillMaxWidth()) {
        Column(if (onOpen != null) Modifier.squishClickable(pressedScale = 0.98f, onClick = onOpen) else Modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${o.emoji}  ${o.name}", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                o.changePercent?.let { p ->
                    val tone = if (p > 0) c.negative else c.positive
                    Text(
                        (if (p > 0) "↑ $p%" else if (p < 0) "↓ ${-p}%" else "same") + " vs last year",
                        style = MaterialTheme.typography.labelMedium, color = tone,
                        modifier = Modifier.clip(CircleShape).background(tone.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            years.forEach { y ->
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val current = y.year == (highlightYear ?: o.latest.year)
                    Text(y.year.toString(), style = MaterialTheme.typography.labelLarge, color = if (current) c.text else c.textDim, modifier = Modifier.width(44.dp))
                    Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(c.surfaceHigh)) {
                        Box(
                            Modifier.fillMaxWidth((y.spentPaise.toFloat() / max).coerceIn(0.02f, 1f)).height(10.dp).clip(CircleShape)
                                .background(if (current) c.accent else c.accent.copy(alpha = 0.4f)),
                        )
                    }
                    Text(formatRupeesWhole(y.spentPaise), style = MaterialTheme.typography.labelLarge, color = c.text, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}
