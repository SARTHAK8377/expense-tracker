package com.upitracker.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.upitracker.app.ui.theme.Body
import com.upitracker.app.ui.theme.Display
import com.upitracker.app.ui.theme.Motion
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class Bubble(val category: String, val emoji: String, val paise: Long, val color: Color)

private data class Placed(val bubble: Bubble, val x: Float, val y: Float, val r: Float)

/**
 * Spending by category as glowing circles, area proportional to amount, packed around the centre.
 * They drift gently, pop in one after another, and each one expands into its category screen.
 */
@Composable
fun CategoryBubbles(bubbles: List<Bubble>, onClick: (String) -> Unit, modifier: Modifier = Modifier, height: Dp = 280.dp) {
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val placed = remember(bubbles, w, h) { pack(bubbles, w, h) }
        val drift = rememberInfiniteTransition(label = "drift")
        val t by drift.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart), label = "t")

        placed.forEachIndexed { i, p ->
            key(p.bubble.category) {
                val pop = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    delay(70L * i)
                    pop.animateTo(1f, Motion.bouncy())
                }
                val size = (p.r * 2).dp
                Box(
                    Modifier
                        .offset((p.x - p.r).dp, (p.y - p.r).dp)
                        .size(size)
                        .graphicsLayer {
                            // Each bubble bobs on its own phase; read in the layer so it never recomposes.
                            translationY = sin(t + i * 1.7f) * 4.dp.toPx()
                            translationX = cos(t * 0.8f + i) * 2.dp.toPx()
                            scaleX = pop.value
                            scaleY = pop.value
                        }
                        .sharedContainer("cat-${p.bubble.category}")
                        .drawBehind {
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(p.bubble.color.copy(alpha = 0.35f), Color.Transparent),
                                    center = center, radius = this.size.minDimension * 0.75f,
                                ),
                                radius = this.size.minDimension * 0.75f,
                            )
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(p.bubble.color, p.bubble.color.copy(alpha = 0.55f)),
                                    center = Offset(this.size.width * 0.35f, this.size.height * 0.3f),
                                    radius = this.size.minDimension,
                                ),
                            )
                        }
                        .squishClickable(pressedScale = 0.9f) { onClick(p.bubble.category) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(p.bubble.emoji, fontSize = (p.r * 0.42f).coerceIn(14f, 30f).sp)
                        if (p.r >= 34) {
                            Text(
                                shortRupees(p.bubble.paise),
                                fontFamily = Display, fontWeight = FontWeight.Bold,
                                fontSize = (p.r * 0.28f).coerceIn(11f, 18f).sp, color = Color(0xFF0B0D10),
                            )
                        }
                        if (p.r >= 50) {
                            Text(
                                p.bubble.category, fontFamily = Body, fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp, color = Color(0xCC0B0D10), maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Greedy spiral packing: biggest first at the centre, each next one at the closest free spot. */
private fun pack(bubbles: List<Bubble>, w: Float, h: Float): List<Placed> {
    if (bubbles.isEmpty()) return emptyList()
    val sorted = bubbles.sortedByDescending { it.paise }
    val max = sorted.first().paise.toFloat().coerceAtLeast(1f)
    var scale = minOf(w, h) * 0.3f
    repeat(8) {
        val placed = mutableListOf<Placed>()
        var fits = true
        for (b in sorted) {
            val r = (scale * sqrt(b.paise / max)).coerceAtLeast(24f)
            val spot = findSpot(placed, r, w, h)
            if (spot == null) { fits = false; break }
            placed += Placed(b, spot.first, spot.second, r)
        }
        if (fits) return placed
        scale *= 0.88f
    }
    return emptyList()
}

private fun findSpot(placed: List<Placed>, r: Float, w: Float, h: Float): Pair<Float, Float>? {
    val cx = w / 2
    val cy = h / 2
    if (placed.isEmpty()) return cx to cy
    var dist = 0f
    while (dist < maxOf(w, h)) {
        val steps = 36
        for (s in 0 until steps) {
            // Start each ring at a different angle so bubbles fan out instead of stacking on one side.
            val a = (s * 2 * PI / steps + dist * 0.05).toFloat()
            val x = cx + cos(a) * dist * 1.25f // the area is wider than tall: stretch sideways
            val y = cy + sin(a) * dist
            if (x - r < 0 || x + r > w || y - r < 0 || y + r > h) continue
            if (placed.all { hypot(it.x - x, it.y - y) >= it.r + r + 6f }) return x to y
        }
        dist += 4f
    }
    return null
}
