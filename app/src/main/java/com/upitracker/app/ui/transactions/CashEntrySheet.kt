package com.upitracker.app.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.CategoryEntity
import com.upitracker.app.ui.budget.AmountField
import com.upitracker.app.ui.budget.PrimaryPill
import com.upitracker.app.ui.budget.rupeesToPaise
import com.upitracker.app.ui.components.CategoryGrid
import com.upitracker.app.ui.zone
import com.upitracker.app.ui.theme.Eyebrow
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.squishClickable
import java.time.LocalDate

/** A payment with no SMS: cash, or anything you want to log by hand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashEntrySheet(
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onAdd: (amountPaise: Long, label: String, category: String, note: String?, date: LocalDate) -> Unit,
) {
    val c = Neon.colors
    // Saveable, so what you typed survives rotation or a dark-mode switch.
    var amount by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var daysAgo by rememberSaveable { mutableStateOf(0L) }
    var added by remember { mutableStateOf(false) } // a quick double tap adds it once
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Add a cash payment", style = MaterialTheme.typography.headlineSmall, color = c.text)
            AmountField(amount, { amount = it }, Modifier.fillMaxWidth().padding(top = 14.dp), MaterialTheme.typography.headlineLarge)
            BasicTextField(
                value = label, onValueChange = { label = it.take(40) }, singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = c.text), cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(18.dp)).background(c.surfaceHigh)
                    .border(1.dp, c.stroke, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
                decorationBox = { inner -> Box { if (label.isEmpty()) Text("Paid to / for (e.g. auto, sabzi)", style = MaterialTheme.typography.titleMedium, color = c.textDim); inner() } },
            )
            Text("WHEN", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0L to "Today", 1L to "Yesterday", 2L to "2 days ago").forEach { (d, text) ->
                    val selected = daysAgo == d
                    Text(
                        text, style = MaterialTheme.typography.labelLarge, color = if (selected) c.onAccent else c.text,
                        modifier = Modifier.clip(CircleShape).background(if (selected) c.accent else c.surfaceHigh).squishClickable { daysAgo = d }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            Text("CATEGORY", style = Eyebrow, color = c.textDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            CategoryGrid(categories, isSelected = { it.name == category }) { category = it.name }
            Row(Modifier.padding(top = 24.dp, bottom = 24.dp)) {
                PrimaryPill("Add payment", enabled = rupeesToPaise(amount) > 0) {
                    if (added) return@PrimaryPill
                    added = true
                    onAdd(rupeesToPaise(amount), label, category ?: Categories.MISC, null, LocalDate.now(zone).minusDays(daysAgo))
                }
            }
        }
    }
}
