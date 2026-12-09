package com.upitracker.app.ui.transactions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.EventEntity
import com.upitracker.app.data.EventSource
import com.upitracker.app.ui.budget.GhostPill
import com.upitracker.app.ui.budget.PrimaryPill
import com.upitracker.app.ui.events.EventPickerSheet
import com.upitracker.app.ui.events.eventTotal
import com.upitracker.app.ui.events.paymentCount
import com.upitracker.app.ui.events.plural
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.flow.combine
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import java.time.LocalDate
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.isDebit
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.components.CategoryGrid
import com.upitracker.app.ui.components.EmptyState
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.GlassNavBarClearance
import com.upitracker.app.ui.components.LocalSharedScope
import com.upitracker.app.ui.components.Odometer
import com.upitracker.app.ui.components.ScreenTitle
import com.upitracker.app.ui.components.TransactionRow
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.emojiFor
import com.upitracker.app.ui.formatDayHeader
import com.upitracker.app.ui.formatMonth
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.formatRupeesWhole
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import com.upitracker.app.budget.BudgetRepository.Companion.countsTowardBudget
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

private const val MONTHS_BACK = 36

class PaymentsViewModel(container: AppContainer) : ViewModel() {
    val repository = container.repository
    private val hooks = container.hooks
    val categories: StateFlow<List<CategoryEntity>> =
        repository.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val all: StateFlow<List<TransactionEntity>> =
        repository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val events = container.events

