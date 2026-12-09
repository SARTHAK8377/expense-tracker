package com.upitracker.app.planning

import com.upitracker.app.AppSettings
import com.upitracker.app.budget.BudgetCalculator
import com.upitracker.app.budget.BudgetConfig
import com.upitracker.app.budget.BudgetPeriod
import com.upitracker.app.budget.BudgetRepository
import com.upitracker.app.budget.BudgetRepository.Companion.toSpends
import com.upitracker.app.budget.BudgetStatus
import com.upitracker.app.budget.BudgetSuggestion
import com.upitracker.app.categorize.Categories
import com.upitracker.app.coach.CoachPayment
import com.upitracker.app.coach.CoachStep
import com.upitracker.app.coach.InsightInput
import com.upitracker.app.coach.Insights
import com.upitracker.app.coach.MerchantStat
import com.upitracker.app.coach.SubscriptionInfo
import com.upitracker.app.coach.Tip
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.BudgetAdjustmentEntity
import com.upitracker.app.data.BudgetPlanEntity
import com.upitracker.app.data.CategoryBudgetEntity
import com.upitracker.app.data.CoachTipEntity
import com.upitracker.app.data.GoalEntity
import com.upitracker.app.data.RecurringEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.data.spendPaise
import com.upitracker.app.recurring.Cadence
import com.upitracker.app.recurring.RecurringRepository
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.startMillis
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.todayFlow
import com.upitracker.app.ui.zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

data class PastResult(val sourceMonth: String, val label: String, val resultPaise: Long, val applied: Boolean)

data class ShownTip(val tip: Tip, val text: String, val reworded: Boolean)

data class MonthlyReview(
    /** Coach-tip key used to dismiss it. */
    val key: String,
    val label: String,
    /** What counted toward the budget. */
    val spentPaise: Long,
    /** All spending, including payments marked "not in budget". */
    val totalSpentPaise: Long,
    val budgetPaise: Long?,
    val topCategories: List<Pair<String, Long>>,
    val suggestedTotalPaise: Long,
    val suggestedCategories: Map<String, Long>,
    val savingsFoundPaise: Long,
    /** Last month's unspent money has already been put into a goal. */
    val unspentMoved: Boolean = false,
) {
    val movedKey: String get() = "$key:moved"
}

data class PlanningState(
    val loaded: Boolean = false,
    val startDay: Int = 1,
    val period: BudgetPeriod? = null,
    val config: BudgetConfig? = null,
    val status: BudgetStatus? = null,
    val pastResults: List<PastResult> = emptyList(),
    val suggestions: List<RecurringEntity> = emptyList(),
    val active: List<RecurringEntity> = emptyList(),
    val upcoming: List<RecurringEntity> = emptyList(),
    val tips: List<ShownTip> = emptyList(),
    val allTips: List<Tip> = emptyList(),
    val topMerchants: List<MerchantStat> = emptyList(),
    val goals: List<GoalEntity> = emptyList(),
    val review: MonthlyReview? = null,
    /** What the budget editor suggests, from the last 3 finished months. */
    val suggestion: BudgetSuggestion? = null,
    /** This month so far: what counts toward a budget, and all spending. */
    val budgetSpentPaise: Long = 0,
    val spentPaise: Long = 0,
)

private data class Inputs(
    val plans: List<BudgetPlanEntity>,
    val categoryBudgets: List<CategoryBudgetEntity>,
    val adjustments: List<BudgetAdjustmentEntity>,
    /** Purchases and refunds ([spendPaise]); card bills and own transfers aren't here. */
    val spending: List<TransactionEntity>,
    val recurring: List<RecurringEntity>,
    /** Events you've taken out of the budget. */
    val eventsOut: Set<Long> = emptySet(),
)

