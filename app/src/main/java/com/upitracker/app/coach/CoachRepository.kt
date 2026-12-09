package com.upitracker.app.coach

import com.upitracker.app.data.AppDatabase
import com.upitracker.app.data.CoachTipEntity
import com.upitracker.app.data.GoalEntity
import com.upitracker.app.llm.LlmCategorizer
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Savings goals, tip dismissals, and the AI's rewordings of tips. */
class CoachRepository(private val db: AppDatabase, private val llm: LlmCategorizer) {
    private val goals = db.goalDao()
    private val tips = db.coachTipDao()

    fun observeGoals(): Flow<List<GoalEntity>> = goals.observeAll()
    fun observeTips(): Flow<List<CoachTipEntity>> = tips.observeAll()

    suspend fun addGoal(name: String, emoji: String, targetPaise: Long, deadline: LocalDate?) =
        goals.insert(GoalEntity(name = name.trim(), emoji = emoji.ifBlank { "🎯" }, targetPaise = targetPaise, savedPaise = 0, deadline = deadline?.toString(), createdAt = System.currentTimeMillis()))

    suspend fun addToGoal(id: Long, deltaPaise: Long) = goals.addTo(id, deltaPaise)
    suspend fun deleteGoal(goal: GoalEntity) = goals.delete(goal)

    suspend fun dismiss(key: String, template: String) {
        tips.upsert(CoachTipEntity(key, template, null, dismissed = true))
    }

    /**
     * Has the on-device model reword tips that don't have an accepted wording yet. A rewording is
     * kept only if it carries exactly the template's numbers ([CoachText.accept]). Returns how many
     * were reworded; 0 when no model is installed.
     */
    suspend fun rewordTips(current: List<Tip>, categories: List<String>): Int {
        val stored = tips.all().associateBy { it.key }
        val todo = current.filter { t -> stored[t.key].let { it == null || (!it.dismissed && it.template != t.text) } }
        if (todo.isEmpty()) return 0
        val rewordings = llm.withModel(categories) { session ->
            todo.associate { t -> t.key to runCatching { session.write(CoachText.instruction, CoachText.examples, CoachText.prompt(t.text)) }.getOrNull() }
        } ?: return 0
        var count = 0
        for (t in todo) {
            val text = rewordings[t.key]?.trim()?.removeSurrounding("\"")
            val ok = CoachText.accept(t.text, text)
            tips.upsert(CoachTipEntity(t.key, t.text, if (ok) text else null, dismissed = stored[t.key]?.dismissed == true))
            if (ok) count++
        }
        return count
    }
}
