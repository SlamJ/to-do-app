package com.slamj.klar

import android.Manifest
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val type @Composable get() = MaterialTheme.typography
val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
fun clockText(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
fun dayText(day: Long, today: Long) = when (day) { today -> "Today"; today + 1 -> "Tomorrow"; else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)) }
fun things(n: Int) = "$n ${if (n == 1) "thing" else "things"}"
fun repeatText(days: Int) = when (days) { EVERY_DAY -> "every day"; 31 -> "on weekdays"; 96 -> "at weekends"; else -> "every " + java.time.DayOfWeek.entries.filter { days shr (it.value - 1) and 1 == 1 }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) } }

@Composable
fun Tile(modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHighest, content: @Composable ColumnScope.() -> Unit) =
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(color)) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp), content = content) }

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 60.dp), enabled) { Text(text, style = type.titleMedium, textAlign = TextAlign.Center) }

@Composable
fun Heading(s: String) = Text(s, Modifier.padding(top = 8.dp).semantics { heading() }, style = type.titleMedium, color = MaterialTheme.colorScheme.primary)

@Composable
fun SubPage(title: String, back: () -> Unit, action: @Composable () -> Unit = {}, bottom: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text(title, Modifier.weight(1f), style = type.titleLarge); action()
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp), Arrangement.spacedBy(16.dp), content = content)
        bottom()
    }
}

@Composable
fun App(app: KlarApp, today: Long, minute: Int, ask: Ask?, asked: () -> Unit) {
    val store = app.store; val scope = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }
    // "", "settings", "edit" or "focus", with the task it is about.
    var page by rememberSaveable { mutableStateOf("") }; var about by rememberSaveable { mutableLongStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }; var adding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ask) { when (ask) { Ask.Add -> { page = ""; adding = true }; is Ask.Focus -> { adding = false; about = ask.task; page = "focus" }; null -> {} }; if (ask != null) asked() }
    val go = { p: String, id: Long -> about = id; page = p }
    /** Does something to a task, and offers to take it back. */
    fun undoable(what: String, t: Task, f: Data.() -> Data) {
        store.change(f)
        scope.launch { snack.currentSnackbarData?.dismiss(); if (snack.showSnackbar(what, "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) store.change { putBack(t) } }
    }
    val d = store.data; val context = LocalContext.current; var events by remember { mutableStateOf(emptyList<Event>()) }
    LaunchedEffect(d.calendar, today, minute) { events = if (d.calendar) withContext(Dispatchers.IO) { Agenda.read(context, today, 14) } else emptyList() }
    Box(Modifier.fillMaxSize()) {
        when (page) {
            "settings" -> SettingsScreen(app) { page = "" }
            "edit" -> { val t = d.task(about); if (t == null) LaunchedEffect(Unit) { page = "" } else key(t.id) { EditScreen(store, t, today, { page = "" }) { undoable("Deleted", t) { remove(t.id) }; page = "" } } }
            "focus" -> key(about) { FocusScreen(store, about, today, minute) { page = "" } }
            else -> Scaffold(
                bottomBar = { NavigationBar { listOf("Today" to Icons.Rounded.WbSunny, "Coming up" to Icons.Rounded.CalendarMonth, "Later" to Icons.Rounded.Inbox).forEachIndexed { i, (name, icon) -> NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(name) }) } } },
                floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Rounded.Add, "Add") }, text = { Text("Add") }) },
            ) { pad ->
                val m = Modifier.padding(pad)
                when (tab) {
                    0 -> TodayScreen(app, today, minute, events, m, go, ::undoable)
                    1 -> ComingScreen(store, today, events, m, go)
                    else -> LaterScreen(store, today, m, go)
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = if (page == "") 80.dp else 8.dp))
    }
    // Never in the middle of a task.
    if (page == "" && !adding) UpdatePopup(app.updates)
    if (adding) AddSheet(tab == 0, { adding = false }) { text, day -> store.change { add(text, day) }; adding = false }
}

