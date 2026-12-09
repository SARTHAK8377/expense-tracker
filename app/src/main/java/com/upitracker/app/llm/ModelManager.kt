package com.upitracker.app.llm

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** A model the app can download for you; [sha256] is checked before it is ever loaded. */
data class DownloadableModel(val name: String, val url: String, val sizeBytes: Long, val fileName: String, val sha256: String)

sealed interface ModelState {
    data object None : ModelState
    data class Downloading(val downloaded: Long, val total: Long) : ModelState
    data class Importing(val copied: Long, val total: Long) : ModelState
    /** Checking a finished download against its published fingerprint. */
    data object Verifying : ModelState
    data class Ready(val name: String, val sizeBytes: Long, val enabled: Boolean) : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Owns the single on-device model file: download (Android DownloadManager, so it survives the
 * app closing and resumes on flaky networks), import from phone storage, and delete.
 */
class ModelManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("llm", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val dir: File = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    private val _state = MutableStateFlow<ModelState>(ModelState.None)
    val state: StateFlow<ModelState> = _state

    init {
        // Off the main thread: the app often starts in the background for an incoming SMS.
        scope.launch { refresh() }
    }

    /** Ready and switched on, from the last known state (no disk or DownloadManager calls: safe on the main thread). */
    fun isReadyCached(): Boolean = (_state.value as? ModelState.Ready)?.enabled == true

    /** Path of a usable model when AI categorization is switched on, else null. */
    fun readyModelPath(): String? {
        refresh()
        val ready = _state.value as? ModelState.Ready ?: return null
        return if (ready.enabled) prefs.getString(KEY_PATH, null) else null
    }

    fun isReady(): Boolean = readyModelPath() != null

    /** Re-reads download progress and file state. Cheap; the Settings screen calls it every second while downloading. */
    fun refresh() {
        val downloadId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId >= 0) {
            _state.value = checkDownload(downloadId)
            return
        }
        if (_state.value is ModelState.Importing || _state.value is ModelState.Verifying) return
        val path = prefs.getString(KEY_PATH, null)
        val file = path?.let(::File)
        // A download that was never checked (app closed mid-check): check it before using it.
        val expected = prefs.getString(KEY_SHA256, null)
        if (file != null && file.exists() && expected != null && !prefs.getBoolean(KEY_VERIFIED, false)) {
            _state.value = verify(file, expected)
            return
        }
        _state.value = when {
            file != null && file.exists() -> ModelState.Ready(
                prefs.getString(KEY_NAME, null) ?: file.name, file.length(), prefs.getBoolean(KEY_ENABLED, true),
            )
            prefs.getString(KEY_ERROR, null) != null -> ModelState.Failed(prefs.getString(KEY_ERROR, null)!!)
            else -> ModelState.None
        }
    }

    /**
     * Qwen3 "thinks out loud" before answering unless the prompt says /no_think: slower, and the
     * short answers this app asks for would be cut off. True for the installed model if it's a Qwen3.
     */
    fun needsNoThink(): Boolean =
        listOfNotNull(prefs.getString(KEY_NAME, null), prefs.getString(KEY_PATH, null)).any { it.contains("qwen3", ignoreCase = true) }

    fun startDownload(model: DownloadableModel = QWEN3_0_6B) {
        clearFiles()
        val target = File(dir, model.fileName)
        val request = DownloadManager.Request(model.url.toUri())
            .setTitle("AI model for Expense Tracker")
            .setDescription("${model.name}, ${model.sizeBytes / 1_000_000} MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(target))
        val id = downloads.enqueue(request)
        prefs.edit {
            putLong(KEY_DOWNLOAD_ID, id)
            putString(KEY_PATH, target.absolutePath)
            putString(KEY_NAME, model.name)
            putLong(KEY_EXPECTED_SIZE, model.sizeBytes)
            putString(KEY_SHA256, model.sha256)
            remove(KEY_VERIFIED)
            remove(KEY_ERROR)
        }
        refresh()
    }

    /** Copies a `.litertlm` file the user picked into app storage. */
    suspend fun importFrom(uri: Uri) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val (displayName, size) = resolver.query(uri, null, null, null, null)?.use { c ->
            val nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeCol = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst()) c.getString(nameCol).orEmpty() to (if (sizeCol >= 0) c.getLong(sizeCol) else -1L)
            else "" to -1L
        } ?: ("" to -1L)

