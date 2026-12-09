package com.upitracker.app.ui.transactions

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.shortLabel
import com.upitracker.app.ui.components.shortRupees
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.home.AllBudgetPill
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import java.time.LocalDate
import java.time.YearMonth

/** One category's slice of the month: its spending and share of the whole. */
data class CategoryShare(val category: String, val paise: Long, val share: Float)

/** The month in numbers, for the summary card. Pure, so it's tested without a phone. */
data class MonthSummaryData(
    val daily: List<Long>,
    val shares: List<CategoryShare>,
    val moneyIn: Long,
    /** Money received each day, for the bars when "Money in" is picked. */
    val dailyIn: List<Long> = emptyList(),
) {
    companion object {
        /** Money received: credits that aren't a refund, a card bill's other half or an own transfer. */
        fun isMoneyIn(t: TransactionEntity) = !t.isDebit && t.flow == null

        fun of(month: YearMonth, txns: List<TransactionEntity>): MonthSummaryData {
            val daily = LongArray(month.lengthOfMonth())
            val dailyIn = LongArray(month.lengthOfMonth())
            txns.forEach { t ->
                val d = t.timestamp.toLocalDate()
                if (YearMonth.from(d) == month) {
                    daily[d.dayOfMonth - 1] += t.spendPaise
                    if (isMoneyIn(t)) dailyIn[d.dayOfMonth - 1] += t.amountPaise
                }
            }
            // Refunds take off their category; card bills and own transfers aren't here (spendPaise 0).
            val byCat = txns.filter { it.spendPaise != 0L }.groupBy { it.category }
                .mapValues { (_, l) -> l.sumOf { it.spendPaise } }.filterValues { it > 0 }
            val total = byCat.values.sum().coerceAtLeast(1)
            return MonthSummaryData(
                daily = daily.map { it.coerceAtLeast(0) },
                shares = byCat.entries.sortedByDescending { it.value }.map { CategoryShare(it.key, it.value, it.value.toFloat() / total) },
                moneyIn = txns.filter(::isMoneyIn).sumOf { it.amountPaise },
                dailyIn = dailyIn.toList(),
            )
        }
    }
}

