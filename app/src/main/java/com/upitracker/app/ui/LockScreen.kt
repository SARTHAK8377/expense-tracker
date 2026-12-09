package com.upitracker.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.upitracker.app.ui.budget.PrimaryPill
import com.upitracker.app.ui.theme.Neon

/** Covers the whole app while it's locked; the phone's own unlock prompt opens straight away. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val c = Neon.colors
    LaunchedEffect(Unit) { onUnlock() }
    Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text("🔒", fontSize = 44.sp)
            }
            Text("Expense Tracker is locked", style = MaterialTheme.typography.headlineSmall, color = c.text)
            Text(
                "Unlock with your fingerprint, face or phone screen lock.",
                style = MaterialTheme.typography.bodyMedium, color = c.textDim, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 40.dp),
            )
            PrimaryPill("Unlock", modifier = Modifier.padding(top = 8.dp), onClick = onUnlock)
        }
    }
}
