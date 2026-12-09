package com.upitracker.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.upitracker.app.AppContainer
import com.upitracker.app.ExpenseApp
import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.TransactionRepository
import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.isDebit
import com.upitracker.app.ui.formatRupees
import com.upitracker.app.ui.formatTime
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.theme.CategoryPalette
import com.upitracker.app.ui.theme.Display
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as ExpenseApp).container
    return viewModel { create(container) }
}

@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String, crossinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as ExpenseApp).container
    return viewModel(key = key) { create(container) }
}

fun emojiFor(category: String, categories: List<CategoryEntity>): String = when (category) {
    Categories.MONEY_IN -> "💰"
    else -> categories.firstOrNull { it.name == category }?.emoji ?: "🏷️"
}

fun colorFor(category: String): Color {
    if (category == Categories.MONEY_IN) return Color(0xFF3DDC97)
    val index = Categories.defaults.indexOfFirst { it.name == category }
    return if (index >= 0) CategoryPalette[index % CategoryPalette.size]
    else CategoryPalette[Math.floorMod(category.hashCode(), CategoryPalette.size - 1)] // abs(Int.MIN_VALUE) stays negative
}

/** "₹950", "₹9.2k", "₹1.4L": for bubbles and chart labels. */
fun shortRupees(paise: Long): String {
    val rupees = paise / 100.0
    // Locale.US: Western digits and a "." decimal on every phone. The cut-offs sit where rounding
    // would otherwise print "₹1000" or "₹100k".
    return when {
        rupees >= 99_950 -> String.format(Locale.US, "₹%.1fL", rupees / 1_00_000).replace(".0L", "L")
        rupees >= 999.5 -> String.format(Locale.US, "₹%.1fk", rupees / 1_000).replace(".0k", "k")
        else -> "₹${rupees.roundToInt()}"
    }
}

/** List padding that clears the status bar at the top and the floating nav bar at the bottom. */
@Composable
fun screenPadding(top: Dp = 12.dp, bottom: Dp = GlassNavBarClearance): PaddingValues {
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(top = status + top, bottom = nav + bottom)
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            subtitle?.let { Text(it.uppercase(), style = Eyebrow, color = Neon.colors.textDim) }
            Text(title, style = MaterialTheme.typography.headlineLarge, color = Neon.colors.text)
        }
        trailing()
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), style = Eyebrow, color = Neon.colors.textDim, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = Neon.colors.accentText, modifier = Modifier.squishClickable(onClick = onAction))
        }
    }
}

/** The app's card: soft surface, hairline border, light catching the top edge. */
@Composable
fun NeonCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable () -> Unit) {
    val c = Neon.colors
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .clip(shape)
            .background(c.surface)
            .border(1.dp, Brush.verticalGradient(listOf(c.stroke.copy(alpha = c.stroke.alpha * 2.2f), c.stroke)), shape)
            .padding(padding),
    ) { content() }
}

@Composable
fun GlassIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(c.surface)
            .border(1.dp, c.stroke, CircleShape)
            .squishClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = c.text, modifier = Modifier.size(20.dp)) }
}

/** Gradient monogram in the category's colour: "RK" for Ramesh Kumar, "SW" for Swiggy. */
@Composable
fun MerchantAvatar(name: String?, vpa: String?, category: String, size: Dp, modifier: Modifier = Modifier) {
    val color = colorFor(category)
    val label = payeeLabel(name, vpa)
    val initials = label.split(' ', '.', '@').filter { it.firstOrNull()?.isLetterOrDigit() == true }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f).compositeOverDark()))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials,
            fontFamily = Display,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.36f).let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Sp) },
            color = Color(0xFF0B0D10),
        )
    }
}

private fun Color.compositeOverDark(): Color = Color(
    red = red * alpha + 0.04f * (1 - alpha),
    green = green * alpha + 0.05f * (1 - alpha),
    blue = blue * alpha + 0.06f * (1 - alpha),
)

/**
 * A payment. Shares its container with the detail screen (container transform) and its avatar
 * flies across. Swipe sideways to jump straight to re-tagging.
 */
