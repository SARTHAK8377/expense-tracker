package com.upitracker.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Total monthly budget from [effectiveMonth] ("2026-11") on, so past months keep the budget they had. */
@Entity(tableName = "budget_plan")
data class BudgetPlanEntity(@PrimaryKey val effectiveMonth: String, val totalPaise: Long)

/** Money set aside for one category each month. */
@Entity(tableName = "category_budget")
data class CategoryBudgetEntity(@PrimaryKey val category: String, val amountPaise: Long)

/** A past month's unspent (+) or overspent (−) amount applied to [targetMonth] only. */
@Entity(tableName = "budget_adjustment", primaryKeys = ["targetMonth", "sourceMonth"])
data class BudgetAdjustmentEntity(val targetMonth: String, val sourceMonth: String, val amountPaise: Long)

/** "Always exclude payments to this payee from the budget." */
@Entity(tableName = "budget_exclusion")
data class BudgetExclusionEntity(@PrimaryKey val payeeKey: String, val label: String)

@Entity(tableName = "recurring", indices = [Index(value = ["payeeKey"], unique = true)])
data class RecurringEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val payeeKey: String,
    val label: String,
    val category: String,
    val amountPaise: Long,
    /** [com.upitracker.app.recurring.Cadence] name. */
    val cadence: String,
    val anchorDay: Int,
    /** SUGGESTED, ACTIVE or DISMISSED. */
    val status: String,
    /** ISO date of the next instalment. */
    val nextDue: String,
    val remindDaysBefore: Int,
    val lastPaidOn: String?,
) {
    companion object {
        const val SUGGESTED = "SUGGESTED"
        const val ACTIVE = "ACTIVE"
        const val DISMISSED = "DISMISSED"
    }
}

@Entity(tableName = "goal")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    val targetPaise: Long,
    val savedPaise: Long,
    /** ISO date, optional. */
    val deadline: String?,
    val createdAt: Long,
)

/** The AI's rewording of a coach tip (kept only while the template is unchanged) and dismissals. */
@Entity(tableName = "coach_tip")
data class CoachTipEntity(@PrimaryKey val key: String, val template: String, val text: String?, val dismissed: Boolean)
