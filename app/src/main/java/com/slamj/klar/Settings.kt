package com.slamj.klar

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
private fun Note(s: String, wrong: Boolean = false) = Text(s, color = if (wrong) MaterialTheme.colorScheme.error else muted)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: KlarApp, back: () -> Unit) {
    val store = app.store; val d = store.data; val b = app.backup; val scope = rememberCoroutineScope(); val gap = Arrangement.spacedBy(8.dp)
    var picking by remember { mutableIntStateOf(-1) }; var found by remember { mutableStateOf<Data?>(null) }; var bad by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) scope.launch {
        // A backup with tasks, chosen while there are none: offer to restore it instead of writing over it.
        val there = if (app.held || d.tasks.none { it.plant.isEmpty() }) b.look(uri) else null
        // It is only used once you restore it, so it is never written over.
        if (there != null && there.tasks.isNotEmpty()) { offered = uri; found = there } else b.use(uri)
    } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { found = b.look(uri); bad = found == null } }
    SubPage("Settings", back) {
        Heading("Reminders")
        Note("A reminder with a time comes back until you tap Done, Snooze or Not today. How often?")
        FlowRow(horizontalArrangement = gap) { listOf(10, 15, 30).forEach { m -> FilterChip(d.every == m, { store.change { copy(every = m) } }, { Text("Every $m min") }) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text("Start of each part of the day", style = type.titleMedium); Note("The morning one tells you everything planned for the day.") }
            Switch(d.partsOn, { store.change { copy(partsOn = it) } }, Modifier.semantics { contentDescription = "Start of each part of the day" })
        }
        if (d.partsOn) FlowRow(horizontalArrangement = gap) { d.starts.forEachIndexed { i, m -> OutlinedButton({ picking = i }) { Text("${Part.entries[i + 1].label} ${clockText(m)}") } } }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text("Evening", style = type.titleMedium); Note("Shows what you got done, and lets you pick up to three things for tomorrow.") }
            Switch(d.wind >= 0, { on -> store.change { copy(wind = if (on) Data().wind else -1) } }, Modifier.semantics { contentDescription = "Evening" })
        }
        if (d.wind >= 0) OutlinedButton({ picking = 3 }) { Text("Evening ${clockText(d.wind)}") }

        Heading("Add from anywhere")
        Note("Share a text or link from another app to Klar, or use a button in the quick settings, where Wi-Fi is.")
        val tiles = LocalContext.current
        FilledTonalButton({ tiles.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(android.content.ComponentName(tiles, QuickAdd::class.java), tiles.getString(R.string.add), android.graphics.drawable.Icon.createWithResource(tiles, R.drawable.ic_note), tiles.mainExecutor) { r ->
            if (r == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) android.widget.Toast.makeText(tiles, "It's already there", android.widget.Toast.LENGTH_SHORT).show()
        } }) { Text("Add the button") }

        Heading("Calendar")
        val here = LocalContext.current; var refused by remember { mutableStateOf(false) }
        val permit = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> refused = !ok; if (ok) store.change { copy(calendar = true) } }
        val shown = d.calendar && Agenda.allowed(here)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text("Show my calendar", style = type.titleMedium); Note("Events from Google Calendar and other calendars on this phone. Klar only reads them.") }
            Switch(shown, { on -> if (!on) store.change { copy(calendar = false) } else if (Agenda.allowed(here)) store.change { copy(calendar = true) } else permit.launch(android.Manifest.permission.READ_CALENDAR) }, Modifier.semantics { contentDescription = "Show my calendar" })
        }
        if (shown) {
            Note("Reminder to get ready, before you have to leave. Tap an event on Today to set how long you travel.")
            FlowRow(horizontalArrangement = gap) { listOf(0, 15, 30, 60).forEach { m -> FilterChip(d.ready == m, { store.change { copy(ready = m) } }, { Text(if (m == 0) "Off" else lengthText(m)) }) } }
        }
        if (refused) { Note("Android didn't allow it. You can change that under Permissions.", true); TextButton({ runCatching { here.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${here.packageName}"))) } }) { Text("Open Android's settings") } }

        Heading("Backup")
        Note(if (b.file == null) "Pick a place in Google Drive once. After that the app keeps your tasks up to date there by itself. It can only touch that one file." else "Your tasks are copied after every change. " + (b.at?.let { "Up to date: $it." } ?: "The first copy is on its way."))
        b.problem?.let { Note(it, true) }
        FlowRow(horizontalArrangement = gap) {
            Button({ create.launch("klar-backup.json") }) { Text(if (b.file == null) "Choose a file in Drive" else "Change file") }
            TextButton({ bad = false; open.launch(arrayOf("*/*")) }) { Text("Restore a backup") }
        }
        if (bad) Note("This file isn't a backup of this app. Nothing was changed.", true)

        Heading("Updates")
        val m = app.updates; val u = m.now
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text("Look for updates", style = type.titleMedium); Note("When you open the app. It asks before it downloads anything.") }
            Switch(m.auto, { m.automatic(it) }, Modifier.semantics { contentDescription = "Look for updates" })
        }
        Note("You have version ${BuildConfig.VERSION_NAME}." + if (u.found != null) " Version ${u.found.name} is out." else if (u.checked) " That is the newest." else "")
        if (u.found != null) UpdateButton(m) else {
            u.problem?.let { Note(it, true) }
            FilledTonalButton({ m.check() }, enabled = u.step == UpdateStep.IDLE) { Text(if (u.step == UpdateStep.CHECKING) "Checking…" else "Check now") }
        }

        if (d.recipes.isNotEmpty()) {
            Heading("Saved steps")
            Note("From tasks you broke down before.")
            d.recipes.forEach { r -> Row(verticalAlignment = Alignment.CenterVertically) { Text("${r.title} (${r.steps.size})", Modifier.weight(1f)); IconButton({ store.change { copy(recipes = recipes - r) } }) { Icon(Icons.Rounded.Close, "Forget ${r.title}") } } }
        }
    }
    if (picking >= 0) TimeDialog(if (picking == 3) d.wind else d.starts[picking], { picking = -1 }) { new -> store.change { if (picking == 3) copy(wind = new) else copy(starts = starts.mapIndexed { i, s -> if (i == picking) new else s }) }; picking = -1 }
    found?.let { f -> AlertDialog({ found = null; offered = null }, title = { Text("Restore this backup?") }, text = { Text("It has ${f.tasks.count { it.open }} open tasks. They replace everything that is in the app now, which has ${d.tasks.count { it.open }}.") },
        confirmButton = { TextButton({ store.restore(f.tidy(today())); offered?.let(b::use); found = null; offered = null }) { Text("Replace") } }, dismissButton = { TextButton({ found = null; offered = null }) { Text("Cancel") } }) }
}