@Composable
fun TransactionRow(
    txn: TransactionEntity,
    categories: List<CategoryEntity>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSwipe: (() -> Unit)? = null,
    /** In select mode: whether it's ticked (a tick replaces the avatar). Null outside select mode. */
    selected: Boolean? = null,
    /** "🎪 NSUT Fest" when it's in an event and that's worth saying. */
    eventTag: String? = null,
    /** The row's fill: the page by default, or the card it sits in (Payments' day cards). */
    containerColor: Color? = null,
    /** Side padding inside the row; less when it already sits inside a padded card. */
    horizontalPadding: Dp = 20.dp,
) {
    val c = Neon.colors
    val row: @Composable (Modifier) -> Unit = { m ->
        Row(
            m
                .fillMaxWidth()
                .sharedContainer("txn-${txn.id}")
                .clip(RoundedCornerShape(20.dp))
                .background(containerColor ?: c.background)
                .squishClickable(pressedScale = 0.98f, onClick = onClick)
                .padding(horizontal = horizontalPadding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected != null) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (selected) c.accent else c.surfaceHigh)
                        .border(1.dp, if (selected) c.accent else c.stroke, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = c.onAccent, modifier = Modifier.size(22.dp)) }
            } else {
                MerchantAvatar(txn.payeeName, txn.payeeVpa, txn.category, 44.dp, Modifier.sharedPiece("avatar-${txn.id}"))
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(
                    payeeLabel(txn.payeeName, txn.payeeVpa),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val ai = if (txn.categorySource == TransactionRepository.AI || txn.categorySource == TransactionRepository.AUTO) "🤖 " else ""
                val sub = listOfNotNull(
                    flowLabel(txn.flow) ?: "$ai${emojiFor(txn.category, categories)} ${txn.category}",
                    eventTag,
                    "⊘ not in budget".takeIf { txn.excludeFromBudget && txn.isDebit && txn.flow == null },
                    txn.note?.let { "“$it”" } ?: formatTime(txn.timestamp),
                ).joinToString("  ·  ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Card bills and own transfers are dimmed: they're shown, but not spending.
            val moved = txn.flow == FlowKind.CARD_BILL || txn.flow == FlowKind.SELF
            Text(
                (if (txn.isDebit) "−" else "+") + formatRupees(txn.amountPaise),
                style = MaterialTheme.typography.titleLarge,
                color = when {
                    moved -> c.textDim
                    txn.isDebit -> c.text
                    else -> c.positive
                },
            )
        }
    }
    if (onSwipe == null) row(modifier) else SwipeToAct(onSwipe, modifier) { row(Modifier) }
}

/** Short label for money that isn't spending, or null for an ordinary payment. */
fun flowLabel(flow: String?): String? = when (flow) {
    FlowKind.CARD_BILL -> "💳 Card bill · not spending"
    FlowKind.SELF -> "↔️ Own transfer · not spending"
    FlowKind.REFUND -> "↩️ Refund"
    else -> null
}

/** Drag sideways past a threshold to trigger [onTrigger]; the row springs back either way. */
@Composable
fun SwipeToAct(
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.Sell,
    content: @Composable () -> Unit,
) {
    val c = Neon.colors
    val density = LocalDensity.current
    val threshold = with(density) { 96.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val armed = remember { booleanArrayOf(false) }

    Box(modifier) {
        val progress = (abs(offset.value) / threshold).coerceIn(0f, 1f)
        Row(
            Modifier
                .matchParentSize()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(20.dp))
                .drawBehind { drawRect(c.accent.copy(alpha = 0.12f + 0.6f * progress)) }
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (offset.value >= 0) Arrangement.Start else Arrangement.End,
        ) {
            Icon(
                icon, contentDescription = null,
                tint = if (progress >= 1f) c.onAccent else c.accentText,
                modifier = Modifier.graphicsLayer { scaleX = 0.7f + 0.4f * progress; scaleY = scaleX },
            )
        }
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(offset.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        scope.launch { offset.snapTo(offset.value + delta * if (abs(offset.value) > threshold) 0.35f else 1f) }
                        val past = abs(offset.value) >= threshold
                        if (past != armed[0]) {
                            armed[0] = past
                            haptics.tick()
                        }
                    },
                    onDragStopped = {
                        if (abs(offset.value) >= threshold) {
                            haptics.confirm()
                            onTrigger()
                        }
                        armed[0] = false
                        offset.animateTo(0f, com.upitracker.app.ui.theme.Motion.bouncy())
                    },
                ),
        ) { content() }
    }
}

@Composable
fun EmptyState(emoji: String, title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, style = MaterialTheme.typography.displaySmall)
        Text(title, style = MaterialTheme.typography.titleLarge, color = Neon.colors.text, modifier = Modifier.padding(top = 12.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = Neon.colors.textDim,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Tile-sized names for the long default categories. */
fun shortLabel(category: String): String = when (category) {
    "Bills & Recharge" -> "Bills"
    "Entertainment" -> "Fun"
    "Investments" -> "Invest"
    "Personal Transfers" -> "People"
    Categories.MISC -> "Other"
    else -> category
}

/** Four tiles per row at a fixed width, so a lone tile on the last row doesn't stretch. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CategoryGrid(
    categories: List<CategoryEntity>,
    isSelected: (CategoryEntity) -> Boolean,
    modifier: Modifier = Modifier,
    tileModifier: (CategoryEntity) -> Modifier = { Modifier },
    onPick: (CategoryEntity) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 10.dp
        // Round down: fractional pixels would otherwise push the 4th tile onto the next row.
        val width = (((maxWidth - gap * 3) / 4).value - 1f).dp
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            categories.forEach { cat ->
                CategoryTile(cat, isSelected(cat), tileModifier(cat).width(width)) { onPick(cat) }
            }
        }
    }
}

/** Square emoji tile used to pick a category; glows in the category colour when selected or hovered. */
@Composable
fun CategoryTile(category: CategoryEntity, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Neon.colors
    val color = colorFor(category.name)
    val scale = androidx.compose.animation.core.animateFloatAsState(if (selected) 1.06f else 1f, com.upitracker.app.ui.theme.Motion.bouncy(), label = "tile")
    Column(
        modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) color.copy(alpha = 0.22f) else c.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) color else c.stroke, RoundedCornerShape(22.dp))
            .squishClickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(category.emoji, style = MaterialTheme.typography.headlineSmall)
        Text(
            shortLabel(category.name),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) c.text else c.textDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
