package com.upitracker.app.ui.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.upitracker.app.budget.BudgetSuggestion
import com.upitracker.app.budget.SuggestionBasis
import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.GoalEntity
import com.upitracker.app.planning.PastResult
import com.upitracker.app.planning.PlanningState
import com.upitracker.app.ui.components.CategoryGrid
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.shortRupees
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs

internal fun rupeesToPaise(text: String): Long = (text.toLongOrNull() ?: 0L) * 100
internal fun paiseToRupeesText(paise: Long): String = if (paise <= 0) "" else (paise / 100).toString()

private val amountsSaver = mapSaver(
    save = { it.toMap() },
    restore = { saved -> mutableStateMapOf<String, String>().apply { saved.forEach { (k, v) -> put(k, v as String) } } },
)

/** A ₹ amount field: digits only, whole rupees. */
@Composable
internal fun AmountField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.titleMedium) {
    val c = Neon.colors
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(9)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = style.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh).border(1.dp, c.stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        decorationBox = { inner ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("₹ ", style = style, color = c.textDim)
                Box { if (value.isEmpty()) Text("0", style = style, color = c.textDim.copy(alpha = 0.5f)); inner() }
            }
        },
    )
}

@Composable
internal fun TextInput(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val c = Neon.colors
    BasicTextField(
        value = value, onValueChange = { onChange(it.take(40)) }, singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = c.text), cursorBrush = SolidColor(c.accent),
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh).border(1.dp, c.stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.titleMedium, color = c.textDim); inner() } },
    )
}

