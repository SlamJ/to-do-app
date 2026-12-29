package com.slamj.klar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Something a plant needs, as the plant app Spira tells it. [due] is null once a one-off is done. [done] is the day it was last done. */
data class PlantJob(val key: String, val title: String, val due: Long?, val done: Long?)

/** How far ahead a plant job shows up. */
private const val AHEAD = 30

/**
 * Makes the plant tasks match what Spira says, which is what counts. There is at most one open task for each job.
 * [Task.from] remembers which due day a task came from, so a day you moved it to stays.
 */
fun Data.plants(jobs: List<PlantJob>, today: Long): Data {
    var d = this
    val keys = jobs.map { it.key }.toSet()
    // Gone in Spira, for example with its plant.
    d = d.tasks.filter { it.open && it.plant.isNotEmpty() && it.plant !in keys }.fold(d) { x, t -> x.remove(t.id) }
    for (job in jobs) {
        val mine = d.tasks.filter { it.plant == job.key }
        val open = mine.filter { it.open }
        val due = job.due
        if (due == null) {
            d = open.fold(d) { x, t -> x.finish(t.id, today) }
            continue
        }
        if (due > today + AHEAD) {
            d = open.fold(d) { x, t -> if (job.done == today && t.from < due && (t.day ?: today) <= today) x.finish(t.id, today) else x.remove(t.id) }
            continue
        }
        val day = maxOf(today, due)
        // The one that stays: from this due day, or else the newest.
        var keep = open.firstOrNull { it.from == due } ?: open.lastOrNull()
        val ticked = mine.lastOrNull { !it.open && it.from == due }
        // A tick that Spira knows of has the same day there; then the next one just falls on the same day.
        if (ticked != null && keep?.from != due && job.done != ticked.done) {
            // You took the tick back in Spira.
            d = d.edit(ticked.id) { it.copy(done = null, next = 0) }
            keep = ticked
        }
        d = open.filter { it.id != keep?.id }.fold(d) { x, t -> x.remove(t.id) }
        val t = keep?.let { d.task(it.id) }
        if (t != null && t.from != due && job.done == today && (t.day ?: today) <= today) {
            // Done in Spira: tick it here too, and start the next one.
            d = d.finish(t.id, today)
        } else if (t != null) {
            d = d.edit(t.id) {
                if (it.from != due) it.copy(title = job.title, from = due, day = day, quiet = 0)
                // What isn't done stays on today, without asking about it.
                else it.copy(title = job.title, day = it.day?.let { own -> maxOf(own, today) })
            }
            continue
        }
        // A time you gave it stays for the next round.
        val old = d.tasks.lastOrNull { it.plant == job.key }
        d = d.copy(tasks = d.tasks + Task(d.last + 1, job.title, day = day, part = old?.part ?: Part.ANY, time = old?.time ?: -1, plant = job.key, from = due), last = d.last + 1)
    }
    return d
}

/** What to tell Spira after a change you made here: "done", "undo" or "skip", with the key of the job. */
fun reports(old: Data, new: Data): List<Pair<String, String>> {
    val now = new.tasks.associateBy { it.id }
    val changed = old.tasks.filter { it.plant.isNotEmpty() }.mapNotNull { t ->
        val n = now[t.id]
        when {
            t.open && n == null -> "skip" to t.plant
            t.open && n != null && !n.open -> "done" to t.plant
            !t.open && n?.open == true -> "undo" to t.plant
            else -> null
        }
    }
    // Brought back after it was deleted: it has its old number.
    val before = old.tasks.map { it.id }.toSet()
    return changed + new.tasks.filter { it.plant.isNotEmpty() && it.open && it.id <= old.last && it.id !in before }.map { "undo" to it.plant }
}

/** Talks to Spira on this phone, if it is there and really is Spira. */
object Plants {
    private const val APP = "com.slamj.spira"
    /** SHA-256 of the key Spira is signed with. A certificate fingerprint is public. */
    private val KEY = "eb9fbb1b22d41789f807c99a97b524c0959973620514781fe1311f4fe7ba7277".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val JOBS = Uri.parse("content://com.slamj.spira.care/jobs")

    private fun there(c: Context) = runCatching { c.packageManager.hasSigningCertificate(APP, KEY, PackageManager.CERT_INPUT_SHA256) }.getOrDefault(false)

    /** Null when Spira can't answer just now; then nothing here changes. */
    fun read(c: Context): List<PlantJob>? {
        if (!there(c)) return runCatching { c.packageManager.getPackageInfo(APP, 0); null }.getOrDefault(emptyList())
        return runCatching {
            c.contentResolver.query(JOBS, null, null, null, null)?.use { q ->
                buildList { while (q.moveToNext()) add(PlantJob(q.getString(0), q.getString(1), if (q.isNull(2)) null else q.getLong(2), if (q.isNull(3)) null else q.getLong(3))) }
            }
        }.getOrNull()
    }

    fun tell(c: Context, what: String, key: String) { if (there(c)) runCatching { c.contentResolver.call(JOBS, what, key, null) } }
}

/** Something changed in Spira while Klar was closed. Anyone may send this: it only looks again. */
class PlantsChanged : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = (c.applicationContext as KlarApp).store.plants()
}
