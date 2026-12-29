package com.slamj.klar

import android.Manifest
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val type @Composable get() = MaterialTheme.typography
val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
fun clockText(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
fun dayText(day: Long, today: Long) = when (day) { today -> "Today"; today + 1 -> "Tomorrow"; else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)) }
fun Task.timedTitle() = if (schedule != 0L && time >= 0) "${clockText(time)} · $title" else title
fun whenText(t: Task, today: Long) = listOfNotNull(if (t.days != 0) repeatText(t.days).replaceFirstChar { it.uppercase() } else dayText(t.day!!, today), if (t.time >= 0) "at ${clockText(t.time)}" else if (t.part != Part.ANY) "in the ${t.part.label.lowercase()}" else null).joinToString(" ")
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
fun App(app: KlarApp, today: Long, minute: Int, visits: Int, ask: Ask?, asked: () -> Unit) {
    val store = app.store; val scope = rememberCoroutineScope(); val snack = remember { SnackbarHostState() }
    // "", "settings", "edit" or "focus", with the task it is about.
    var page by rememberSaveable { mutableStateOf("") }; var about by rememberSaveable { mutableLongStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }; var adding by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }; val chosen = picked?.takeIf { it >= today }
    var shared by rememberSaveable { mutableStateOf("") }; var leave by rememberSaveable { mutableStateOf(false) }; val activity = LocalContext.current as? android.app.Activity
    LaunchedEffect(ask) { when (ask) { is Ask.Add -> { page = ""; shared = ask.text; leave = ask.back; adding = true }; Ask.Evening -> { adding = false; page = "evening" }; is Ask.Focus -> { adding = false; about = ask.task; page = "focus" }; null -> {} }; if (ask != null) asked() }
    val go = { p: String, id: Long -> about = id; page = p }
    /** Does something to a task, and offers to take it back. */
    fun undoable(what: String, t: Task, f: Data.() -> Data) {
        store.change(f)
        scope.launch { snack.currentSnackbarData?.dismiss(); if (snack.showSnackbar(what, "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) store.change { putBack(t) } }
    }
    val d = store.data; val context = LocalContext.current; var events by remember { mutableStateOf(emptyList<Event>()) }
    LaunchedEffect(d.calendar, today, minute, visits) { events = if (d.calendar) withContext(Dispatchers.IO) { Agenda.read(context, today, 14) } else emptyList(); Agenda.refresh(context, d); Reminder.set(context, store.data) }
    Box(Modifier.fillMaxSize()) {
        when (page) {
            "settings" -> SettingsScreen(app) { page = "" }
            "edit" -> { val t = d.task(about); if (t == null) LaunchedEffect(Unit) { page = "" } else key(t.id) { EditScreen(store, t, today, { page = "" }) { undoable("Deleted", t) { remove(t.id) }; page = "" } } }
            "evening" -> EveningScreen(store, today, minute) { page = "" }
            "focus" -> key(about) { FocusScreen(store, about, today, minute) { page = "" } }
            else -> Scaffold(
                bottomBar = { NavigationBar { listOf("Today" to Icons.Rounded.WbSunny, "Coming up" to Icons.Rounded.CalendarMonth, "Later" to Icons.Rounded.Inbox).forEachIndexed { i, (name, icon) -> NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(name) }) } } },
                floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Rounded.Add, "Add") }, text = { Text("Add") }) },
            ) { pad ->
                val m = Modifier.padding(pad)
                when (tab) {
                    0 -> TodayScreen(app, today, minute, events, m, go, ::undoable)
                    1 -> ComingScreen(store, today, events, visits, chosen, { picked = it }, m, go)
                    else -> LaterScreen(store, today, m, go)
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = if (page == "") 80.dp else 8.dp))
    }
    // Never in the middle of a task.
    if (page == "" && !adding) UpdatePopup(app.updates)
    // From another app you go back to where you were.
    val closed = { adding = false; shared = ""; if (leave) activity?.moveTaskToBack(true); leave = false }
    if (adding) key(shared) { AddSheet(shared, tab == 0 && shared.isEmpty(), today, if (tab == 1 && shared.isEmpty() && !leave) chosen else null, closed, { task, times, days, start ->
        store.change { schedule(task, times, days, start, ZonedDateTime.now()) }
        val said = "${times.size} reminder times added"
        if (leave) android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show()
        else scope.launch { snack.showSnackbar(said) }
        closed()
    }) { new ->
        store.change { add(new, ZonedDateTime.now()) }
        val one = new.singleOrNull(); val id = store.data.last; val planned = new.any { it.day != null && (it.day != today || it.time >= 0) }
        val said = if (!planned && new.all { it.day == null }) "Kept for later" else if (!planned) "Added to today" else if (one != null) "Planned: ${whenText(one, today)}" else "${things(new.size)} added"
        if (leave) android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show()
        // At the time itself is often too late, so a heads-up is one tap away.
        else if (planned) scope.launch { snack.currentSnackbarData?.dismiss(); if (snack.showSnackbar(said, if (one != null && one.time >= 0) "Heads-up" else null, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) go("edit", id) }
        closed()
    } }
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
            Checkbox(!t.open, { buzz(); store.change { if (t.open) finish(t.id, today) else reopen(t.id) } }, Modifier.semantics { contentDescription = t.timedTitle() })
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(t.title, Modifier.alpha(if (t.open) 1f else .6f), style = type.titleMedium, textDecoration = if (t.open) null else TextDecoration.LineThrough)
                val about = listOfNotNull(if (t.time >= 0) clockText(t.time) else null, if (t.travel > 0 && t.time >= 0) "leave at ${clockText(t.go)}" else null, if (t.days != 0) repeatText(t.days) else null, if (t.steps.isNotEmpty() && t.open) "${t.steps.count { it.done }} of ${t.steps.size} steps" else null)
                if ((t.open || t.schedule != 0L) && about.isNotEmpty()) Text(about.joinToString(" · "), color = muted, style = type.bodyMedium)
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
    var showLater by rememberSaveable { mutableStateOf(false) }; var showDone by rememberSaveable { mutableStateOf(false) }; var choosing by rememberSaveable { mutableStateOf(false) }; var tired by rememberSaveable { mutableStateOf(false) }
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
                if (app.held) Text("Klar couldn't read your tasks. Your backup is left as it was: restore it under Settings.", color = MaterialTheme.colorScheme.error)
                val planned = (now + later).sumOf { it.guess }; if (planned > 0) Text("About ${lengthText(planned)} planned", color = muted)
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
        if (dates.isNotEmpty()) item { Tile(color = MaterialTheme.colorScheme.surfaceContainer) { Text("In your calendar", color = muted, style = type.bodyMedium); dates.forEach { EventRow(it, store) } } }
        if (now.isNotEmpty()) item { BigButton("Just one thing") { go("focus", 0) } }
        if (now.isNotEmpty() || later.isNotEmpty()) item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (now.size > 1) FilledTonalButton({ val t = now.firstOrNull { it.go in 0..minute } ?: now.random(); store.change { start(t.id, 5, System.currentTimeMillis()) }; Reminder.clear(context, t.id); go("focus", t.id) }) { Text("Pick for me") }
            TextButton({ tired = true }) { Text("Low energy") }
        } }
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
        if (partOf(minute) == Part.EVENING) item { TextButton({ go("evening", 0) }, contentPadding = PaddingValues(0.dp)) { Text("Plan tomorrow", style = type.titleMedium) } }
    }
    val all = now + later; val keep = { ids: Set<Long> -> store.change { all.filter { it.id !in ids }.fold(this) { d, t -> d.notToday(t.id, today) } }; choosing = false; tired = false }
    // What has a time is likely an appointment, so it starts ticked.
    if (choosing) Choose("What has to happen today?", "About three is plenty. The others move to their next day.", all, all.filter { it.time >= 0 }, false, { choosing = false }, keep)
    if (tired) Choose("What can you manage today?", "Easy things and those with a time are ticked. The rest moves to its next day. That's fine.", all, all.filter { it.time >= 0 || it.easy || it.guess in 1..5 }, true, { tired = false }, keep)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventRow(e: Event, store: Store) {
    var ask by remember { mutableStateOf(false) }; val way = store.data.travel[e.id] ?: 0
    Row(Modifier.fillMaxWidth().clickable(e.time >= 0, "Set the travel time") { ask = true }.heightIn(min = if (e.time >= 0) 44.dp else 0.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(if (e.time >= 0) clockText(e.time) else "All day", Modifier.widthIn(min = 52.dp), color = MaterialTheme.colorScheme.primary, style = type.titleSmall)
        Column { Text(e.title, style = type.bodyLarge); if (e.time >= 0 && way > 0) Text("Leave at ${clockText(Math.floorMod(e.time - way, 1440))}", color = muted, style = type.bodyMedium) }
    }
    if (ask) AlertDialog({ ask = false }, title = { Text(e.title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("How long does it take to get there?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0, 10, 20, 30, 45, 60, 90).forEach { m -> FilterChip(way == m, { store.change { copy(travel = if (m == 0) travel - e.id else travel + (e.id to m)) }; ask = false }, { Text(if (m == 0) "No travel" else lengthText(m)) }) } }
        if (store.data.ready > 0) Text("Klar reminds you ${lengthText(store.data.ready)} before you have to leave.", color = muted)
    } }, confirmButton = { TextButton({ ask = false }) { Text("Close") } })
}

private const val PLENTY = 3

/** The end of the day: what you did, and a small plan for tomorrow. */
@Composable
private fun EveningScreen(store: Store, today: Long, minute: Int, back: () -> Unit) {
    val d = store.data; val done = d.tasks.filter { it.done == today }; val open = d.forTomorrow(today, minute); val planned = d.today(today + 1)
    var picked by remember { mutableStateOf(emptySet<Long>()) }
    SubPage("The day is done", back, bottom = { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        BigButton(if (picked.isEmpty()) "Good night" else "That's my tomorrow") { store.change { picked.fold(this) { x, id -> x.move(id, today + 1) } }; back() }
    } }) {
        if (done.isNotEmpty()) Tile { Text("You did this today", style = type.titleMedium); done.forEach { Text("✓  ${it.timedTitle()}") } } else Text("Some days are like that. Tomorrow is a new one.", color = muted)
        if (planned.isNotEmpty()) { Heading("Already there tomorrow"); planned.forEach { Text(listOfNotNull(if (it.time >= 0) clockText(it.time) else null, it.title).joinToString("  ")) } }
        if (open.isNotEmpty()) {
            Heading("Up to three for tomorrow")
            open.forEach { t -> val on = t.id in picked; val can = on || picked.size < PLENTY; val tick = { picked = if (on) picked - t.id else picked + t.id }
                Row(Modifier.fillMaxWidth().clickable(can, onClick = tick).alpha(if (can) 1f else .5f), verticalAlignment = Alignment.CenterVertically) { Checkbox(on, { tick() }, enabled = can); Text(t.timedTitle(), style = type.bodyLarge) } }
        }
    }
}

@Composable
private fun Fold(text: String, open: Boolean, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(0.dp)) { Text(text, style = type.titleMedium); Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) }

