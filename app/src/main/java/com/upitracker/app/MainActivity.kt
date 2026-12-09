package com.upitracker.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.upitracker.app.ui.AppLock
import com.upitracker.app.ui.AppRoot
import com.upitracker.app.ui.LockScreen
import com.upitracker.app.ui.ROUTE_BUDGET
import com.upitracker.app.ui.ROUTE_REVIEW
import com.upitracker.app.ui.theme.ExpenseTheme
import com.upitracker.app.ui.theme.resolveDark

// FragmentActivity (still a ComponentActivity) because the phone's unlock prompt needs one.
class MainActivity : FragmentActivity() {

    /** Screen to jump to, set when opened from a tag notification. */
    private var openRoute by mutableStateOf<String?>(null)

    /** App lock is on and the app hasn't been unlocked since it was last opened. */
    private var locked by mutableStateOf(false)
    private var stoppedAt = 0L

    private val container get() = (application as ExpenseApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only on a fresh start: after rotation the old intent would jump back to that screen again.
        if (savedInstanceState == null) handle(intent)
        locked = savedInstanceState?.getBoolean(KEY_LOCKED) ?: container.settings.appLock.value
        setContent {
            val mode by container.settings.themeMode.collectAsStateWithLifecycle()
            val lockOn by container.settings.appLock.collectAsStateWithLifecycle()
            val dark = resolveDark(mode)
            // Match status/navigation bar icons to the app's own theme, not the phone's.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                // The floating glass bar draws its own background; no system scrim behind gesture nav.
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                onDispose {}
            }
            // With the lock on, the recent-apps screen shows a blank card instead of your payments.
            LaunchedEffect(lockOn) { if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!lockOn) }
            ExpenseTheme(dark = dark) {
                if (locked) LockScreen(onUnlock = ::unlock)
                else AppRoot(container, openRoute, onRouteOpened = { openRoute = null })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Back after a while away: lock again. A short trip (a file picker, a permission screen,
        // the unlock prompt itself) doesn't count.
        if (stoppedAt != 0L && container.settings.appLock.value && SystemClock.elapsedRealtime() - stoppedAt > GRACE_MS) {
            locked = true
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCKED, locked)
    }

    private fun unlock() {
        // The phone's screen lock was removed since: there's nothing left to check against, and
        // the alternative is a locked-out app. Turn the lock off.
        if (!AppLock.available(this)) {
            container.settings.setAppLock(false)
            locked = false
            return
        }
        AppLock.prompt(this, "Unlock Expense Tracker") { ok -> if (ok) locked = false }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN)) {
            OPEN_REVIEW -> openRoute = ROUTE_REVIEW
            OPEN_BUDGET -> openRoute = ROUTE_BUDGET
        }
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_REVIEW = "review"
        const val OPEN_BUDGET = "budget"
        private const val KEY_LOCKED = "locked"
        private const val GRACE_MS = 30_000L
    }
}
