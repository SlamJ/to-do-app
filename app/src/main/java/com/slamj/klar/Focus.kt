package com.slamj.klar

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One step on the whole screen, and nothing else. [start] is a task, or 0 for the first of now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(store: Store, start: Long, today: Long, minute: Int, back: () -> Unit) {
    BackHandler(onBack = back)
    val d = store.data; val view = LocalView.current; val context = LocalContext.current; val list = d.now(today, minute)
    var id by rememberSaveable { mutableLongStateOf(if (start != 0L) start else list.firstOrNull()?.id ?: 0) }
    var smaller by rememberSaveable { mutableStateOf(false) }
    val t = d.task(id); val step = t?.step
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth()) { Spacer(Modifier.weight(1f)); IconButton(back) { Icon(Icons.Rounded.Close, "Close") } }
        if (t == null || !t.open) {
            val other = list.firstOrNull()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text(if (t == null) "Nothing to do right now" else "Done!", style = type.displaySmall)
                if (t != null) Text(t.timedTitle(), style = type.titleLarge, color = muted, textAlign = TextAlign.Center)
                if (t != null && t.spent > 0) Text("It took you ${lengthText(minutes(t.spent))}." + if (t.guess > 0) " You guessed ${lengthText(t.guess)}." else "", color = muted, textAlign = TextAlign.Center)
                Text(if (other == null) "You can stop here. Well done." else "Take a breath. Then, if you like:", style = type.bodyLarge)
                if (other != null) Text(other.title, style = type.titleLarge, textAlign = TextAlign.Center)
            }
            if (other != null) { BigButton("Go on") { id = other.id }; TextButton(back) { Text("Stop here") } } else BigButton("Close", onClick = back)
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            if (step != null) Text("${t.timedTitle()} · step ${t.steps.count { it.done } + 1} of ${t.steps.size}", color = muted, style = type.titleMedium, textAlign = TextAlign.Center)
            Text(step?.text ?: t.timedTitle(), style = type.headlineLarge, textAlign = TextAlign.Center)
            val timer = d.timer?.takeIf { it.task == t.id }
            if (timer != null) { Ring(timer); TextButton({ store.change { rest(System.currentTimeMillis()).copy(timer = null) } }) { Text("Stop the timer") } }
            else {
                Text("Start with a few minutes. You may stop after that.", color = muted, textAlign = TextAlign.Center)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 15, 25).forEach { m -> FilledTonalButton({
                    store.change { start(t.id, m, System.currentTimeMillis()) }; Reminder.clear(context, t.id)
                }) { Text("$m min") } } }
            }
        }
        BigButton("Done") {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            store.change { val i = t.steps.indexOfFirst { !it.done }; if (i < 0) finish(t.id, today) else tick(t.id, i, today) }
        }
        FlowRow(horizontalArrangement = Arrangement.Center) {
            TextButton({ smaller = true }) { Text("I'm stuck") }
            val i = list.indexOfFirst { it.id == id }; val other = if (list.isEmpty()) null else list[(i + 1) % list.size].takeIf { it.id != id }
            if (other != null) TextButton({ id = other.id }) { Text("Another one") }
        }
    }
    if (smaller && t != null) {
        var s by rememberSaveable { mutableStateOf("") }
        AlertDialog({ smaller = false }, title = { Text("Make it smaller") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("It's fine to be stuck. What could you do in the next two minutes? It can be silly small, like standing up.")
            OutlinedTextField(s, { s = it }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = sentences)
        } }, confirmButton = { Button({
            // The small step goes in front of the one that was too big.
            store.change { edit(t.id) { val i = it.steps.indexOfFirst { x -> !x.done }; if (i < 0) it.copy(steps = it.steps + Step(s.trim()) + Step(it.title)) else it.copy(steps = it.steps.take(i) + Step(s.trim()) + it.steps.drop(i)) } }
            smaller = false
        }, enabled = s.isNotBlank()) { Text("Do this first") } }, dismissButton = { TextButton({ smaller = false; store.change { notToday(t.id, today) }; id = list.firstOrNull { it.id != t.id }?.id ?: 0 }) { Text("Not today") } })
    }
}

/** Time you can see: the ring gets shorter. */
@Composable
private fun Ring(timer: Timer) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val left = (timer.end - now).coerceAtLeast(0); val track = MaterialTheme.colorScheme.surfaceVariant; val color = MaterialTheme.colorScheme.tertiary
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(180.dp)) {
            val w = 16.dp.toPx(); val box = Size(size.width - w, size.height - w); val at = Offset(w / 2, w / 2)
            drawArc(track, 0f, 360f, false, at, box, style = Stroke(w))
            drawArc(color, -90f, 360f * left / (timer.minutes * 60_000f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(if (left < 60_000) "under a\nminute" else "${(left + 59_999) / 60_000} min", style = type.titleLarge, textAlign = TextAlign.Center)
    }
}