/** Builds everything the Budget page and the Home coach card show, live from the database. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanningEngine(db: AppDatabase, private val settings: AppSettings) {
    private val budgets = db.budgetDao()
    private val transactions = db.transactionDao()
    private val recurring = db.recurringDao()
    private val goals = db.goalDao()
    private val tips = db.coachTipDao()
    private val events = db.eventDao()

    // Re-run when the start day changes or a new day begins (so a new budget month shows up at
    // midnight), with the number crunching kept off the main thread.
    fun observe(): Flow<PlanningState> = combine(settings.budgetStartDay, todayFlow()) { startDay, today -> startDay to today }
        .flatMapLatest { (startDay, today) ->
            val period = BudgetPeriod.containing(today, startDay)
            // Three finished months plus this one, for past results, streaks and trends.
            val from = period.start.minusMonths(4)
            val inputs = combine(
                budgets.observePlans(), budgets.observeCategoryBudgets(), budgets.observeAllAdjustments(),
                transactions.observeSpendingSince(from.startMillis()), recurring.observeVisible(),
            ) { plans, cats, adj, spending, rec -> Inputs(plans, cats, adj, spending, rec) }
            combine(inputs, events.observeOutOfBudget(), goals.observeAll(), tips.observeAll()) { i, out, g, t ->
                build(today, startDay, period, i.copy(eventsOut = out.toSet()), g, t)
            }
        }
        .flowOn(Dispatchers.Default)

    suspend fun snapshot(): PlanningState = observe().first()

    private fun build(
        today: LocalDate, startDay: Int, period: BudgetPeriod,
        i: Inputs, goalList: List<GoalEntity>, tipRows: List<CoachTipEntity>,
    ): PlanningState {
        val spends = i.spending.toSpends(i.eventsOut)
        val config = BudgetRepository.planFor(i.plans, period.key)?.let { total ->
            BudgetConfig(total, i.categoryBudgets.associate { it.category to it.amountPaise })
        }
        val upcoming = RecurringRepository.upcoming(i.recurring, period, today)
        val adjustment = i.adjustments.filter { it.targetMonth == period.key }.sumOf { it.amountPaise }
        val status = config?.let {
            BudgetCalculator.status(it, adjustment, period, today, spends, upcoming.sumOf { r -> r.amountPaise })
        }

        val pastPeriods = generateSequence(period.previous(startDay)) { it.previous(startDay) }.take(3).toList()
        val pastResults = pastPeriods.mapNotNull { p ->
            val budget = BudgetRepository.planFor(i.plans, p.key) ?: return@mapNotNull null
            // A month's leftover can be used once: hide it if it went to an earlier month.
            val usedOn = i.adjustments.firstOrNull { it.sourceMonth == p.key }?.targetMonth
            if (usedOn != null && usedOn != period.key) return@mapNotNull null
            PastResult(p.key, monthName(p), BudgetCalculator.result(budget, spends, p), usedOn != null)
        }

        // Purchases only (refunds are credits); the coach looks at what you paid for.
        val coachPayments = i.spending.filter { it.isDebit && it.category != Categories.MONEY_IN }.map {
            CoachPayment(payeeLabel(it.payeeName, it.payeeVpa), it.category, it.amountPaise, LocalDateTime.ofInstant(Instant.ofEpochMilli(it.timestamp), zone))
        }
        fun inPeriod(p: BudgetPeriod) = coachPayments.filter { it.time.toLocalDate() in p }
        val thisMonth = inPeriod(period)
        val previous = pastPeriods.first()
        val sameDayLastMonth = previous.start.plusDays((period.daysElapsed(today) - 1).toLong())
        val lastMonthSoFar = inPeriod(previous).filter { !it.time.toLocalDate().isAfter(sameDayLastMonth) }

        val subscriptions = i.recurring.filter { it.status != RecurringEntity.DISMISSED }.map {
            val monthly = if (it.cadence == Cadence.WEEKLY.name) it.amountPaise * 52 / 12 else it.amountPaise
            SubscriptionInfo(it.label, it.category, monthly)
        }
        val allTips = Insights.tips(
            InsightInput(
                today, period, thisMonth, lastMonthSoFar, pastPeriods.reversed().map(::inPeriod), status,
                config?.categoryBudgets.orEmpty(), subscriptions,
                pastResults.firstOrNull { it.sourceMonth == previous.key }?.resultPaise,
            ),
        )
        val rows = tipRows.associateBy { it.key }
        val shown = allTips.filter { rows[it.key]?.dismissed != true }.map { t ->
            val reworded = rows[t.key]?.takeIf { it.template == t.text }?.text
            ShownTip(t, reworded ?: t.text, reworded != null)
        }

        val suggestion = BudgetCalculator.suggest(pastPeriods, spends)
        val review = review(today, period, previous, i, spends, config, suggestion, allTips, rows)

        return PlanningState(
            loaded = true, startDay = startDay, period = period, config = config, status = status, pastResults = pastResults,
            suggestions = i.recurring.filter { it.status == RecurringEntity.SUGGESTED },
            active = i.recurring.filter { it.status == RecurringEntity.ACTIVE },
            upcoming = upcoming, tips = shown, allTips = allTips,
            topMerchants = Insights.topMerchants(thisMonth), goals = goalList, review = review,
            suggestion = suggestion,
            budgetSpentPaise = spends.filter { it.date in period }.sumOf { it.amountPaise },
            spentPaise = i.spending.filter { it.timestamp.toLocalDate() in period }.sumOf { it.spendPaise },
        )
    }

    /** Last month's recap, shown for the first week of a new budget month until dismissed. */
    private fun review(
        today: LocalDate, period: BudgetPeriod, previous: BudgetPeriod,
        i: Inputs, spends: List<com.upitracker.app.budget.Spend>, config: BudgetConfig?,
        suggestion: BudgetSuggestion?, tips: List<Tip>, rows: Map<String, CoachTipEntity>,
    ): MonthlyReview? {
        val key = "review:${previous.key}"
        if (period.daysElapsed(today) > 7 || rows[key]?.dismissed == true) return null
        // Any spending at all, even if all of it was marked "not in budget" (the daily check
        // announces the review on the same condition).
        if (i.spending.none { it.timestamp.toLocalDate() in previous }) return null
        val last = spends.filter { it.date in previous }
        val byCat = last.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        // Same numbers the budget editor suggests, for the categories that have a budget; one
        // with nothing to go on keeps its budget, so "Apply" never drops it.
        val suggestedCats = config?.categoryBudgets.orEmpty()
            .mapValues { (cat, current) -> suggestion?.categories?.get(cat)?.suggestedPaise ?: current }
        return MonthlyReview(
            key = key, label = monthName(previous), spentPaise = last.sumOf { it.amountPaise },
            totalSpentPaise = i.spending.filter { it.timestamp.toLocalDate() in previous }.sumOf { it.spendPaise },
            budgetPaise = BudgetRepository.planFor(i.plans, previous.key),
            topCategories = byCat.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value },
            suggestedTotalPaise = suggestion?.suggestedPaise ?: 0,
            suggestedCategories = suggestedCats,
            savingsFoundPaise = tips.filter { it.step == CoachStep.SAVINGS }.sumOf { it.savingPaise },
            unspentMoved = rows["$key:moved"]?.dismissed == true,
        )
    }

    companion object {
        fun monthName(p: BudgetPeriod): String = p.start.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }
}
