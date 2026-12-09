package com.upitracker.app.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.TransactionRepository
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.isDebit
import com.upitracker.app.ingest.TxnSource
import com.upitracker.app.ui.components.CategoryGrid
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.MerchantAvatar
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.sharedContainer
import com.upitracker.app.ui.components.sharedPiece
import com.upitracker.app.ui.formatDayAndTime
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.ui.events.EventPickerSheet
import com.upitracker.app.ui.events.eventDates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PaymentDetailViewModel(private val container: AppContainer, id: Long) : ViewModel() {
    private val repository = container.repository
    private val notifier = container.notifier
    val txn: StateFlow<TransactionEntity?> = repository.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val categories: StateFlow<List<CategoryEntity>> =
        repository.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Always exclude payments to this payee" is on. */
    val alwaysExcluded = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            val t = repository.get(id) ?: return@launch
            alwaysExcluded.value = container.budget.isAlwaysExcluded(t.payeeName, t.payeeVpa)
        }
    }

    suspend fun save(id: Long, category: String, note: String, always: Boolean) {
        repository.tag(id, category, note, always)
        notifier.cancel(id)
    }

    fun setExcluded(t: TransactionEntity, exclude: Boolean) = viewModelScope.launch {
        val always = exclude && alwaysExcluded.value
        container.budget.setExcluded(t, exclude, always)
        if (!exclude) alwaysExcluded.value = false
    }

    fun setAlways(t: TransactionEntity, always: Boolean) = viewModelScope.launch {
        // Ticking "always" also excludes this payment; unticking only stops the rule.
        container.budget.setExcluded(t, if (always) true else t.excludeFromBudget, always)
        alwaysExcluded.value = always
    }

    suspend fun deleteCash(id: Long) = repository.deleteCash(id)

    /** Refunds of this purchase. */
    val refunds: StateFlow<List<TransactionEntity>> =
        container.database.transactionDao().observeRefundsOf(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** For a refund: the purchase it pays back. */
    val linked = MutableStateFlow<TransactionEntity?>(null)

    init {
        viewModelScope.launch { repository.get(id)?.linkedId?.let { linked.value = repository.get(it) } }
    }

    fun countAsSpending(t: TransactionEntity) = viewModelScope.launch { container.flows.countAsSpending(t) }

    /** The event this payment is in, if any. */
    val event: StateFlow<EventEntity?> = txn.flatMapLatest { t -> t?.eventId?.let { container.events.observe(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Events offered in "Add to event": yours, and calendar ones you've spent in. */
    val pickable: StateFlow<List<EventEntity>> = combine(container.events.observeAll(), container.events.observePaymentsInEvents()) { all, inEvents ->
        val used = inEvents.mapNotNull { it.eventId }.toSet()
        all.filter { it.source == EventSource.LIVE || it.source == EventSource.MANUAL || it.id in used }.take(40)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addToEvent(t: TransactionEntity, e: EventEntity) = viewModelScope.launch { container.events.add(listOf(t.id), e.id) }
    fun newEvent(t: TransactionEntity, name: String, emoji: String) = viewModelScope.launch { container.events.createFromPayments(name, emoji, listOf(t)) }
    fun removeFromEvent(t: TransactionEntity) = viewModelScope.launch { container.events.remove(listOf(t.id)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentDetailScreen(id: Long, onBack: () -> Unit, onOpenEvent: (Long) -> Unit) {
    val vm = appViewModel("payment-$id") { PaymentDetailViewModel(it, id) }
    val txn by vm.txn.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val c = Neon.colors
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var category by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var note by rememberSaveable(id) { mutableStateOf("") }
    var always by rememberSaveable(id) { mutableStateOf(false) }
    var showRaw by rememberSaveable(id) { mutableStateOf(false) }
    var initialised by rememberSaveable(id) { mutableStateOf(false) }
    LaunchedEffect(txn) {
        val t = txn ?: return@LaunchedEffect
        if (!initialised) {
            category = if (t.needsReview) t.aiSuggestion else t.category
            note = t.note.orEmpty()
            initialised = true
        }
    }

    Box(Modifier.fillMaxSize().sharedContainer("txn-$id").background(c.background)) {
        val t = txn ?: return@Box
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp, bottom = 120.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp)) {
                GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
            }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MerchantAvatar(t.payeeName, t.payeeVpa, category ?: t.category, 88.dp, Modifier.sharedPiece("avatar-$id"))
                Text(
                    payeeLabel(t.payeeName, t.payeeVpa), style = MaterialTheme.typography.headlineSmall, color = c.text,
                    modifier = Modifier.padding(top = 14.dp, start = 24.dp, end = 24.dp),
                )
                if (t.payeeName != null && t.payeeVpa != null) {
                    Text(t.payeeVpa, style = MaterialTheme.typography.bodySmall, color = c.textDim)
                }
                Text(
                    (if (t.isDebit) "−" else "+") + formatRupees(t.amountPaise),
                    style = MaterialTheme.typography.displayMedium,
                    color = if (t.isDebit) c.text else c.positive,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    formatDayAndTime(t.timestamp),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textDim,
                    modifier = Modifier.padding(top = 6.dp).clip(CircleShape).background(c.surface).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            val refunds by vm.refunds.collectAsStateWithLifecycle()
            if (refunds.isNotEmpty()) {
                Text(
                    "↩️ ${formatRupees(refunds.sumOf { it.amountPaise })} refunded, taken off your spending",
                    style = MaterialTheme.typography.titleSmall, color = c.positive,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
                )
            }

            if (t.flow != null) {
                val linked by vm.linked.collectAsStateWithLifecycle()
                FlowCard(t, linked, onCountAsSpending = { vm.countAsSpending(t); haptics.toggle() })
            } else if (t.isDebit) {
                SectionHeader("Category")
                if (t.categorySource == TransactionRepository.AUTO) {
                    Text(
                        "🤖 Auto-sorted from your past choices. Tap another if it's wrong.",
                        style = MaterialTheme.typography.bodySmall, color = c.accentText,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                    )
                } else if (t.needsReview && t.aiSuggestion != null) {
                    Text(
                        "🤖 The on-device AI suggests ${t.aiSuggestion}. Check it, then Save.",
                        style = MaterialTheme.typography.bodySmall, color = c.accentText,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                    )
                } else if (t.categorySource == TransactionRepository.AI) {
                    Text(
                        "🤖 Guessed by the on-device AI. Tap another if it's wrong.",
                        style = MaterialTheme.typography.bodySmall, color = c.accentText,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                    )
                }
                CategoryGrid(categories, isSelected = { it.name == category }, modifier = Modifier.padding(horizontal = 20.dp)) {
                    category = it.name
                }

                SectionHeader("Note")
                BasicTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(c.surface)
                        .border(1.dp, c.stroke, CircleShape)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    decorationBox = { inner ->
                        if (note.isEmpty()) Text("e.g. chai with friends", style = MaterialTheme.typography.bodyLarge, color = c.textDim, maxLines = 1)
                        inner()
                    },
                )

                if (t.payeeName != null || t.payeeVpa != null) {
                    NeonCard(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Always use this category", style = MaterialTheme.typography.titleSmall, color = c.text)
                                Text(
                                    "Future payments to ${payeeLabel(t.payeeName, t.payeeVpa)} are tagged automatically",
                                    style = MaterialTheme.typography.bodySmall, color = c.textDim,
                                )
                            }
                            Switch(checked = always, onCheckedChange = { always = it; haptics.toggle() })
                        }
                    }
                }
            } else {
                Text(
                    "💰 Money in. Not counted as spending.",
                    style = MaterialTheme.typography.titleSmall, color = c.positive,
                    modifier = Modifier.padding(20.dp).clip(CircleShape).background(c.positive.copy(alpha = 0.12f)).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            if (t.isDebit && t.flow == null) {
                val alwaysExcluded by vm.alwaysExcluded.collectAsStateWithLifecycle()
                SectionHeader("Budget")
                NeonCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Exclude from budget", style = MaterialTheme.typography.titleSmall, color = c.text)
                                Text("Still counted in your spending, just not against the budget", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                            }
                            Switch(checked = t.excludeFromBudget, onCheckedChange = { vm.setExcluded(t, it); haptics.toggle() })
                        }
                        if (t.payeeName != null || t.payeeVpa != null) {
                            Row(
                                Modifier.padding(top = 8.dp).squishClickable(pressedScale = 0.98f) { vm.setAlways(t, !alwaysExcluded) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = alwaysExcluded, onCheckedChange = { vm.setAlways(t, it) })
                                Text(
                                    "Always exclude payments to ${payeeLabel(t.payeeName, t.payeeVpa)}",
                                    style = MaterialTheme.typography.bodyMedium, color = c.text,
                                )
                            }
                        }
                    }
                }
            }

            // A purchase can go in an event; a refund follows its purchase, so it isn't moved by hand.
            if (t.isDebit && t.flow == null) {
                val event by vm.event.collectAsStateWithLifecycle()
                var pickingEvent by remember { mutableStateOf(false) }
                SectionHeader("Event")
                NeonCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                    val e = event
                    if (e != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).squishClickable(pressedScale = 0.98f) { onOpenEvent(e.id) }, verticalAlignment = Alignment.CenterVertically) {
                                Text(e.emoji, style = MaterialTheme.typography.titleLarge)
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(e.name, style = MaterialTheme.typography.titleSmall, color = c.text)
                                    Text(eventDates(e), style = MaterialTheme.typography.bodySmall, color = c.textDim)
                                }
                            }
                            TextButton(onClick = { haptics.confirm(); vm.removeFromEvent(t) }) { Text("Remove", color = c.negative) }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Not in an event", style = MaterialTheme.typography.bodyMedium, color = c.textDim,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { pickingEvent = true }) { Text("Add to event", color = c.accentText) }
                        }
                    }
                }
                if (pickingEvent) {
                    val pickable by vm.pickable.collectAsStateWithLifecycle()
                    EventPickerSheet(
                        pickable, 1,
                        onDismiss = { pickingEvent = false },
                        onPick = { vm.addToEvent(t, it); pickingEvent = false },
                        onNew = { name, emoji -> vm.newEvent(t, name, emoji); pickingEvent = false },
                    )
                }
            }

            SectionHeader("Details")
            NeonCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    t.institution?.let { DetailRow("Via", it + (t.accountLast4?.let { a -> "  ••$a" } ?: "")) }
                    t.payeeVpa?.let { DetailRow("UPI ID", it) }
                    t.reference?.let { DetailRow("Reference", it) }
                    DetailRow(
                        "Source",
                        when (t.source) {
                            TxnSource.SMS.name -> "Bank SMS"
                            TxnSource.CASH.name -> "Added by hand"
                            else -> "App notification"
                        },
                    )
                    if (t.source == TxnSource.CASH.name) {
                        Text(
                            "Delete this entry", style = MaterialTheme.typography.labelLarge, color = c.negative,
                            modifier = Modifier.squishClickable { scope.launch { vm.deleteCash(t.id); onBack() } },
                        )
                    }
                    Text(
                        if (showRaw) "Hide original message" else "Show original message",
                        style = MaterialTheme.typography.labelLarge, color = c.accentText,
                        modifier = Modifier.squishClickable { showRaw = !showRaw },
                    )
                    AnimatedVisibility(showRaw, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Text(t.rawText, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = c.textDim)
                    }
                }
            }
        }

        if (t.isDebit && t.flow == null) {
            val enabled = category != null
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(20.dp)
                    .clip(CircleShape)
                    .background(if (enabled) c.accent else c.surfaceHigh)
                    .squishClickable(enabled = enabled, haptic = false) {
                        val cat = category ?: return@squishClickable
                        haptics.confirm()
                        scope.launch {
                            vm.save(id, cat, note, always)
                            onBack()
                        }
                    }
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (enabled) "Save" else "Pick a category",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) c.onAccent else c.textDim,
                )
            }
        }
    }
}

