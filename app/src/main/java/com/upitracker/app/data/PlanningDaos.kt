package com.upitracker.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budget_plan ORDER BY effectiveMonth")
    fun observePlans(): Flow<List<BudgetPlanEntity>>

    @Query("SELECT * FROM budget_plan ORDER BY effectiveMonth")
    suspend fun plans(): List<BudgetPlanEntity>

    @Upsert
    suspend fun upsertPlan(plan: BudgetPlanEntity)

    @Query("DELETE FROM budget_plan WHERE effectiveMonth >= :month")
    suspend fun deletePlansFrom(month: String)

    @Query("SELECT * FROM category_budget")
    fun observeCategoryBudgets(): Flow<List<CategoryBudgetEntity>>

    @Query("SELECT * FROM category_budget")
    suspend fun categoryBudgets(): List<CategoryBudgetEntity>

    @Query("DELETE FROM category_budget")
    suspend fun clearCategoryBudgets()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryBudgets(budgets: List<CategoryBudgetEntity>)

    @Query("DELETE FROM category_budget WHERE category = :category")
    suspend fun deleteCategoryBudget(category: String)

    @Query("SELECT * FROM budget_adjustment WHERE targetMonth = :month")
    fun observeAdjustments(month: String): Flow<List<BudgetAdjustmentEntity>>

    @Query("SELECT * FROM budget_adjustment WHERE targetMonth = :month")
    suspend fun adjustments(month: String): List<BudgetAdjustmentEntity>

    @Query("SELECT * FROM budget_adjustment")
    fun observeAllAdjustments(): Flow<List<BudgetAdjustmentEntity>>

    @Query("UPDATE OR REPLACE budget_adjustment SET targetMonth = :to WHERE targetMonth = :from")
    suspend fun moveAdjustments(from: String, to: String)

    @Upsert
    suspend fun upsertAdjustment(adjustment: BudgetAdjustmentEntity)

    @Query("DELETE FROM budget_adjustment WHERE targetMonth = :target AND sourceMonth = :source")
    suspend fun deleteAdjustment(target: String, source: String)

    @Query("SELECT * FROM budget_exclusion")
    suspend fun exclusions(): List<BudgetExclusionEntity>

    @Query("SELECT * FROM budget_exclusion")
    fun observeExclusions(): Flow<List<BudgetExclusionEntity>>

    @Upsert
    suspend fun upsertExclusion(exclusion: BudgetExclusionEntity)

    @Query("DELETE FROM budget_exclusion WHERE payeeKey = :payeeKey")
    suspend fun deleteExclusion(payeeKey: String)
}

@Dao
interface RecurringDao {
    @Query("UPDATE recurring SET category = :to WHERE category = :from")
    suspend fun moveCategory(from: String, to: String)

    @Query("SELECT * FROM recurring WHERE status != 'DISMISSED' ORDER BY nextDue")
    fun observeVisible(): Flow<List<RecurringEntity>>

    @Query("SELECT * FROM recurring")
    suspend fun all(): List<RecurringEntity>

    @Query("SELECT * FROM recurring WHERE status = 'ACTIVE'")
    suspend fun active(): List<RecurringEntity>

    @Query("SELECT * FROM recurring WHERE id = :id")
    suspend fun get(id: Long): RecurringEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(recurring: RecurringEntity): Long

    @Update
    suspend fun update(recurring: RecurringEntity)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goal ORDER BY createdAt")
    fun observeAll(): Flow<List<GoalEntity>>

    @Insert
    suspend fun insert(goal: GoalEntity): Long

    @Update
    suspend fun update(goal: GoalEntity)

    @Delete
    suspend fun delete(goal: GoalEntity)

    @Query("UPDATE goal SET savedPaise = MAX(0, savedPaise + :deltaPaise) WHERE id = :id")
    suspend fun addTo(id: Long, deltaPaise: Long)
}

@Dao
interface CoachTipDao {
    @Query("SELECT * FROM coach_tip")
    fun observeAll(): Flow<List<CoachTipEntity>>

    @Query("SELECT * FROM coach_tip")
    suspend fun all(): List<CoachTipEntity>

    @Upsert
    suspend fun upsert(tip: CoachTipEntity)

    @Query("UPDATE coach_tip SET dismissed = 1 WHERE `key` = :key")
    suspend fun dismiss(key: String)
}
