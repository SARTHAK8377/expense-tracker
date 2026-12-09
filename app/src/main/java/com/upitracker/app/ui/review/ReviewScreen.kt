package com.upitracker.app.ui.review

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.categorize.Categories
import com.upitracker.app.categorize.PayeeKind
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.work.WorkInfo
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.ReviewNote
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.TransactionRepository
import com.upitracker.app.llm.AutoSortWorker
import com.upitracker.app.ui.components.CategoryGrid
import com.upitracker.app.ui.components.GlassIconButton
import com.upitracker.app.ui.components.GlassNavBarClearance
import com.upitracker.app.ui.components.MerchantAvatar
import com.upitracker.app.ui.components.ScreenTitle
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.formatDayAndTime
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Motion
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.abs

data class ReviewState(
    val items: List<TransactionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    /** Swipe-right category per payment id. */
    val suggestions: Map<Long, Suggestion?> = emptyMap(),
)

/** Where a card's swipe-right category came from, so the card can say so. */
data class Suggestion(val category: String, val why: String)

class ReviewViewModel(container: AppContainer) : ViewModel() {
    private val repository = container.repository
    private val notifier = container.notifier
    private val fallback = MutableStateFlow<List<String>>(emptyList())
    private val fromHistory = MutableStateFlow<(Long) -> String?>({ null })

    val state: StateFlow<ReviewState> =
        combine(repository.observeReview(), repository.observeCategories(), fromHistory, fallback) { items, cats, history, f ->
            ReviewState(items, cats, items.associate { it.id to suggestionFor(it, history, f) })
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewState())

    /**
     * For people your own history is the better guide (the model can't know a driver from a
     * friend); for shops the model's reading of the name comes first.
     */
    private fun suggestionFor(t: TransactionEntity, history: (Long) -> String?, fallback: List<String>): Suggestion? {
        val ai = t.aiSuggestion?.let { Suggestion(it, "🤖 AI suggests") }
        if (t.payeeKind == PayeeKind.PERSON.name) {
            val past = history(t.amountPaise)?.let { Suggestion(it, "You usually pick") }
            return past ?: ai ?: fallback.firstOrNull()?.let { Suggestion(it, "Most used") }
        }
        // A shop (or a payee we can't tell): "Personal Transfers" is never the right swipe for it.
        return ai ?: fallback.firstOrNull { it != Categories.PERSONAL }?.let { Suggestion(it, "Most used") }
    }

    init {
        viewModelScope.launch {
            fallback.value = repository.suggestedCategories(System.currentTimeMillis())
            fromHistory.value = repository.suggestFromHistory()
        }
    }

    suspend fun tag(id: Long, category: String, always: Boolean): TransactionRepository.UndoToken? {
        val note = repository.get(id)?.note
        return repository.tagWithUndo(id, category, note, always).also {
            notifier.cancel(id)
            fromHistory.value = repository.suggestFromHistory() // each tag sharpens the next suggestion
        }
    }

    fun undo(token: TransactionRepository.UndoToken) = viewModelScope.launch { repository.undo(token) }

    fun addNote(id: Long, note: String) = viewModelScope.launch { repository.addNote(id, note) }

    fun tagMany(ids: Set<Long>, category: String) = viewModelScope.launch {
        repository.tagMany(ids.toList(), category)
        ids.forEach(notifier::cancel)
    }

    // ---- One-time auto-sort ----
    private val context = container.context
    private val settings = container.settings
    private val models = container.models

    val autoSort: StateFlow<WorkInfo?> = AutoSortWorker.observe(context).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun modelReady(): Boolean = models.isReadyCached() // called while drawing: no disk work
    fun startAutoSort() = AutoSortWorker.start(context)
    fun undoAutoSort() = viewModelScope.launch { repository.undoAutoSort() }

    /** True the first time a finished run is seen, so its summary shows once. */
    fun firstTimeSeen(runId: String): Boolean = !settings.hasFlag("autosort-seen:$runId").also { settings.setFlag("autosort-seen:$runId") }
}

