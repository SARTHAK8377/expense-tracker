package com.upitracker.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.upitracker.app.ExpenseApp
import com.upitracker.app.llm.AiCategorizeWorker
import kotlinx.coroutines.launch

/** Handles the category buttons and the note reply on the tag notification. */
class TagActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L).takeIf { it >= 0 } ?: return
        val container = (context.applicationContext as ExpenseApp).container
        // The note action's intent is mutable (inline reply needs it), so another app could slip a
        // category extra into it: only the category buttons may carry one.
        val category = intent.getStringExtra(EXTRA_CATEGORY)?.takeIf { intent.action?.startsWith("tag:") == true }
        val note = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_NOTE)?.toString()?.trim()?.take(80)

        val pending = goAsync()
        container.appScope.launch {
            try {
                when {
                    category != null -> if (category in container.repository.categoryNames()) {
                        container.repository.tag(id, category, note = null, alwaysForPayee = false)
                    }
                    !note.isNullOrEmpty() -> {
                        val categorized = container.repository.addNote(id, note)
                        // "for Diwali diyas" isn't in the keyword list; the on-device model may still place it.
                        if (!categorized && container.models.isReady()) AiCategorizeWorker.enqueue(context)
                    }
                }
                container.notifier.cancel(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val KEY_NOTE = "note"
        private const val EXTRA_ID = "txn_id"
        private const val EXTRA_CATEGORY = "category"

        fun categoryIntent(context: Context, id: Long, category: String) =
            Intent(context, TagActionReceiver::class.java)
                .setAction("tag:$id:$category")
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_CATEGORY, category)

        fun noteIntent(context: Context, id: Long) =
            Intent(context, TagActionReceiver::class.java)
                .setAction("note:$id")
                .putExtra(EXTRA_ID, id)
    }
}
