package com.slamj.klar

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

private val next = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(store: Store, t: Task, today: Long, back: () -> Unit, delete: () -> Unit) {
    val change = { f: (Task) -> Task -> store.change { plan(t.id, ZonedDateTime.now(), f) } }
    var title by rememberSaveable { mutableStateOf(t.title) }; var dayPick by rememberSaveable { mutableStateOf(false) }; var timePick by rememberSaveable { mutableStateOf(false) }; var helping by rememberSaveable { mutableStateOf(false) }
    var multiple by rememberSaveable { mutableStateOf(false) }
    val linked = t.schedule != 0L && t.open
    val gap = Arrangement.spacedBy(8.dp)
    if (multiple) ScheduleDialog(t, store.data.scheduleOf(t), today, { multiple = false }) { times, mask, start ->
        store.change { schedule(t, times, mask, start, ZonedDateTime.now()) }
        multiple = false
    }
    SubPage(if (linked) "Task at ${clockText(t.time)}" else "Task", back, { IconButton(delete) { Icon(Icons.Rounded.DeleteOutline, "Delete") } }, { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { BigButton("Save", onClick = back) } }) {
        OutlinedTextField(title, { title = it; if (it.isNotBlank()) change { t -> t.copy(title = title.trim()) } }, Modifier.fillMaxWidth(), readOnly = t.plant.isNotEmpty(), label = { Text("What") }, textStyle = type.titleMedium, keyboardOptions = sentences)

        if (t.plant.isNotEmpty()) Text("From Spira, your plant app. Ticking it here ticks it there too.", color = muted)
        if (t.open && t.plant.isNotEmpty() && t.title.startsWith("Water ") && t.from <= today + 1) OutlinedButton({ store.stillWet(t.plant); back() }) { Text("Soil still wet") }
        if (t.open && t.plant.isEmpty()) {
            OutlinedButton({ multiple = true }) {
                Text(if (linked) "Edit all reminder times" else "Multiple times a day")
            }
            if (linked) Text("Other edits and deletion apply only to ${clockText(t.time)}.", color = muted)
        }
        Heading("Small steps")
        t.steps.forEachIndexed { i, s -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StepRow(s) { store.change { tick(t.id, i, today) } } }
            IconButton({ change { it.copy(steps = it.steps.filterIndexed { n, _ -> n != i }) } }) { Icon(Icons.Rounded.Close, "Remove ${s.text}") }
        } }
        val old = store.data.recipes.firstOrNull { it.title.equals(t.title, true) }
        if (t.steps.isEmpty()) {
            Text("Big tasks are easier to start when the first step is tiny.", color = muted)
            Button({ helping = true }) { Text("Help me break it down") }
            if (old != null) FilledTonalButton({ change { it.copy(steps = old.steps.map { s -> Step(s) }) } }) { Text("Use the ${old.steps.size} steps from last time") }
            else if (store.data.recipes.isNotEmpty()) { var all by remember { mutableStateOf(false) }
                TextButton({ all = !all }) { Text("Use steps from another task") }
                if (all) FlowRow(horizontalArrangement = gap) { store.data.recipes.forEach { r -> AssistChip({ change { it.copy(steps = r.steps.map { s -> Step(s) }) } }, { Text("${r.title} (${r.steps.size})") }) } }
            }
        } else AddStep("Add a step") { s -> change { it.copy(steps = it.steps + Step(s)) } }

        Heading("Which day")
        FlowRow(horizontalArrangement = gap) {
            Chip("Today", t.day == today) { change { it.copy(day = today) } }
            Chip("Tomorrow", t.day == today + 1) { change { it.copy(day = today + 1) } }
            val other = t.day != null && t.day != today && t.day != today + 1
            Chip(if (other) dayText(t.day!!, today) else "Pick a day", other) { dayPick = true }
            Chip("No day yet", t.day == null) { change { it.copy(day = null, days = 0, schedule = 0) } }
        }
        if (t.day != null) {
            if (linked) {
                Text(store.data.scheduleOf(t).joinToString(" · ") { clockText(it.time) })
            } else {
                Heading("When")
                FlowRow(horizontalArrangement = gap) { Part.entries.forEach { p -> Chip(p.label, t.time < 0 && t.part == p) { change { it.copy(part = p, time = -1) } } } }
                FlowRow(horizontalArrangement = gap) {
                    Chip(if (t.time < 0) "Set a time" else "At ${clockText(t.time)}", t.time >= 0) { timePick = true }
                    if (t.time >= 0) TextButton({ change { it.copy(time = -1, part = partOf(it.time)) } }) { Text("Remove") }
                }
            }
            if (t.time >= 0) {
                Heading("Getting there")
                FlowRow(horizontalArrangement = gap) { listOf(10, 20, 30, 45, 60, 90).forEach { m -> Chip(lengthText(m), t.travel == m) { change { it.copy(travel = if (it.travel == m) 0 else m) } } } }
                Heading("Heads-up before")
                FlowRow(horizontalArrangement = gap) { listOf(10, 30, 60, 120, 1440).forEach { m -> Chip(if (m == 1440) "A day" else lengthText(m), t.before == m) { change { it.copy(before = if (it.before == m) 0 else m) } } } }
                val early = t.go - t.before
                Text((if (t.before > 0) "Heads-up at ${clockText(Math.floorMod(early, 1440))}${if (early < 0) " the day before" else ""}. " else "") + (if (t.travel > 0) "Leave at ${clockText(t.go)}. " else "") +
                    "${if (t.travel > 0) "When you have to leave" else "At ${clockText(t.time)}"} Klar reminds you every ${store.data.every} minutes until you answer.", color = muted)
            }
            if (!linked && t.plant.isEmpty()) RepeatDays(t.days) { new ->
                change { it.copy(days = new, day = if (new != 0 && !repeatsOn(new, it.day!!)) nextDay(new, today) else it.day) }
            }
        }
        Heading("Time and energy")
        FlowRow(horizontalArrangement = gap) { listOf(5, 15, 30, 60, 120).forEach { m -> Chip(lengthText(m), t.guess == m) { change { it.copy(guess = if (it.guess == m) 0 else m) } } } }
        val took = store.data.lastTook(t.title); val factor = store.data.factor()
        Text(if (took > 0) "Last time it took ${lengthText(took)}." else if (t.guess > 0 && factor != null && factor >= 1.3) "Things often take you longer than you think. Maybe count on ${lengthText((t.guess * factor / 5).toInt() * 5)}." else "How long do you think it takes? A wild guess is fine.", color = muted)
        Chip("Easy, even when I'm tired", t.easy) { change { it.copy(easy = !it.easy) } }
    }
    if (helping) Helper(t.title, { helping = false }) { steps -> store.change { edit(t.id) { it.copy(steps = it.steps + steps.map { s -> Step(s) }) }.let { it.remember(it.task(t.id)!!) } }; helping = false }
    if (dayPick) DayDialog(t.day ?: today, today, { dayPick = false }) { day -> change { it.copy(day = day) }; dayPick = false }
    if (timePick) TimeDialog(if (t.time >= 0) t.time else nextHour(), { timePick = false }) { m ->
        change { it.copy(time = m) }; timePick = false
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) = FilterChip(on, onClick, { Text(text) }, leadingIcon = if (on) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null)