/**
 * To Review as a deck of cards. Drag the top card onto a category tile, or tap a tile. Swipe right
 * for your most-used category, left to look at it later. Undo is always one tap away.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen() {
    val vm = appViewModel { ReviewViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Neon.colors
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val snackbar = remember { SnackbarHostState() }

    // "Later" moves a card to the back of the deck for this visit.
    val skipped = remember { mutableStateListOf<Long>() }
    val deck = remember(state.items, skipped.toList()) {
        state.items.sortedBy { t -> skipped.indexOf(t.id).let { if (it < 0) -1 else it } }
    }
    val top = deck.firstOrNull()

    val tileBounds = remember { mutableStateMapOf<String, Rect>() }
    var hovered by remember { mutableStateOf<String?>(null) }
    var cardCenter by remember { mutableStateOf(Offset.Zero) }
    val offset = remember(top?.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var rememberPayee by remember(top?.id) { mutableStateOf(false) }
    var noteFor by remember { mutableStateOf<TransactionEntity?>(null) }
    var bulk by remember { mutableStateOf(false) }
    var askAutoSort by rememberSaveable { mutableStateOf(false) }
    val autoSort by vm.autoSort.collectAsStateWithLifecycle()

    fun commit(txn: TransactionEntity, category: String) {
        haptics.confirm()
        scope.launch {
            val token = vm.tag(txn.id, category, rememberPayee)
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("${payeeLabel(txn.payeeName, txn.payeeVpa)} → $category", actionLabel = "Undo", withDismissAction = false)
            if (result == SnackbarResult.ActionPerformed && token != null) vm.undo(token)
        }
    }

    fun flyToTile(txn: TransactionEntity, category: String) {
        val target = tileBounds[category]?.center ?: return commit(txn, category)
        scope.launch {
            offset.animateTo(target - cardCenter, tween(260))
            commit(txn, category)
        }
    }

    // Read through derivedStateOf so a drag doesn't recompose the whole screen every frame.
    val atRest by remember(offset) { derivedStateOf { offset.value == Offset.Zero } }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = statusTop).verticalScroll(rememberScrollState(), enabled = hovered == null && atRest)) {
            val progress = autoSort?.takeIf { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            val subtitle = when {
                progress != null -> progress.progress.getInt(AutoSortWorker.KEY_DONE, 0).let { done ->
                    val total = progress.progress.getInt(AutoSortWorker.KEY_TOTAL, deck.size)
                    if (done == 0) "Auto-sorting… loading the AI" else "Auto-sorting $done of $total…"
                }
                deck.isEmpty() -> "All sorted"
                else -> "${deck.size} left"
            }
            ScreenTitle("To Review", subtitle = subtitle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (deck.size > 1 && progress == null) GlassIconButton(Icons.Outlined.AutoAwesome, "Auto-sort all waiting payments", onClick = { askAutoSort = true })
                    if (deck.size > 1) GlassIconButton(Icons.Outlined.Checklist, "Tag several at once", onClick = { bulk = true })
                }
            }

            if (top == null) {
                AllCaughtUp()
                return@Column
            }

            BoxWithConstraints(Modifier.fillMaxWidth().height(300.dp).padding(horizontal = 24.dp, vertical = 8.dp)) {
                val threshold = with(density) { maxWidth.toPx() * 0.28f }
                val flyX = with(density) { maxWidth.toPx() * 1.4f }
                deck.take(3).withIndex().reversed().forEach { (i, txn) ->
                    key(txn.id) {
                        val depth by animateFloatAsState(i.toFloat(), Motion.bouncy(), label = "depth")
                        val isTop = i == 0
                        ReviewCard(
                            txn = txn,
                            suggested = state.suggestions[txn.id],
                            dragX = { if (isTop) offset.value.x else 0f },
                            threshold = threshold,
                            rememberPayee = isTop && rememberPayee,
                            onToggleRemember = { rememberPayee = !rememberPayee; haptics.toggle() },
                            onNote = { noteFor = txn },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val o = if (isTop) offset.value else Offset.Zero
                                    translationX = o.x
                                    translationY = o.y + depth * 18.dp.toPx()
                                    rotationZ = if (isTop) o.x / 22f else 0f
                                    val shrink = if (isTop && hovered != null) 0.55f else 1f
                                    scaleX = (1f - depth * 0.06f) * shrink
                                    scaleY = scaleX
                                    alpha = 1f - depth * 0.25f
                                }
                                .then(
                                    if (!isTop) Modifier
                                    else Modifier
                                        .onGloballyPositioned { if (offset.value == Offset.Zero) cardCenter = it.boundsInRoot().center }
                                        .pointerInput(txn.id) {
                                            detectDragGestures(
                                                onDrag = { change, drag ->
                                                    change.consume()
                                                    scope.launch { offset.snapTo(offset.value + drag) }
                                                    val now = tileBounds.entries.firstOrNull { it.value.contains(cardCenter + offset.value) }?.key
                                                    if (now != hovered) { hovered = now; if (now != null) haptics.tick() }
                                                },
                                                onDragEnd = {
                                                    val dropOn = hovered
                                                    hovered = null
                                                    val x = offset.value.x
                                                    val suggestion = state.suggestions[txn.id]
                                                    when {
                                                        dropOn != null -> flyToTile(txn, dropOn)
                                                        x > threshold && suggestion != null -> scope.launch {
                                                            offset.animateTo(Offset(flyX, offset.value.y), tween(220))
                                                            commit(txn, suggestion.category)
                                                        }
                                                        x < -threshold -> scope.launch {
                                                            haptics.reject()
                                                            offset.animateTo(Offset(-flyX, offset.value.y), tween(220))
                                                            skipped.remove(txn.id)
                                                            skipped.add(txn.id)
                                                            // With one card left the deck doesn't change, so bring it back.
                                                            offset.snapTo(Offset.Zero)
                                                        }
                                                        else -> scope.launch { offset.animateTo(Offset.Zero, Motion.bouncy()) }
                                                    }
                                                },
                                                onDragCancel = { hovered = null; scope.launch { offset.animateTo(Offset.Zero, Motion.bouncy()) } },
                                            )
                                        },
                                ),
                        )
                    }
                }
            }

            Text(
                "← later   ·   drag onto a category   ·   ${state.suggestions[top.id]?.category ?: "tap a tile"} →",
                style = MaterialTheme.typography.labelMedium, color = c.textDim,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )

            CategoryGrid(
                state.categories,
                isSelected = { hovered == it.name },
                modifier = Modifier.padding(horizontal = 20.dp),
                tileModifier = { cat -> Modifier.onGloballyPositioned { tileBounds[cat.name] = it.boundsInRoot() } },
            ) { flyToTile(top, it.name) }
            Spacer(Modifier.height(navBottom + GlassNavBarClearance))
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = navBottom + GlassNavBarClearance - 8.dp, start = 16.dp, end = 16.dp),
        ) { data ->
            Snackbar(data, containerColor = c.surfaceHigh, contentColor = c.text, actionColor = c.accentText, shape = RoundedCornerShape(20.dp))
        }
    }

    noteFor?.let { txn ->
        var text by remember(txn.id) { mutableStateOf(txn.note.orEmpty()) }
        AlertDialog(
            onDismissRequest = { noteFor = null },
            containerColor = c.surface,
            title = { Text("What was it for?") },
            text = { OutlinedTextField(text, { text = it.take(80) }, singleLine = true, placeholder = { Text("e.g. chai with friends") }) },
            confirmButton = { TextButton(onClick = { vm.addNote(txn.id, text); noteFor = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { noteFor = null }) { Text("Cancel") } },
        )
    }

    if (bulk) {
        val chosen = remember { mutableStateListOf<Long>() }
        ModalBottomSheet(onDismissRequest = { bulk = false }, containerColor = c.surface) {
            Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
                Text("Tag several at once", style = MaterialTheme.typography.headlineSmall, color = c.text)
                Text("Tick payments, then pick a category.", style = MaterialTheme.typography.bodySmall, color = c.textDim)
                LazyColumn(Modifier.fillMaxWidth().height(260.dp).padding(vertical = 8.dp)) {
                    items(deck, key = { it.id }) { t ->
                        Row(
                            Modifier.fillMaxWidth().squishClickable(pressedScale = 0.98f) { if (t.id in chosen) chosen.remove(t.id) else chosen.add(t.id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = t.id in chosen, onCheckedChange = { if (it) chosen.add(t.id) else chosen.remove(t.id) })
                            Text(payeeLabel(t.payeeName, t.payeeVpa), style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
                            Text(formatRupees(t.amountPaise), style = MaterialTheme.typography.titleSmall, color = c.text)
                        }
                    }
                }
                CategoryGrid(state.categories, isSelected = { false }) { cat ->
                    if (chosen.isNotEmpty()) {
                        haptics.confirm()
                        vm.tagMany(chosen.toSet(), cat.name)
                        bulk = false
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (askAutoSort) {
        AutoSortDialog(count = deck.size, modelReady = vm.modelReady(), onDismiss = { askAutoSort = false }) {
            askAutoSort = false
            vm.startAutoSort()
        }
    }

    // Once a run finishes: a summary, with Undo. Shown once per run.
    LaunchedEffect(autoSort?.id, autoSort?.state) {
        val run = autoSort ?: return@LaunchedEffect
        if (run.state != WorkInfo.State.SUCCEEDED || !vm.firstTimeSeen(run.id.toString())) return@LaunchedEffect
        val out = run.outputData
        val sorted = out.getInt(AutoSortWorker.KEY_SORTED, 0)
        val unusual = out.getInt(AutoSortWorker.KEY_UNUSUAL, 0)
        val unsure = out.getInt(AutoSortWorker.KEY_UNSURE, 0)
        val left = listOfNotNull("$unusual unusual".takeIf { unusual > 0 }, "$unsure not sure".takeIf { unsure > 0 }).joinToString(", ")
        val text = "Sorted $sorted" + if (unusual + unsure > 0) " · ${unusual + unsure} left for you ($left)" else ""
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(text, actionLabel = if (sorted > 0) "Undo" else null, withDismissAction = sorted == 0, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) vm.undoAutoSort()
    }

    LaunchedEffect(deck.isEmpty()) { if (deck.isEmpty()) skipped.clear() }
}

/** The warning before auto-sort: what it will and won't file. Works with or without the AI model. */
@Composable
private fun AutoSortDialog(count: Int, modelReady: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val c = Neon.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("Auto-sort $count payments?") },
        text = {
            Text(
                "This looks at the $count payments waiting right now. It only files the ones it can be sure about:\n" +
                    "• people and shops you've sorted before, the way you sorted them\n" +
                    (if (modelReady) "• shops the AI can place\n" else "") +
                    "\nEveryone else stays here for you, along with big or unusual payments. It only runs this once: " +
                    "new payments still come to To Review. You can undo it afterwards." +
                    (if (modelReady) "" else "\n\nWith the optional AI model (Settings › Smart categorization) it can also place shops it hasn't seen."),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Sort $count payments") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReviewCard(
    txn: TransactionEntity,
    suggested: Suggestion?,
    /** Read only while drawing, so a drag repaints the card instead of rebuilding it every frame. */
    dragX: () -> Float,
    threshold: Float,
    rememberPayee: Boolean,
    onToggleRemember: () -> Unit,
    onNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Neon.colors
    val shape = RoundedCornerShape(32.dp)
    fun right() = (dragX() / threshold).coerceIn(0f, 1f)
    fun left() = (-dragX() / threshold).coerceIn(0f, 1f)
    // The stamps only appear and disappear at a threshold, so these change a few times per drag.
    val showRight by remember(threshold) { derivedStateOf { right() > 0.05f } }
    val showLeft by remember(threshold) { derivedStateOf { left() > 0.05f } }
    val isPerson = txn.payeeKind == PayeeKind.PERSON.name
    Box(
        modifier
            .shadow(20.dp, shape, ambientColor = c.accent.copy(alpha = 0.12f), spotColor = c.accent.copy(alpha = 0.12f))
            .clip(shape)
            .background(c.surfaceHigh)
            .border(1.dp, c.stroke, shape)
            .drawBehind {
                val r = right()
                val l = left()
                if (r > 0f) drawRect(c.accent.copy(alpha = 0.12f * r))
                if (l > 0f) drawRect(c.negative.copy(alpha = 0.10f * l))
            }
            .padding(22.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MerchantAvatar(txn.payeeName, txn.payeeVpa, txn.category, 56.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(if (isPerson) "PAID A PERSON" else "UNKNOWN PAYEE", style = Eyebrow, color = c.textDim)
                    Text(payeeLabel(txn.payeeName, txn.payeeVpa), style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 2)
                }
            }
            when (txn.reviewNote) {
                ReviewNote.UNUSUAL -> "⚠️ Auto-sort left this for you: unusual amount"
                ReviewNote.UNSURE -> "🤔 Auto-sort wasn't sure about this one"
                else -> null
            }?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = c.textDim, modifier = Modifier.padding(top = 10.dp)) }
            suggested?.let { s ->
                val color = colorFor(s.category)
                Text(
                    "${s.why}  ${s.category}  →",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.text,
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.18f))
                        .border(1.dp, color.copy(alpha = 0.6f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(formatRupees(txn.amountPaise), style = MaterialTheme.typography.displayMedium, color = c.text)
            Text(
                listOfNotNull(formatDayAndTime(txn.timestamp), txn.institution).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = c.textDim,
            )
            txn.payeeVpa?.takeIf { txn.payeeName != null }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textDim) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(if (txn.note.isNullOrBlank()) "✏️ Add note" else "“${txn.note}”", active = !txn.note.isNullOrBlank(), onClick = onNote)
                if (txn.payeeName != null || txn.payeeVpa != null) {
                    Chip(if (rememberPayee) "✓ Remember payee" else "Remember payee", active = rememberPayee, onClick = onToggleRemember)
                }
            }
        }
        // Stamps that fade in as you drag.
        if (suggested != null && showRight) {
            Stamp("✓ ${suggested.category}", colorFor(suggested.category), Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = right(); rotationZ = 12f })
        }
        if (showLeft) {
            Stamp("LATER", c.negative, Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = left(); rotationZ = -12f })
        }
    }
}

