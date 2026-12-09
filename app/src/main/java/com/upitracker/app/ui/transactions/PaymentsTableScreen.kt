package com.upitracker.app.ui.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.shortLabel
import com.upitracker.app.ui.formatMonth
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.formatTime
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import com.upitracker.app.budget.BudgetRepository.Companion.countsTowardBudget
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How the table is ordered. */
enum class TableSort(val label: String) { NEWEST("Newest"), BIGGEST("Biggest"), NAME("A–Z") }

/** Which payments the table shows. */
enum class TableFilter(val label: String) { ALL("All"), SPENDING("Spent"), BUDGET("Budget"), MONEY_IN("In") }

/** The table's rows, filtered and sorted. Pure, so it's tested without a phone. */
object PaymentsTable {
    fun rows(all: List<TransactionEntity>, filter: TableFilter, sort: TableSort, eventsOut: Set<Long> = emptySet()): List<TransactionEntity> {
        val kept = when (filter) {
            TableFilter.ALL -> all
            TableFilter.SPENDING -> all.filter { it.spendPaise != 0L } // purchases and refunds
            TableFilter.BUDGET -> all.filter { it.countsTowardBudget(eventsOut) } // the Budget tab's own rule
            TableFilter.MONEY_IN -> all.filter { !it.isDebit && it.flow == null }
        }
        return when (sort) {
            TableSort.NEWEST -> kept.sortedByDescending { it.timestamp }
            TableSort.BIGGEST -> kept.sortedWith(compareByDescending<TransactionEntity> { it.amountPaise }.thenByDescending { it.timestamp })
            TableSort.NAME -> kept.sortedWith(compareBy<TransactionEntity> { payeeLabel(it.payeeName, it.payeeVpa).lowercase() }.thenByDescending { it.timestamp })
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentsTableViewModel(container: AppContainer, start: YearMonth) : ViewModel() {
    private val repository = container.repository
    val month = MutableStateFlow(start)
    val rows: StateFlow<List<TransactionEntity>?> = month.flatMapLatest { m ->
        repository.observeRange(m.atDay(1).startMillis(), m.plusMonths(1).atDay(1).startMillis())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val categories: StateFlow<List<CategoryEntity>> =
        repository.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val eventsOut: StateFlow<Set<Long>> = container.events.observeOutOfBudget().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
}

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

// Column widths, shared by the heading and the rows so they line up.
private const val W_DATE = 0.21f
private const val W_WHO = 0.39f
private const val W_CAT = 0.18f
private const val W_AMOUNT = 0.22f

/** Every payment of a month in one table: when, to whom, what for, how much. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PaymentsTableScreen(start: YearMonth, budgetOnly: Boolean, onBack: () -> Unit, onOpenPayment: (Long) -> Unit) {
    val vm = appViewModel("table") { PaymentsTableViewModel(it, start) }
    val month by vm.month.collectAsStateWithLifecycle()
    val loaded by vm.rows.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val eventsOut by vm.eventsOut.collectAsStateWithLifecycle()
    var sort by rememberSaveable { mutableStateOf(TableSort.NEWEST) }
    // Opened from Payments' Budget view, it starts on Budget too.
    var filter by rememberSaveable { mutableStateOf(if (budgetOnly) TableFilter.BUDGET else TableFilter.ALL) }
    val c = Neon.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val thisMonth = remember { YearMonth.now(zone) }
    val rows = remember(loaded, sort, filter, eventsOut) { PaymentsTable.rows(loaded.orEmpty(), filter, sort, eventsOut) }

    Column(Modifier.fillMaxSize().background(c.background).padding(top = top)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
            Text("All payments", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.weight(1f).padding(start = 14.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", onClick = { vm.month.value = month.minusMonths(1) })
            Text(formatMonth(month.atDay(1)), style = MaterialTheme.typography.titleMedium, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", onClick = {
                if (month < thisMonth) vm.month.value = month.plusMonths(1)
            })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Segmented(TableFilter.entries, filter, { it.label }) { filter = it }
            Spacer(Modifier.weight(1f))
            // One chip that steps through the orders: fewer controls on a narrow screen.
            Text(
                "↕ ${sort.label}", style = MaterialTheme.typography.labelLarge, color = c.accentText,
                modifier = Modifier.clip(CircleShape).background(c.surface)
                    .squishClickable { sort = TableSort.entries[(sort.ordinal + 1) % TableSort.entries.size] }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            stickyHeader(key = "head") {
                Row(
                    Modifier.fillMaxWidth().background(c.background).padding(vertical = 4.dp)
                        .clip(CircleShape).background(c.surfaceHigh).padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    listOf("DATE" to W_DATE, "TO WHOM" to W_WHO, "FOR" to W_CAT).forEach { (t, w) ->
                        Text(t, style = Eyebrow, color = c.textDim, modifier = Modifier.weight(w))
                    }
                    Text("AMOUNT", style = Eyebrow, color = c.textDim, textAlign = TextAlign.End, modifier = Modifier.weight(W_AMOUNT))
                }
            }
            if (loaded != null && rows.isEmpty()) {
                item(key = "none") {
                    Text("Nothing here this month.", style = MaterialTheme.typography.bodyMedium, color = c.textDim, modifier = Modifier.padding(20.dp))
                }
            }
            itemsIndexed(rows, key = { _, t -> t.id }) { i, t ->
                TableRow(t, categories, striped = i % 2 == 1, onClick = { onOpenPayment(t.id) }, modifier = Modifier.animateItem())
            }
        }

        // Totals for what's shown, so the table adds up at a glance.
        val spent = rows.sumOf { it.spendPaise }.coerceAtLeast(0)
        val moneyIn = rows.filter { !it.isDebit && it.flow == null }.sumOf { it.amountPaise }
        Row(
            Modifier.fillMaxWidth().background(c.surface).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + bottom),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${rows.size} payment${if (rows.size == 1) "" else "s"}", style = MaterialTheme.typography.labelLarge, color = c.textDim, modifier = Modifier.weight(1f))
            if (moneyIn > 0) Text("+${formatRupeesWhole(moneyIn)} in", style = MaterialTheme.typography.titleSmall, color = c.positive)
            // "Spent ₹0" means nothing next to money received: leave it off for "In".
            if (filter != TableFilter.MONEY_IN) {
                Text("${if (moneyIn > 0) "   " else ""}Spent ${formatRupeesWhole(spent)}", style = MaterialTheme.typography.titleSmall, color = c.text)
            }
        }
    }
}

@Composable
private fun TableRow(t: TransactionEntity, categories: List<CategoryEntity>, striped: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    // Card bills and own transfers are shown but dimmed: money moved, not spent.
    val moved = t.flow == FlowKind.CARD_BILL || t.flow == FlowKind.SELF
    Row(
        modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(if (striped) c.surface else c.background)
            .squishClickable(pressedScale = 0.98f, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(W_DATE)) {
            Text(t.timestamp.toLocalDate().format(DAY), style = MaterialTheme.typography.labelLarge, color = c.text)
            Text(formatTime(t.timestamp), style = MaterialTheme.typography.labelSmall, color = c.textDim)
        }
        Column(Modifier.weight(W_WHO).padding(end = 6.dp)) {
            Text(payeeLabel(t.payeeName, t.payeeVpa), style = MaterialTheme.typography.bodyMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = t.note?.let { "“$it”" } ?: t.payeeVpa?.takeIf { t.payeeName != null } ?: t.institution
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            when (t.flow) {
                FlowKind.CARD_BILL -> "💳 Bill"
                FlowKind.SELF -> "↔️ Own"
                FlowKind.REFUND -> "↩️ Refund"
                else -> "${emojiFor(t.category, categories)} ${shortLabel(t.category)}"
            },
            style = MaterialTheme.typography.labelMedium, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(W_CAT),
        )
        Text(
            (if (t.isDebit) "−" else "+") + formatRupees(t.amountPaise),
            style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, maxLines = 1,
            color = when {
                moved -> c.textDim
                t.isDebit -> c.text
                else -> c.positive
            },
            modifier = Modifier.weight(W_AMOUNT),
        )
    }
}

@Composable
private fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val c = Neon.colors
    Row(Modifier.clip(CircleShape).background(c.surface).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) c.accent else c.surface).squishClickable { onSelect(o) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) { Text(label(o), style = MaterialTheme.typography.labelMedium, color = if (on) c.onAccent else c.textDim) }
        }
    }
}
