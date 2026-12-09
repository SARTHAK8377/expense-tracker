package com.upitracker.app.ui.budget

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.budget.BudgetLine
import com.upitracker.app.budget.BudgetStatus
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.GoalEntity
import com.upitracker.app.data.RecurringEntity
import com.upitracker.app.planning.MonthlyReview
import com.upitracker.app.planning.PastResult
import com.upitracker.app.planning.PlanningState
import com.upitracker.app.planning.ShownTip
import com.upitracker.app.ui.components.EmptyState
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.ScreenTitle
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.components.shortRupees
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class BudgetViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<PlanningState> = c.planningState
    val categories: StateFlow<List<CategoryEntity>> =
        c.repository.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(totalPaise: Long, categoryBudgets: Map<String, Long>) = viewModelScope.launch { saveAndCheck(totalPaise, categoryBudgets) }

    private suspend fun saveAndCheck(totalPaise: Long, categoryBudgets: Map<String, Long>) {
        c.budget.save(totalPaise, categoryBudgets)
        c.hooks.checkBudget(LocalDate.now(zone))
    }

    fun setStartDay(day: Int) = viewModelScope.launch { c.budget.setStartDay(day) }

    fun togglePast(r: PastResult) = viewModelScope.launch {
        if (r.applied) c.budget.removeAdjustment(r.sourceMonth) else c.budget.applyAdjustment(r.sourceMonth, r.resultPaise)
    }

    fun confirmRecurring(id: Long) = viewModelScope.launch { c.recurring.confirm(id) }
    fun dismissRecurring(id: Long) = viewModelScope.launch { c.recurring.dismiss(id) }
    fun setRemindDays(id: Long, days: Int) = viewModelScope.launch { c.recurring.setRemindDays(id, days) }

    fun dismissTip(t: ShownTip) = viewModelScope.launch { c.coach.dismiss(t.tip.key, t.tip.text) }
    fun dismissReview(r: MonthlyReview) = viewModelScope.launch { c.coach.dismiss(r.key, "") }
    fun applySuggested(r: MonthlyReview) = viewModelScope.launch {
        // Category amounts are rounded up one by one, so make sure the total still covers them.
        saveAndCheck(maxOf(r.suggestedTotalPaise, r.suggestedCategories.values.sum()), r.suggestedCategories)
        c.coach.dismiss(r.key, "")
    }

    /** Puts last month's unspent money into a goal, once: the review card then hides the button. */
    fun moveUnspent(r: MonthlyReview, goalId: Long, amountPaise: Long) = viewModelScope.launch {
        c.coach.addToGoal(goalId, amountPaise)
        c.coach.dismiss(r.movedKey, "")
    }

    fun addGoal(name: String, emoji: String, targetPaise: Long, deadline: LocalDate?) = viewModelScope.launch { c.coach.addGoal(name, emoji, targetPaise, deadline) }
    fun addToGoal(id: Long, deltaPaise: Long) = viewModelScope.launch { c.coach.addToGoal(id, deltaPaise) }
    fun deleteGoal(g: GoalEntity) = viewModelScope.launch { c.coach.deleteGoal(g) }
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** Budget tab: the month's budget, repeating payments, the money coach and goals. */
@Composable
fun BudgetScreen() {
    val vm = appViewModel { BudgetViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    // Saveable, so an open sheet survives rotation or a dark-mode switch.
    var editing by rememberSaveable { mutableStateOf(false) }
    var pickingStartDay by rememberSaveable { mutableStateOf(false) }
    var newGoal by rememberSaveable { mutableStateOf(false) }
    var addingToId by rememberSaveable { mutableStateOf<Long?>(null) }
    var movingUnspent by rememberSaveable { mutableStateOf<Long?>(null) }
    val period = state.period

    LazyColumn(contentPadding = screenPadding(top = 4.dp)) {
        item {
            ScreenTitle(
                "Budget",
                subtitle = period?.let { "${it.start.format(dayMonth)} – ${it.lastDay.format(dayMonth)}" },
            ) { GlassIconButton(Icons.Outlined.Tune, "Budget month start day", onClick = { pickingStartDay = true }) }
        }

        state.review?.let { r ->
            item { ReviewCard(r, state, categories, onApply = { vm.applySuggested(r) }, onDismiss = { vm.dismissReview(r) }, onMove = { movingUnspent = it }) }
        }

        if (state.loaded && state.status == null) {
            item { SetupCard(state, onSet = { editing = true }) }
        }
        state.status?.let { s ->
            item { TotalCard(s, onEdit = { editing = true }) }
            if (s.categories.isNotEmpty()) item { CategoryBars(s, categories) }
        }

        item { SectionHeader("Upcoming payments") }
        if (state.loaded && state.suggestions.isEmpty() && state.active.isEmpty()) {
            item {
                Hint("Rent, subscriptions and other repeating payments show up here once the app spots the pattern.")
            }
        }
        items(state.suggestions, key = { "s${it.id}" }) { r ->
            SuggestionCard(r, onConfirm = { vm.confirmRecurring(r.id) }, onDismiss = { vm.dismissRecurring(r.id) })
        }
        items(state.active.sortedBy { it.nextDue }, key = { "a${it.id}" }) { r ->
            RecurringRow(r, onRemindDays = { vm.setRemindDays(r.id, it) }, onStop = { vm.dismissRecurring(r.id) })
        }

        item { SectionHeader("Money coach") }
        if (state.loaded && state.tips.isEmpty()) {
            item { Hint("Tips appear here as your month fills in: where the money goes, and where you could keep some.") }
        }
        items(state.tips, key = { it.tip.key }) { t -> TipCard(t, onDismiss = { vm.dismissTip(t) }) }

        if (state.topMerchants.isNotEmpty()) {
            item { SectionHeader("Top places this month") }
            item { MerchantList(state) }
        }

        item { SectionHeader("Goals", action = "+ New goal", onAction = { newGoal = true }) }
        if (state.loaded && state.goals.isEmpty()) {
            item { Hint("Saving for something? Add a goal and put unspent budget towards it.") }
        }
        items(state.goals, key = { "g${it.id}" }) { g -> GoalCard(g, onAdd = { addingToId = g.id }, onDelete = { vm.deleteGoal(g) }) }
    }

    if (editing) {
        BudgetEditorSheet(
            state = state, categories = categories,
            onDismiss = { editing = false },
            onSave = { total, cats -> vm.save(total, cats); editing = false },
            onTogglePast = vm::togglePast,
        )
    }
    if (pickingStartDay) StartDayDialog(state.startDay, onDismiss = { pickingStartDay = false }) { vm.setStartDay(it); pickingStartDay = false }
    if (newGoal) NewGoalSheet(onDismiss = { newGoal = false }) { n, e, t, d -> vm.addGoal(n, e, t, d); newGoal = false }
    state.goals.firstOrNull { it.id == addingToId }?.let { g ->
        GoalAmountSheet(g, onDismiss = { addingToId = null }) { delta -> vm.addToGoal(g.id, delta); addingToId = null }
    }
    movingUnspent?.let { amount ->
        GoalPickerDialog(state.goals, amount, onDismiss = { movingUnspent = null }, onNewGoal = { movingUnspent = null; newGoal = true }) { g ->
            state.review?.let { r -> vm.moveUnspent(r, g.id, amount) }
            movingUnspent = null
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Neon.colors.textDim, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
}

@Composable
private fun SetupCard(state: PlanningState, onSet: () -> Unit) {
    val c = Neon.colors
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()) {
        Column {
            Text("🎯", style = MaterialTheme.typography.displaySmall)
            Text("Set a monthly budget", style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.padding(top = 8.dp))
            Text(
                "Pick a total, and optionally set money aside for categories like Food or Travel. Everything else shares the rest.",
                style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(top = 4.dp),
            )
            if (state.spentPaise > 0) {
                Text(
                    "This month so far: ${formatRupeesWhole(state.budgetSpentPaise)} would count toward a budget" +
                        if (state.spentPaise != state.budgetSpentPaise) " (of ${formatRupeesWhole(state.spentPaise)} spent)." else ".",
                    style = MaterialTheme.typography.bodySmall, color = c.accentText, modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            PrimaryPill("Set budget", onClick = onSet)
        }
    }
}

@Composable
internal fun PrimaryPill(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Neon.colors
    Box(
        modifier.clip(CircleShape).background(if (enabled) c.accent else c.surfaceHigh)
            .squishClickable(enabled = enabled, onClick = onClick).padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.titleSmall, color = if (enabled) c.onAccent else c.textDim) }
}

@Composable
internal fun GhostPill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Neon.colors
    Box(
        modifier.clip(CircleShape).border(1.dp, c.stroke, CircleShape).background(c.surface)
            .squishClickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = c.text) }
}

/** Lime under 80%, amber to 100%, red beyond. */
@Composable
internal fun budgetColor(fraction: Float): Color = when {
    fraction >= 1f -> Neon.colors.negative
    fraction >= 0.8f -> Color(0xFFFFB020)
    else -> Neon.colors.accent
}

@Composable
private fun TotalCard(s: BudgetStatus, onEdit: () -> Unit) {
    val c = Neon.colors
    val line = s.total
    val sweep by animateFloatAsState(line.fraction.coerceIn(0f, 1f), tween(900), label = "ring")
    val ringColor = budgetColor(line.fraction)
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
                Canvas(Modifier.size(210.dp)) {
                    val stroke = 18.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(c.surfaceHigh, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    if (sweep > 0f) drawArc(ringColor, 135f, 270f * sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (line.remainingPaise >= 0) "LEFT" else "OVER", style = Eyebrow, color = c.textDim)
                    Odometer(formatRupeesWhole(kotlin.math.abs(line.remainingPaise)), MaterialTheme.typography.headlineLarge, color = if (line.remainingPaise >= 0) c.text else c.negative)
                    Text("of ${formatRupeesWhole(line.budgetPaise)}", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                }
            }
            if (s.adjustmentPaise != 0L) {
                val sign = if (s.adjustmentPaise > 0) "+" else "−"
                Text(
                    "$sign${formatRupeesWhole(kotlin.math.abs(s.adjustmentPaise))} from past months",
                    style = MaterialTheme.typography.labelMedium, color = c.accentText,
                    modifier = Modifier.clip(CircleShape).background(c.accent.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat("Safe to spend today", formatRupeesWhole(s.safeToSpendTodayPaise), c.text)
                Stat("Spent", formatRupeesWhole(line.spentPaise), c.text)
                val over = s.forecastPaise > line.budgetPaise
                Stat("Month at this pace", formatRupeesWhole(s.forecastPaise), if (over) c.negative else c.positive)
            }
            if (s.upcomingPaise > 0) {
                Text(
                    "${formatRupeesWhole(s.upcomingPaise)} kept aside for upcoming payments",
                    style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 8.dp),
                )
            }
            GhostPill("Edit budget", Modifier.padding(top = 14.dp), onClick = onEdit)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(104.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Neon.colors.textDim, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun CategoryBars(s: BudgetStatus, categories: List<CategoryEntity>) {
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            (s.categories + listOfNotNull(s.everythingElse)).forEach { line ->
                val emoji = if (line.id == "else") "🧩" else emojiFor(line.name, categories)
                BudgetBar(line, emoji)
            }
        }
    }
}

@Composable
private fun BudgetBar(line: BudgetLine, emoji: String) {
    val c = Neon.colors
    val fill by animateFloatAsState(line.fraction.coerceIn(0f, 1f), tween(800), label = "bar")
    val color = budgetColor(line.fraction)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$emoji  ${line.name}", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
            Text(
                "${formatRupeesWhole(line.spentPaise)} / ${formatRupeesWhole(line.budgetPaise)}",
                style = MaterialTheme.typography.labelLarge, color = if (line.fraction >= 1f) c.negative else c.textDim,
            )
        }
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(10.dp).clip(CircleShape).background(c.surfaceHigh)) {
            Box(Modifier.fillMaxWidth(fill).height(10.dp).clip(CircleShape).background(color))
        }
    }
}

