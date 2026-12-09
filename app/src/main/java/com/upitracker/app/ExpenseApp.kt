package com.upitracker.app

import android.app.Application
import android.content.Context
import com.upitracker.app.budget.BudgetRepository
import com.upitracker.app.coach.CoachRepository
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.TransactionRepository
import com.upitracker.app.data.YourData
import com.upitracker.app.events.EventRepository
import com.upitracker.app.events.PhoneCalendar
import com.upitracker.app.ingest.FlowTagger
import com.upitracker.app.ingest.InboxScanner
import com.upitracker.app.ingest.IngestPipeline
import com.upitracker.app.llm.AiCategorizeWorker
import com.upitracker.app.llm.LlmCategorizer
import com.upitracker.app.llm.ModelManager
import com.upitracker.app.notify.PlanningNotifier
import com.upitracker.app.notify.TagNotifier
import com.upitracker.app.planning.DailyCheckWorker
import com.upitracker.app.planning.PlanningEngine
import com.upitracker.app.planning.PlanningHooks
import com.upitracker.app.planning.PlanningState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import com.upitracker.app.recurring.RecurringRepository
import com.upitracker.app.ui.zone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Manual dependency wiring; one instance per process. */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database = AppDatabase.create(context)
    val settings = AppSettings(context)
    val repository = TransactionRepository(database)
    val notifier = TagNotifier(context)
    val models = ModelManager(context)
    val llm = LlmCategorizer(context, models)
    val budget = BudgetRepository(database, settings)
    val recurring = RecurringRepository(database)
    val planningNotifier = PlanningNotifier(context)
    val events = EventRepository(database, settings, PhoneCalendar(context))
    val hooks = PlanningHooks(budget, recurring, planningNotifier, settings, events)
    val flows = FlowTagger(database, settings, notifier)
    val pipeline = IngestPipeline(context, database, repository, notifier, models, budget, hooks, flows, appScope)
    val inboxScanner = InboxScanner(context, pipeline)
    val coach = CoachRepository(database, llm)
    val planning = PlanningEngine(database, settings)
    val yourData = YourData(context, database)

    /** One shared copy for Home and the Budget tab, so the budget maths runs once, not per screen. */
    val planningState: StateFlow<PlanningState> by lazy {
        planning.observe().stateIn(appScope, SharingStarted.WhileSubscribed(5_000), PlanningState())
    }
}

class ExpenseApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.ensureChannel()
        container.planningNotifier.ensureChannels()
        DailyCheckWorker.schedule(this)
        container.appScope.launch {
            val repository = container.repository
            repository.seedCategories()
            // v1 of the AI prompt tagged plain first names as "Bills & Recharge"; redo those guesses.
            if (container.settings.aiPromptVersion < AI_PROMPT_VERSION) {
                repository.resetAiGuesses()
                container.settings.aiPromptVersion = AI_PROMPT_VERSION
            }
            // Card bills, own transfers and refunds already in history (once).
            container.flows.backfillOnce()
            if (container.models.isReady()) AiCategorizeWorker.enqueue(this@ExpenseApp)
            // The app also starts in the background for every SMS: the heavier sweeps run once a
            // day, and again after an update (whose newer shop-name rules may place waiting payments).
            val installed = runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }.getOrDefault(0L)
            val sweep = "startup-sweep:$installed:${LocalDate.now(zone)}"
            if (!container.settings.hasFlag(sweep)) {
                repository.recategorizePending()
                // Repeating payments in history straight away, instead of waiting for 9 AM.
                container.hooks.refreshRecurring(LocalDate.now(zone))
                // Birthdays, festivals and your yearly dates from the calendar; files past payments.
                container.events.sync()
                container.settings.setFlag(sweep)
            }
        }
    }

    private companion object {
        /** Bump when LlmPrompt changes enough that old AI guesses should be redone. */
        const val AI_PROMPT_VERSION = 2
    }
}
