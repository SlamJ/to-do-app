package com.slamj.klar

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Keeps one file up to date, where you chose it, for example in Google Drive. */
class Backup(private val app: KlarApp, private val scope: CoroutineScope) {
    private val kept = app.getSharedPreferences("backup", Context.MODE_PRIVATE)
    var file by mutableStateOf(kept.getString("file", null)?.let(Uri::parse)); private set
    var at by mutableStateOf(kept.getString("at", null)); private set
    var problem by mutableStateOf<String?>(null); private set
    private var waiting: Job? = null; private val gate = Mutex()

    /** After a change, once things are quiet. */
    fun soon(delayMs: Long = 2500) {
        kept.edit().putBoolean("due", true).apply()
        if (file == null) return
        waiting?.cancel(); waiting = scope.launch { delay(delayMs); gate.withLock { write() } }
    }
    /** If the last try failed, or the app was closed too soon. */
    fun opened() { if (file != null && kept.getBoolean("due", false)) soon(0) }

    private suspend fun write() {
        val to = file ?: return; if (app.held) return; val text = app.store.data.write()
        val failed = withContext(Dispatchers.IO) { runCatching {
            app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) }
            check(text(to) == text) { "The file is not what was written." }
        }.exceptionOrNull() }
        if (failed is CancellationException) throw failed
        if (failed != null) { problem = "The last backup didn't work. The app tries again when you open it. If it keeps failing, choose the file again."; return }
        val now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH))
        problem = null; at = now; kept.edit().putString("at", now).putBoolean("due", false).apply()
    }
    private fun text(from: Uri) = app.contentResolver.openInputStream(from)!!.use { String(it.readNBytes(5_000_000)) }

    fun use(to: Uri) {
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION; val old = file
        runCatching { app.contentResolver.takePersistableUriPermission(to, both) }
        if (old != null && old != to) runCatching { app.contentResolver.releasePersistableUriPermission(old, both) }
        file = to; app.hold(false); kept.edit().putString("file", to.toString()).apply(); soon(0)
    }
    /** What is in the file, or null if it isn't a backup of this app. */
    suspend fun look(from: Uri): Data? = withContext(Dispatchers.IO) { runCatching { read(text(from)) }.getOrNull() }
}