@Composable
private fun Choose(title: String, about: String, tasks: List<Task>, start: List<Task>, none: Boolean, close: () -> Unit, keep: (Set<Long>) -> Unit) {
    var picked by remember { mutableStateOf(start.map { it.id }.toSet()) }
    AlertDialog(close, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(about, color = muted)
        tasks.forEach { t -> val on = t.id in picked; Row(Modifier.fillMaxWidth().clickable { picked = if (on) picked - t.id else picked + t.id }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, { picked = if (on) picked - t.id else picked + t.id }); Text(t.timedTitle()) } }
    } }, confirmButton = { Button({ keep(picked) }, enabled = none || picked.isNotEmpty()) { Text(if (picked.isEmpty()) "Rest today" else "Keep these") } }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

/** A month to look around in. Below it one day, or everything that comes when no day is chosen. */
@Composable
private fun ComingScreen(store: Store, today: Long, events: List<Event>, visits: Int, picked: Long?, pick: (Long?) -> Unit, m: Modifier, go: (String, Long) -> Unit) {
    val d = store.data; val context = LocalContext.current; val first = YearMonth.from(LocalDate.ofEpochDay(today))
    var ahead by rememberSaveable { mutableIntStateOf(0) }; val month = first.plusMonths(ahead.toLong()); val start = month.atDay(1).toEpochDay()
    var dates by remember { mutableStateOf(emptyList<Event>()) }
    LaunchedEffect(d.calendar, start, today, visits) { dates = if (d.calendar) withContext(Dispatchers.IO) { Agenda.read(context, start, month.lengthOfMonth()) } else emptyList() }
    val turn = { by: Int -> ahead += by; pick(null) }
    List(m) {
        item(key = "month") { Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)), Modifier.weight(1f).semantics { heading() }, style = type.headlineSmall)
                IconButton({ turn(-1) }, enabled = ahead > 0) { Icon(Icons.Rounded.ChevronLeft, "Month before") }
                IconButton({ turn(1) }) { Icon(Icons.Rounded.ChevronRight, "Next month") }
            }
            Month(month, today, picked, { d.marks(it) }, { day -> dates.any { it.day == day } }) { pick(if (it == picked) null else it) }
        } }
        if (picked != null) {
            val tasks = d.today(picked); val repeats = d.repeatsOn(picked); val mine = dates.filter { it.day == picked }
            item(key = "day$picked") { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Heading(dayText(picked, today)) }; TextButton({ pick(null) }) { Text("Show all") } }
                mine.forEach { EventRow(it, store) }
                if (tasks.isEmpty() && repeats.isEmpty() && mine.isEmpty()) Text("Nothing here yet. Tap Add to plan something.", color = muted)
            } }
            items(tasks, { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } }
            // Without a box: ticking it would finish the one before.
            items(repeats, { "repeat${it.id}" }) { t -> Tile(Modifier.clickable { go("edit", t.id) }) { Text(t.title, style = type.titleMedium); Text(listOfNotNull(if (t.time >= 0) clockText(t.time) else null, repeatText(t.days)).joinToString(" · "), color = muted, style = type.bodyMedium) } }
        } else {
            val days = d.tasks.filter { it.open && it.day != null && it.day > today }.map { it.day!! }.plus(events.filter { it.day > today }.map { it.day }).toSortedSet()
            item(key = "coming") { Text(if (days.isEmpty()) "Nothing scheduled. Tap Add to plan something." else "Coming up", Modifier.padding(top = 8.dp), color = muted) }
            days.forEach { day -> item(key = "day$day") { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Heading(dayText(day, today)); events.filter { it.day == day }.forEach { EventRow(it, store) } } }; items(d.today(day), { it.id }) { TaskRow(store, it, today) { go("edit", it.id) } } }
        }
    }
}

