package com.upitracker.app.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.upitracker.app.AppContainer
import com.upitracker.app.events.PhoneCalendar
import com.upitracker.app.events.PhoneCalendar.Kind
import com.upitracker.app.ui.components.appViewModel
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.theme.rememberHaptics
import com.upitracker.app.ui.theme.squishClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the calendar has of one kind: whether there's any, and the next one coming up. */
data class KindInfo(val found: Boolean, val next: String?)

class PhoneCalendarViewModel(private val container: AppContainer) : ViewModel() {
    private val settings = container.settings
    private val calendar = container.events.calendar

    val on: StateFlow<Boolean> = settings.calendarOn
    val kinds = MutableStateFlow(settings.calendarKinds)
    val info = MutableStateFlow<Map<Kind, KindInfo>>(emptyMap())
    val denied = MutableStateFlow(false)

    fun load() = viewModelScope.launch {
        if (!calendar.hasPermission()) return@launch
        info.value = withContext(Dispatchers.IO) {
            val calendars = calendar.calendars()
            // A year back and a year ahead: enough to know whether there are any, and the next one.
            val now = System.currentTimeMillis()
            val year = 400 * 24 * 3600 * 1000L
            val all = calendar.eventsOf(Kind.entries.toSet(), now - year, now + year, calendars).orEmpty()
            Kind.entries.associateWith { kind ->
                val ofKind = all.filter { it.second == kind }.map { it.first }
                KindInfo(
                    found = ofKind.isNotEmpty(),
                    next = ofKind.filter { it.end > now }.minByOrNull { it.begin }
                        ?.let { "${PhoneCalendar.cleanTitle(it.title)} · ${dateOf(it)}" },
                )
            }
        }
    }

    /** Turning on needs the permission first; [granted] is its answer. */
    fun turnOn(granted: Boolean) {
        denied.value = !granted
        if (!granted) return
        settings.setCalendarOn(true)
        load()
        sync()
    }

    fun turnOff() {
        settings.setCalendarOn(false)
        sync() // drops the calendar's events; your own stay
    }

    fun set(kind: Kind, use: Boolean) {
        val next = if (use) kinds.value + kind else kinds.value - kind
        kinds.value = next
        settings.calendarKinds = next
        sync()
    }

    private fun sync() = viewModelScope.launch { runCatching { container.events.sync() } }

    private companion object {
        val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        /** All-day events are stored at UTC midnight: read their date in UTC, others in local time. */
        fun dateOf(o: PhoneCalendar.Occurrence): String =
            Instant.ofEpochMilli(o.begin).atZone(if (o.allDay) ZoneOffset.UTC else ZoneId.systemDefault()).format(SHORT)
    }
}

private data class KindRowText(val emoji: String, val title: String, val about: String, val missing: String)

private val KIND_TEXT = mapOf(
    Kind.HOLIDAYS to KindRowText(
        "🪔", "Festivals & holidays", "Diwali, Holi, Eid and the rest",
        "No holiday calendar on this phone. Add “Holidays in India” in Google Calendar.",
    ),
    Kind.BIRTHDAYS to KindRowText(
        "🎂", "Birthdays", "From your contacts",
        "No birthdays in your calendar. You can add your own in Events → Yearly dates.",
    ),
    Kind.PLANS to KindRowText(
        "📅", "Your plans", "Dinners, trips, anything you put in your calendar",
        "No plans in your calendar yet.",
    ),
)

/**
 * Birthdays and festivals from the phone's calendar, by kind: one switch each, no calendar
 * names or accounts. Read only, and nothing leaves the phone.
 */
@Composable
fun PhoneCalendarSection() {
    val vm = appViewModel { PhoneCalendarViewModel(it) }
    val on by vm.on.collectAsStateWithLifecycle()
    val kinds by vm.kinds.collectAsStateWithLifecycle()
    val info by vm.info.collectAsStateWithLifecycle()
    val denied by vm.denied.collectAsStateWithLifecycle()
    val c = Neon.colors
    val haptics = rememberHaptics()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.turnOn(it) }

    LaunchedEffect(on) { if (on) vm.load() }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Use my calendar", style = MaterialTheme.typography.titleSmall, color = c.text)
                Text("Read only. Nothing leaves your phone.", style = MaterialTheme.typography.bodySmall, color = c.textDim)
            }
            Switch(checked = on, onCheckedChange = { want ->
                haptics.toggle()
                if (want) ask.launch(Manifest.permission.READ_CALENDAR) else vm.turnOff()
            })
        }
        if (denied && !on) {
            Text(
                "Calendar access wasn't allowed. If Android no longer asks, allow it in App info → Permissions → Calendar.",
                style = MaterialTheme.typography.bodySmall, color = c.negative, modifier = Modifier.padding(top = 8.dp),
            )
        }
        AnimatedVisibility(visible = on) {
            Column(Modifier.padding(top = 14.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.stroke))
                Kind.entries.forEach { kind ->
                    KindRow(kind, kind in kinds, info[kind], onChange = { haptics.toggle(); vm.set(kind, it) })
                }
            }
        }
    }
}

@Composable
private fun KindRow(kind: Kind, checked: Boolean, info: KindInfo?, onChange: (Boolean) -> Unit) {
    val c = Neon.colors
    val text = KIND_TEXT.getValue(kind)
    val found = info?.found != false // until it loads, don't claim there's nothing
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp))
            .squishClickable(pressedScale = 0.98f, enabled = found) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceHigh).alpha(if (found) 1f else 0.5f),
            contentAlignment = Alignment.Center,
        ) { Text(text.emoji, style = MaterialTheme.typography.titleMedium) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(text.title, style = MaterialTheme.typography.titleSmall, color = if (found) c.text else c.textDim)
            val sub = when {
                !found -> text.missing
                checked && info?.next != null -> "Next: ${info.next}"
                else -> text.about
            }
            Text(
                sub, style = MaterialTheme.typography.bodySmall,
                color = if (checked && found && info?.next != null) c.accentText else c.textDim,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(checked = checked && found, onCheckedChange = onChange, enabled = found)
    }
}
