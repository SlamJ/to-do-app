package com.slamj.klar

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

fun today() = LocalDate.now().toEpochDay()
fun minute() = LocalTime.now().let { it.hour * 60 + it.minute }

/** Everything the app knows, in one file on the phone. Used on the main thread only. */
class Store(private val app: KlarApp) {
    private val file = AtomicFile(File(app.filesDir, "klar.json"))
    /** The file was there but could not be read. Until you restore, the backup is left alone and plants are not read. */
    var unreadable by mutableStateOf(false); private set
    var data by mutableStateOf(load()); private set

    /** A file it can't read is kept beside the new one, never thrown away. */
    private fun load(): Data {
        if (!file.baseFile.exists()) return Data()
        return try { read(String(file.readFully())) } catch (e: Exception) { file.baseFile.copyTo(File(app.filesDir, "klar-unreadable.json"), true); unreadable = true; app.hold(true); Data() }
    }
    fun change(f: Data.() -> Data) {
        val old = data
        if (!save(old.f())) return
        val say = reports(old, data)
        if (say.isNotEmpty()) { say.forEach { (what, key) -> Plants.tell(app, what, key) }; plants() }
    }
    /** Puts back a backup. That is not something you ticked, so Spira hears nothing and has the last word. */
    fun restore(from: Data) { unreadable = false; app.hold(false); save(from); plants() }
    /** Reads again what the plants need. */
    fun plants() { if (!unreadable) Plants.read(app)?.let { save(data.plants(it, today())) } }
    /** The soil of a plant is still wet, so its water waits. */
    fun stillWet(key: String) { Plants.tell(app, "wet", key); plants() }
    private fun save(new: Data): Boolean {
        if (new == data) return false
        val out = file.startWrite()
        try { out.write(new.write().toByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
        data = new
        Reminder.set(app, new); app.backup.soon()
        return true
    }
}

class KlarApp : Application() {
    lateinit var store: Store; lateinit var updates: Updates; lateinit var backup: Backup
    private val state by lazy { getSharedPreferences("state", MODE_PRIVATE) }
    /** After an unreadable file, nothing is written over the backup until you restore or choose a file. */
    var held by mutableStateOf(false); private set
    fun hold(on: Boolean) { held = on; state.edit().putBoolean("hold", on).apply() }

    override fun onCreate() {
        super.onCreate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        held = state.getBoolean("hold", false)
        store = Store(this); backup = Backup(this, scope); updates = Updates(this, scope)
        Agenda.refresh(this, store.data); Reminder.set(this, store.data)
    }
}

/** What a notification or shortcut asked for. */
sealed interface Ask { data class Add(val text: String, val back: Boolean) : Ask; data object Evening : Ask; data class Focus(val task: Long) : Ask }

class MainActivity : ComponentActivity() {
    private val app get() = application as KlarApp
    private var ask by mutableStateOf<Ask?>(null)
    /** Read again whenever you come back, so a new day shows at once. */
    private var clock by mutableStateOf(today() to minute())

    /** Goes up each time you come back, to read the calendar again. */
    private var visits by mutableIntStateOf(0)

    private fun bars() { enableEdgeToEdge(); window.isNavigationBarContrastEnforced = false }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); bars() }
    private fun look(i: Intent) { when (i.action) { ADD -> ask = Ask.Add("", i.getBooleanExtra("back", false)); EVENING -> ask = Ask.Evening
        // Something shared is one task, however many lines it has.
        Intent.ACTION_SEND -> ask = Ask.Add(listOfNotNull(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT)).distinct().joinToString(" ").replace(Regex("\\s+"), " ").trim().take(500), true)
        FOCUS -> ask = Ask.Focus(i.getLongExtra("task", 0)) } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); look(intent) }
    private fun tick() { val now = today() to minute(); if (now.first != clock.first) app.store.change { tidy(now.first) }; clock = now }
    override fun onStart() { super.onStart(); app.store.plants(); app.store.change { tidy(today()) }; tick(); visits++; app.updates.shown(); app.backup.opened(); Reminder.opened(this) }
    override fun onStop() { super.onStop(); app.updates.hidden() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bars(); if (savedInstanceState == null) look(intent)
        setContent {
            LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(20_000); tick() } }
            Theme { Surface(color = MaterialTheme.colorScheme.background) { App(app, clock.first, clock.second, visits, ask) { ask = null } } }
        }
    }
    companion object {
        const val ADD = "com.slamj.klar.ADD"; const val FOCUS = "com.slamj.klar.FOCUS"; const val EVENING = "com.slamj.klar.EVENING"
        fun focus(c: Context, task: Long): Intent = Intent(c, MainActivity::class.java).setAction(FOCUS).putExtra("task", task).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
fun Theme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFA9C3EC), onPrimary = Color(0xFF14305A), primaryContainer = Color(0xFF2B4469), onPrimaryContainer = Color(0xFFDCE7FA),
        secondaryContainer = Color(0xFF354357), onSecondaryContainer = Color(0xFFDDE4EF), tertiary = Color(0xFFF2C46D),
        tertiaryContainer = Color(0xFF4A3C1D), onTertiaryContainer = Color(0xFFFBE7BF),
        background = Color(0xFF15181D), onBackground = Color(0xFFE8E8E4), surface = Color(0xFF15181D), onSurface = Color(0xFFE8E8E4),
        surfaceVariant = Color(0xFF3F4650), onSurfaceVariant = Color(0xFFBCC2CB), surfaceContainerLow = Color(0xFF1B1F25), surfaceContainer = Color(0xFF1D2127), surfaceContainerHigh = Color(0xFF242930), surfaceContainerHighest = Color(0xFF242930),
    ) else lightColorScheme(
        primary = Color(0xFF34507A), onPrimary = Color.White, primaryContainer = Color(0xFFD8E3F5), onPrimaryContainer = Color(0xFF1B3358),
        secondaryContainer = Color(0xFFDDE4EF), onSecondaryContainer = Color(0xFF24344D), tertiary = Color(0xFF8A5F0A),
        tertiaryContainer = Color(0xFFFBE9C4), onTertiaryContainer = Color(0xFF4B3507),
        background = Color(0xFFF5F2EB), onBackground = Color(0xFF242932), surface = Color(0xFFF5F2EB), onSurface = Color(0xFF242932),
        surfaceVariant = Color(0xFFE2DFD6), onSurfaceVariant = Color(0xFF575E69), surfaceContainerLow = Color(0xFFFBF9F4), surfaceContainer = Color(0xFFECE8DF), surfaceContainerHigh = Color(0xFFFBF9F4), surfaceContainerHighest = Color(0xFFFFFEFA),
    )
    MaterialTheme(colors, content = content)
}
