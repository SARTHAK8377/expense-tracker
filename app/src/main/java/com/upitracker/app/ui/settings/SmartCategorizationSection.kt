package com.upitracker.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.upitracker.app.llm.DownloadableModel
import com.upitracker.app.llm.ModelManager
import com.upitracker.app.llm.ModelState
import kotlinx.coroutines.delay

private fun mb(bytes: Long) = "${bytes / 1_000_000} MB"

/** Settings > Smart categorization: get, switch on/off, run, or delete the on-device model. */
@Composable
fun SmartCategorizationSection(
    state: ModelState,
    message: String?,
    onRefresh: () -> Unit,
    onDownload: (DownloadableModel) -> Unit,
    onImport: (android.net.Uri) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onDelete: () -> Unit,
    autoSorted: Int,
    onUndoAutoSort: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImport) }
    var confirmDownload by remember { mutableStateOf<DownloadableModel?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }

    // DownloadManager has no callback into the app; poll while a download is running.
    LaunchedEffect(state is ModelState.Downloading) {
        while (state is ModelState.Downloading) {
            delay(1_000)
            onRefresh()
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "An AI model that runs on this phone suggests a category for shops the app doesn't know " +
                "(\"SRI BALAJI AGENCIES\") and for notes like \"for Diwali diyas\". It only suggests: " +
                "you confirm each one in To Review with a swipe. Nothing leaves your phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (state) {
            ModelState.None, is ModelState.Failed -> {
                if (state is ModelState.Failed) {
                    Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                val small = ModelManager.QWEN3_0_6B
                val large = ModelManager.QWEN_2_5_1_5B
                Button(onClick = { confirmDownload = small }, modifier = Modifier.fillMaxWidth()) {
                    Text("Download ${small.name} (${mb(small.sizeBytes)}) · recommended")
                }
                OutlinedButton(onClick = { confirmDownload = large }, modifier = Modifier.fillMaxWidth()) {
                    Text("Larger and slower: ${large.name} (${mb(large.sizeBytes)})")
                }
                TextButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Import a .litertlm model file")
                }
            }

            is ModelState.Downloading -> {
                Text("Downloading… ${mb(state.downloaded)} of ${mb(state.total)}", style = MaterialTheme.typography.bodyMedium)
                if (state.total > 0) {
                    LinearProgressIndicator(
                        progress = { (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Text(
                    "Keeps going if you close the app. Progress is also in your notifications.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onDelete) { Text("Cancel download") }
            }

            ModelState.Verifying -> {
                Text("Checking the download is genuine…", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            is ModelState.Importing -> {
                Text(
                    "Copying model… ${mb(state.copied)}" + if (state.total > 0) " of ${mb(state.total)}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            is ModelState.Ready -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${state.name} installed", style = MaterialTheme.typography.titleSmall)
                        Text(mb(state.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.enabled, onCheckedChange = onEnabledChange)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = onRunNow, enabled = state.enabled) { Text("Sort To Review now") }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", maxLines = 1) }
                }
                // Already have the big one: offer the smaller, quicker model.
                if (!state.name.contains("qwen3", ignoreCase = true)) {
                    val small = ModelManager.QWEN3_0_6B
                    TextButton(onClick = { confirmDownload = small }) {
                        Text("Switch to the smaller, faster ${small.name} (${mb(small.sizeBytes)})")
                    }
                }
                Text(
                    "Lots waiting? Tap ✨ on the To Review screen to auto-sort them all at once from your past choices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (autoSorted > 0) {
            OutlinedButton(onClick = { confirmUndo = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Undo auto-sort ($autoSorted payment${if (autoSorted == 1) "" else "s"})")
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }

    if (confirmUndo) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Undo auto-sort?") },
            text = { Text("The $autoSorted payments auto-sort filed go back to To Review. Ones you changed yourself since stay as they are.") },
            confirmButton = { TextButton(onClick = { confirmUndo = false; onUndoAutoSort() }) { Text("Undo") } },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Cancel") } },
        )
    }

    confirmDownload?.let { model ->
        AlertDialog(
            onDismissRequest = { confirmDownload = null },
            title = { Text("Download ${mb(model.sizeBytes)}?") },
            text = {
                Text(
                    "${model.name} from Hugging Face (Apache 2.0 licence). Use Wi-Fi if your data pack is small. " +
                        (if (state is ModelState.Ready) "It replaces the model you have now. " else "") +
                        "Your payments are never uploaded; this is the only thing the app uses the internet for.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmDownload = null; onDownload(model) }) { Text("Download") } },
            dismissButton = { TextButton(onClick = { confirmDownload = null }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete the AI model?") },
            text = { Text("Frees up the space. Categories it already picked stay as they are.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
