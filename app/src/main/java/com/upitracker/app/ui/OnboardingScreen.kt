package com.upitracker.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.theme.CategoryPalette
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Motion
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private data class IntroPage(val eyebrow: String, val title: String, val body: String, val art: @Composable () -> Unit)

private val pages = listOf(
    IntroPage("Expense Tracker", "Every rupee,\nsorted.", "Paytm, GPay, PhonePe or any app: your bank texts you for every payment. This app reads those texts on your phone and sorts them for you.") { OrbitArt() },
    IntroPage("To Review", "Sort with\none swipe.", "Paid a friend? Drag their card onto a category. Tell it once and it remembers next time.") { CardsArt() },
    IntroPage("Private", "Stays on\nyour phone.", "No account, no uploads. Your payments never leave this device.") { ShieldArt() },
)

@Composable
fun OnboardingScreen(onSmsGranted: () -> Unit, onDone: () -> Unit) {
    val c = Neon.colors
    val pager = rememberPagerState { pages.size + 1 }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.size

    Box(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        HorizontalPager(pager, Modifier.fillMaxSize().padding(bottom = 96.dp)) { page ->
            if (page < pages.size) {
                val p = pages[page]
                Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { p.art() }
                    Text(p.eyebrow.uppercase(), style = Eyebrow, color = c.accentText)
                    Text(p.title, style = MaterialTheme.typography.displayMedium, color = c.text, modifier = Modifier.padding(top = 8.dp))
                    Text(p.body, style = MaterialTheme.typography.bodyLarge, color = c.textDim, modifier = Modifier.padding(top = 14.dp, bottom = 24.dp))
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                    Spacer(Modifier.height(32.dp))
                    Text("ALMOST THERE", style = Eyebrow, color = c.accentText)
                    Text("Let it read\nyour bank texts", style = MaterialTheme.typography.displaySmall, color = c.text, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
                    NeonCard { PermissionRows(onSmsGranted = onSmsGranted) }
                }
            }
        }

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                repeat(pages.size + 1) { i ->
                    val w by animateDpAsState(if (i == pager.currentPage) 28.dp else 8.dp, Motion.bouncy(), label = "dot")
                    Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(if (i == pager.currentPage) c.accent else c.surfaceHigh))
                }
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.accent)
                    .squishClickable {
                        if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    }
                    .padding(horizontal = 28.dp, vertical = 16.dp),
            ) {
                AnimatedContent(targetState = last, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "cta") { isLast ->
                    Text(if (isLast) "Let's go  →" else "Next  →", style = MaterialTheme.typography.titleMedium, color = c.onAccent)
                }
            }
        }
        if (!last) {
            Text(
                "Skip", style = MaterialTheme.typography.labelLarge, color = c.textDim,
                modifier = Modifier.align(Alignment.TopEnd).padding(20.dp).squishClickable {
                    scope.launch { pager.animateScrollToPage(pages.size) }
                },
            )
        }
    }
}

/** Category-coloured planets orbiting a glowing lime core. */
@Composable
private fun OrbitArt() {
    val c = Neon.colors
    val spin = rememberInfiniteTransition(label = "orbit")
    val t by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "t")
    Canvas(Modifier.size(280.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.45f), c.accent.copy(alpha = 0f)), center, size.minDimension / 2.2f))
        drawCircle(c.accent, size.minDimension * 0.11f, center)
        listOf(0.22f, 0.32f, 0.42f).forEach { r -> drawCircle(c.stroke, size.minDimension * r, center, style = Stroke(1.dp.toPx())) }
        CategoryPalette.take(7).forEachIndexed { i, color ->
            val ring = 0.22f + (i % 3) * 0.10f
            val speed = 1f + (i % 3) * 0.45f
            val a = Math.toRadians((t * speed + i * 51.0)).toFloat()
            val p = Offset(center.x + cos(a) * size.minDimension * ring, center.y + sin(a) * size.minDimension * ring)
            drawCircle(color.copy(alpha = 0.3f), size.minDimension * 0.05f, p)
            drawCircle(color, size.minDimension * 0.03f, p)
        }
    }
}

/** A small deck of payment cards fanning gently. */
@Composable
private fun CardsArt() {
    val c = Neon.colors
    val sway = rememberInfiniteTransition(label = "sway")
    val a by sway.animateFloat(-6f, 6f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "a")
    Canvas(Modifier.size(260.dp)) {
        val w = size.width * 0.62f
        val h = size.height * 0.4f
        val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
        listOf(CategoryPalette[3] to -2f, CategoryPalette[2] to -1f, CategoryPalette[0] to 0f).forEach { (color, k) ->
            rotate(a * (k + 1.5f) + k * 8f, pivot = Offset(size.width / 2, size.height * 0.8f)) {
                drawRoundRect(c.surfaceHigh, tl, Size(w, h), CornerRadius(28.dp.toPx()))
                drawRoundRect(c.stroke, tl, Size(w, h), CornerRadius(28.dp.toPx()), style = Stroke(1.dp.toPx()))
                drawCircle(color, 18.dp.toPx(), Offset(tl.x + 36.dp.toPx(), tl.y + 36.dp.toPx()))
                drawRoundRect(c.textDim.copy(alpha = 0.5f), Offset(tl.x + 64.dp.toPx(), tl.y + 26.dp.toPx()), Size(w * 0.4f, 8.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawRoundRect(c.text, Offset(tl.x + 24.dp.toPx(), tl.y + h - 44.dp.toPx()), Size(w * 0.45f, 18.dp.toPx()), CornerRadius(6.dp.toPx()))
            }
        }
    }
}

/** A lock in a lime orb with rings rippling out. */
@Composable
private fun ShieldArt() {
    val c = Neon.colors
    val rings = rememberInfiniteTransition(label = "rings")
    val phase by rings.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "p")
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(260.dp)) {
            for (k in 0..2) {
                val p = (phase + k / 3f) % 1f
                drawCircle(c.accent.copy(alpha = 0.4f * (1 - p)), size.minDimension * (0.2f + p * 0.3f), style = Stroke(2.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(c.accent, c.accent.copy(alpha = 0.7f))), size.minDimension * 0.18f)
        }
        Text("🔒", fontSize = 44.sp)
    }
}
