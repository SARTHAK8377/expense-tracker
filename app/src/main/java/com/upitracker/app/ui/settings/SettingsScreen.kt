package com.upitracker.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.upitracker.app.ui.components.NeonCard
import com.upitracker.app.ui.components.PeriodSwitch
import com.upitracker.app.ui.components.ScreenTitle
import com.upitracker.app.ui.components.SectionHeader
import com.upitracker.app.ui.components.colorFor
import com.upitracker.app.ui.components.screenPadding
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.ThemeMode
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.data.CategoryEntity
import android.net.Uri
import com.upitracker.app.data.RuleEntity
import com.upitracker.app.llm.AiCategorizeWorker
import com.upitracker.app.llm.DownloadableModel
import com.upitracker.app.llm.ModelState
import com.upitracker.app.ui.AppLock
import com.upitracker.app.ui.PermissionRows
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.formatShortDate
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.zone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsState(
    val categories: List<CategoryEntity> = emptyList(),
    val rules: List<RuleEntity> = emptyList(),
    val scanMessage: String? = null,
    val scanning: Boolean = false,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val repository = container.repository
    private val scan = MutableStateFlow<Pair<Boolean, String?>>(false to null)

    val state: StateFlow<SettingsState> =
        combine(repository.observeCategories(), repository.observeRules(), scan) { cats, rules, (scanning, msg) ->
            SettingsState(cats, rules, msg, scanning)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    fun rescan() = runScan("in the last 90 days") { container.inboxScanner.rescan(days = 90) }

    /** Scans bank SMS received from the start of [start] to the end of [end]. */
    fun scanRange(start: LocalDate, end: LocalDate) =
        runScan("from ${formatShortDate(start)} to ${formatShortDate(end)}") {
            container.inboxScanner.scanRange(start.startMillis(), end.plusDays(1).startMillis())
        }

    private fun runScan(span: String, block: suspend () -> Int) = viewModelScope.launch {
        if (scan.value.first) return@launch // already scanning: ignore the second tap
        scan.value = true to null
        val added = block()
        scan.value = false to when {
            !container.inboxScanner.hasPermission() -> "Allow SMS access first."
            added == 0 -> "No new payments $span. Payments already saved are skipped."
            else -> "Added $added payment${if (added == 1) "" else "s"} $span. Any it couldn't place are in To Review."
        }
    }

    val themeMode: StateFlow<ThemeMode> = container.settings.themeMode
    fun setTheme(mode: ThemeMode) = container.settings.setThemeMode(mode)

    // ---- On-device AI ----
    private val models = container.models
    val modelState: StateFlow<ModelState> = models.state
    val aiMessage = MutableStateFlow<String?>(null)

    // DownloadManager calls and deleting a 1.5 GB file go to another process or the disk: keep them
    // off the main thread (Settings polls the download every second).
    fun refreshModel() { viewModelScope.launch(Dispatchers.IO) { models.refresh() } }
    fun downloadModel(model: DownloadableModel) { aiMessage.value = null; viewModelScope.launch(Dispatchers.IO) { models.startDownload(model) } }
    fun importModel(uri: Uri) = viewModelScope.launch { aiMessage.value = null; models.importFrom(uri) }
    fun setAiEnabled(enabled: Boolean) { viewModelScope.launch(Dispatchers.IO) { models.setEnabled(enabled) } }
    fun deleteModel() { aiMessage.value = null; viewModelScope.launch(Dispatchers.IO) { models.delete() } }
    fun runAiNow() {
        AiCategorizeWorker.enqueue(container.context)
        aiMessage.value = "Sorting in the background. The first run loads the model, which can take a minute."
    }

    /** Payments the one-time auto-sort filed that you haven't changed since. */
    val autoSorted: StateFlow<Int> = repository.observeAutoSortedCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    fun undoAutoSort() {
        viewModelScope.launch {
            val n = repository.undoAutoSort()
            aiMessage.value = "$n payment${if (n == 1) "" else "s"} back in To Review."
        }
    }

    // ---- Privacy & your data ----
    val appLock: StateFlow<Boolean> = container.settings.appLock
    fun setAppLock(on: Boolean) = container.settings.setAppLock(on)

    val dataMessage = MutableStateFlow<String?>(null)
    fun exportCsv(uri: Uri) = viewModelScope.launch {
        dataMessage.value = runCatching { container.yourData.exportCsv(uri) }
            .fold({ n -> "Saved $n payment${if (n == 1) "" else "s"} to the file." }, { "Couldn't save the file: ${it.message}" })
    }
    fun deleteEverything() = viewModelScope.launch { container.yourData.deleteEverythingAndRestart() }

    fun addCategory(name: String, emoji: String) = viewModelScope.launch { repository.addCategory(name, emoji) }
    fun deleteCategory(name: String) = viewModelScope.launch { repository.deleteCategory(name) }
    fun deleteRule(key: String) = viewModelScope.launch { repository.deleteRule(key) }
}

@Composable
fun SettingsScreen() {
    val vm = appViewModel { SettingsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val theme by vm.themeMode.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    val n = Neon.colors

    LazyColumn(contentPadding = screenPadding(top = 4.dp)) {
        item { ScreenTitle("Settings", subtitle = "Make it yours") }

        item { SectionHeader("Look") }
        item {
            PeriodSwitch(
                options = ThemeMode.entries, selected = theme,
                label = { when (it) { ThemeMode.DARK -> "Midnight"; ThemeMode.LIGHT -> "Light"; ThemeMode.SYSTEM -> "Auto" } },
                onSelect = vm::setTheme,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        item { SectionHeader("Permissions") }
        item { NeonCard(Modifier.padding(horizontal = 20.dp)) { PermissionRows(onSmsGranted = { vm.rescan() }) } }

        item { SectionHeader("Phone calendar") }
        item { NeonCard(Modifier.padding(horizontal = 20.dp)) { PhoneCalendarSection() } }

        item { SectionHeader("Smart categorization · on-device AI") }
        item {
            val modelState by vm.modelState.collectAsStateWithLifecycle()
            val aiMessage by vm.aiMessage.collectAsStateWithLifecycle()
            val autoSorted by vm.autoSorted.collectAsStateWithLifecycle()
            NeonCard(Modifier.padding(horizontal = 20.dp)) {
                SmartCategorizationSection(
                    state = modelState,
                    message = aiMessage,
                    onRefresh = vm::refreshModel,
                    onDownload = { vm.downloadModel(it) },
                    onImport = { vm.importModel(it) },
                    onEnabledChange = vm::setAiEnabled,
                    onRunNow = vm::runAiNow,
                    onDelete = { vm.deleteModel() },
                    autoSorted = autoSorted,
                    onUndoAutoSort = vm::undoAutoSort,
                )
            }
        }

        item { SectionHeader("Past payments") }
        item {
            NeonCard(Modifier.padding(horizontal = 20.dp)) {
                Column {
                    Text(
                        "Find and categorize past payments from bank SMS still on this phone. " +
                            "Ones already saved are skipped, and no notifications are sent for old ones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = n.textDim,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                        FilledTonalButton(onClick = { vm.rescan() }, enabled = !state.scanning) { Text("Last 90 days") }
                        OutlinedButton(onClick = { pickingDates = true }, enabled = !state.scanning) { Text("Pick dates", maxLines = 1) }
                    }
                    (if (state.scanning) "Scanning…" else state.scanMessage)?.let {
                        Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = n.accentText)
                    }
                }
            }
        }

        item { SectionHeader("Categories", action = "+ Add", onAction = { adding = true }) }
        item {
            NeonCard(Modifier.padding(horizontal = 20.dp), padding = 8.dp) {
                Column {
                    state.categories.forEach { c ->
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(colorFor(c.name)))
                            Text("${c.emoji}  ${c.name}", Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp), color = n.text)
                            if (!c.isDefault) {
                                IconButton(onClick = { vm.deleteCategory(c.name) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete ${c.name}", tint = n.textDim)
                                }
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader("Remembered payees") }
        item {
            NeonCard(Modifier.padding(horizontal = 20.dp), padding = if (state.rules.isEmpty()) 18.dp else 8.dp) {
                if (state.rules.isEmpty()) {
                    Text(
                        "None yet. Turn on \"Remember payee\" when tagging and they show up here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = n.textDim,
                    )
                } else {
                    Column {
                        state.rules.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(r.label, color = n.text, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "→ ${r.category}" + if (r.learned) "  ·  learned from you" else "",
                                        style = MaterialTheme.typography.bodySmall, color = n.textDim,
                                    )
                                }
                                IconButton(onClick = { vm.deleteRule(r.payeeKey) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Forget ${r.label}", tint = n.textDim)
                                }
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader("Privacy & your data") }
        item { NeonCard(Modifier.padding(horizontal = 20.dp)) { PrivacySection(vm) } }

        item {
            val context = LocalContext.current
            val version = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            }
            Text(
                "🔒 Everything stays on this phone. The internet is used only to download the optional AI model.\n\nVersion $version",
                style = MaterialTheme.typography.bodySmall,
                color = n.textDim,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
            )
        }
    }

    if (adding) AddCategoryDialog(onDismiss = { adding = false }) { name, emoji ->
        vm.addCategory(name, emoji)
        adding = false
    }
    if (pickingDates) DateRangeDialog(onDismiss = { pickingDates = false }) { start, end ->
        vm.scanRange(start, end)
        pickingDates = false
    }
}

/** App lock, a spreadsheet copy of your payments, and wiping everything. */
@Composable
private fun PrivacySection(vm: SettingsViewModel) {
    val n = Neon.colors
    val context = LocalContext.current
    val appLock by vm.appLock.collectAsStateWithLifecycle()
    val message by vm.dataMessage.collectAsStateWithLifecycle()
    var needsScreenLock by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(vm::exportCsv)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("App lock", style = MaterialTheme.typography.titleSmall, color = n.text)
                Text(
                    "Ask for your fingerprint, face or phone screen lock when you open the app.",
                    style = MaterialTheme.typography.bodySmall, color = n.textDim,
                )
            }
            Switch(
                checked = appLock,
                onCheckedChange = { want ->
                    val activity = with(AppLock) { context.fragmentActivity() } ?: return@Switch
                    if (!AppLock.available(context)) {
                        needsScreenLock = true
                    } else {
                        // Turning it on or off both need the phone's unlock, so someone holding your
                        // unlocked phone can't quietly switch it off.
                        AppLock.prompt(activity, if (want) "Turn on app lock" else "Turn off app lock") { ok -> if (ok) vm.setAppLock(want) }
                    }
                },
            )
        }
        OutlinedButton(
            onClick = { exporter.launch("expenses-${LocalDate.now(zone)}.csv") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Export payments to a spreadsheet (CSV)") }
        TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete all my data", color = n.negative)
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = n.accentText) }
    }

    if (needsScreenLock) {
        AlertDialog(
            onDismissRequest = { needsScreenLock = false },
            title = { Text("Set a screen lock first") },
            text = {
                Text(
                    "Your phone has no PIN, pattern or password yet. Add one (and a fingerprint, if your phone has a " +
                        "sensor), then come back and turn on the app lock.",
                )
            },
            confirmButton = { TextButton(onClick = { needsScreenLock = false; AppLock.openLockSettings(context) }) { Text("Open settings") } },
            dismissButton = { TextButton(onClick = { needsScreenLock = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all your data?") },
            text = {
                Text(
                    "Every payment, budget, goal, category, remembered payee and setting in this app is deleted for good, " +
                        "and the app starts again from its welcome screen. Your bank SMS stay on the phone, and the AI " +
                        "model stays downloaded.\n\nExport a spreadsheet first if you want a copy.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteEverything() }) { Text("Delete everything", color = Neon.colors.negative) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Material date range picker limited to today and earlier. A single tapped day scans just that day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeDialog(onDismiss: () -> Unit, onConfirm: (LocalDate, LocalDate) -> Unit) {
    val today = LocalDate.now(zone)
    // The picker works in UTC-midnight millis.
    val todayUtc = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

    val state = rememberDateRangePickerState(
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val start = state.selectedStartDateMillis ?: return@TextButton
                    onConfirm(start.utcDate(), (state.selectedEndDateMillis ?: start).utcDate())
                },
            ) { Text("Scan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(
            state = state,
            title = { Text("Scan bank SMS between", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AddCategoryDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New category") },
        text = {
            Row {
                OutlinedTextField(
                    emoji, { emoji = it.take(4) }, label = { Text("Emoji") }, singleLine = true,
                    modifier = Modifier.width(88.dp),
                )
                OutlinedTextField(
                    name, { name = it.take(30) }, label = { Text("Name") }, singleLine = true,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name, emoji) }, enabled = name.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