/**
 * The top of a month in Payments: the total and what the budget sees, a strip of daily bars (tap
 * one to jump to that day) and a colour bar of where the money went (tap a category to filter).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonthSummaryCard(
    month: YearMonth,
    all: List<TransactionEntity>,
    spent: Long,
    inBudget: Long,
    hasLeftOut: Boolean,
    filter: String?,
    categories: List<CategoryEntity>,
    budgetOnly: Boolean,
    onBudgetOnly: (Boolean) -> Unit,
    onLeftOut: () -> Unit,
    onFilter: (String?) -> Unit,
    onDay: (LocalDate) -> Unit,
    onSelect: () -> Unit,
    onTable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Neon.colors
    // Bars and shares follow the category filter, so "Food only" shows Food's days.
    val shown = remember(all, filter) { all.filter { filter == null || it.category == filter } }
    val data = remember(month, shown, all) { MonthSummaryData.of(month, shown) to MonthSummaryData.of(month, all) }
    val (filtered, whole) = data
    val receiving = filter == Categories.MONEY_IN

    NeonCard(modifier.fillMaxWidth(), padding = 18.dp) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (receiving) "💰 Money in" else filter?.let { "${emojiFor(it, categories)} $it" } ?: if (budgetOnly) "Budget spending" else "Spent").uppercase(),
                        style = Eyebrow, color = c.textDim,
                    )
                    // Money in isn't spending: show what came in, in green, instead of ₹0 spent.
                    if (receiving) Odometer("+" + formatRupeesWhole(filtered.moneyIn), MaterialTheme.typography.headlineLarge, color = c.positive)
                    else Odometer(formatRupeesWhole(spent), MaterialTheme.typography.headlineLarge, color = c.text)
                }
                Column(horizontalAlignment = Alignment.End) {
                    AllBudgetPill(budgetOnly, onBudgetOnly)
                    if (whole.moneyIn > 0 && filter == null && !budgetOnly) {
                        Text("+" + shortRupees(whole.moneyIn) + " in", style = MaterialTheme.typography.titleSmall, color = c.positive, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            }
            if (receiving) {
                val count = shown.count(MonthSummaryData::isMoneyIn)
                Text("Received in $count payment${if (count == 1) "" else "s"}", style = MaterialTheme.typography.labelMedium, color = c.textDim, modifier = Modifier.padding(top = 2.dp))
            } else if (spent > 0 || budgetOnly) {
                // What the budget sees, so this total and the Budget tab never seem to disagree.
                Text(
                    (if (budgetOnly) "Only what counts toward your budget" else "${formatRupeesWhole(inBudget)} counts toward your budget") +
                        if (hasLeftOut) "  ·  what's left out ›" else "",
                    style = MaterialTheme.typography.labelMedium, color = c.accentText,
                    modifier = Modifier.padding(top = 2.dp).squishClickable(enabled = hasLeftOut, onClick = onLeftOut),
                )
            }

            DailyBars(
                month, if (receiving) filtered.dailyIn else filtered.daily,
                color = if (receiving) c.positive else filter?.let { colorFor(it) } ?: c.accent,
                onDay = onDay, modifier = Modifier.padding(top = 16.dp),
            )

            if (whole.shares.isNotEmpty()) {
                CategoryBar(whole.shares, filter, Modifier.padding(top = 16.dp))
                FlowRow(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    whole.shares.forEach { s ->
                        LegendChip(
                            "${shortLabel(s.category)} ${(s.share * 100).toInt().coerceAtLeast(1)}%",
                            colorFor(s.category), selected = filter == s.category,
                        ) { onFilter(if (filter == s.category) null else s.category) }
                    }
                    if (whole.moneyIn > 0) {
                        LegendChip("💰 Money in", c.positive, selected = filter == Categories.MONEY_IN) {
                            onFilter(if (filter == Categories.MONEY_IN) null else Categories.MONEY_IN)
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(1.dp).background(c.stroke))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "☑  Select", style = MaterialTheme.typography.labelLarge, color = c.text,
                    modifier = Modifier.clip(CircleShape).squishClickable(onClick = onSelect).padding(vertical = 6.dp, horizontal = 2.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "Full table  ›", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                    modifier = Modifier.clip(CircleShape).squishClickable(onClick = onTable).padding(vertical = 6.dp, horizontal = 2.dp),
                )
            }
        }
    }
}

/** A bar per day of the month; today glows, days to come are faint, and a tap jumps to that day. */
@Composable
private fun DailyBars(month: YearMonth, daily: List<Long>, color: Color, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    val today = LocalDate.now(zone)
    val max = (daily.maxOrNull() ?: 0L).coerceAtLeast(1)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            daily.forEachIndexed { i, paise ->
                val date = month.atDay(i + 1)
                val future = date.isAfter(today)
                val fraction by animateFloatAsState((paise.toFloat() / max).coerceIn(0f, 1f), label = "bar")
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .semantics { contentDescription = "${date.dayOfMonth} ${month.month.name.lowercase()}: ${formatRupeesWhole(paise)}" }
                        .squishClickable(enabled = paise > 0) { onDay(date) },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val barColor = when {
                        date == today -> color
                        future -> c.stroke
                        else -> color.copy(alpha = 0.55f)
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .fillMaxHeight(if (paise > 0) fraction.coerceAtLeast(0.06f) else 0.04f)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(if (paise > 0) barColor else c.stroke),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("1", style = MaterialTheme.typography.labelSmall, color = c.textDim)
            Spacer(Modifier.weight(1f))
            Text("${month.lengthOfMonth() / 2 + 1}", style = MaterialTheme.typography.labelSmall, color = c.textDim)
            Spacer(Modifier.weight(1f))
            Text("${month.lengthOfMonth()}", style = MaterialTheme.typography.labelSmall, color = c.textDim)
        }
    }
}

/** Where the month's money went, as one bar split by category; the chosen one stays bright. */
@Composable
private fun CategoryBar(shares: List<CategoryShare>, filter: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(12.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shares.forEach { s ->
            val dim = filter != null && filter != s.category
            Box(Modifier.weight(s.share.coerceAtLeast(0.01f)).fillMaxHeight().background(colorFor(s.category).copy(alpha = if (dim) 0.25f else 1f)))
        }
    }
}

@Composable
private fun LegendChip(text: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    val c = Neon.colors
    Row(
        Modifier.clip(CircleShape).background(if (selected) color.copy(alpha = 0.22f) else c.surfaceHigh)
            .border(1.dp, if (selected) color else Color.Transparent, CircleShape)
            .squishClickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (selected) c.text else c.textDim)
    }
}
