package com.upitracker.app.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.components.EmptyState
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.PulseChart
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.TransactionRow
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.components.sharedContainer
import com.upitracker.app.ui.formatMonth
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.HeroNumber
import com.upitracker.app.ui.theme.Neon
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class CategoryState(
    val txns: List<TransactionEntity> = emptyList(),
    val total: Long = 0,
    val previous: Long = 0,
    val daily: List<Long> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
)

class CategoryViewModel(container: AppContainer, name: String) : ViewModel() {
    private val repository = container.repository
    val today: LocalDate = LocalDate.now(zone)
    private val monthStart = today.withDayOfMonth(1)

    val state: StateFlow<CategoryState> = combine(
        repository.observeCategoryRange(name, monthStart.startMillis(), today.plusDays(1).startMillis()),
        // Same stretch of last month, but never past its end (on the 31st, September has no 31st).
        repository.observeCategoryRange(
            name, monthStart.minusMonths(1).startMillis(),
            minOf(monthStart, monthStart.minusMonths(1).plusDays(today.dayOfMonth.toLong())).startMillis(),
        ),
        repository.observeCategories(),
    ) { now, before, cats ->
        // Card bills and own transfers aren't spending in any category; refunds take off.
        val shown = now.filter { it.flow == null || it.flow == FlowKind.REFUND }
        val daily = LongArray(today.lengthOfMonth())
        shown.forEach { daily[it.timestamp.toLocalDate().dayOfMonth - 1] += it.spendPaise }
        daily.indices.forEach { daily[it] = daily[it].coerceAtLeast(0) }
        CategoryState(
            shown, shown.sumOf { it.spendPaise }.coerceAtLeast(0),
            before.sumOf { it.spendPaise }.coerceAtLeast(0), daily.toList(), cats,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryState())
}

/** One category this month: a big glowing orb (it grew out of the bubble on Home), trend, and payments. */
@Composable
fun CategoryScreen(name: String, onBack: () -> Unit, onOpenPayment: (Long) -> Unit) {
    val vm = appViewModel("category-$name") { CategoryViewModel(it, name) }
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Neon.colors
    val color = colorFor(name)

    Box(Modifier.fillMaxSize().background(c.background)) {
        LazyColumn(contentPadding = screenPadding(top = 8.dp, bottom = 32.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp)) { GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack) }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(132.dp)
                            .sharedContainer("cat-$name")
                            .drawBehind {
                                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.4f), color.copy(alpha = 0f))), radius = size.minDimension * 0.75f)
                            }
                            .clip(CircleShape)
                            .drawBehind {
                                drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0.55f)), center = Offset(size.width * 0.35f, size.height * 0.3f), radius = size.minDimension))
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text(emojiFor(name, state.categories), fontSize = 52.sp) }
                    Text(name, style = MaterialTheme.typography.headlineMedium, color = c.text, modifier = Modifier.padding(top = 16.dp))
                    Text(formatMonth(vm.today).uppercase(), style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 4.dp))
                    Odometer(formatRupeesWhole(state.total), HeroNumber, color = c.text)
                    val diff = state.total - state.previous
                    val (text, tone) = when {
                        state.previous == 0L -> "Nothing here by this time last month" to c.textDim
                        diff < 0 -> "↓ ${formatRupeesWhole(-diff)} less than this time last month" to c.positive
                        diff > 0 -> "↑ ${formatRupeesWhole(diff)} more than this time last month" to c.negative
                        else -> "Same as last month" to c.textDim
                    }
                    Text(
                        text, style = MaterialTheme.typography.labelLarge, color = tone,
                        modifier = Modifier.padding(top = 6.dp).clip(CircleShape).background(tone.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            item { SectionHeader("Daily") }
            item {
                NeonCard(Modifier.padding(horizontal = 20.dp)) {
                    PulseChart(state.daily, vm.today.dayOfMonth - 1, labelFor = { i -> if (i == vm.today.dayOfMonth - 1) "Today" else "Day ${i + 1}" }, barColor = color)
                }
            }
            item { SectionHeader("${state.txns.size} payment${if (state.txns.size == 1) "" else "s"}") }
            if (state.txns.isEmpty()) {
                item { EmptyState(emojiFor(name, state.categories), "Nothing yet", "No $name payments this month.") }
            }
            items(state.txns, key = { it.id }) { txn ->
                TransactionRow(txn, state.categories, onClick = { onOpenPayment(txn.id) }, modifier = Modifier.animateItem())
            }
        }
    }
}
