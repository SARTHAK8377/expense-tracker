package com.upitracker.app.llm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.upitracker.app.ExpenseApp
import com.upitracker.app.categorize.Categorizer
import com.upitracker.app.categorize.PayeeKind
import com.upitracker.app.data.ReviewNote
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The one-time "Auto-sort": files every payment waiting in To Review right now, guessing from the
 * ones you've sorted ([AutoSortRules]), and leaves unusual ones for you. New payments are not
 * affected; "Undo auto-sort" puts everything it filed back.
 */
class AutoSortWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private var sorted = 0
    private var unusual = 0
    private var unsure = 0

    override suspend fun doWork(): Result {
        val c = (applicationContext as ExpenseApp).container
        val dao = c.database.transactionDao()
        val waiting = dao.reviewList().filter { it.isDebit && it.flow == null }.sortedByDescending { it.timestamp }
        val yours = dao.sortedByYou()
        val rules = AutoSortRules(yours.map { SortedByYou(Categorizer.payeeKey(it.payeeName, it.payeeVpa), it.payeeKind == PayeeKind.PERSON.name, it.category, it.amountPaise) })

        suspend fun apply(t: TransactionEntity, guess: AutoSortGuess) {
            when (guess) {
                is AutoSortGuess.Sort -> if (dao.autoSort(t.id, guess.category) > 0) { sorted++; c.notifier.cancel(t.id) }
                is AutoSortGuess.Leave -> {
                    dao.setReviewNote(t.id, guess.note)
                    if (guess.note == ReviewNote.UNUSUAL) unusual++ else unsure++
                }
                AutoSortGuess.AskAi -> Unit
            }
        }

        var done = 0
        suspend fun step() = setProgress(workDataOf(KEY_DONE to ++done, KEY_TOTAL to waiting.size))

        val askAi = mutableListOf<TransactionEntity>()
        for (t in waiting) {
            val guess = rules.guess(Categorizer.payeeKey(t.payeeName, t.payeeVpa), t.payeeKind == PayeeKind.PERSON.name, t.amountPaise)
            if (guess == AutoSortGuess.AskAi) askAi += t else { apply(t, guess); step() }
        }

        if (askAi.isNotEmpty()) {
            // Your own picks as worked examples: the latest shop for each of up to 12 payees.
            val examples = yours.filter { it.payeeKind != PayeeKind.PERSON.name && it.payeeName != null }
                .sortedByDescending { it.timestamp }.distinctBy { Categorizer.payeeKey(it.payeeName, it.payeeVpa) }
                .take(12).map { it.payeeName to it.category }
            val ran = c.llm.withModel(c.repository.categoryNames()) { session ->
                for (t in askAi) {
                    if (isStopped) break
                    val ai = runCatching {
                        t.note?.let(session::categorizeNote) ?: session.categorizePayee(t.payeeName, t.payeeVpa, examples)
                    }.getOrNull()
                    apply(t, rules.afterAi(ai, t.aiSuggestion, t.amountPaise))
                    step()
                }
            }
            if (ran == null) askAi.forEach { apply(it, AutoSortGuess.Leave(ReviewNote.UNSURE)) } // no model after all
        }
        return Result.success(workDataOf(KEY_SORTED to sorted, KEY_UNUSUAL to unusual, KEY_UNSURE to unsure))
    }

    companion object {
        private const val NAME = "auto-sort"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_SORTED = "sorted"
        const val KEY_UNUSUAL = "unusual"
        const val KEY_UNSURE = "unsure"

        /** Starts it, unless a run is already going. */
        fun start(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<AutoSortWorker>().build())
        }

        /** The latest run: progress while it runs, the summary once it has finished. */
        fun observe(context: Context): Flow<WorkInfo?> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NAME).map { it.firstOrNull() }
    }
}