/**
 * Edit the monthly budget: a total, optional amounts for chosen categories (the rest is
 * "Everything else"), and the optional past-months adjustments for the total.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetEditorSheet(
    state: PlanningState,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (Long, Map<String, Long>) -> Unit,
    onTogglePast: (PastResult) -> Unit,
) {
    val c = Neon.colors
    // Saveable, so a half-filled budget survives rotation or a dark-mode switch.
    var total by rememberSaveable { mutableStateOf(paiseToRupeesText(state.config?.totalPaise ?: 0)) }
    val catAmounts = rememberSaveable(saver = amountsSaver) {
        mutableStateMapOf<String, String>().apply { state.config?.categoryBudgets?.forEach { (k, v) -> put(k, paiseToRupeesText(v)) } }
    }
    var choosing by rememberSaveable { mutableStateOf(catAmounts.isNotEmpty()) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    val totalPaise = rupeesToPaise(total)
    val allocated = catAmounts.values.sumOf(::rupeesToPaise)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            Text("MONTHLY BUDGET", style = Eyebrow, color = c.textDim)
            AmountField(total, { total = it }, Modifier.fillMaxWidth().padding(top = 8.dp), MaterialTheme.typography.headlineLarge)
            state.suggestion?.let { s ->
                MonthStrip(s, Modifier.padding(top = 8.dp))
                SuggestionHint(
                    "💡 Suggested ${formatRupeesWhole(s.suggestedPaise)}: ${suggestionReason(s)}",
                    onUse = { total = paiseToRupeesText(s.suggestedPaise) }.takeIf { totalPaise != s.suggestedPaise },
                )
                // One tap for the total and every category already picked.
                val all = mapOf("" to s.suggestedPaise) + catAmounts.keys.mapNotNull { k -> s.categories[k]?.let { k to it.suggestedPaise } }
                val allApplied = totalPaise == s.suggestedPaise && catAmounts.all { (k, v) -> s.categories[k]?.let { rupeesToPaise(v) == it.suggestedPaise } ?: true }
                if (catAmounts.isNotEmpty() && all.size > 1 && !allApplied) {
                    Text(
                        "Use all suggestions", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp).squishClickable {
                            total = paiseToRupeesText(maxOf(s.suggestedPaise, all.filterKeys { it.isNotEmpty() }.values.sum()))
                            all.forEach { (k, v) -> if (k.isNotEmpty()) catAmounts[k] = paiseToRupeesText(v) }
                        },
                    )
                }
            }
            // Repeating payments you confirmed (rent, subscriptions) have to fit in the budget.
            val fixed = state.active.sumOf { if (it.cadence == "WEEKLY") it.amountPaise * 52 / 12 else it.amountPaise }
            if (totalPaise in 1 until fixed) {
                Text(
                    "Your confirmed repeating payments alone come to ${formatRupeesWhole(fixed)} a month.",
                    style = MaterialTheme.typography.bodySmall, color = c.negative, modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
            }

            Row(Modifier.fillMaxWidth().padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SET ASIDE FOR CATEGORIES", style = Eyebrow, color = c.textDim, modifier = Modifier.weight(1f))
                Text(
                    if (choosing) "Done" else "Choose", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                    modifier = Modifier.squishClickable { choosing = !choosing },
                )
            }
            if (choosing) {
                Text("Tap categories to give them their own budget.", style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                CategoryGrid(categories.filter { it.name != Categories.MISC }, isSelected = { it.name in catAmounts }) { cat ->
                    if (cat.name in catAmounts) catAmounts.remove(cat.name) else catAmounts[cat.name] = ""
                }
            }
            catAmounts.keys.sorted().forEach { name ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${emojiFor(name, categories)}  $name", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
                    AmountField(catAmounts[name].orEmpty(), { catAmounts[name] = it }, Modifier.width(150.dp))
                }
                if (state.suggestion != null) {
                    val s = state.suggestion.categories[name]
                    if (s == null) SuggestionHint("No spending here lately", onUse = null)
                    else SuggestionHint(
                        "Suggested ${formatRupeesWhole(s.suggestedPaise)} · usual ${shortRupees(s.usualPaise)}, last month ${shortRupees(s.lastPaise)}",
                        onUse = { catAmounts[name] = paiseToRupeesText(s.suggestedPaise) }
                            .takeIf { rupeesToPaise(catAmounts[name].orEmpty()) != s.suggestedPaise },
                    )
                }
            }
            if (catAmounts.isNotEmpty()) {
                if (allocated <= totalPaise) {
                    Text(
                        "🧩  Everything else gets ${formatRupeesWhole(totalPaise - allocated)}",
                        style = MaterialTheme.typography.titleSmall, color = c.accentText, modifier = Modifier.padding(top = 14.dp),
                    )
                } else {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text(
                            "Category budgets add up to ${formatRupeesWhole(allocated)}, more than the ${formatRupeesWhole(totalPaise)} total.",
                            style = MaterialTheme.typography.bodySmall, color = c.negative,
                        )
                        Text(
                            "Raise total to ${formatRupeesWhole(allocated)}", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                            modifier = Modifier.padding(top = 6.dp).squishClickable { total = paiseToRupeesText(allocated) },
                        )
                    }
                }
            }

            if (state.config != null && state.pastResults.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                GhostPill(if (showPast) "Hide past months" else "Past months") { showPast = !showPast }
                if (showPast) {
                    Text(
                        "Optional: add a past month's unspent money to this month's total, or take off what you overspent. Only this month changes.",
                        style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 10.dp),
                    )
                    state.pastResults.forEach { r -> PastRow(r) { onTogglePast(r) } }
                }
            }

            Text(
                "Your budget stays the same every month after this until you change it.",
                style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 24.dp),
            )
            Row(Modifier.padding(top = 12.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("Save", enabled = totalPaise > 0 && allocated <= totalPaise) {
                    onSave(totalPaise, catAmounts.mapValues { rupeesToPaise(it.value) }.filterValues { it > 0 })
                }
                if (state.config != null) GhostPill("Remove budget") { onSave(0, emptyMap()) }
            }
        }
    }
}

/** Why the suggestion is what it is, in a few words. */
internal fun suggestionReason(s: BudgetSuggestion): String {
    val why = when (s.basis) {
        SuggestionBasis.LAST_MONTH -> "last month plus a 10% cushion, so you keep spending less than usual"
        SuggestionBasis.USUAL -> if (s.months.size == 1) "what you spent last month" else "your usual month"
    }
    val oneOffs = if (s.oneOffsPaise > 0) " (one-off big payments of ${formatRupeesWhole(s.oneOffsPaise)} left out)" else ""
    return why + oneOffs
}

/** "Aug ₹31k · Sep ₹28k · Oct ₹22k": what each recent month counted toward a budget. */
@Composable
internal fun MonthStrip(s: BudgetSuggestion, modifier: Modifier = Modifier) {
    val c = Neon.colors
    Row(modifier.fillMaxWidth().padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        s.months.forEachIndexed { i, m ->
            val last = i == s.months.lastIndex
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).background(if (last) c.accent.copy(alpha = 0.14f) else c.surfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(m.period.start.month.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH).uppercase(), style = Eyebrow, color = c.textDim)
                Text(shortRupees(m.paise), style = MaterialTheme.typography.titleSmall, color = c.text)
            }
        }
    }
}