@Composable
private fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    val c = Neon.colors
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (active) c.onAccent else c.text,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) c.accent else c.surface)
            .border(1.dp, if (active) c.accent else c.stroke, CircleShape)
            .squishClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun Stamp(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        modifier = modifier
            .border(2.dp, color, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Celebration when the deck is empty: a lime check that pops in with rings rippling out. */
@Composable
private fun AllCaughtUp() {
    val c = Neon.colors
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, Motion.bouncy()) }
    val rings = rememberInfiniteTransition(label = "rings")
    val phase by rings.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Column(Modifier.fillMaxWidth().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(200.dp).drawBehind {
                for (k in 0..2) {
                    val p = (phase + k / 3f) % 1f
                    drawCircle(c.accent.copy(alpha = 0.35f * (1 - p)), radius = size.minDimension / 4 + p * size.minDimension / 3, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(96.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = (1 - pop.value) * -90f }
                    .clip(CircleShape).background(c.accent),
                contentAlignment = Alignment.Center,
            ) { Text("✓", fontSize = 48.sp, color = c.onAccent) }
        }
        Text("All sorted", style = MaterialTheme.typography.headlineMedium, color = c.text)
        Text(
            "New payments to people land here.\nIt takes a swipe to sort each one.",
            style = MaterialTheme.typography.bodyMedium, color = c.textDim,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
