package com.upitracker.app.llm

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.upitracker.app.categorize.Categories
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Runs the downloaded model with LiteRT-LM on the CPU. The engine (~1.5 GB of memory) is
 * loaded for one batch and closed straight after, so it is never kept in the background.
 */
class LlmCategorizer(private val context: Context, private val models: ModelManager) {

    private val mutex = Mutex()

    // LiteRT-LM objects belong to the thread that made them: one dedicated thread for the engine,
    // its conversations and closing it (database calls in between hop off and come back here).
    private val modelThread = Executors.newSingleThreadExecutor { r -> Thread(r, "on-device-ai") }.asCoroutineDispatcher()

    /** A loaded model; valid only inside [withModel]. */
    inner class Session internal constructor(
        private val engine: Engine,
        private val categories: List<String>,
        /** The model is a Qwen3: ask it to answer straight away instead of "thinking" first. */
        private val noThink: Boolean,
    ) {

        /**
         * Null for people (and anything unclear): a person's name says nothing about what was bought.
         * [yourExamples] (payee → category you picked) come after the built-in ones, closest to the
         * question, so the model follows your habits.
         */
        fun categorizePayee(name: String?, vpa: String?, yourExamples: List<Pair<String?, String>> = emptyList()): String? {
            if (name == null && vpa == null) return null
            val isBusiness = ask(LlmPrompt.kindInstruction, LlmPrompt.kindExamples, LlmPrompt.kindQuestion(name, vpa), parse = LlmPrompt::parseKind)
            if (isBusiness != true) return null
            val mine = yourExamples.map { (payee, category) -> LlmPrompt.forPayee(payee, null) to category }
            return ask(
                LlmPrompt.systemInstruction(categories), LlmPrompt.payeeExamples(categories) + mine,
                LlmPrompt.forPayee(name, vpa),
            ) { LlmPrompt.parseReply(it, categories) }
                // It already said this is a business: "Personal Transfers" or "Miscellaneous" is no answer.
                ?.takeUnless { it == Categories.PERSONAL || it == Categories.MISC }
        }

        fun categorizeNote(note: String): String? =
            ask(LlmPrompt.systemInstruction(categories), LlmPrompt.noteExamples(categories), LlmPrompt.forNote(note)) {
                LlmPrompt.parseReply(it, categories)
            }

        /** Free text (for the coach's rewording); the caller checks the result. */
        fun write(system: String, examples: List<Pair<String, String>>, prompt: String): String? =
            ask(system, examples, prompt, maxTokens = 120) { it.trim().ifEmpty { null } }

        private fun <T> ask(system: String, examples: List<Pair<String, String>>, prompt: String, maxTokens: Int = 16, parse: (String) -> T?): T? {
            // A fresh conversation per question, so earlier payments don't leak into the answer;
            // the worked examples are replayed as earlier turns.
            val config = ConversationConfig(
                systemInstruction = Contents.of(system),
                initialMessages = examples.flatMap { (q, a) -> listOf(Message.user(q), Message.model(a)) },
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 0),
                // Room for the empty "<think></think>" a Qwen3 still writes before its answer.
                maxOutputToken = if (noThink) maxTokens + 12 else maxTokens,
            )
            val question = if (noThink) "$prompt /no_think" else prompt
            val reply = engine.createConversation(config).use { it.sendMessage(question) }
            val text = reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
            return parse(text.replace(THINKING, "").trim())
        }
    }

    private companion object {
        /** A Qwen3 "thinking" block, closed or cut off by the token limit. */
        val THINKING = Regex("""(?s)<think>.*?(</think>|$)""")
    }

    /** Loads the model, runs [block], unloads. Returns null when no model is ready or it fails to load. */
    suspend fun <T> withModel(categories: List<String>, block: suspend (Session) -> T): T? = mutex.withLock {
        val path = models.readyModelPath() ?: return@withLock null
        val noThink = models.needsNoThink()
        withContext(modelThread) {
            var created: Engine? = null
            val engine = try {
                Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), cacheDir = context.cacheDir.path))
                    .also { created = it; it.initialize() }
            } catch (e: Exception) {
                runCatching { created?.close() } // free what a half-finished load allocated
                models.reportLoadFailure(e.message ?: e.javaClass.simpleName)
                return@withContext null
            }
            engine.use { block(Session(it, categories, noThink)) }
        }
    }
}
