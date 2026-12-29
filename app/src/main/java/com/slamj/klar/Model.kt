package com.slamj.klar

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

enum class Part(val label: String) { ANY("Any time"), MORNING("Morning"), AFTERNOON("Afternoon"), EVENING("Evening") }
fun partOf(minute: Int) = if (minute < 12 * 60) Part.MORNING else if (minute < 17 * 60) Part.AFTERNOON else Part.EVENING

data class Step(val text: String, val done: Boolean = false)

/**
 * [day] is an epoch day, or null when it has no day yet. [time] is minutes after midnight, or -1.
 * [days] has a bit for each weekday it repeats on, Monday first. [quiet]: no reminder before this moment.
 * [easy]: fine for a day without energy. [guess] is how many minutes you think it takes, or 0. [spent] is how many milliseconds it took so far.
 * [before]: minutes that a heads-up comes before you have to go, or 0. [travel]: minutes on the way. [told]: the moment of the heads-up you already had.
 * [schedule] links independently checkable times, or 0 for a standalone task.
 * [plant] is set for a task from the plant app, and [from] is the due day it came with.
 * [done] is the day you finished it. [next] is the repeat that was made at that moment.
 */
data class Task(
    val id: Long, val title: String, val steps: List<Step> = emptyList(), val day: Long? = null, val part: Part = Part.ANY, val time: Int = -1,
    val days: Int = 0, val quiet: Long = 0, val done: Long? = null, val next: Long = 0,
    val easy: Boolean = false, val guess: Int = 0, val spent: Long = 0,
    val before: Int = 0, val travel: Int = 0, val told: Long = 0, val schedule: Long = 0,
    val plant: String = "", val from: Long = 0,
) {
    val open get() = done == null
    val step get() = steps.firstOrNull { !it.done }
    /** When to leave, or to start when there is no way to go. -1 without a time. */
    val go get() = if (time < 0) -1 else maxOf(0, time - travel)
    val slot get() = if (time >= 0) partOf(go) else part
}

/** Steps you once made, to use again. */
data class Recipe(val title: String, val steps: List<String>)
/** Something in the calendar. [time] is -1 when it takes the whole day. Repeats of an event have the same [id]. */
data class Event(val title: String, val day: Long, val time: Int, val id: Long = 0)
data class Timer(val task: Long, val end: Long, val minutes: Int)
/** You are busy with a task since [since]. [until] is when its last timer ends. */
data class Work(val task: Long, val since: Long, val until: Long)

/**
 * [wind]: when the evening asks about tomorrow, or -1. [ready]: minutes to get ready before an event, or 0 for no reminder. [travel]: minutes on the way, for each event.
 * [starts]: when the morning, afternoon and evening reminders come. [every]: minutes until a reminder comes back.
 */
data class Data(
    val tasks: List<Task> = emptyList(), val recipes: List<Recipe> = emptyList(), val last: Long = 0,
    val partsOn: Boolean = true, val starts: List<Int> = listOf(9 * 60, 13 * 60, 18 * 60), val lastPart: Long = 0, val every: Int = 15, val timer: Timer? = null, val calendar: Boolean = false,
    val work: Work? = null, val wind: Int = 20 * 60 + 30, val lastWind: Long = 0, val ready: Int = 30, val travel: Map<Long, Int> = emptyMap(), val lastReady: Long = 0,
)

const val EVERY_DAY = 127
fun repeatsOn(days: Int, day: Long) = days shr (LocalDate.ofEpochDay(day).dayOfWeek.value - 1) and 1 == 1
/** The first day from [from] on that it repeats on. */
fun nextDay(days: Int, from: Long): Long = if (days and EVERY_DAY == 0) from else (from..from + 6).first { repeatsOn(days, it) }

fun Data.task(id: Long) = tasks.firstOrNull { it.id == id }
fun Data.edit(id: Long, f: (Task) -> Task) = copy(tasks = tasks.map { if (it.id == id) f(it) else it })