private fun cadenceText(r: RecurringEntity): String =
    if (r.cadence == "WEEKLY") "every ${java.time.DayOfWeek.of(r.anchorDay).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)}"
    else "around the ${ordinal(r.anchorDay)} of every month"

private fun ordinal(n: Int) = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

@Composable
private fun SuggestionCard(r: RecurringEntity, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val c = Neon.colors
    val haptics = rememberHaptics()
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth()) {
        Column {
            Text("🔁  LOOKS LIKE A REPEATING PAYMENT", style = Eyebrow, color = c.accentText)
            Text(
                "You pay ${r.label} about ${formatRupeesWhole(r.amountPaise)} ${cadenceText(r)}.",
                style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(top = 6.dp),
            )
            Text("Next one around ${LocalDate.parse(r.nextDue).format(weekdayDayMonth)}. Want a reminder the day before?",
                style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("Remind me") { haptics.confirm(); onConfirm() }
                GhostPill("Not recurring", onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun RecurringRow(r: RecurringEntity, onRemindDays: (Int) -> Unit, onStop: () -> Unit) {
    val c = Neon.colors
    val due = LocalDate.parse(r.nextDue)
    val today = LocalDate.now(zone)
    // Paid recently and the next one isn't overdue (a weekly payment can miss a week).
    val paidThisRound = !due.isBefore(today) &&
        r.lastPaidOn?.let { LocalDate.parse(it) }?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today) < 20 } == true
    var confirmStop by remember { mutableStateOf(false) }
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surface)
            .border(1.dp, c.stroke, RoundedCornerShape(20.dp)).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(colorFor(r.category)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
            Text(
                (if (paidThisRound) "✓ Paid · next " else "Due ") + due.format(weekdayDayMonth),
                style = MaterialTheme.typography.bodySmall, color = if (paidThisRound) c.positive else c.textDim,
            )
            val next = (r.remindDaysBefore + 1) % 4
            Text(
                when (r.remindDaysBefore) { 0 -> "Remind on the day"; 1 -> "Remind 1 day before"; else -> "Remind ${r.remindDaysBefore} days before" },
                style = MaterialTheme.typography.labelSmall, color = c.accentText,
                modifier = Modifier.padding(top = 2.dp).squishClickable { onRemindDays(next) },
            )
        }
        Text(formatRupeesWhole(r.amountPaise), style = MaterialTheme.typography.titleMedium, color = c.text)
        Box(Modifier.size(40.dp).squishClickable { confirmStop = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Close, contentDescription = "Stop tracking ${r.label}", tint = c.textDim, modifier = Modifier.size(18.dp))
        }
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            containerColor = c.surface,
            title = { Text("Stop reminders for ${r.label}?") },
            text = { Text("The payments stay in your history; you just won't be reminded.") },
            confirmButton = { TextButton(onClick = { confirmStop = false; onStop() }) { Text("Stop") } },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun TipCard(t: ShownTip, onDismiss: () -> Unit) {
    val c = Neon.colors
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Text(t.tip.emoji, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    "${t.tip.step.emoji} ${t.tip.step.label.uppercase()}" + if (t.reworded) "  ·  🤖" else "",
                    style = Eyebrow, color = c.accentText,
                )
                Text(t.text, style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 4.dp))
            }
            Box(Modifier.size(32.dp).squishClickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, contentDescription = "Dismiss tip", tint = c.textDim, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun MerchantList(state: PlanningState) {
    val c = Neon.colors
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.topMerchants.forEachIndexed { i, m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = c.accentText, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
                        Text(
                            "${m.count} payment${if (m.count == 1) "" else "s"} · avg ${formatRupeesWhole(m.averagePaise)}",
                            style = MaterialTheme.typography.bodySmall, color = c.textDim,
                        )
                    }
                    Text(formatRupeesWhole(m.totalPaise), style = MaterialTheme.typography.titleMedium, color = c.text)
                }
            }
        }
    }
}