fun nextHour() = (minute() / 60 + 1).coerceAtMost(23) * 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDialog(start: Long, today: Long, close: () -> Unit, pick: (Long) -> Unit) {
    val state = rememberDatePickerState(start * 86_400_000L, selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / 86_400_000L >= today })
    DatePickerDialog(close, { TextButton({ state.selectedDateMillis?.let { pick(it / 86_400_000L) } ?: close() }) { Text("OK") } }, dismissButton = { TextButton(close) { Text("Cancel") } }) { DatePicker(state) }
}

/** With [none] it also offers to go without a time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(start: Int, close: () -> Unit, none: (() -> Unit)? = null, pick: (Int) -> Unit) {
    val state = rememberTimePickerState(start / 60, start % 60, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(close, text = { TimePicker(state) }, confirmButton = { TextButton({ pick(state.hour * 60 + state.minute) }) { Text("OK") } }, dismissButton = { if (none != null) TextButton(none) { Text("No time") } else TextButton(close) { Text("Cancel") } })
}

@Composable
private fun AddStep(label: String, add: (String) -> Unit) {
    var s by rememberSaveable { mutableStateOf("") }; val done = { if (s.isNotBlank()) { add(s.trim()); s = "" } }
    OutlinedTextField(s, { s = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, keyboardOptions = next, keyboardActions = KeyboardActions { done() },
        trailingIcon = { IconButton(done, enabled = s.isNotBlank()) { Icon(Icons.Rounded.Add, "Add this step") } })
}

/** Asks for one step at a time, so there is never a whole plan to make. */
@Composable
private fun Helper(title: String, close: () -> Unit, finish: (List<String>) -> Unit) {
    var steps by rememberSaveable { mutableStateOf(listOf<String>()) }; var s by rememberSaveable { mutableStateOf("") }; val focus = remember { FocusRequester() }
    val all = if (s.isBlank()) steps else steps + s.trim(); val more = { if (s.isNotBlank()) { steps = all; s = "" } }
    AlertDialog(close, title = { Text(title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        steps.takeLast(4).forEachIndexed { i, it -> Text("${maxOf(0, steps.size - 4) + i + 1}. $it", color = muted) }
        Text(when (steps.size) { 0 -> "What is the very first tiny step? Something that takes two minutes, like opening the laptop."; 1 -> "Good. And then?"; 2 -> "What comes after that?"; else -> "Anything else? Or is that enough to be done?" }, style = type.bodyLarge)
        OutlinedTextField(s, { s = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, keyboardOptions = next, keyboardActions = KeyboardActions { more() })
        FilledTonalButton(more, enabled = s.isNotBlank()) { Text("Next step") }
    } }, confirmButton = { Button({ finish(all) }, enabled = all.isNotEmpty()) { Text("That's enough") } }, dismissButton = { TextButton(close) { Text("Cancel") } })
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RepeatDays(days: Int, change: (Int) -> Unit) {
    Heading("Repeat")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Every day", days == EVERY_DAY) { change(if (days == EVERY_DAY) 0 else EVERY_DAY) }
        DayOfWeek.entries.forEach { w ->
            val bit = 1 shl (w.value - 1)
            Chip(w.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), days != EVERY_DAY && days and bit != 0) {
                change(if (days == EVERY_DAY) bit else days xor bit)
            }
        }
    }
}

