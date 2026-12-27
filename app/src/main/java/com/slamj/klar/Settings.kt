package com.slamj.klar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
private fun Note(s: String, wrong: Boolean = false) = Text(s, color = if (wrong) MaterialTheme.colorScheme.error else muted)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: KlarApp, back: () -> Unit) {
    val store = app.store; val d = store.data; val b = app.backup; val scope = rememberCoroutineScope(); val gap = Arrangement.spacedBy(8.dp)
    var picking by remember { mutableIntStateOf(-1) }; var found by remember { mutableStateOf<Data?>(null) }; var bad by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(b::use) }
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

        Heading("Calendar")
        val here = LocalContext.current; var refused by remember { mutableStateOf(false) }
        val permit = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> refused = !ok; if (ok) store.change { copy(calendar = true) } }
        val shown = d.calendar && Agenda.allowed(here)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text("Show my calendar", style = type.titleMedium); Note("Events from Google Calendar and other calendars on this phone. Klar only reads them.") }
            Switch(shown, { on -> if (!on) store.change { copy(calendar = false) } else if (Agenda.allowed(here)) store.change { copy(calendar = true) } else permit.launch(android.Manifest.permission.READ_CALENDAR) }, Modifier.semantics { contentDescription = "Show my calendar" })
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
        val m = app.updates; val u = m.now; val context = LocalContext.current; var ask by remember { mutableStateOf(false) }
        Note("You have version ${BuildConfig.VERSION_NAME}. " + when (u.step) {
            UpdateStep.OFF -> "The app can look for new ones on GitHub, and asks before it installs one."
            UpdateStep.IDLE -> if (u.checked && u.problem == null) "That is the newest." else "The app looks for new ones, and asks before it installs one."
            UpdateStep.CHECKING -> "Looking for a new one…"; else -> "Version ${u.found?.name} is out. Your tasks stay."
        })
        u.problem?.let { Note(it, true) }
        if (ask) UpdateKey(m) { ask = false }
        else FlowRow(horizontalArrangement = gap) {
            if (u.step == UpdateStep.OFF || u.keyRefused) Button({ ask = true }) { Text(if (u.keyRefused) "Use a new key" else "Turn on") }
            else if (u.found != null) UpdateButton(m)
            else FilledTonalButton({ m.check() }, enabled = u.step == UpdateStep.IDLE) { Text("Check now") }
            TextButton({ openReleases(context) }) { Text("Open the releases") }
            if (u.step != UpdateStep.OFF) TextButton({ m.turnOff() }) { Text("Turn off and forget the key") }
        }

        if (d.recipes.isNotEmpty()) {
            Heading("Saved steps")
            Note("From tasks you broke down before.")
            d.recipes.forEach { r -> Row(verticalAlignment = Alignment.CenterVertically) { Text("${r.title} (${r.steps.size})", Modifier.weight(1f)); IconButton({ store.change { copy(recipes = recipes - r) } }) { Icon(Icons.Rounded.Close, "Forget ${r.title}") } } }
        }
    }
    if (picking >= 0) TimeDialog(d.starts[picking], { picking = -1 }) { new -> store.change { copy(starts = starts.mapIndexed { i, s -> if (i == picking) new else s }) }; picking = -1 }
    found?.let { f -> AlertDialog({ found = null }, title = { Text("Restore this backup?") }, text = { Text("It has ${f.tasks.count { it.open }} open tasks. They replace everything that is in the app now, which has ${d.tasks.count { it.open }}.") },
        confirmButton = { TextButton({ store.change { f.tidy(today()) }; found = null }) { Text("Replace") } }, dismissButton = { TextButton({ found = null }) { Text("Cancel") } }) }
}

/** Shows what is new and asks, before anything is downloaded. */
@Composable
fun UpdateButton(m: Updates) {
    val u = m.now; var ask by remember { mutableStateOf<Release?>(null) }
    Button({ ask = u.found }, enabled = u.step == UpdateStep.FOUND) { Text(when (u.step) { UpdateStep.DOWNLOADING -> "Downloading…"; UpdateStep.INSTALLING -> "Installing…"; else -> "Update" }) }
    ask?.let { r ->
        AlertDialog({ ask = null }, title = { Text("Update to ${r.name}?") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(r.notes.ifEmpty { "This version has no description." })
                Note("%.1f MB from GitHub. Android asks once more before it installs. The app closes, and your tasks stay.".format(java.util.Locale.ENGLISH, r.size / 1e6))
            }
        }, confirmButton = { TextButton({ ask = null; m.install(r) }) { Text("Download and install") } }, dismissButton = { TextButton({ ask = null }) { Text("Not now") } })
    }
}

@Composable
private fun UpdateKey(m: Updates, close: () -> Unit) {
    val context = LocalContext.current; var key by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    Note("The releases are private, so the app needs its own key. It can only read this one repository, and stays encrypted on this phone.\n\n1. Tap Make a key and sign in to GitHub. Most of the form is filled in.\n2. Under Repository access, choose Only select repositories, then to-do-app.\n3. Check that Contents is on Read-only, and generate the key.\n4. Copy it and paste it here.")
    FilledTonalButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new?name=Klar%20updates&contents=read&expires_in=366"))) } }) { Text("Make a key") }
    OutlinedTextField(key, { key = it; wrong = null }, Modifier.fillMaxWidth(), label = { Text("GitHub key") }, singleLine = true, isError = wrong != null, supportingText = wrong?.let { { Text(it) } }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ busy = true; m.turnOn(key) { busy = false; wrong = it; if (it == null) close() } }, enabled = key.isNotBlank() && !busy) { Text(if (busy) "Checking…" else "Save key") }
        TextButton(close) { Text("Cancel") }
    }
}

/** In the GitHub app, which is signed in and can see the private repository. Without it, in the browser. */
private fun openReleases(context: Context) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/SlamJ/to-do-app/releases"))
    try { context.startActivity(Intent(page).setPackage("com.github.android")) } catch (e: ActivityNotFoundException) { runCatching { context.startActivity(page) } }
}
