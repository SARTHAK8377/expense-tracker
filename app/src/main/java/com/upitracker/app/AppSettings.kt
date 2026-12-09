package com.upitracker.app

import android.content.Context
import androidx.core.content.edit
import com.upitracker.app.events.PhoneCalendar
import com.upitracker.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small user preferences that the UI observes. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "") }.getOrDefault(ThemeMode.DARK),
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME, mode.name) }
        _themeMode.value = mode
    }

    private val _budgetStartDay = MutableStateFlow(prefs.getInt(KEY_START_DAY, 1))

    /** Day of the month a budget month starts on (1–28). */
    val budgetStartDay: StateFlow<Int> = _budgetStartDay

    fun setBudgetStartDay(day: Int) {
        val d = day.coerceIn(1, 28)
        prefs.edit { putInt(KEY_START_DAY, d) }
        _budgetStartDay.value = d
    }

    private val _appLock = MutableStateFlow(prefs.getBoolean(KEY_APP_LOCK, false))

    /** Ask for the phone's fingerprint, face or screen lock before showing the app. */
    val appLock: StateFlow<Boolean> = _appLock

    fun setAppLock(on: Boolean) {
        prefs.edit { putBoolean(KEY_APP_LOCK, on) }
        _appLock.value = on
    }

    private val _calendarOn = MutableStateFlow(prefs.getBoolean(KEY_CALENDAR, false))

    /** Events from the phone's calendar are used. */
    val calendarOn: StateFlow<Boolean> = _calendarOn

    fun setCalendarOn(on: Boolean) {
        prefs.edit { putBoolean(KEY_CALENDAR, on) }
        _calendarOn.value = on
    }

    /** Which kinds of calendar events are used: festivals and birthdays to start with, not your plans. */
    var calendarKinds: Set<PhoneCalendar.Kind>
        get() = prefs.getStringSet(KEY_CALENDAR_KINDS, null)
            ?.mapNotNull { runCatching { PhoneCalendar.Kind.valueOf(it) }.getOrNull() }?.toSet()
            ?: setOf(PhoneCalendar.Kind.HOLIDAYS, PhoneCalendar.Kind.BIRTHDAYS)
        set(value) = prefs.edit { putStringSet(KEY_CALENDAR_KINDS, value.map { it.name }.toSet()) }

    private val _homeBudgetOnly = MutableStateFlow(prefs.getBoolean(KEY_HOME_BUDGET_ONLY, false))

    /** Home shows only what counts toward the budget (the "Budget" side of its All | Budget pill). */
    val homeBudgetOnly: StateFlow<Boolean> = _homeBudgetOnly

    fun setHomeBudgetOnly(on: Boolean) {
        prefs.edit { putBoolean(KEY_HOME_BUDGET_ONLY, on) }
        _homeBudgetOnly.value = on
    }

    private val _paymentsBudgetOnly = MutableStateFlow(prefs.getBoolean(KEY_PAYMENTS_BUDGET_ONLY, false))

    /** Payments shows only what counts toward the budget (its own All | Budget pill, apart from Home's). */
    val paymentsBudgetOnly: StateFlow<Boolean> = _paymentsBudgetOnly

    fun setPaymentsBudgetOnly(on: Boolean) {
        prefs.edit { putBoolean(KEY_PAYMENTS_BUDGET_ONLY, on) }
        _paymentsBudgetOnly.value = on
    }

    /** One-off flags ("already alerted for Food at 80% in 2026-11"), so nothing is notified twice. */
    private val flags = context.getSharedPreferences("planning_flags", Context.MODE_PRIVATE)

    fun hasFlag(key: String): Boolean = flags.getBoolean(key, false)
    fun setFlag(key: String) = flags.edit { putBoolean(key, true) }

    /** Version of the AI prompt the stored AI guesses came from; see [ExpenseApp]. */
    var aiPromptVersion: Int
        get() = prefs.getInt(KEY_AI_PROMPT, 1)
        set(value) = prefs.edit { putInt(KEY_AI_PROMPT, value) }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_AI_PROMPT = "ai_prompt_version"
        const val KEY_START_DAY = "budget_start_day"
        const val KEY_APP_LOCK = "app_lock"
        const val KEY_CALENDAR = "calendar_on"
        const val KEY_CALENDAR_KINDS = "calendar_kinds"
        const val KEY_HOME_BUDGET_ONLY = "home_budget_only"
        const val KEY_PAYMENTS_BUDGET_ONLY = "payments_budget_only"
    }
}
