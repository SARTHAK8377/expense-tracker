package com.upitracker.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.layout.width
import com.upitracker.app.AppContainer
import com.upitracker.app.budget.BudgetStatus
import com.upitracker.app.planning.PlanningState
import com.upitracker.app.planning.ShownTip
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.components.Bubble
import com.upitracker.app.ui.components.CategoryBubbles
import com.upitracker.app.ui.components.EmptyState
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.PeriodSwitch
import com.upitracker.app.ui.components.PulseChart
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.TransactionRow
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.todayFlow
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.HeroNumber
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.budget.BudgetRepository.Companion.countsTowardBudget
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import com.upitracker.app.ui.events.paymentCount
import com.upitracker.app.ui.events.eventTotal
import com.upitracker.app.ui.events.LiveCard
import com.upitracker.app.ui.events.EventRow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

enum class Period(val label: String, val phrase: String, val versus: String) {
    TODAY("Today", "today", "yesterday"),
    WEEK("Week", "this week", "this time last week"),
    MONTH("Month", "this month", "this time last month"),
}

data class CategoryTotal(val category: String, val paise: Long)

data class PeriodStats(val total: Long = 0, val previous: Long = 0, val byCategory: List<CategoryTotal> = emptyList())

data class HomeState(
    val stats: Map<Period, PeriodStats> = emptyMap(),
    val daily: List<Long> = emptyList(),
    val todayIndex: Int = 0,
    val recent: List<TransactionEntity> = emptyList(),
    val reviewCount: Int = 0,
    val categories: List<CategoryEntity> = emptyList(),
    val loaded: Boolean = false,
    /** Stats count only what goes toward the budget (the pill's "Budget" side). */
    val budgetOnly: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(container: AppContainer) : ViewModel() {
    private val repository = container.repository

    private val settings = container.settings
    private val eventsOut = container.events.observeOutOfBudget()

    // Worked out from the current date each time, so "Today" stays today after midnight.
    val state: StateFlow<HomeState> =
        combine(todayFlow(), settings.homeBudgetOnly) { today, budgetOnly -> today to budgetOnly }
            .flatMapLatest { (today, budgetOnly) -> stateFor(today, budgetOnly) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun setBudgetOnly(on: Boolean) = settings.setHomeBudgetOnly(on)

    private fun stateFor(today: LocalDate, budgetOnly: Boolean): Flow<HomeState> {
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val monthStart = today.withDayOfMonth(1)
        val prevWeekStart = weekStart.minusWeeks(1)
        val prevMonthStart = monthStart.minusMonths(1)

        // Each period compared with the same stretch of the one before ("this time last month").
        val ranges: Map<Period, Pair<Pair<LocalDate, LocalDate>, Pair<LocalDate, LocalDate>>> = mapOf(
            Period.TODAY to ((today to today) to (today.minusDays(1) to today.minusDays(1))),
            Period.WEEK to ((weekStart to today) to (prevWeekStart to prevWeekStart.plusDays(today.toEpochDay() - weekStart.toEpochDay()))),
            Period.MONTH to ((monthStart to today) to
                (prevMonthStart to prevMonthStart.plusDays(minOf(today.dayOfMonth - 1, prevMonthStart.lengthOfMonth() - 1).toLong()))),
        )

        return combine(
            repository.observeRange(minOf(prevMonthStart, prevWeekStart).startMillis(), today.plusDays(1).startMillis()),
            repository.observeRecent(6),
            repository.observeReviewCount(),
            repository.observeCategories(),
            eventsOut,
        ) { range, recent, reviewCount, categories, out ->
            // Purchases count, refunds take off, card bills and own transfers don't count at all.
            // "Budget" also leaves out what you marked "not in budget" and events taken out of it.
            val outSet = out.toSet()
            val spends = range.filter { if (budgetOnly) it.countsTowardBudget(outSet) else it.spendPaise != 0L }
                .map { it.timestamp.toLocalDate() to it }
            fun inRange(r: Pair<LocalDate, LocalDate>) = spends.filter { (d, _) -> !d.isBefore(r.first) && !d.isAfter(r.second) }
            val stats = ranges.mapValues { (_, r) ->
                val now = inRange(r.first)
                PeriodStats(
                    total = now.sumOf { it.second.spendPaise }.coerceAtLeast(0),
                    previous = inRange(r.second).sumOf { it.second.spendPaise }.coerceAtLeast(0),
                    byCategory = now.groupBy { it.second.category }
                        .map { (cat, l) -> CategoryTotal(cat, l.sumOf { it.second.spendPaise }) }
                        .filter { it.paise > 0 }
                        .sortedByDescending { it.paise },
                )
            }
            val daily = LongArray(today.lengthOfMonth())
            inRange(monthStart to today).forEach { (d, t) -> daily[d.dayOfMonth - 1] += t.spendPaise }
            daily.indices.forEach { daily[it] = daily[it].coerceAtLeast(0) }
            HomeState(stats, daily.toList(), today.dayOfMonth - 1, recent, reviewCount, categories, loaded = true, budgetOnly = budgetOnly)
        }
    }

    /** Budget and coach, for the chip and tip card. */
    val planning: StateFlow<PlanningState> = container.planningState

    private val events = container.events

    /** The event running now (NSUT Fest), with what's gone into it so far. */
    val live: StateFlow<EventRow?> = events.observeLive().flatMapLatest { e ->
        if (e == null) flowOf(null)
        else events.observePayments(e.id).map { list -> EventRow(e, list.eventTotal(), list.paymentCount()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun stopLive(id: Long) = viewModelScope.launch { events.stop(id) }
}

@Composable
fun HomeScreen(
    onOpenReview: () -> Unit,
    onOpenPayments: () -> Unit,
    onOpenPayment: (Long) -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenBudget: () -> Unit,
    onOpenEvent: (Long) -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val planning by vm.planning.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    val stats = state.stats[period] ?: PeriodStats()

    LazyColumn(contentPadding = screenPadding(top = 4.dp)) {
        item { Greeting() }
        item { Hero(stats, period, state.budgetOnly, onBudgetOnly = vm::setBudgetOnly) }
        item {
            PeriodSwitch(
                options = Period.entries, selected = period, label = { it.label }, onSelect = { period = it },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        live?.let { row -> item(key = "live") { LiveCard(row, onOpen = { onOpenEvent(row.event.id) }, onStop = { vm.stopLive(row.event.id) }) } }
        planning.status?.let { s -> item { BudgetChip(s, onOpenBudget) } }
        if (state.reviewCount > 0) {
            item { ReviewNudge(state.reviewCount, onOpenReview) }
        }
        planning.tips.firstOrNull()?.let { tip ->
            item { CoachPeek(tip, more = planning.tips.size - 1, onOpen = onOpenBudget) }
        }
        item { SectionHeader("Where it went ${period.phrase}") }
        item {
            AnimatedContent(targetState = period, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "bubbles") { p ->
                val totals = state.stats[p]?.byCategory.orEmpty()
                if (totals.isEmpty()) {
                    if (state.loaded) EmptyState("🫧", "Nothing spent ${p.phrase}", "Categories show up here as bubbles once you pay for something.")
                } else {
                    CategoryBubbles(
                        bubbles = totals.take(9).map { Bubble(it.category, emojiFor(it.category, state.categories), it.paise, colorFor(it.category)) },
                        onClick = onOpenCategory,
                    )
                }
            }
        }
        item { SectionHeader("Daily pulse") }
        item {
            NeonCard(Modifier.padding(horizontal = 20.dp)) {
                val month = LocalDate.now(zone)
                PulseChart(
                    values = state.daily,
                    defaultIndex = state.todayIndex,
                    labelFor = { i -> if (i == state.todayIndex) "Today" else "${i + 1} ${month.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}" },
                )
            }
        }
        item { SectionHeader("Recent", action = "See all", onAction = onOpenPayments) }
        if (state.loaded && state.recent.isEmpty()) {
            item { EmptyState("📭", "No payments yet", "They appear the moment your bank sends an SMS. Older ones are picked up from your inbox.") }
        }
        items(state.recent, key = { it.id }) { txn ->
            TransactionRow(txn, state.categories, onClick = { onOpenPayment(txn.id) }, modifier = Modifier.animateItem())
        }
    }
}

@Composable
private fun Greeting() {
    val hour = LocalTime.now(zone).hour
    val hello = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Up late"
    }
    Text(
        hello.uppercase(),
        style = Eyebrow,
        color = Neon.colors.textDim,
        modifier = Modifier.padding(start = 20.dp, top = 12.dp),
    )
}

@Composable
private fun Hero(stats: PeriodStats, period: Period, budgetOnly: Boolean, onBudgetOnly: (Boolean) -> Unit) {
    val c = Neon.colors
    val breathe = rememberInfiniteTransition(label = "glow")
    val glow by breathe.animateFloat(0.10f, 0.22f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse), label = "glowAlpha")
    Box(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawCircle(
                    Brush.radialGradient(listOf(c.accent.copy(alpha = glow), c.accent.copy(alpha = 0f)), center = Offset(size.width * 0.3f, size.height * 0.55f), radius = size.width * 0.6f),
                    radius = size.width * 0.6f, center = Offset(size.width * 0.3f, size.height * 0.55f),
                )
            }
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = period to budgetOnly, transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "heroLabel", modifier = Modifier.weight(1f),
                ) { (p, b) ->
                    Text(if (b) "Budget spending ${p.phrase}" else "Spent ${p.phrase}", style = MaterialTheme.typography.titleMedium, color = c.textDim)
                }
                AllBudgetPill(budgetOnly, onBudgetOnly)
            }
            Odometer(formatRupeesWhole(stats.total), HeroNumber, color = c.text)
            val diff = stats.total - stats.previous
            val (text, color) = when {
                stats.previous == 0L && stats.total == 0L -> "Nothing yet" to c.textDim
                stats.previous == 0L -> "Nothing spent ${period.versus}" to c.textDim
                diff < 0 -> "↓ ${formatRupeesWhole(-diff)} less than ${period.versus}" to c.positive
                diff > 0 -> "↑ ${formatRupeesWhole(diff)} more than ${period.versus}" to c.negative
                else -> "Same as ${period.versus}" to c.textDim
            }
            AnimatedContent(targetState = text to color, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "versus") { (t, col) ->
                Text(
                    t,
                    style = MaterialTheme.typography.labelLarge,
                    color = col,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(CircleShape)
                        .background(col.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * All spending, or only what counts toward the budget. Small and quiet, beside the label it
 * changes, so it reads as part of the number rather than another control.
 */
@Composable
internal fun AllBudgetPill(budgetOnly: Boolean, onChange: (Boolean) -> Unit) {
    val c = Neon.colors
    val haptics = rememberHaptics()
    Row(
        Modifier.clip(CircleShape).background(c.surface).border(1.dp, c.stroke, CircleShape).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to "All", true to "Budget").forEach { (value, label) ->
            val selected = budgetOnly == value
            val bg by animateColorAsState(if (selected) c.accent else c.surface, label = "pillBg")
            val fg by animateColorAsState(if (selected) c.onAccent else c.textDim, label = "pillFg")
            Text(
                label, style = MaterialTheme.typography.labelMedium, color = fg,
                modifier = Modifier.clip(CircleShape).background(bg)
                    .semantics { role = Role.Tab; this.selected = selected; contentDescription = if (value) "Only what counts toward the budget" else "All spending" }
                    .squishClickable { if (!selected) { haptics.toggle(); onChange(value) } }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/** One line of budget under the hero: what's left and what's safe to spend today. */
@Composable
private fun BudgetChip(s: BudgetStatus, onOpen: () -> Unit) {
    val c = Neon.colors
    val left = s.total.remainingPaise
    val color = when {
        s.total.fraction >= 1f -> c.negative
        s.total.fraction >= 0.8f -> androidx.compose.ui.graphics.Color(0xFFFFB020)
        else -> c.accent
    }
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().clip(CircleShape).background(c.surface)
            .squishClickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.height(10.dp).width(10.dp).clip(CircleShape).background(color))
        Text(
            if (left >= 0) "${formatRupeesWhole(left)} left of your budget" else "${formatRupeesWhole(-left)} over budget",
            style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text("${formatRupeesWhole(s.safeToSpendTodayPaise)} today", style = MaterialTheme.typography.labelLarge, color = c.accentText)
    }
}

/** The money coach's top tip, with a way into the rest. */
@Composable
private fun CoachPeek(t: ShownTip, more: Int, onOpen: () -> Unit) {
    val c = Neon.colors
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().squishClickable(pressedScale = 0.98f, onClick = onOpen), padding = 16.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Text(t.tip.emoji, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("MONEY COACH", style = Eyebrow, color = c.accentText)
                Text(t.text, style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 4.dp))
                if (more > 0) Text("$more more tip${if (more == 1) "" else "s"} →", style = MaterialTheme.typography.labelLarge, color = c.accentText, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Card with a slowly rotating neon edge, so pending reviews catch the eye without nagging. */
@Composable
private fun ReviewNudge(count: Int, onClick: () -> Unit) {
    val c = Neon.colors
    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "angle")
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .drawBehind {
                rotate(angle) {
                    drawCircle(
                        Brush.sweepGradient(listOf(c.accent, c.accent.copy(alpha = 0f), c.positive, c.accent.copy(alpha = 0f), c.accent)),
                        radius = size.maxDimension,
                    )
                }
            }
            .padding(1.5.dp)
            .clip(shape)
            .background(c.surface)
            .squishClickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.height(44.dp).clip(CircleShape).background(c.accent).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("$count", style = MaterialTheme.typography.titleLarge, color = c.onAccent)
            }
            Column(Modifier.weight(1f)) {
                Text("Payment${if (count == 1) "" else "s"} to sort", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Swipe through them in a few seconds", style = MaterialTheme.typography.bodySmall, color = c.textDim)
            }
            Text("→", style = MaterialTheme.typography.titleLarge, color = c.accentText)
        }
    }
}
