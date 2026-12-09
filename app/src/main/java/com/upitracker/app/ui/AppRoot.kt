package com.upitracker.app.ui

import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DonutLarge
import com.upitracker.app.ui.budget.BudgetScreen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.upitracker.app.ui.events.EventScreen
import com.upitracker.app.ui.transactions.PaymentsTableScreen
import com.upitracker.app.ui.events.EventsScreen
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.upitracker.app.AppContainer
import com.upitracker.app.ui.category.CategoryScreen
import com.upitracker.app.ui.components.GlassNavBar
import com.upitracker.app.ui.components.LocalNavAnimScope
import com.upitracker.app.ui.components.LocalSharedScope
import com.upitracker.app.ui.components.NavItem
import com.upitracker.app.ui.detail.PaymentDetailScreen
import com.upitracker.app.ui.home.HomeScreen
import com.upitracker.app.ui.review.ReviewScreen
import com.upitracker.app.ui.settings.SettingsScreen
import com.upitracker.app.ui.theme.Neon
import com.upitracker.app.ui.transactions.TransactionsScreen
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

const val ROUTE_REVIEW = "review"
const val ROUTE_BUDGET = "budget"
private const val ROUTE_HOME = "home"
private const val ROUTE_PAYMENTS = "payments"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_EVENTS = "events"
private val TAB_ROUTES = setOf(ROUTE_HOME, ROUTE_PAYMENTS, ROUTE_BUDGET, ROUTE_REVIEW, ROUTE_SETTINGS)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(container: AppContainer, openRoute: String?, onRouteOpened: () -> Unit) {
    val context = LocalContext.current
    val c = Neon.colors
    val prefs = remember { context.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }

    // Catch up on SMS that arrived while the app was closed, every time it comes to the front.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) container.appScope.launch { container.inboxScanner.scanNew() }
    }

    if (!onboarded) {
        OnboardingScreen(
            onSmsGranted = { container.appScope.launch { container.inboxScanner.scanNew() } },
            onDone = {
                prefs.edit { putBoolean("onboarded", true) }
                onboarded = true
            },
        )
        return
    }

    val nav = rememberNavController()
    val hazeState = rememberHazeState()
    val reviewCount by container.repository.observeReviewCount().collectAsStateWithLifecycle(0)
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    fun goTab(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    // While a screen change is still animating, the top screen isn't resumed yet: ignore taps then,
    // so a double tap can't open a payment twice or pop two screens (leaving a blank page).
    fun settled() = nav.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
    val openPayment: (Long) -> Unit = { id -> if (settled()) nav.navigate("payment/$id") }
    val openCategory: (String) -> Unit = { name -> if (settled()) nav.navigate("category/${Uri.encode(name)}") }
    val back: () -> Unit = { if (settled()) nav.popBackStack() }
    val openEvents: () -> Unit = { if (settled()) nav.navigate(ROUTE_EVENTS) }
    val openEvent: (Long) -> Unit = { id -> if (settled()) nav.navigate("event/$id") }

    LaunchedEffect(openRoute) {
        if (openRoute != null) {
            goTab(openRoute)
            onRouteOpened()
        }
    }

    Box(Modifier.fillMaxSize().background(c.background)) {
        SharedTransitionLayout(Modifier.fillMaxSize().hazeSource(hazeState)) {
            CompositionLocalProvider(LocalSharedScope provides this) {
                NavHost(
                    nav,
                    startDestination = ROUTE_HOME,
                    enterTransition = { fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.97f) },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(260)) },
                    popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.97f) },
                ) {
                    composable(ROUTE_HOME) {
                        Scoped(this) {
                            HomeScreen(
                                onOpenReview = { goTab(ROUTE_REVIEW) },
                                onOpenPayments = { goTab(ROUTE_PAYMENTS) },
                                onOpenPayment = openPayment,
                                onOpenCategory = openCategory,
                                onOpenBudget = { goTab(ROUTE_BUDGET) },
                                onOpenEvent = openEvent,
                            )
                        }
                    }
                    composable(ROUTE_PAYMENTS) { Scoped(this) { TransactionsScreen(
                                onOpenPayment = openPayment, onOpenEvents = openEvents, onOpenEvent = openEvent,
                                onOpenTable = { ym, budgetOnly -> if (settled()) nav.navigate("payments/table/$ym/$budgetOnly") },
                            ) } }
                    composable(ROUTE_BUDGET) { Scoped(this) { BudgetScreen() } }
                    composable(ROUTE_REVIEW) { Scoped(this) { ReviewScreen() } }
                    composable(ROUTE_SETTINGS) { Scoped(this) { SettingsScreen() } }
                    composable("payment/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        Scoped(this) { PaymentDetailScreen(entry.arguments?.getLong("id") ?: 0L, onBack = back, onOpenEvent = openEvent) }
                    }
                    composable("payments/table/{ym}/{budget}") { entry ->
                        val ym = runCatching { java.time.YearMonth.parse(entry.arguments?.getString("ym")) }.getOrNull() ?: java.time.YearMonth.now(zone)
                        val budgetOnly = entry.arguments?.getString("budget") == "true"
                        Scoped(this) { PaymentsTableScreen(ym, budgetOnly, onBack = back, onOpenPayment = openPayment) }
                    }
                    composable(ROUTE_EVENTS) {
                        Scoped(this) { EventsScreen(onBack = back, onOpenEvent = openEvent, onOpenSettings = { goTab(ROUTE_SETTINGS) }) }
                    }
                    composable("event/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        Scoped(this) { EventScreen(entry.arguments?.getLong("id") ?: 0L, onBack = back, onOpenPayment = openPayment) }
                    }
                    composable("category/{name}") { entry ->
                        Scoped(this) {
                            CategoryScreen(
                                Uri.decode(entry.arguments?.getString("name").orEmpty()),
                                onBack = back,
                                onOpenPayment = openPayment,
                            )
                        }
                    }
                }
            }
        }

        StatusBarScrim()

        AnimatedVisibility(
            visible = route in TAB_ROUTES,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GlassNavBar(
                items = listOf(
                    NavItem(ROUTE_HOME, "Home", Icons.Outlined.Home),
                    NavItem(ROUTE_PAYMENTS, "Payments", Icons.AutoMirrored.Outlined.ReceiptLong),
                    NavItem(ROUTE_BUDGET, "Budget", Icons.Outlined.DonutLarge),
                    NavItem(ROUTE_REVIEW, "Review", Icons.Outlined.AutoAwesome, badge = reviewCount),
                    NavItem(ROUTE_SETTINGS, "Settings", Icons.Outlined.Tune),
                ),
                selected = route,
                hazeState = hazeState,
                onSelect = ::goTab,
            )
        }
    }
}

@Composable
private fun Scoped(scope: AnimatedVisibilityScope, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNavAnimScope provides scope, content = content)
}

/** Fades content out under the status bar so the clock and icons stay readable while scrolling. */
@Composable
private fun StatusBarScrim() {
    val c = Neon.colors
    val density = LocalDensity.current
    val height = with(density) { (WindowInsets.statusBars.getTop(this) * 1.4f).toDp() }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(Brush.verticalGradient(listOf(c.background, c.background.copy(alpha = 0.85f), c.background.copy(alpha = 0f)))),
    )
}
