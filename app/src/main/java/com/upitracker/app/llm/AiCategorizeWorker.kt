package com.upitracker.app.llm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.upitracker.app.ExpenseApp

/**
 * Asks the on-device model about payments still waiting for review: unknown shops, and any
 * payment with a note the keyword list didn't understand. Payments the model can't place get
 * the usual "What was this for?" prompt if [KEY_PROMPT_IDS] asks for one.
 */
class AiCategorizeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as ExpenseApp).container
        val dao = container.database.transactionDao()
        val repository = container.repository
        val promptIds = inputData.getLongArray(KEY_PROMPT_IDS)?.toSet().orEmpty()

        val pending = dao.aiPending(limit = BATCH)
        // The payment that triggered this run goes first, even if it's outside the batch.
        val targets = (dao.getMany(promptIds.toList()).filter { it.needsReview } + pending).distinctBy { it.id }
        // Nothing waiting: don't load a 1.5 GB model for nothing (this runs on every app start).
        if (targets.isEmpty()) return Result.success()
        val categories = repository.categoryNames()

        val ran = container.llm.withModel(categories) { session ->
            for (txn in targets) {
                if (isStopped) break
                // The name-based guess can call a shop a person ("KUREMALS KULFI"), so the model
                // sees every payee; its own person-or-business step keeps it off real people.
                val category = runCatching {
                    txn.note?.let(session::categorizeNote) ?: session.categorizePayee(txn.payeeName, txn.payeeVpa)
                }.getOrNull()
                // A suggestion only: the payment stays in review and you confirm it with one tap or
                // swipe. Saved one at a time, so a run that gets cut short keeps what it finished.
                if (category != null) dao.setAiSuggestion(txn.id, category) else dao.markAiChecked(txn.id)
                if (txn.id in promptIds) promptFor(txn.id)
            }
        }

        if (ran == null) {
            // No model (deleted, switched off, or failed to load): fall back to the normal prompt.
            dao.getMany(promptIds.toList()).filter { it.needsReview }.forEach { promptFor(it.id) }
            return Result.success()
        }
        // More left than one batch: go again.
        if (pending.size == BATCH) enqueue(applicationContext)
        return Result.success()
    }

    /** Posts the tag prompt with the model's suggestion (if any) as the first button. */
    private suspend fun promptFor(id: Long) {
        val container = (applicationContext as ExpenseApp).container
        val txn = container.repository.get(id) ?: return
        if (!txn.needsReview) return
        val buttons = (listOfNotNull(txn.aiSuggestion) + container.repository.suggestedCategories(txn.timestamp)).distinct()
        container.notifier.promptForTag(txn, buttons)
    }

    companion object {
        private const val BATCH = 25
        private const val KEY_PROMPT_IDS = "prompt_ids"
        private const val UNIQUE_NAME = "ai-categorize"

        /** Queues a pass over pending payments; [promptIfUnsure] gets a tag prompt if the model can't place it. */
        fun enqueue(context: Context, promptIfUnsure: Long? = null) {
            val request = OneTimeWorkRequestBuilder<AiCategorizeWorker>()
                .setInputData(workDataOf(KEY_PROMPT_IDS to listOfNotNull(promptIfUnsure).toLongArray()))
                .build()
            // APPEND keeps every queued prompt id; each run handles whatever is pending at that point.
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