/** One task for each line. */
fun Data.add(text: String, day: Long?, part: Part = Part.ANY) = add(linesOf(text).map { Task(0, it, day = day, part = part) }, ZonedDateTime.now())
fun linesOf(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
/** Gives each its number. */
fun Data.add(new: List<Task>, now: ZonedDateTime) = copy(tasks = tasks + new.mapIndexed { i, t -> fresh(t.copy(id = last + 1 + i), now) }, last = last + new.size)

fun Data.scheduleOf(t: Task) = if (t.schedule == 0L) listOf(t) else
    tasks.filter { it.open && it.schedule == t.schedule }.sortedBy { it.time }

/** Keep unchanged times (including snoozes and tomorrow's repeats) when editing a schedule. */
fun Data.schedule(t: Task, times: List<Int>, days: Int, start: Long, now: ZonedDateTime): Data {
    require(times.isNotEmpty() && times.distinct().size == times.size && times.all { it in 0..1439 })
    val today = now.toLocalDate().toEpochDay()
    val group = if (t.schedule != 0L) t.schedule else if (t.id != 0L) t.id else last + 1
    val existing = if (t.id == 0L) emptyList() else scheduleOf(t)
    val unused = existing.filter { it.time !in times }.toMutableList()
    var result = this
    for (time in times.sorted()) {
        val old = existing.find { it.time == time } ?: unused.removeFirstOrNull()
        val base = old ?: t.copy(id = 0, quiet = 0, spent = 0, told = 0, steps = t.steps.map { it.copy(done = false) })
        val first = if (t.schedule == 0L) maxOf(today, start) else maxOf(start, today, old?.day ?: start)
        val passed = first == today && time <= now.hour * 60 + now.minute
        val day = when {
            old != null && old.time == time && old.days == days && (t.schedule != 0L || old.day == first) -> old.day
            days == 0 -> first
            else -> nextDay(days, if (passed) first + 1 else first)
        }
        val slot = base.copy(time = time, day = day, days = days, schedule = group)
        result = if (old == null) result.add(listOf(slot), now) else result.plan(old.id, now) { slot }
    }
    return unused.fold(result) { data, removed -> data.remove(removed.id) }
}

fun Data.finish(id: Long, today: Long, now: Long = System.currentTimeMillis()): Data {
    if (work?.task == id) return rest(now).finish(id, today, now)
    val t = task(id)?.takeIf { it.open } ?: return this
    val again = if (t.days == 0) null else t.copy(id = last + 1, day = nextDay(t.days, maxOf(today, t.day ?: today) + 1), steps = t.steps.map { it.copy(done = false) }, quiet = 0, spent = 0)
    val d = edit(id) { it.copy(done = today, steps = it.steps.map { s -> s.copy(done = true) }, next = again?.id ?: 0) }.remember(t)
    return d.copy(tasks = d.tasks + listOfNotNull(again), last = again?.id ?: last, timer = timer?.takeIf { it.task != id })
}

/** Takes the tick away again, and with it the repeat that the tick made. */
fun Data.reopen(id: Long): Data {
    val t = task(id)?.takeIf { !it.open } ?: return this
    return edit(id) { it.copy(done = null, next = 0) }.let { d -> d.copy(tasks = d.tasks.filter { t.next == 0L || it.id != t.next }) }
}

/** The last tick finishes the task. */
fun Data.tick(id: Long, step: Int, today: Long): Data {
    val t = task(id) ?: return this
    val d = reopen(id).edit(id) { it.copy(steps = it.steps.mapIndexed { i, s -> if (i == step) s.copy(done = !s.done) else s }) }
    return if (t.open && d.task(id)!!.step == null) d.finish(id, today) else d
}

private fun Data.again(id: Long, from: Long) = edit(id) { it.copy(day = nextDay(it.days, from), steps = it.steps.map { s -> s.copy(done = false) }, quiet = 0) }
/** Not today: tomorrow, or the next day it repeats on. */
fun Data.notToday(id: Long, today: Long): Data {
    if (work?.task == id || timer?.task == id) return rest(System.currentTimeMillis()).copy(timer = null).notToday(id, today)
    val t = task(id) ?: return this
    return if (t.days == 0) move(id, today + 1) else again(id, today + 1)
}
/** Gone, or for a repeating one: only this time. */
fun Data.letGo(id: Long, today: Long): Data {
    val t = task(id) ?: return this
    return if (t.days == 0) remove(id) else again(id, if (t.day == null || t.day < today) today else t.day + 1)
}
fun Data.move(id: Long, day: Long?) = edit(id) { it.copy(day = day, quiet = 0) }
fun Data.remove(id: Long) = copy(tasks = tasks.filter { it.id != id }, timer = timer?.takeIf { it.task != id }, work = work?.takeIf { it.task != id })
fun Data.putBack(t: Task) = copy(tasks = if (task(t.id) == null) tasks + t else tasks.map { if (it.id == t.id) t else it })

private const val MANY = 60
fun Data.remember(t: Task) = if (t.steps.size < 2) this else copy(recipes = (listOf(Recipe(t.title, t.steps.map { it.text })) + recipes.filter { !it.title.equals(t.title, true) }).take(MANY))

/** A new day: what repeats today moves to today by itself. What doesn't waits for your answer. */
fun Data.tidy(today: Long): Data {
    val late = tasks.filter { it.open && it.day != null && it.day < today && it.days != 0 && repeatsOn(it.days, today) }
    val d = late.fold(this) { d, t -> d.again(t.id, today) }
    return d.copy(tasks = d.tasks.filter { it.done == null || it.done > today - 90 })
}

/** After you planned it. What is already over would ring at once, so the reminder waits a little and the heads-up stays away. */
private fun Data.fresh(t: Task, now: ZonedDateTime): Task {
    val ms = now.toInstant().toEpochMilli(); val over = t.day == now.toLocalDate().toEpochDay() && t.go in 0..now.hour * 60 + now.minute
    return t.copy(quiet = if (over) ms + every * 60_000L else 0, told = t.early(now.zone)?.takeIf { it <= ms } ?: 0)
}
/** Changes a task, and starts its reminders again when that changes when it is. */
fun Data.plan(id: Long, now: ZonedDateTime, f: (Task) -> Task) = edit(id) { old ->
    val new = f(old); if (listOf(old.day, old.time, old.before, old.travel) == listOf(new.day, new.time, new.before, new.travel)) new else fresh(new, now)
}

/** Repeats that will fall on [day]. They are not tasks of their own yet: that happens when the one before is finished. */
fun Data.repeatsOn(day: Long) = tasks.filter { it.open && it.day != null && it.day < day && it.days != 0 && repeatsOn(it.days, day) }.sortedWith(compareBy({ it.slot }, { if (it.time < 0) 1440 else it.time }))
/** Whether the calendar marks [day]. What repeats every day would mark them all, so it doesn't count. */
fun Data.marks(day: Long) = tasks.any { it.open && it.day == day && it.days != EVERY_DAY } || repeatsOn(day).any { it.days != EVERY_DAY }

fun Data.left(today: Long) = tasks.filter { it.open && it.day != null && it.day < today }
fun Data.today(today: Long) = tasks.filter { it.open && it.day == today }.sortedWith(compareBy({ it.slot }, { if (it.time < 0) 1440 else it.time }))
/** What counts now. A reminder that has come goes first, then this part of the day, then what is still open from earlier. */
fun Data.now(today: Long, minute: Int): List<Task> {
    val part = partOf(minute)
    return today(today).filter { it.slot <= part }.sortedBy { if (it.go in 0..minute) 0 else if (it.slot == part) 1 else 2 }
}
fun Data.laterToday(today: Long, minute: Int) = today(today).filter { it.slot > partOf(minute) }

// Time

private const val HOUR = 3_600_000L

/** Starts a timer. Working on it is an answer, so its reminder waits until the timer is over. */
fun Data.start(id: Long, minutes: Int, now: Long): Data {
    val end = now + minutes * 60_000L; val d = if (work != null && work.task != id) rest(now) else this
    return d.copy(timer = Timer(id, end, minutes), work = Work(id, if (d.work == null) now else d.work.since, end)).snooze(id, end + every * 60_000L)
}
/** You stopped, so the time goes to the task. Long after the timer you had likely stopped at its end. */
fun Data.rest(now: Long): Data {
    val w = work ?: return this; val end = if (now > w.until + HOUR) w.until else now
    return edit(w.task) { it.copy(spent = it.spent + maxOf(0, end - w.since)) }.copy(work = null)
}
fun minutes(ms: Long) = if (ms <= 0) 0 else maxOf(1, ((ms + 30_000) / 60_000).toInt())
fun lengthText(m: Int) = if (m < 60) "$m min" else "${m / 60} h" + if (m % 60 > 0) " ${m % 60} min" else ""
/** How long this took the last time, or 0. */
fun Data.lastTook(title: String) = minutes(tasks.filter { it.done != null && it.spent > 0 && it.title.equals(title, true) }.maxByOrNull { it.done!! }?.spent ?: 0)
/** How much longer things take than you think: 2.0 is twice as long. Null until there is enough to go by. */
fun Data.factor(): Double? = tasks.filter { it.done != null && it.guess > 0 && it.spent > 0 }.map { it.spent / 60_000.0 / it.guess }.sorted().takeIf { it.size >= 5 }?.let { it[it.size / 2] }

/** What you could plan for tomorrow: what is still open, except what comes later tonight. */
fun Data.forTomorrow(today: Long, minute: Int) = tasks.filter { it.open && (it.day == null || it.day < today || it.day == today && it.time <= minute) }.sortedBy { it.day == null }

// Reminders

fun moment(day: Long, minute: Int, zone: ZoneId) = LocalDate.ofEpochDay(day).atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
private fun dayOf(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()
private fun Task.due(zone: ZoneId): Long? = if (!open || day == null || time < 0) null else maxOf(moment(day, go, zone), quiet).takeIf { dayOf(it, zone) == day }

/** When its heads-up comes, or null. It can be on the day before. */
fun Task.early(zone: ZoneId): Long? = if (!open || day == null || time < 0 || before == 0) null else moment(day, go, zone) - before * 60_000L
/** The heads-up you did not have yet, until it is time to go. */
private fun Task.toTell(ms: Long, zone: ZoneId) = early(zone)?.takeIf { it != told && ms < moment(day!!, go, zone) }

/** When the phone has to wake up next, or null. */
fun Data.nextAlarm(now: ZonedDateTime, events: List<Event> = emptyList()): Long? {
    val ms = now.toInstant().toEpochMilli(); val zone = now.zone; val today = now.toLocalDate().toEpochDay()
    val timed = tasks.mapNotNull { t -> t.due(zone)?.takeIf { t.day!! >= today } } + tasks.mapNotNull { it.toTell(ms, zone) }
    // An unanswered late reminder can snooze past midnight. Wake for the next repeat
    // even when morning summaries are off and the app hasn't been opened.
    val repeats = tasks.filter { it.open && it.days != 0 && it.day != null && it.day <= today && it.time >= 0 }
        .map { moment(nextDay(it.days, maxOf(today, it.day!! + 1)), it.go, zone) }
    val parts = if (!partsOn) emptyList() else tasks.filter { it.open && it.day != null }.flatMap { t ->
        val own = if (t.time < 0 && t.day!! >= today) moment(t.day, starts[maxOf(0, t.part.ordinal - 1)], zone) else null
        // What stays open is asked about in the morning after.
        listOfNotNull(own, if (t.day!! >= today) moment(t.day, starts[0], zone) else null, moment(maxOf(today, t.day!! + 1), starts[0], zone), moment(maxOf(today, t.day) + 1, starts[0], zone))
    }.plus(if (calendar) listOf(moment(today, starts[0], zone), moment(today + 1, starts[0], zone)) else emptyList()).filter { it > ms }
    val evening = if (wind < 0 || tasks.none { it.open || it.done == today }) emptyList() else listOf(moment(today, wind, zone), moment(today + 1, wind, zone))
    val dates = if (calendar) events.flatMap { e -> readyFor(e, zone).map { it.first } } else emptyList()
    return (timed + repeats + parts + (evening + dates).filter { it > ms } + listOfNotNull(timer?.end)).minOrNull()
}

/** When to get ready for an event, and when to leave if there is a way to go. */
private fun Data.readyFor(e: Event, zone: ZoneId): List<Pair<Long, Nudge.Ready>> {
    if (ready == 0 || e.time < 0) return emptyList()
    val leave = moment(e.day, e.time, zone) - (travel[e.id] ?: 0) * 60_000L; val way = travel[e.id] ?: 0
    return listOfNotNull(leave - ready * 60_000L to Nudge.Ready(e, way, ready), if (way > 0) leave to Nudge.Ready(e, way, 0) else null)
}

sealed interface Nudge {
    /** [left]: minutes until you leave, or until it starts when there is no way to go. */
    data class Ready(val event: Event, val travel: Int, val left: Int) : Nudge
    data class Evening(val done: Int) : Nudge
    data class One(val task: Task) : Nudge
    /** A heads-up. [left]: minutes until it is time to go. */
    data class Soon(val task: Task, val left: Int) : Nudge
    data class Start(val part: Part, val tasks: List<Task>, val left: Int, val events: List<Event> = emptyList()) : Nudge
    data class Time(val task: Task?, val minutes: Int) : Nudge
}

private const val LATE = 45 * 60_000L
private const val SOON = 10 * 60_000L

/** What to say now, and what to remember about it. A task comes back every few minutes until you answer. */
fun Data.nudge(now: ZonedDateTime, events: List<Event> = emptyList()): Pair<Data, List<Nudge>> {
    val ms = now.toInstant().toEpochMilli(); val today = now.toLocalDate().toEpochDay(); var d = tidy(today); val say = mutableListOf<Nudge>()
    d.tasks.filter { t -> t.day == today && t.due(now.zone).let { it != null && it <= ms } }.forEach { t -> say += Nudge.One(t); d = d.edit(t.id) { it.copy(quiet = ms + every * 60_000L) } }
    d.tasks.forEach { t -> t.toTell(ms, now.zone)?.takeIf { it <= ms }?.let { at -> say += Nudge.Soon(t, minutes(moment(t.day!!, t.go, now.zone) - ms)); d = d.edit(t.id) { it.copy(told = at) } } }
    if (partsOn) starts.indices.lastOrNull { i -> moment(today, starts[i], now.zone).let { it <= ms && it > lastPart && it > ms - LATE } }?.let { i ->
        val part = Part.entries[i + 1]; // The morning tells about the whole day.
        val mine = d.today(today).filter { i == 0 || it.time < 0 && it.part == part }; val dates = if (i == 0) events.filter { it.day == today } else emptyList(); val left = if (i == 0) d.left(today).size else 0
        if (mine.isNotEmpty() || dates.isNotEmpty() || left > 0) say += Nudge.Start(part, mine, left, dates)
        d = d.copy(lastPart = ms)
    }
    if (wind >= 0 && moment(today, wind, now.zone).let { it <= ms && it > lastWind && it > ms - LATE }) {
        val done = d.tasks.count { it.done == today }
        if (done > 0 || d.tasks.any { it.open }) say += Nudge.Evening(done)
        d = d.copy(lastWind = ms)
    }
    if (calendar) {
        events.forEach { e -> readyFor(e, now.zone).lastOrNull { (at, _) -> at <= ms && at > lastReady && at > ms - SOON }?.let { say += it.second } }
        if (events.isNotEmpty()) d = d.copy(lastReady = ms)
    }
    d.timer?.takeIf { it.end <= ms }?.let { say += Nudge.Time(d.task(it.task), it.minutes); d = d.copy(timer = null) }
    return d to say
}

fun Data.snooze(id: Long, until: Long) = edit(id) { it.copy(quiet = until) }

// The file

private fun <T> JSONArray.each(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }

fun Data.write(): String = JSONObject().put("app", "klar").put("last", last).put("partsOn", partsOn).put("starts", JSONArray(starts)).put("lastPart", lastPart).put("every", every).put("calendar", calendar)
    .put("wind", wind).put("lastWind", lastWind).put("ready", ready).put("lastReady", lastReady).put("travel", JSONObject().apply { travel.forEach { (id, m) -> put("$id", m) } })
    .putOpt("work", work?.let { JSONObject().put("task", it.task).put("since", it.since).put("until", it.until) })
    .put("tasks", JSONArray(tasks.map { t ->
        JSONObject().put("id", t.id).put("title", t.title).put("part", t.part.name).put("time", t.time).put("days", t.days).put("quiet", t.quiet).put("next", t.next).put("easy", t.easy).put("guess", t.guess).put("spent", t.spent)
            .put("before", t.before).put("travel", t.travel).put("told", t.told).put("schedule", t.schedule).put("plant", t.plant).put("from", t.from)
            .putOpt("day", t.day).putOpt("done", t.done).put("steps", JSONArray(t.steps.map { JSONObject().put("text", it.text).put("done", it.done) }))
    }))
    .put("recipes", JSONArray(recipes.map { JSONObject().put("title", it.title).put("steps", JSONArray(it.steps)) }))
    .putOpt("timer", timer?.let { JSONObject().put("task", it.task).put("end", it.end).put("minutes", it.minutes) }).toString()

fun read(text: String): Data {
    val o = JSONObject(text); val new = Data()
    require(o.getString("app") == "klar")
    return Data(
        o.getJSONArray("tasks").each { t ->
            Task(t.getLong("id"), t.getString("title"), t.getJSONArray("steps").each { Step(it.getString("text"), it.getBoolean("done")) }, if (t.has("day")) t.getLong("day") else null,
                Part.valueOf(t.getString("part")), t.getInt("time"), t.getInt("days"), t.getLong("quiet"), if (t.has("done")) t.getLong("done") else null, t.getLong("next"),
                t.optBoolean("easy"), t.optInt("guess"), t.optLong("spent"), t.optInt("before"), t.optInt("travel"), t.optLong("told"), t.optLong("schedule"), t.optString("plant"), t.optLong("from"))
        },
        o.getJSONArray("recipes").each { r -> Recipe(r.getString("title"), r.getJSONArray("steps").let { s -> (0 until s.length()).map(s::getString) }) },
        o.getLong("last"), o.optBoolean("partsOn", new.partsOn), o.getJSONArray("starts").let { s -> (0 until s.length()).map(s::getInt) }, o.optLong("lastPart"), o.optInt("every", new.every),
        o.optJSONObject("timer")?.let { Timer(it.getLong("task"), it.getLong("end"), it.getInt("minutes")) }, o.optBoolean("calendar"),
        o.optJSONObject("work")?.let { Work(it.getLong("task"), it.getLong("since"), it.getLong("until")) }, o.optInt("wind", new.wind), o.optLong("lastWind"), o.optInt("ready", new.ready),
        o.optJSONObject("travel")?.let { t -> t.keys().asSequence().associate { it.toLong() to t.getInt(it) } } ?: emptyMap(), o.optLong("lastReady"),
    )
}