/** The days of a month, Monday first. One dot is for tasks, the other for the phone's calendar. */
@Composable
private fun Month(month: YearMonth, today: Long, picked: Long?, task: (Long) -> Boolean, event: (Long) -> Boolean, pick: (Long) -> Unit) = Column {
    val colors = MaterialTheme.colorScheme; val empty = month.atDay(1).dayOfWeek.value - 1; val length = month.lengthOfMonth()
    Row { java.time.DayOfWeek.entries.forEach { Text(it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Modifier.weight(1f).clearAndSetSemantics {}, color = muted, style = type.labelMedium, textAlign = TextAlign.Center) } }
    for (week in 0 until (empty + length + 6) / 7) Row { for (i in 0..6) {
        val n = week * 7 + i - empty + 1
        if (n !in 1..length) Spacer(Modifier.weight(1f)) else {
            val day = month.atDay(n).toEpochDay(); val on = day == picked; val mine = day >= today && task(day); val date = day >= today && event(day)
            val ink = if (on) colors.onPrimary else if (day == today) colors.primary else colors.onSurface
            Column(Modifier.weight(1f).height(48.dp).padding(2.dp).clip(MaterialTheme.shapes.medium).background(if (on) colors.primary else androidx.compose.ui.graphics.Color.Transparent)
                .selectable(on, enabled = day >= today) { pick(day) }.clearAndSetSemantics { contentDescription = dayText(day, today) + if (mine || date) ", something planned" else "" },
                Arrangement.Center, Alignment.CenterHorizontally) {
                Text("$n", Modifier.alpha(if (day < today) .4f else 1f), color = ink, style = type.bodyLarge, fontWeight = if (day == today) FontWeight.Bold else null)
                Row(Modifier.height(6.dp), Arrangement.spacedBy(3.dp)) {
                    if (mine) Box(Modifier.size(6.dp).background(if (on) colors.onPrimary else colors.primary, CircleShape))
                    if (date) Box(Modifier.size(6.dp).background(if (on) colors.onPrimary else colors.tertiary, CircleShape))
                }
            }
        }
    } }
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
private fun AddSheet(start: String, todayFirst: Boolean, today: Long, chosen: Long?, close: () -> Unit, schedule: (Task, List<Int>, Int, Long) -> Unit, add: (List<Task>) -> Unit) {
    var multiple by rememberSaveable { mutableStateOf(false) }
    var dayPick by rememberSaveable { mutableStateOf(false) }; var timeFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var text by rememberSaveable { mutableStateOf(start) }; val focus = remember { FocusRequester() }
    // What names its own day or time goes there. The buttons are for the rest.
    var literal by rememberSaveable { mutableStateOf(false) }; val lines = linesOf(text); val found = if (literal) lines.map { null } else lines.map { understand(it, today, minute()) }
    val put = { day: Long?, time: Int -> add(lines.mapIndexed { i, s -> found[i] ?: Task(0, s, day = day, time = time) }) }
    val speak = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { text = listOf(text, it).filter { s -> s.isNotBlank() }.joinToString("\n") } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Text("What's on your mind?", style = type.titleLarge)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Return the rental tomorrow at 10") }, minLines = 2, maxLines = 8, keyboardOptions = sentences,
                trailingIcon = { IconButton({ runCatching { speak.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) } }) { Icon(Icons.Rounded.Mic, "Speak") } })
            val ok = text.isNotBlank(); val clear = found.filterNotNull(); val all = ok && clear.size == lines.size
            if (clear.isNotEmpty()) Tile(color = MaterialTheme.colorScheme.secondaryContainer) {
                clear.take(4).forEach { t -> Column { Text(t.title, style = type.titleMedium); Text(whenText(t, today), color = MaterialTheme.colorScheme.primary) } }
                if (clear.size > 4) Text("and ${clear.size - 4} more", color = muted)
                TextButton({ literal = true }, contentPadding = PaddingValues(0.dp)) { Text("Keep it as I wrote it") }
            } else Text("Each line becomes its own task.", color = muted, style = type.bodyMedium)
            if (lines.size == 1) OutlinedButton({ multiple = true }, Modifier.fillMaxWidth()) { Text("Multiple times a day") }
            if (all) BigButton("Add") { put(null, -1) } else {
            if (clear.isNotEmpty()) Text("And the rest?", color = muted)
            // A day chosen in the calendar only needs a time.
            if (chosen != null) Button({ timeFor = chosen }, Modifier.fillMaxWidth().heightIn(min = 52.dp), ok) { Text(dayText(chosen, today)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val m = Modifier.weight(1f).heightIn(min = 52.dp)
                @Composable fun one(name: String, first: Boolean, day: () -> Long?) = if (first) Button({ put(day(), -1) }, m, ok) { Text(name) } else FilledTonalButton({ put(day(), -1) }, m, ok) { Text(name) }
                if (chosen != today) one("Today", todayFirst) { today() }; one("Later", !todayFirst && chosen == null) { null }
            }
            if (chosen == null) OutlinedButton({ dayPick = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp), ok) { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Pick a day and time") }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    if (multiple && lines.size == 1) {
        val task = found.single() ?: Task(0, lines.single(), day = chosen ?: today)
        ScheduleDialog(task, listOf(task), today, { multiple = false }) { times, days, start -> schedule(task, times, days, start) }
    }
    if (dayPick) DayDialog(today + 1, today, { dayPick = false }) { dayPick = false; timeFor = it }
    timeFor?.let { day -> TimeDialog(if (day == today) nextHour() else 10 * 60, { timeFor = null }, { put(day, -1) }) { put(day, it) } }
}