/** Card bill, own transfer or refund: what it means, and a switch to count it as spending after all. */
@Composable
private fun FlowCard(t: TransactionEntity, linked: TransactionEntity?, onCountAsSpending: () -> Unit) {
    val c = Neon.colors
    val (title, body) = when (t.flow) {
        FlowKind.CARD_BILL -> "💳 Credit card bill" to
            if (t.isDebit) "Paying off your card. The purchases on the card were already counted when you made them, so this isn't counted again."
            else "Your card company got your bill payment. Not income."
        FlowKind.SELF -> "↔️ Between your own accounts" to
            "The same amount left one of your accounts and arrived in another a few minutes later. Nothing was spent."
        else -> "↩️ Refund" to (
            linked?.let { "Money back for ${payeeLabel(it.payeeName, it.payeeVpa)} (${formatRupees(it.amountPaise)} on ${formatDayAndTime(it.timestamp)}). Taken off your ${t.category} spending." }
                ?: "Money back for an earlier purchase. Taken off your ${t.category} spending."
            )
    }
    SectionHeader("Not spending")
    NeonCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(body, style = MaterialTheme.typography.bodySmall, color = c.textDim, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (t.flow == FlowKind.REFUND) "Not a refund" else "This is spending", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        when (t.flow) {
                            FlowKind.CARD_BILL -> "Counts it, and future payments to this payee"
                            FlowKind.SELF -> "Counts both halves as ordinary payments"
                            else -> "Treats it as money in"
                        },
                        style = MaterialTheme.typography.bodySmall, color = c.textDim,
                    )
                }
                Switch(checked = false, onCheckedChange = { if (it) onCountAsSpending() })
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Neon.colors.textDim, modifier = Modifier.weight(0.35f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Neon.colors.text, modifier = Modifier.weight(0.65f))
    }
}
