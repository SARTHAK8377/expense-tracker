package com.upitracker.app.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import com.upitracker.app.events.OccasionStats
import com.upitracker.app.events.OccasionSummary
import com.upitracker.app.ui.budget.GhostPill
import com.upitracker.app.ui.budget.TextInput
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.SwipeToAct
import com.upitracker.app.ui.components.TransactionRow
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.HeroNumber
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.zone
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

data class EventState(
    val loaded: Boolean = false,
    val event: EventEntity? = null,
    val payments: List<TransactionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    /** The same occasion in other years, when there's more than one. */
    val occasion: OccasionSummary? = null,
)

class EventViewModel(container: AppContainer, private val id: Long) : ViewModel() {
    private val events = container.events

    val state: StateFlow<EventState> = combine(
        events.observe(id), events.observePayments(id), container.repository.observeCategories(),
        events.observeAll(), events.observePaymentsInEvents(),
    ) { e, payments, cats, all, inEvents ->
        val occasion = e?.occasion?.let { name ->
            val spent = inEvents.groupBy { it.eventId!! }.mapValues { (_, l) -> l.eventTotal() }
            OccasionStats.summaries(all, spent, zone).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
                ?.takeIf { it.years.size >= 2 }
        }
        EventState(true, e, payments, cats, occasion)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventState())

    fun stop() = viewModelScope.launch { events.stop(id) }
    fun rename(name: String) = viewModelScope.launch { events.rename(id, name) }
    fun setCounts(on: Boolean) = viewModelScope.launch { events.setCountsTowardBudget(id, on) }
    fun remove(t: TransactionEntity) = viewModelScope.launch { events.remove(listOf(t.id)) }
    fun delete() = viewModelScope.launch { events.delete(id) }
}

/** One event: what it cost, where the money went, and its payments (swipe one to take it out). */
@Composable
fun EventScreen(id: Long, onBack: () -> Unit, onOpenPayment: (Long) -> Unit) {
    val vm = appViewModel("event-$id") { EventViewModel(it, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Neon.colors
    val haptics = rememberHaptics()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val e = state.event

    // Deleted (or never there): nothing to show.
    LaunchedEffect(state.loaded, e == null) { if (state.loaded && e == null) onBack() }
    if (e == null) {
        Box(Modifier.fillMaxSize().background(c.background))
        return
    }
    val total = state.payments.eventTotal()
    val count = state.payments.paymentCount()
    val live = e.isLive()

    Box(Modifier.fillMaxSize().background(c.background)) {
        LazyColumn(contentPadding = screenPadding(top = 8.dp, bottom = 32.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
                    Spacer(Modifier.weight(1f))
                    GlassIconButton(Icons.Outlined.Edit, "Rename", onClick = { renaming = true })
                    GlassIconButton(Icons.Outlined.Delete, "Delete event", onClick = { deleting = true })
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, start = 20.dp, end = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(c.surfaceHigh), contentAlignment = Alignment.Center) { Text(e.emoji, fontSize = 44.sp) }
                    Text(e.name, style = MaterialTheme.typography.headlineMedium, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (live) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(c.negative))
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(eventDates(e).uppercase(), style = Eyebrow, color = if (live) c.negative else c.textDim)
                    }
                    Odometer(formatRupeesWhole(total), HeroNumber, color = c.text)
                    Text("${plural(count, "payment")} · ${sourceLabel(e)}", style = MaterialTheme.typography.bodyMedium, color = c.textDim)
                    if (live) Row(Modifier.padding(top = 14.dp)) { GhostPill("Stop event") { haptics.confirm(); vm.stop() } }
                }
            }
            item {
                NeonCard(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
                    SwitchRow(
                        "Counts toward budget",
                        if (e.countsTowardBudget) "Its payments count against your monthly budget" else "Still in your spending, just not against the budget",
                        e.countsTowardBudget, { haptics.toggle(); vm.setCounts(it) },
                    )
                }
            }
            state.occasion?.let { o ->
                item { SectionHeader("Year to year") }
                item {
                    OccasionCard(
                        o, onOpen = null, modifier = Modifier.padding(horizontal = 20.dp),
                        highlightYear = Instant.ofEpochMilli(e.startMillis).atZone(zone).year,
                    )
                }
            }
            val byCategory = state.payments.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.spendPaise } }
                .filterValues { it > 0 }.entries.sortedByDescending { it.value }
            if (byCategory.size > 1) {
                item { SectionHeader("Where it went") }
                item {
                    NeonCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val max = byCategory.first().value.coerceAtLeast(1)
                            byCategory.forEach { (cat, paise) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${emojiFor(cat, state.categories)} $cat", style = MaterialTheme.typography.labelLarge, color = c.text, modifier = Modifier.weight(0.45f), maxLines = 1)
                                    Box(Modifier.weight(0.35f).height(8.dp).clip(CircleShape).background(c.surfaceHigh)) {
                                        Box(Modifier.fillMaxWidth((paise.toFloat() / max).coerceIn(0.03f, 1f)).height(8.dp).clip(CircleShape).background(colorFor(cat)))
                                    }
                                    Text(formatRupeesWhole(paise), style = MaterialTheme.typography.labelLarge, color = c.text, textAlign = TextAlign.End, modifier = Modifier.weight(0.25f))
                                }
                            }
                        }
                    }
                }
            }
            item { SectionHeader(plural(count, "payment")) }
            if (state.payments.isEmpty()) {
                item {
                    Text(
                        if (live) "Payments you make now land here." else "Nothing in it. Add payments from the Payments list: tap Select, pick them, then Add to event.",
                        style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            } else {
                item {
                    Text(
                        "Swipe a payment to take it out of this event.",
                        style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
                    )
                }
            }
            items(state.payments, key = { it.id }) { t ->
                SwipeToAct(onTrigger = { vm.remove(t) }, modifier = Modifier.animateItem(), icon = Icons.Outlined.RemoveCircleOutline) {
                    TransactionRow(t, state.categories, onClick = { onOpenPayment(t.id) })
                }
            }
        }
    }

    if (renaming) {
        var name by rememberSaveable { mutableStateOf(e.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            containerColor = c.surface,
            title = { Text("Rename") },
            text = { TextInput(name, { name = it }, "Name", Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        val fromCalendar = e.source == EventSource.CALENDAR || e.source == EventSource.YEARLY
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = c.surface,
            title = { Text("Delete ${e.name}?") },
            text = {
                Text(
                    "Its payments stay in your list; they just leave the event." +
                        if (fromCalendar) " It won't come back from your calendar; your calendar isn't changed." else "",
                )
            },
            confirmButton = { TextButton(onClick = { deleting = false; haptics.confirm(); vm.delete() }) { Text("Delete", color = c.negative) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