        if (!displayName.endsWith(".litertlm", ignoreCase = true)) {
            fail("That isn't a .litertlm model file ($displayName).")
            return@withContext
        }
        clearFiles()
        val target = File(dir, displayName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        // Copy under a temporary name and rename at the end, so a copy cut short (app killed,
        // storage full) never sits under the real name looking like a ready model.
        val partial = File(dir, target.name + ".part")
        _state.value = ModelState.Importing(0, size)
        try {
            resolver.openInputStream(uri)!!.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (copied % (32L shl 20) < read) _state.value = ModelState.Importing(copied, size)
                    }
                }
            }
            check(size <= 0 || partial.length() == size) { "only ${partial.length()} of $size bytes arrived" }
            check(partial.renameTo(target)) { "couldn't save it" }
            prefs.edit {
                putString(KEY_PATH, target.absolutePath)
                putString(KEY_NAME, displayName.removeSuffix(".litertlm"))
                putBoolean(KEY_ENABLED, true)
                remove(KEY_SHA256) // a file you picked yourself has no published fingerprint
                remove(KEY_ERROR)
            }
            _state.value = ModelState.None
            refresh()
            AiCategorizeWorker.enqueue(context)
        } catch (e: Exception) {
            partial.delete()
            target.delete()
            fail("Couldn't copy the file: ${e.message}")
        }
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, enabled) }
        refresh()
    }

    /** Remembers that the model file wouldn't load, so Settings can say so. */
    fun reportLoadFailure(message: String) {
        prefs.edit { putBoolean(KEY_ENABLED, false); putString(KEY_ERROR, "The model couldn't be loaded: $message") }
        refresh()
    }

    fun delete() {
        clearFiles()
        prefs.edit().clear().apply()
        refresh()
    }

    private fun checkDownload(id: Long): ModelState {
        downloads.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return finishDownload(failed = "The download was cancelled.")
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                .takeIf { it > 0 } ?: prefs.getLong(KEY_EXPECTED_SIZE, -1L)
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> finishDownload(failed = null)
                DownloadManager.STATUS_FAILED -> {
                    val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    finishDownload(failed = "The download failed (code $reason). Check your connection and storage space, then try again.")
                }
                else -> ModelState.Downloading(done, total)
            }
        }
        return finishDownload(failed = "The download was cancelled.")
    }

    private fun finishDownload(failed: String?): ModelState {
        val file = prefs.getString(KEY_PATH, null)?.let(::File)
        val expected = prefs.getLong(KEY_EXPECTED_SIZE, -1L)
        val error = failed ?: if (file == null || !file.exists() || (expected > 0 && file.length() != expected)) {
            "The downloaded file is incomplete. Try again."
        } else {
            null
        }
        prefs.edit {
            remove(KEY_DOWNLOAD_ID)
            if (error != null) {
                remove(KEY_PATH)
                putString(KEY_ERROR, error)
            }
        }
        if (error != null) {
            file?.delete()
            return ModelState.Failed(error)
        }
        val sha = prefs.getString(KEY_SHA256, null) ?: return ready(file!!)
        return verify(file!!, sha)
    }

    /** Marks a checked model usable and sorts what's waiting. */
    private fun ready(file: File): ModelState {
        prefs.edit { putBoolean(KEY_ENABLED, true); putBoolean(KEY_VERIFIED, true) }
        AiCategorizeWorker.enqueue(context)
        return ModelState.Ready(prefs.getString(KEY_NAME, null) ?: file.name, file.length(), enabled = true)
    }

    /**
     * Checks [file] against the published SHA-256 in the background (1.6 GB takes a few seconds)
     * before the native runtime ever loads it. A mismatch deletes it.
     */
    private fun verify(file: File, expectedSha256: String): ModelState {
        scope.launch {
            val actual = runCatching { sha256(file) }.getOrNull()
            _state.value = if (actual.equals(expectedSha256, ignoreCase = true)) {
                ready(file)
            } else {
                file.delete()
                val message = "The downloaded model didn't match the published file, so it was deleted. Try downloading again."
                prefs.edit { remove(KEY_PATH); putString(KEY_ERROR, message) }
                ModelState.Failed(message)
            }
        }
        return ModelState.Verifying
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fail(message: String) {
        prefs.edit { putString(KEY_ERROR, message) }
        _state.value = ModelState.Failed(message)
    }

    private fun clearFiles() {
        prefs.getLong(KEY_DOWNLOAD_ID, -1L).takeIf { it >= 0 }?.let { downloads.remove(it) }
        // The path goes too: the file it pointed at is gone.
        prefs.edit { remove(KEY_DOWNLOAD_ID); remove(KEY_PATH); remove(KEY_VERIFIED) }
        dir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        /**
         * The default: Google's LiteRT build of Qwen3 0.6B (Apache-2.0, no login needed). About a
         * third of the size of Qwen 2.5 1.5B and quicker; a newer generation, so close for short shop names.
         */
        val QWEN3_0_6B = DownloadableModel(
            name = "Qwen3 0.6B",
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/8768ea43e6d801ee0d353e5036007e6790a2ba05/" +
                "Qwen3-0.6B.litertlm",
            sizeBytes = 613_722_264L,
            fileName = "qwen3-0.6b.litertlm",
            sha256 = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
        )

        /** The larger option: Google's LiteRT build of Qwen 2.5 1.5B Instruct (Apache-2.0, no login needed). */
        val QWEN_2_5_1_5B = DownloadableModel(
            name = "Qwen 2.5 1.5B",
            // Pinned to one commit, so the file can't change under us; checked against its SHA-256.
            url = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/" +
                "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            sizeBytes = 1_597_922_856L,
            fileName = "qwen2.5-1.5b-instruct-q8.litertlm",
            sha256 = "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e",
        )

        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_PATH = "path"
        private const val KEY_NAME = "name"
        private const val KEY_EXPECTED_SIZE = "expected_size"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ERROR = "error"
        private const val KEY_SHA256 = "sha256"
        private const val KEY_VERIFIED = "verified"
    }
}