@Composable
private fun List(modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** A task with its box. Its steps open with the arrow, so a long list stays short. */
@Composable
fun TaskRow(store: Store, t: Task, today: Long, open: () -> Unit) {
    val view = LocalView.current; var steps by rememberSaveable(t.id) { mutableStateOf(false) }
    fun buzz() = view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Row(Modifier.clickable(onClickLabel = "Change", onClick = open).heightIn(min = 64.dp).padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(!t.open, { buzz(); store.change { if (t.open) finish(t.id, today) else reopen(t.id) } }, Modifier.semantics { contentDescription = t.title })
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(t.title, Modifier.alpha(if (t.open) 1f else .6f), style = type.titleMedium, textDecoration = if (t.open) null else TextDecoration.LineThrough)
                val about = listOfNotNull(if (t.time >= 0) clockText(t.time) else null, if (t.days != 0) repeatText(t.days) else null, if (t.steps.isNotEmpty() && t.open) "${t.steps.count { it.done }} of ${t.steps.size} steps" else null)
                if (t.open && about.isNotEmpty()) Text(about.joinToString(" · "), color = muted, style = type.bodyMedium)
                if (t.open && !steps) t.step?.let { Text("Next: ${it.text}", color = MaterialTheme.colorScheme.primary, style = type.bodyMedium) }
            }
            if (t.steps.isNotEmpty() && t.open) IconButton({ steps = !steps }) { Icon(if (steps) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (steps) "Hide steps" else "Show steps") }
        }
        AnimatedVisibility(steps && t.open) { Column(Modifier.padding(start = 28.dp, end = 12.dp, bottom = 8.dp)) { t.steps.forEachIndexed { i, s -> StepRow(s) { buzz(); store.change { tick(t.id, i, today) } } } } }
    }
}

@Composable
fun StepRow(s: Step, tick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = tick), verticalAlignment = Alignment.CenterVertically) {
    Checkbox(s.done, { tick() }); Text(s.text, Modifier.alpha(if (s.done) .6f else 1f), textDecoration = if (s.done) TextDecoration.LineThrough else null, style = type.bodyLarge)
}

private const val FULL = 5

@Composable
private fun TodayScreen(app: KlarApp, today: Long, minute: Int, events: List<Event>, m: Modifier, go: (String, Long) -> Unit, undoable: (String, Task, Data.() -> Data) -> Unit) {
    val store = app.store; val d = store.data; val context = LocalContext.current
    val now = d.now(today, minute); val later = d.laterToday(today, minute); val left = d.left(today); val done = d.tasks.filter { it.done == today }
    var showLater by rememberSaveable { mutableStateOf(false) }; var showDone by rememberSaveable { mutableStateOf(false) }; var choosing by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(Reminder.allowed(context)) }
    LaunchedEffect(minute) { allowed = Reminder.allowed(context) }
    val permit = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        // Android asks at most twice. After that only its own settings help.
        if (!ok) runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
    }
    List(m) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDate.ofEpochDay(today).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)), Modifier.semantics { heading() }, style = type.headlineSmall)
                Text(if (done.isEmpty()) "One thing at a time." else "${things(done.size)} done today", color = muted)
            }
            IconButton({ go("settings", 0) }) { Icon(Icons.Rounded.Settings, "Settings") }
        } }
        if (app.updates.now.found != null) item { Tile { Text("A new version is ready", style = type.titleMedium); UpdateButton(app.updates) } }
        if (!allowed) item { Tile(color = MaterialTheme.colorScheme.tertiaryContainer) {
            Text("Let Klar remind you", style = type.titleMedium); Text("Without this it can't tell you when it's time.")
            Button({ permit.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Turn on reminders") }
        } }
        items(left, { "left${it.id}" }) { t -> Tile(color = MaterialTheme.colorScheme.secondaryContainer) {
            Text("Left from before", color = muted, style = type.bodyMedium); Text(t.title, style = type.titleMedium)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ store.change { move(t.id, today) } }) { Text("Today") }
                FilledTonalButton({ undoable("Moved to tomorrow", t) { move(t.id, today + 1) } }) { Text("Tomorrow") }
                TextButton({ undoable("Let go", t) { letGo(t.id, today) } }) { Text("Let it go") }
            }
        } }
        val dates = events.filter { it.day == today }
        if (dates.isNotEmpty()) item { Tile(color = MaterialTheme.colorScheme.surfaceContainer) { Text("In your calendar", color = muted, style = type.bodyMedium); dates.forEach { EventRow(it) } } }
        if (now.isNotEmpty()) item { BigButton("Just one thing") { go("focus", 0) } }
        if (now.size + later.size > FULL) item { Tile(color = MaterialTheme.colorScheme.tertiaryContainer) {
            Text("That's a full day", style = type.titleMedium); Text("Pick what matters most. The rest can wait until tomorrow.")
            Button({ choosing = true }) { Text("Help me choose") }
        } }
        if (now.isNotEmpty()) item { Heading("Now") }
        items(now, { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } }
        if (now.isEmpty() && left.isEmpty()) item { Tile {
            Text(if (later.isNotEmpty()) "Nothing for now" else if (done.isNotEmpty()) "That's everything for today" else "Nothing planned yet", style = type.titleLarge)
            Text(if (later.isNotEmpty()) "Enjoy the break. More comes later today." else if (done.isNotEmpty()) "Well done. You can stop here." else "What is one thing you want to get done today? Tap Add.", color = muted)
        } }
        if (later.isNotEmpty()) {
            item { Fold("Later today: ${things(later.size)}", showLater) { showLater = !showLater } }
            if (showLater) items(later, { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } }
        }
        if (done.isNotEmpty()) {
            item { Fold("Done today: ${done.size}", showDone) { showDone = !showDone } }
            if (showDone) items(done, { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } }
        }
    }
    if (choosing) Choose(now + later, { choosing = false }) { keep -> store.change { (now + later).filter { it.id !in keep }.fold(this) { d, t -> d.notToday(t.id, today) } }; choosing = false }
}