@Composable
private fun GoalCard(g: GoalEntity, onAdd: () -> Unit, onDelete: () -> Unit) {
    val c = Neon.colors
    var confirmDelete by remember { mutableStateOf(false) }
    val fraction = if (g.targetPaise > 0) (g.savedPaise.toFloat() / g.targetPaise).coerceIn(0f, 1f) else 0f
    val fill by animateFloatAsState(fraction, tween(800), label = "goal")
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.emoji, style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(g.name, style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(
                        "${formatRupeesWhole(g.savedPaise)} of ${formatRupeesWhole(g.targetPaise)}" + if (fraction >= 1f) " · reached 🎉" else "",
                        style = MaterialTheme.typography.bodySmall, color = c.textDim,
                    )
                }
                Box(Modifier.size(32.dp).squishClickable { confirmDelete = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, contentDescription = "Delete goal", tint = c.textDim, modifier = Modifier.size(16.dp))
                }
            }
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(10.dp).clip(CircleShape).background(c.surfaceHigh)) {
                Box(Modifier.fillMaxWidth(fill).height(10.dp).clip(CircleShape).background(c.accent))
            }
            g.deadline?.let { LocalDate.parse(it) }?.let { deadline ->
                val left = g.targetPaise - g.savedPaise
                val months = java.time.temporal.ChronoUnit.MONTHS.between(LocalDate.now(zone).withDayOfMonth(1), deadline.withDayOfMonth(1)).coerceAtLeast(1)
                if (left > 0) {
                    Text(
                        "${formatRupeesWhole(left / months)} a month to reach it by ${deadline.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))}",
                        style = MaterialTheme.typography.bodySmall, color = c.accentText, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GhostPill("+ Add money", onClick = onAdd)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = c.surface,
            title = { Text("Delete “${g.name}”?") },
            text = { Text("This only removes the goal from the app; no money moves.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ReviewCard(
    r: MonthlyReview, state: PlanningState, categories: List<CategoryEntity>,
    onApply: () -> Unit, onDismiss: () -> Unit, onMove: (Long) -> Unit,
) {
    val c = Neon.colors
    val result = r.budgetPaise?.let { it - r.spentPaise }
    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().border(1.5.dp, c.accent.copy(alpha = 0.6f), RoundedCornerShape(28.dp))) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📋  ${r.label.uppercase()} REVIEW", style = Eyebrow, color = c.accentText, modifier = Modifier.weight(1f))
                Box(Modifier.size(32.dp).squishClickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss review", tint = c.textDim, modifier = Modifier.size(16.dp))
                }
            }
            Text("You spent ${formatRupeesWhole(r.totalSpentPaise)}", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(top = 6.dp))
            // The same split the Payments tab shows, so the two numbers never look like they disagree.
            if (r.totalSpentPaise != r.spentPaise) {
                Text(
                    "${formatRupeesWhole(r.spentPaise)} counted toward the budget · ${formatRupeesWhole(r.totalSpentPaise - r.spentPaise)} marked “not in budget”",
                    style = MaterialTheme.typography.bodySmall, color = c.textDim,
                )
            }
            result?.let {
                Text(
                    if (it >= 0) "${formatRupeesWhole(it)} under your ${formatRupeesWhole(r.budgetPaise!!)} budget 🎉"
                    else "${formatRupeesWhole(-it)} over your ${formatRupeesWhole(r.budgetPaise!!)} budget",
                    style = MaterialTheme.typography.bodyMedium, color = if (it >= 0) c.positive else c.negative,
                )
            }
            Text(
                "Biggest: " + r.topCategories.joinToString("  ·  ") { (cat, p) -> "${emojiFor(cat, categories)} $cat ${formatRupeesWhole(p)}" },
                style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 8.dp),
            )
            if (r.savingsFoundPaise > 0) {
                Text("The coach found about ${formatRupeesWhole(r.savingsFoundPaise)} you could save this month.",
                    style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 4.dp))
            }
            val s = state.suggestion
            if (r.suggestedTotalPaise > 0 && s != null) {
                MonthStrip(s, Modifier.padding(top = 12.dp))
                Text(
                    "Suggested budget for this month: ${formatRupeesWhole(r.suggestedTotalPaise)}",
                    style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.padding(top = 8.dp),
                )
                Text(suggestionReason(s).replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                r.suggestedCategories.forEach { (cat, v) ->
                    val last = s.categories[cat]?.lastPaise ?: 0
                    Text(
                        "${emojiFor(cat, categories)} $cat: ${shortRupees(last)} last month → ${formatRupeesWhole(v)}",
                        style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r.suggestedTotalPaise > 0) PrimaryPill("Apply", onClick = onApply)
                if (result != null && result > 0 && !r.unspentMoved) GhostPill("Move ${formatRupeesWhole(result)} to a goal") { onMove(result) }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StartDayDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = Neon.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("Budget month starts on") },
        text = {
            Column {
                Text("Pick the day your month starts, for example your salary day.", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (1..28).forEach { d ->
                        val selected = d == current
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).background(if (selected) c.accent else c.surfaceHigh).squishClickable { onPick(d) },
                            contentAlignment = Alignment.Center,
                        ) { Text("$d", style = MaterialTheme.typography.labelLarge, color = if (selected) c.onAccent else c.text) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
