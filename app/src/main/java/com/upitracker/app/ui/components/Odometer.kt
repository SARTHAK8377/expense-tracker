package com.upitracker.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

/**
 * Text that rolls digit by digit like a mechanical counter when it changes ("₹4,120" → "₹42,380").
 * Digits are keyed by their position from the right, so units roll into units.
 */
@Composable
fun Odometer(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { index, char ->
            key(text.length - index) {
                AnimatedContent(
                    targetState = char,
                    transitionSpec = {
                        val up = targetState.isDigit() && initialState.isDigit() && targetState > initialState
                        val duration = 280 + (text.length - index) * 25
                        (slideInVertically(tween(duration)) { if (up) it else -it } + fadeIn(tween(duration)))
                            .togetherWith(slideOutVertically(tween(duration)) { if (up) -it else it } + fadeOut(tween(duration)))
                            .using(SizeTransform(clip = true))
                    },
                    label = "odometerDigit",
                ) { c ->
                    Text(c.toString(), style = style, color = color)
                }
            }
        }
    }
}