/** Shows what is new and asks, before anything is downloaded. */
@Composable
private fun UpdateDialog(r: Release, close: () -> Unit, install: () -> Unit) = AlertDialog(close, title = { Text("Update to ${r.name}?") }, text = {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Text(r.notes.ifEmpty { "This version has no description." })
        Note("%.1f MB from GitHub. Android asks once more before it installs. The app closes, and your tasks stay.".format(java.util.Locale.ENGLISH, r.size / 1e6))
    }
}, confirmButton = { Button({ close(); install() }) { Text("Update") } }, dismissButton = { TextButton(close) { Text("Later") } })

/** Once each time the app starts. After Later, the button on Today stays. */
@Composable
fun UpdatePopup(m: Updates) {
    val r = m.now.found ?: return
    if (m.now.step == UpdateStep.FOUND && !m.asked) UpdateDialog(r, { m.asked = true }) { m.install(r) }
}

@Composable
fun UpdateButton(m: Updates) {
    val u = m.now; var ask by remember { mutableStateOf<Release?>(null) }
    u.problem?.let { Note(it, true) }
    Button({ ask = u.found }, enabled = u.step == UpdateStep.FOUND) { Text(when (u.step) { UpdateStep.DOWNLOADING -> "Downloading…"; UpdateStep.INSTALLING -> "Installing…"; else -> "Update" }) }
    ask?.let { r -> UpdateDialog(r, { ask = null }) { m.asked = true; m.install(r) } }
}
