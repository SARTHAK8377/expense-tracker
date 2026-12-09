package com.upitracker.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics

/**
 * Daily spending bars you can scrub with a finger: the bar under your finger lights up and a
 * label follows it with that day's total, with a haptic tick per day. Bars grow in on first show.
 */
@Composable
fun PulseChart(
    values: List<Long>,
    defaultIndex: Int,
    labelFor: (Int) -> String,
    modifier: Modifier = Modifier,
    barColor: androidx.compose.ui.graphics.Color = Neon.colors.accent,
) {
    val c = Neon.colors
    val haptics = rememberHaptics()
    var selected by remember(values.size) { mutableIntStateOf(defaultIndex.coerceIn(0, (values.size - 1).coerceAtLeast(0))) }
    var scrubbing by remember { mutableStateOf(false) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(700)) }

    LaunchedEffect(scrubbing) { if (!scrubbing) selected = defaultIndex.coerceIn(0, (values.size - 1).coerceAtLeast(0)) }

    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(28.dp)) {
            if (values.isNotEmpty()) {
                val slot = maxWidth / values.size
                val labelWidth = 150.dp
                val x = (slot * selected + slot / 2 - labelWidth / 2).coerceIn(0.dp, maxWidth - labelWidth)
                Box(
                    Modifier
                        .offset(x = x)
                        .width(labelWidth)
                        .clip(RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${labelFor(selected)} · ${shortRupees(values.getOrElse(selected) { 0 })}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (scrubbing) barColor else c.textDim,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .padding(top = 6.dp)
                .pointerInput(values.size) {
                    fun pick(x: Float) {
                        val i = (x / (size.width / values.size.coerceAtLeast(1))).toInt().coerceIn(0, values.size - 1)
                        if (i != selected) { selected = i; haptics.tick() }
                    }
                    detectTapGestures(onPress = { pick(it.x); scrubbing = true; tryAwaitRelease(); scrubbing = false })
                }
                .pointerInput(values.size) {
                    fun pick(x: Float) {
                        val i = (x / (size.width / values.size.coerceAtLeast(1))).toInt().coerceIn(0, values.size - 1)
                        if (i != selected) { selected = i; haptics.tick() }
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { scrubbing = true; pick(it.x) },
                        onDragEnd = { scrubbing = false },
                        onDragCancel = { scrubbing = false },
                    ) { change, _ -> change.consume(); pick(change.position.x) }
                },
        ) {
            if (values.isEmpty()) return@Canvas
            val max = values.max().coerceAtLeast(1L).toFloat()
            val slot = size.width / values.size
            val barW = slot * 0.58f
            values.forEachIndexed { i, v ->
                val x = i * slot + (slot - barW) / 2
                val full = if (v == 0L) 3.dp.toPx() else (v / max) * size.height
                val h = full * grow.value
                val isSel = i == selected
                val brush = when {
                    v == 0L -> Brush.verticalGradient(listOf(c.stroke, c.stroke))
                    isSel -> Brush.verticalGradient(listOf(barColor, barColor.copy(alpha = 0.6f)))
                    else -> Brush.verticalGradient(listOf(barColor.copy(alpha = 0.8f), barColor.copy(alpha = 0.35f)))
                }
                drawRoundRect(brush, Offset(x, size.height - h), Size(barW, h), CornerRadius(barW / 2, barW / 2))
                if (isSel && v > 0) {
                    // Soft glow under the selected bar.
                    drawCircle(barColor.copy(alpha = 0.25f), radius = barW * 1.4f, center = Offset(x + barW / 2, size.height - h))
                }
            }
        }
    }
}