@Composable
private fun EventRow(e: Event) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(if (e.time >= 0) clockText(e.time) else "All day", Modifier.widthIn(min = 52.dp), color = MaterialTheme.colorScheme.primary, style = type.titleSmall); Text(e.title, style = type.bodyLarge)
}

@Composable
private fun Fold(text: String, open: Boolean, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(0.dp)) { Text(text, style = type.titleMedium); Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) }

@Composable
private fun Choose(tasks: List<Task>, close: () -> Unit, keep: (Set<Long>) -> Unit) {
    // What has a time is likely an appointment, so it starts ticked.
    var picked by remember { mutableStateOf(tasks.filter { it.time >= 0 }.map { it.id }.toSet()) }
    AlertDialog(close, title = { Text("What has to happen today?") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("About three is plenty. The others move to their next day.", color = muted)
        tasks.forEach { t -> val on = t.id in picked; Row(Modifier.fillMaxWidth().clickable { picked = if (on) picked - t.id else picked + t.id }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, { picked = if (on) picked - t.id else picked + t.id }); Text(t.title) } }
    } }, confirmButton = { Button({ keep(picked) }, enabled = picked.isNotEmpty()) { Text("Keep these") } }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
private fun ComingScreen(store: Store, today: Long, events: List<Event>, m: Modifier, go: (String, Long) -> Unit) {
    val days = store.data.tasks.filter { it.open && it.day != null && it.day > today }.map { it.day!! }.plus(events.filter { it.day > today }.map { it.day }).toSortedSet()
    List(m) {
        item { Text("Coming up", Modifier.semantics { heading() }, style = type.headlineSmall) }
        if (days.isEmpty()) item { Text("Nothing scheduled. Open a task to give it a day.", color = muted) }
        days.forEach { day -> item(key = "day$day") { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Heading(dayText(day, today)); events.filter { it.day == day }.forEach { EventRow(it) } } }; items(store.data.today(day), { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } } }
    }
}

@Composable
private fun LaterScreen(store: Store, today: Long, m: Modifier, go: (String, Long) -> Unit) = List(m) {
    val tasks = store.data.tasks.filter { it.open && it.day == null }
    item { Column { Text("Later", Modifier.semantics { heading() }, style = type.headlineSmall); Text("Everything on your mind that has no day yet. It's safe here.", color = muted) } }
    items(tasks, { it.id }) { t -> Tile {
        Text(t.title, Modifier.fillMaxWidth().clickable { go("edit", t.id) }, style = type.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ store.change { move(t.id, today) } }) { Text("Do today") }
            TextButton({ go("edit", t.id) }) { Text("Plan it") }
        }
    } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(todayFirst: Boolean, close: () -> Unit, add: (String, Long?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }; val focus = remember { FocusRequester() }
    val speak = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { text = listOf(text, it).filter { s -> s.isNotBlank() }.joinToString("\n") } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("What's on your mind?", style = type.titleLarge)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Each line becomes its own task") }, minLines = 2, maxLines = 8, keyboardOptions = sentences,
                trailingIcon = { IconButton({ runCatching { speak.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) } }) { Icon(Icons.Rounded.Mic, "Speak") } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ok = text.isNotBlank(); val m = Modifier.weight(1f).heightIn(min = 52.dp)
                @Composable fun one(name: String, first: Boolean, day: () -> Long?) = if (first) Button({ add(text, day()) }, m, ok) { Text(name) } else FilledTonalButton({ add(text, day()) }, m, ok) { Text(name) }
                one("Today", todayFirst) { today() }; one("Later", !todayFirst) { null }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
