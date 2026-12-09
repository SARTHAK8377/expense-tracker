package com.upitracker.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import com.upitracker.app.ui.theme.Motion
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

data class NavItem(val route: String, val label: String, val icon: ImageVector, val badge: Int = 0)

/** Total height the floating bar takes, so screens can pad their last item clear of it. */
val GlassNavBarHeight = 64.dp
val GlassNavBarClearance = GlassNavBarHeight + 28.dp

/**
 * Floating pill navigation. The content behind it is blurred live (Android 12+; older phones
 * get a translucent tint). The selected tab grows into a lime capsule with its label.
 */
@Composable
fun GlassNavBar(items: List<NavItem>, selected: String?, hazeState: HazeState, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Neon.colors
    val style = HazeBlurStyle {
        blurRadius(28.dp)
        backgroundColor(c.background)
        colorEffects(listOf(HazeColorEffect.tint(c.glass)))
        noiseFactor(0.08f)
    }
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        // Each tab gets a fixed share of the bar (the selected one a bigger share), so five tabs
        // always fit, even with large system text.
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(24.dp, CircleShape, ambientColor = c.accent.copy(alpha = 0.15f), spotColor = c.accent.copy(alpha = 0.15f))
                .clip(CircleShape)
                .hazeBlur(HazeInput.Sources(hazeState), style)
                .border(1.dp, c.stroke, CircleShape)
                .height(GlassNavBarHeight)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val isSelected = item.route == selected
                val weight by animateFloatAsState(if (isSelected) 2.6f else 1f, Motion.snappy(), label = "navWeight")
                NavPill(item, isSelected, Modifier.weight(weight)) { onSelect(item.route) }
            }
        }
    }
}

@Composable
private fun NavPill(item: NavItem, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Neon.colors
    val bg by animateColorAsState(if (selected) c.accent else c.accent.copy(alpha = 0f), label = "navBg")
    val fg by animateColorAsState(if (selected) c.onAccent else c.textDim, label = "navFg")
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(bg)
                .squishClickable(onClick = onClick)
                .height(48.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(item.icon, contentDescription = item.label, tint = fg, modifier = Modifier.size(22.dp))
            AnimatedVisibility(selected, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Row {
                    Spacer(Modifier.width(8.dp))
                    Text(item.label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        if (item.badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(c.negative),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (item.badge > 9) "9+" else "${item.badge}",
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color.White,
                )
            }
        }
    }
}