    /** Every event and what's in it, for the folder rows and the "Add to event" list. */
    val eventInfo: StateFlow<EventInfo> = combine(events.observeAll(), events.observePaymentsInEvents()) { all, inEvents ->
        val byEvent = inEvents.groupBy { it.eventId!! }
        val withPayments = byEvent.keys
        EventInfo(
            byId = all.associateBy { it.id },
            totals = byEvent.mapValues { (_, l) -> l.eventTotal() to l.paymentCount() },
            // Yours, and calendar ones you've spent in; the newest first.
            pickable = all.filter { it.source == EventSource.LIVE || it.source == EventSource.MANUAL || it.id in withPayments }.take(40),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventInfo())

    fun addToEvent(ids: List<Long>, event: EventEntity) = viewModelScope.launch { events.add(ids, event.id) }
    fun newEventWith(payments: List<TransactionEntity>, name: String, emoji: String) =
        viewModelScope.launch { events.createFromPayments(name, emoji, payments) }
    fun takeOutOfEvents(ids: List<Long>) = viewModelScope.launch { events.remove(ids) }

    /** The page shows only what counts toward the budget (the summary card's All | Budget pill). */
    val budgetOnly: StateFlow<Boolean> = container.settings.paymentsBudgetOnly
    private val settings = container.settings
    fun setBudgetOnly(on: Boolean) = settings.setPaymentsBudgetOnly(on)

    /** Events you've taken out of the budget: their payments aren't in the budget line. */
    val eventsOut: StateFlow<Set<Long>> = container.events.observeOutOfBudget().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    // Null until a month's payments have loaded, so the screen can tell "loading" from "none".
    private val monthFlows = mutableMapOf<YearMonth, StateFlow<List<TransactionEntity>?>>()
    fun month(ym: YearMonth): StateFlow<List<TransactionEntity>?> = monthFlows.getOrPut(ym) {
        repository.observeRange(ym.atDay(1).startMillis(), ym.plusMonths(1).atDay(1).startMillis())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    fun retag(txn: TransactionEntity, category: String) = viewModelScope.launch {
        repository.tag(txn.id, category, txn.note, alwaysForPayee = false)
    }

    fun addCash(amountPaise: Long, label: String, category: String, note: String?, date: java.time.LocalDate) = viewModelScope.launch {
        val entry = repository.addCash(amountPaise, label, category, note, date)
        hooks.onNewPayment(entry)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    onOpenPayment: (Long) -> Unit,
    onOpenEvents: () -> Unit,
    onOpenEvent: (Long) -> Unit,
    onOpenTable: (YearMonth, budgetOnly: Boolean) -> Unit,
) {
    val vm = appViewModel { PaymentsViewModel(it) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val eventInfo by vm.eventInfo.collectAsStateWithLifecycle()
    // Select mode: tap payments to tick them, then put them in an event (or take them out).
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Map<Long, TransactionEntity>>(emptyMap()) }
    var picking by remember { mutableStateOf(false) }
    fun endSelect() { selecting = false; selected = emptyMap() }
    BackHandler(enabled = selecting) { endSelect() }
    val now = remember { YearMonth.now(zone) }
    val pager = rememberPagerState(initialPage = MONTHS_BACK - 1) { MONTHS_BACK }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var retagging by remember { mutableStateOf<TransactionEntity?>(null) }
    var addingCash by rememberSaveable { mutableStateOf(false) }
    var leftOutFor by remember { mutableStateOf<List<TransactionEntity>?>(null) }
    val c = Neon.colors
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Column(Modifier.fillMaxSize().padding(top = statusTop)) {
        ScreenTitle(
            when {
                searching -> "Search"
                selecting -> if (selected.isEmpty()) "Select" else "${selected.size} selected"
                else -> "Payments"
            },
            subtitle = if (selecting) "Tap payments to tick them" else "Every rupee",
        ) {
            if (selecting) {
                GlassIconButton(Icons.Outlined.Close, "Stop selecting", onClick = { endSelect() })
                return@ScreenTitle
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!searching) GlassIconButton(Icons.Outlined.Celebration, "Events", onClick = onOpenEvents)
                if (!searching) GlassIconButton(Icons.Outlined.Add, "Add a cash payment", onClick = { addingCash = true })
                GlassIconButton(
                    if (searching) Icons.Outlined.Close else Icons.Outlined.Search,
                    if (searching) "Close search" else "Search payments",
                    onClick = { searching = !searching; query = "" },
                )
            }
        }

        AnimatedVisibility(visible = selecting && selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("Add to event") { picking = true }
                if (selected.values.any { it.eventId != null }) {
                    GhostPill("Take out of event") {
                        vm.takeOutOfEvents(selected.values.filter { it.eventId != null }.map { it.id })
                        endSelect()
                    }
                }
            }
        }

        AnimatedContent(targetState = searching, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "mode", modifier = Modifier.weight(1f)) { isSearching ->
            if (isSearching) {
                SearchMode(vm, categories, query, onQuery = { query = it }, onOpenPayment = onOpenPayment, onRetag = { retagging = it })
            } else {
                Column(Modifier.fillMaxSize()) {
                    val ym = now.minusMonths((MONTHS_BACK - 1 - pager.currentPage).toLong())
                    val eventsOut by vm.eventsOut.collectAsStateWithLifecycle()
                    val budgetOnly by vm.budgetOnly.collectAsStateWithLifecycle()

                    // Month switcher; the month's numbers are in the card at the top of its list.
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", onClick = {
                            scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }
                        })
                        AnimatedContent(
                            targetState = ym,
                            transitionSpec = {
                                val forward = targetState > initialState
                                (slideInHorizontally { if (forward) it / 2 else -it / 2 } + fadeIn())
                                    .togetherWith(slideOutHorizontally { if (forward) -it / 2 else it / 2 } + fadeOut())
                            },
                            label = "month",
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) { m -> Text(formatMonth(m.atDay(1)), style = MaterialTheme.typography.titleLarge, color = c.text) }
                        GlassIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", onClick = {
                            scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(MONTHS_BACK - 1)) }
                        })
                    }

                    HorizontalPager(state = pager, modifier = Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                        val pageMonth = now.minusMonths((MONTHS_BACK - 1 - page).toLong())
                        val txns by vm.month(pageMonth).collectAsStateWithLifecycle()
                        txns?.let { all ->
                            // "Budget": only what counts toward the budget, by the Budget tab's own rule.
                            val list = remember(all, budgetOnly, eventsOut) { if (budgetOnly) all.filter { it.countsTowardBudget(eventsOut) } else all }
                            val used = remember(list) { list.map { it.category }.toSet() }
                            // A filter for a category this month doesn't have shows that month whole.
                            val pageFilter = filter?.takeIf { it in used }
                            val filtered = list.filter { pageFilter == null || it.category == pageFilter }
                            val spent = filtered.sumOf { it.spendPaise }.coerceAtLeast(0)
                            val inBudget = filtered.filter { it.countsTowardBudget(eventsOut) }.sumOf { it.spendPaise }.coerceAtLeast(0)
                            // From every payment, so "what's left out" still works in the Budget view.
                            // Bank-side halves only: a bill or transfer also has a credit half, which would double it.
                            val leftOut = all.filter { pageFilter == null || it.category == pageFilter }.filter {
                                (it.spendPaise > 0 && !it.countsTowardBudget(eventsOut)) || ((it.flow == FlowKind.CARD_BILL || it.flow == FlowKind.SELF) && it.isDebit)
                            }
                            MonthList(
                                filtered,
                                header = { onDay ->
                                    MonthSummaryCard(
                                        pageMonth, list, spent, inBudget, leftOut.isNotEmpty(), pageFilter, categories,
                                        budgetOnly = budgetOnly,
                                        onBudgetOnly = vm::setBudgetOnly,
                                        onLeftOut = { leftOutFor = leftOut },
                                        onFilter = { filter = it },
                                        onDay = onDay,
                                        onSelect = { if (!selecting) selecting = true },
                                        onTable = { onOpenTable(pageMonth, budgetOnly) },
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                },
                                categories = categories,
                                onOpenPayment = { id ->
                                    if (!selecting) onOpenPayment(id)
                                    else all.firstOrNull { it.id == id }?.let { t ->
                                        selected = if (t.id in selected) selected - t.id else selected + (t.id to t)
                                    }
                                },
                                onRetag = { retagging = it },
                                // Folders only in the plain list: a category filter or selecting shows each payment.
                                events = if (pageFilter == null && !selecting) eventInfo else null,
                                eventInfo = eventInfo,
                                selected = if (selecting) selected.keys else null,
                                onOpenEvent = onOpenEvent,
                            )
                        }
                    }
                }
            }
        }
    }

    leftOutFor?.let { leftOut ->
        LeftOutSheet(leftOut, categories, onDismiss = { leftOutFor = null }, onOpenPayment = { leftOutFor = null; onOpenPayment(it) })
    }

    if (picking) {
        EventPickerSheet(
            eventInfo.pickable, selected.size,
            onDismiss = { picking = false },
            onPick = { e -> vm.addToEvent(selected.keys.toList(), e); picking = false; endSelect() },
            onNew = { name, emoji -> vm.newEventWith(selected.values.toList(), name, emoji); picking = false; endSelect() },
        )
    }

    if (addingCash) {
        CashEntrySheet(categories, onDismiss = { addingCash = false }) { amount, label, category, note, date ->
            vm.addCash(amount, label, category, note, date)
            addingCash = false
        }
    }

    retagging?.let { txn ->
        ModalBottomSheet(onDismissRequest = { retagging = null }, containerColor = c.surface) {
            RetagSheet(txn, categories) { category ->
                vm.retag(txn, category)
                retagging = null
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonthList(
    txns: List<TransactionEntity>,
    /** The month's summary card; it's handed a way to jump to a day. */
    header: @Composable (onDay: (LocalDate) -> Unit) -> Unit,
    categories: List<CategoryEntity>,
    onOpenPayment: (Long) -> Unit,
    onRetag: (TransactionEntity) -> Unit,
    events: EventInfo?,
    eventInfo: EventInfo,
    selected: Set<Long>?,
    onOpenEvent: (Long) -> Unit,
) {
    val c = Neon.colors
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // A day's spending; a day with only money received shows that, as "+₹2,000", rather than ₹0.
    val dayTotals = remember(txns) {
        txns.groupBy { it.timestamp.toLocalDate() }.mapValues { (_, l) ->
            val spent = l.sumOf { it.spendPaise }.coerceAtLeast(0)
            val received = l.filter(MonthSummaryData::isMoneyIn).sumOf { it.amountPaise }
            if (spent == 0L && received > 0) "+" + formatRupees(received) else formatRupees(spent)
        }
    }
    // An event's payments fold into one row, on the day of its latest payment this month.
    val days = remember(txns, events) {
        val shownEvents = mutableSetOf<Long>()
        txns.mapNotNull { t ->
            val e = t.eventId?.let { events?.byId?.get(it) }
            when {
                e == null -> ListEntry.Payment(t)
                shownEvents.add(e.id) -> ListEntry.Folder(e, t.timestamp)
                else -> null
            }
        }.groupBy { it.at.toLocalDate() }.toList()
    }
    // Where each day's heading sits in the list (the summary card is item 0), for "jump to day".
    val dayIndex = remember(days) {
        var i = 1
        days.associate { (date, list) -> (date to i).also { i += 1 + list.size } }
    }
    val jumpTo: (LocalDate) -> Unit = { date -> dayIndex[date]?.let { scope.launch { listState.animateScrollToItem(it) } } }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = nav + GlassNavBarClearance)) {
        item(key = "summary", contentType = "summary") { header(jumpTo) }
        if (txns.isEmpty()) {
            item(key = "empty") { EmptyState("🌙", "A quiet month", "No payments recorded here.") }
        }
        days.forEach { (date, list) ->
            stickyHeader(key = "h$date", contentType = "day") {
                Row(
                    Modifier.fillMaxWidth().background(c.background).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatDayHeader(date).uppercase(), style = Eyebrow, color = c.textDim, modifier = Modifier.weight(1f))
                    val total = dayTotals[date].orEmpty()
                    Text(total, style = MaterialTheme.typography.labelLarge, color = if (total.startsWith("+")) c.positive else c.textDim)
                }
            }
            // Each day's payments sit together in one rounded card.
            itemsIndexed(list, key = { _, e -> e.key }, contentType = { _, e -> if (e is ListEntry.Folder) "event" else "payment" }) { i, entry ->
                val first = i == 0
                val last = i == list.lastIndex
                val shape = RoundedCornerShape(
                    topStart = if (first) 22.dp else 0.dp, topEnd = if (first) 22.dp else 0.dp,
                    bottomStart = if (last) 22.dp else 0.dp, bottomEnd = if (last) 22.dp else 0.dp,
                )
                Column(Modifier.animateItem().padding(horizontal = 16.dp).clip(shape).background(c.surface)) {
                    if (!first) Box(Modifier.padding(start = 72.dp, end = 16.dp).fillMaxWidth().height(1.dp).background(c.stroke))
                    when (entry) {
                        is ListEntry.Folder -> {
                            val (total, count) = eventInfo.totals[entry.event.id] ?: (0L to 0)
                            EventFolderRow(entry.event, total, count, onClick = { onOpenEvent(entry.event.id) }, containerColor = c.surface)
                        }
                        is ListEntry.Payment -> {
                            val txn = entry.txn
                            TransactionRow(
                                txn, categories,
                                onClick = { onOpenPayment(txn.id) },
                                onSwipe = if (selected == null && txn.isDebit && txn.flow == null) ({ onRetag(txn) }) else null,
                                selected = selected?.let { txn.id in it },
                                eventTag = txn.eventId?.let { eventInfo.byId[it] }?.let { "${it.emoji} ${it.name}" },
                                containerColor = c.surface,
                                horizontalPadding = 14.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the month's budget total leaves out, grouped by why, so the two totals add up. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeftOutSheet(
    leftOut: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onOpenPayment: (Long) -> Unit,
) {
    val c = Neon.colors
    val groups = listOf(
        Triple("Marked “not in budget”", "Still spending, just not counted against the budget: by you, or in an event you left out.", leftOut.filter { it.flow == null }),
        Triple("Credit card bills", "The card purchases were already counted when you made them.", leftOut.filter { it.flow == FlowKind.CARD_BILL }),
        Triple("Between your own accounts", "Money moved, nothing was spent.", leftOut.filter { it.flow == FlowKind.SELF }),
    ).filter { it.third.isNotEmpty() }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text("Not counted toward your budget", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(horizontal = 20.dp))
            }
            groups.forEach { (title, why, list) ->
                item(key = "h$title") {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title.uppercase(), style = Eyebrow, color = c.textDim, modifier = Modifier.weight(1f))
                            Text(formatRupeesWhole(list.sumOf { it.amountPaise }), style = MaterialTheme.typography.labelLarge, color = c.textDim)
                        }
                        Text(why, style = MaterialTheme.typography.bodySmall, color = c.textDim)
                    }
                }
                items(list, key = { it.id }) { t ->
                    // The same payment is also in the list behind the sheet: no shared-element transition from here.
                    CompositionLocalProvider(LocalSharedScope provides null) {
                        TransactionRow(t, categories, onClick = { onOpenPayment(t.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchMode(
    vm: PaymentsViewModel,
    categories: List<CategoryEntity>,
    query: String,
    onQuery: (String) -> Unit,
    onOpenPayment: (Long) -> Unit,
    onRetag: (TransactionEntity) -> Unit,
) {
    val c = Neon.colors
    val all by vm.all.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val q = query.trim().lowercase()
    // Filtered off the main thread, so typing stays smooth with thousands of payments.
    val results by produceState(emptyList<TransactionEntity>(), all, q) {
        value = if (q.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            all.filter { t ->
                listOfNotNull(t.payeeName, t.payeeVpa, t.note, t.category, t.institution).any { it.lowercase().contains(q) } ||
                    // "1200" should find ₹1,200, so match the plain number as well as the formatted one.
                    (t.amountPaise / 100).toString().contains(q) || formatRupees(t.amountPaise).contains(q)
            }
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(CircleShape)
                .background(c.surface)
                .border(1.dp, c.accent.copy(alpha = 0.5f), CircleShape)
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .focusRequester(focus),
            decorationBox = { inner ->
                if (query.isEmpty()) Text("Name, UPI ID, note, amount…", style = MaterialTheme.typography.titleLarge, color = c.textDim)
                inner()
            },
        )
        if (q.isNotEmpty() && results.isEmpty()) EmptyState("🔍", "No matches", "Try a shorter name or part of the UPI ID.")
        LazyColumn(Modifier.weight(1f).fillMaxWidth().imePadding(), contentPadding = PaddingValues(bottom = GlassNavBarClearance)) {
            items(results, key = { it.id }) { txn ->
                TransactionRow(txn, categories, onClick = { onOpenPayment(txn.id) }, onSwipe = if (txn.isDebit && txn.flow == null) ({ onRetag(txn) }) else null)
            }
        }
    }
}

@Composable
fun FilterPill(text: String, selected: Boolean, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val c = Neon.colors
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) c.text else c.textDim,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) color.copy(alpha = 0.22f) else c.surface)
            .border(1.dp, if (selected) color else c.stroke, CircleShape)
            .squishClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetagSheet(txn: TransactionEntity, categories: List<CategoryEntity>, onPick: (String) -> Unit) {
    val c = Neon.colors
    Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
        Text("Move to…", style = MaterialTheme.typography.headlineSmall, color = c.text)
        Text(
            "${payeeLabel(txn.payeeName, txn.payeeVpa)} · ${formatRupees(txn.amountPaise)}",
            style = MaterialTheme.typography.bodyMedium, color = c.textDim,
        )
        Spacer(Modifier.height(16.dp))
        CategoryGrid(categories, isSelected = { it.name == txn.category }) { onPick(it.name) }
        Spacer(Modifier.height(24.dp))
    }
}


/** Events by id, each one's total and payment count, and the ones offered in "Add to event". */
data class EventInfo(
    val byId: Map<Long, EventEntity> = emptyMap(),
    val totals: Map<Long, Pair<Long, Int>> = emptyMap(),
    val pickable: List<EventEntity> = emptyList(),
)

private sealed interface ListEntry {
    val at: Long
    val key: String

    data class Payment(val txn: TransactionEntity) : ListEntry {
        override val at get() = txn.timestamp
        override val key get() = "p${txn.id}"
    }

    data class Folder(val event: EventEntity, override val at: Long) : ListEntry {
        override val key get() = "e${event.id}"
    }
}

/** An event's payments as one row: "NSUT Fest · 3 payments", its total on the right. */
@Composable
private fun EventFolderRow(
    event: EventEntity, totalPaise: Long, count: Int, onClick: () -> Unit,
    modifier: Modifier = Modifier, containerColor: androidx.compose.ui.graphics.Color? = null,
) {
    val c = Neon.colors
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(containerColor ?: c.background)
            .squishClickable(pressedScale = 0.98f, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.accent.copy(alpha = 0.14f))
                .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) { Text(event.emoji, style = MaterialTheme.typography.titleLarge) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(event.name, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val live = event.source == EventSource.LIVE && event.endMillis == null
            Text(
                (if (live) "● Live · " else "Event · ") + plural(count, "payment") + (if (!event.countsTowardBudget) "  ·  ⊘ not in budget" else ""),
                style = MaterialTheme.typography.bodySmall, color = if (live) c.accentText else c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text("−" + formatRupees(totalPaise), style = MaterialTheme.typography.titleLarge, color = c.text)
    }
}
