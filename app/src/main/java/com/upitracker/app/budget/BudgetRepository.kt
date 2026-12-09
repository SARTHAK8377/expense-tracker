package com.upitracker.app.budget

import androidx.room.withTransaction
import com.upitracker.app.AppSettings
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.BudgetAdjustmentEntity
import com.upitracker.app.data.BudgetExclusionEntity
import com.upitracker.app.data.BudgetPlanEntity
import com.upitracker.app.data.CategoryBudgetEntity
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import com.upitracker.app.ui.payeeLabel
import com.upitracker.app.ui.toLocalDate
import com.upitracker.app.ui.zone
import java.time.LocalDate

/** Budgets, past-month adjustments and budget exclusions. */
class BudgetRepository(private val db: AppDatabase, private val settings: AppSettings) {
    private val dao = db.budgetDao()
    private val transactions = db.transactionDao()

    fun currentPeriod(today: LocalDate = LocalDate.now(zone)) = BudgetPeriod.containing(today, settings.budgetStartDay.value)

    /** Saves the budget for the current month onward. A total of 0 removes the budget. */
    suspend fun save(totalPaise: Long, categoryBudgets: Map<String, Long>) = db.withTransaction {
        val key = currentPeriod().key
        dao.deletePlansFrom(key)
        dao.upsertPlan(BudgetPlanEntity(key, totalPaise.coerceAtLeast(0)))
        dao.clearCategoryBudgets()
        dao.insertCategoryBudgets(categoryBudgets.filterValues { it > 0 }.map { (c, a) -> CategoryBudgetEntity(c, a) })
    }

    /**
     * Changes the day budget months start on. "This month" can then be keyed under a different
     * month (moving the 1st to the 25th on 10 Nov makes it the month starting 25 Oct), so its
     * budget and past-month adjustments move with it instead of disappearing until next month.
     */
    suspend fun setStartDay(day: Int) = db.withTransaction {
        val old = currentPeriod().key
        settings.setBudgetStartDay(day)
        val new = currentPeriod().key
        if (old == new) return@withTransaction
        dao.moveAdjustments(old, new)
        // Moving to a later key needs nothing: the old month's plan carries forward to it.
        if (new < old) dao.plans().firstOrNull { it.effectiveMonth == old }?.let { plan ->
            dao.deletePlansFrom(new)
            dao.upsertPlan(BudgetPlanEntity(new, plan.totalPaise))
        }
    }

    suspend fun applyAdjustment(sourceMonth: String, amountPaise: Long) =
        dao.upsertAdjustment(BudgetAdjustmentEntity(currentPeriod().key, sourceMonth, amountPaise))

    suspend fun removeAdjustment(sourceMonth: String) = dao.deleteAdjustment(currentPeriod().key, sourceMonth)

    /**
     * Excludes (or re-includes) one payment. With [alwaysForPayee] the choice also applies to every
     * payment to that payee, past and future; unticking it stops the "always" rule.
     */
    suspend fun setExcluded(txn: TransactionEntity, exclude: Boolean, alwaysForPayee: Boolean) = db.withTransaction {
        transactions.setExcludeFromBudget(listOf(txn.id), exclude)
        val key = Categorizer.payeeKey(txn.payeeName, txn.payeeVpa) ?: return@withTransaction
        if (alwaysForPayee && exclude) {
            dao.upsertExclusion(BudgetExclusionEntity(key, payeeLabel(txn.payeeName, txn.payeeVpa)))
            val same = transactions.debitsSince(0).filter { Categorizer.payeeKey(it.payeeName, it.payeeVpa) == key }.map { it.id }
            if (same.isNotEmpty()) transactions.setExcludeFromBudget(same, true)
        } else {
            dao.deleteExclusion(key)
        }
    }

    suspend fun isAlwaysExcluded(name: String?, vpa: String?): Boolean {
        val key = Categorizer.payeeKey(name, vpa) ?: return false
        return dao.exclusions().any { it.payeeKey == key }
    }

    /** Status of the current month, or null with no budget set. */
    suspend fun currentStatus(today: LocalDate, upcomingPaise: Long): BudgetStatus? {
        val period = currentPeriod(today)
        val total = planFor(dao.plans(), period.key) ?: return null
        val config = BudgetConfig(total, dao.categoryBudgets().associate { it.category to it.amountPaise })
        val adjustment = dao.adjustments(period.key).sumOf { it.amountPaise }
        val outOfBudget = db.eventDao().outOfBudget().toSet()
        val spends = transactions.spendingSince(period.start.atStartOfDay(zone).toInstant().toEpochMilli()).toSpends(outOfBudget)
        return BudgetCalculator.status(config, adjustment, period, today, spends, upcomingPaise)
    }

    companion object {
        /** The total budget in force for [monthKey]: the latest plan starting on or before it. 0 = none. */
        fun planFor(plans: List<BudgetPlanEntity>, monthKey: String): Long? =
            plans.lastOrNull { it.effectiveMonth <= monthKey }?.totalPaise?.takeIf { it > 0 }

        /**
         * What counts against the budget: purchases (refunds net them) not marked "not in budget",
         * and not in an event you've taken out of the budget ([eventsOut]).
         */
        fun List<TransactionEntity>.toSpends(eventsOut: Set<Long> = emptySet()): List<Spend> =
            filter { it.countsTowardBudget(eventsOut) }.map { Spend(it.category, it.spendPaise, it.timestamp.toLocalDate()) }

        fun TransactionEntity.countsTowardBudget(eventsOut: Set<Long>): Boolean =
            spendPaise != 0L && !excludeFromBudget && (eventId == null || eventId !in eventsOut)
    }
}