@Composable
fun ScheduleDialog(t: Task, slots: List<Task>, today: Long, close: () -> Unit, save: (List<Int>, Int, Long) -> Unit) {
    var times by rememberSaveable { mutableStateOf(slots.map { it.time }.filter { it >= 0 }) }
    var days by rememberSaveable { mutableIntStateOf(if (t.schedule == 0L && t.days == 0) EVERY_DAY else t.days) }
    var start by rememberSaveable { mutableLongStateOf(maxOf(today, slots.mapNotNull { it.day }.minOrNull() ?: today)) }
    var date by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    var duplicate by rememberSaveable { mutableStateOf(false) }
    val valid = times.size >= (if (t.schedule == 0L) 2 else 1)
    AlertDialog(close, title = { Text("Multiple times a day") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(t.title, style = type.titleMedium)
            if (t.schedule == 0L) TextButton({ date = true }) { Text("Start ${dayText(start, today)}") }
            RepeatDays(days) { days = it }
            if (days == 0) Text("No repeat", color = muted)
            Heading("Reminder times (${times.size})")
            times.forEach { time ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ picking = time }, Modifier.weight(1f)) { Text(clockText(time)) }
                    IconButton({ times = times - time; duplicate = false }) {
                        Icon(Icons.Rounded.Close, "Remove ${clockText(time)}")
                    }
                }
            }
            TextButton({ picking = -1 }) { Text("+ Add time") }
            if (duplicate) Text("That time is already listed.", color = MaterialTheme.colorScheme.error)
            Text(if (!valid) "Choose at least ${if (t.schedule == 0L) "two times" else "one time"}."
                else "Check off each time separately." + if (days != 0 && start == today) " Past times start on the next repeat day." else "", color = muted)
        }
    }, confirmButton = { Button({ save(times, days, start) }, enabled = valid) { Text(if (t.id == 0L) "Add" else "Save") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
    if (date) DayDialog(start, today, { date = false }) { start = it; date = false }
    picking?.let { old ->
        TimeDialog(if (old >= 0) old else times.lastOrNull()?.let { (it + 60) % 1440 } ?: nextHour(), { picking = null }) { time ->
            duplicate = time != old && time in times
            if (!duplicate) times = ((times - old) + time).sorted()
            picking = null
        }
    }
}