/** Small hint under an amount field, with a "Use" tap that fills the field in. */
@Composable
private fun SuggestionHint(text: String, onUse: (() -> Unit)?) {
    val c = Neon.colors
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.weight(1f))
        if (onUse != null) {
            Text(
                "Use", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                modifier = Modifier.padding(start = 10.dp).squishClickable(onClick = onUse).padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun PastRow(r: PastResult, onToggle: () -> Unit) {
    val c = Neon.colors
    val under = r.resultPaise >= 0
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.label, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(
                (if (under) "+" else "−") + formatRupeesWhole(abs(r.resultPaise)) + if (under) " unspent" else " overspent",
                style = MaterialTheme.typography.bodySmall, color = if (under) c.positive else c.negative,
            )
        }
        val label = when {
            r.applied -> "Remove"
            r.resultPaise == 0L -> null
            under -> "Add"
            else -> "Subtract"
        }
        if (label != null) {
            Text(
                label, style = MaterialTheme.typography.labelLarge,
                color = if (r.applied) c.textDim else c.onAccent,
                modifier = Modifier.clip(CircleShape).background(if (r.applied) c.surface else c.accent).squishClickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

private val goalEmojis = listOf("🎯", "✈️", "📱", "🏍️", "🎓", "🏠", "💍", "🎁", "💻", "🛟")
private val deadlines = listOf("No date" to null, "3 months" to 3L, "6 months" to 6L, "1 year" to 12L)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewGoalSheet(onDismiss: () -> Unit, onCreate: (String, String, Long, LocalDate?) -> Unit) {
    val c = Neon.colors
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf(goalEmojis.first()) }
    var target by rememberSaveable { mutableStateOf("") }
    var months by rememberSaveable { mutableStateOf<Long?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("New goal", style = MaterialTheme.typography.headlineSmall, color = c.text)
            TextInput(name, { name = it }, "What are you saving for?", Modifier.fillMaxWidth().padding(top = 14.dp))
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                goalEmojis.forEach { e ->
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(if (e == emoji) c.accent.copy(alpha = 0.25f) else c.surfaceHigh)
                            .border(if (e == emoji) 2.dp else 0.dp, c.accent, CircleShape).squishClickable { emoji = e },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, style = MaterialTheme.typography.titleLarge) }
                }
            }
            Text("TARGET", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp))
            AmountField(target, { target = it }, Modifier.fillMaxWidth().padding(top = 8.dp), MaterialTheme.typography.headlineSmall)
            Text("BY WHEN", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp))
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                deadlines.forEach { (label, m) ->
                    val selected = months == m
                    Text(
                        label, style = MaterialTheme.typography.labelLarge, color = if (selected) c.onAccent else c.text,
                        modifier = Modifier.clip(CircleShape).background(if (selected) c.accent else c.surfaceHigh).squishClickable { months = m }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            Row(Modifier.padding(top = 24.dp, bottom = 24.dp)) {
                PrimaryPill("Create goal", enabled = name.isNotBlank() && rupeesToPaise(target) > 0) {
                    onCreate(name, emoji, rupeesToPaise(target), months?.let { LocalDate.now(zone).plusMonths(it) })
                }
            }
        }
    }
}

/** Add money to a goal (or take some out). This only records it; no money moves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalAmountSheet(goal: GoalEntity, onDismiss: () -> Unit, onChange: (Long) -> Unit) {
    val c = Neon.colors
    var amount by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("${goal.emoji}  ${goal.name}", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Text("${formatRupeesWhole(goal.savedPaise)} saved of ${formatRupeesWhole(goal.targetPaise)}", style = MaterialTheme.typography.bodyMedium, color = c.textDim)
            AmountField(amount, { amount = it }, Modifier.fillMaxWidth().padding(top = 14.dp), MaterialTheme.typography.headlineSmall)
            Row(Modifier.padding(top = 18.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("Add", enabled = rupeesToPaise(amount) > 0) { onChange(rupeesToPaise(amount)) }
                GhostPill("Take out") { if (rupeesToPaise(amount) > 0) onChange(-rupeesToPaise(amount)) }
            }
        }
    }
}

@Composable
fun GoalPickerDialog(goals: List<GoalEntity>, amountPaise: Long, onDismiss: () -> Unit, onNewGoal: () -> Unit, onPick: (GoalEntity) -> Unit) {
    val c = Neon.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("Move ${formatRupeesWhole(amountPaise)} to…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (goals.isEmpty()) Text("You don't have a goal yet.", color = c.textDim)
                goals.forEach { g ->
                    Text(
                        "${g.emoji}  ${g.name}", style = MaterialTheme.typography.titleMedium, color = c.text,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceHigh).squishClickable { onPick(g) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onNewGoal) { Text("New goal") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
