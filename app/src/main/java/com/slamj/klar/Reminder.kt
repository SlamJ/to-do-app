package com.slamj.klar

import android.app.*
import android.content.*
import java.time.ZonedDateTime

/** Wakes the phone only when there is something to say, for a moment. */
class Reminder : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val store = (c.applicationContext as KlarApp).store; val id = i.getLongExtra("task", 0); val today = today()
        when (i.action) {
            DONE -> store.change { finish(id, today) }
            SNOOZE -> { store.change { snooze(id, System.currentTimeMillis() + SNOOZED * 60_000L) }; clear(c, id) }
            NOT_TODAY -> store.change { notToday(id, today) }
            ASK -> { store.plants(); var say = emptyList<Nudge>(); store.change { nudge(ZonedDateTime.now(), if (calendar) Agenda.read(c, today, 1) else emptyList()).let { say = it.second; it.first } }; say.forEach { show(c, it) } }
        }
        // After a restart or an update, so that new plant jobs are not missed.
        if (i.action != ASK) store.plants()
        Agenda.refresh(c, store.data)
        // Also after a restart, an update or a new time zone, which clear or shift alarms.
        set(c, store.data)
    }

    private fun show(c: Context, n: Nudge) {
        val b = Notification.Builder(c, channel(c)).setSmallIcon(R.drawable.ic_note).setColor(c.getColor(R.color.ground)).setAutoCancel(false).setCategory(Notification.CATEGORY_REMINDER)
        val notes = c.getSystemService(NotificationManager::class.java)
        fun open(id: Long) = PendingIntent.getActivity(c, id.toInt(), MainActivity.focus(c, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val number = when (n) {
            is Nudge.One -> {
                val t = n.task
                b.addExtras(android.os.Bundle().apply { putLong("due", moment(t.day!!, t.go, java.time.ZoneId.systemDefault())) })
                b.setContentTitle(t.timedTitle()).setContentText(t.step?.let { "Start with: ${it.text}" } ?: if (t.travel > 0) "Time to go. It's at ${clockText(t.time)}." else "It's time for this one.").setContentIntent(open(t.id))
                listOf("Done" to DONE, "Snooze $SNOOZED min" to SNOOZE, "Not today" to NOT_TODAY).forEach { (name, what) -> b.addAction(Notification.Action.Builder(null, name, send(c, what, t.id)).build()) }
                notes.cancel(EARLY, noteOf(t.id)); noteOf(t.id)
            }
            is Nudge.Soon -> {
                val t = n.task; val tomorrow = t.day != today()
                b.setContentTitle("${t.title} ${if (tomorrow) "tomorrow " else ""}at ${clockText(t.time)}").setAutoCancel(true).setContentIntent(open(t.id))
                    .setContentText(if (tomorrow) "Anything to get ready today?" else if (t.travel > 0) "Leave in ${lengthText(n.left)}. Time to get ready." else "It's in ${lengthText(n.left)}. Time to get ready.")
                    .addAction(Notification.Action.Builder(null, "Done", send(c, DONE, t.id)).build())
                // Apart from its reminder, because this one may come on the day before.
                notes.notify(EARLY, noteOf(t.id), b.build()); return
            }
            is Nudge.Start -> {
                val first = n.tasks.firstOrNull(); val morning = n.part == Part.MORNING
                val title = listOfNotNull(if (first != null) things(n.tasks.size) else null, if (n.events.isNotEmpty()) "${n.events.size} in your calendar" else null)
                val lines = n.events.map { listOfNotNull(if (it.time >= 0) clockText(it.time) else null, it.title).joinToString(" ") } + n.tasks.map { listOfNotNull(if (it.time >= 0) clockText(it.time) else null, it.title).joinToString(" ") } +
                    listOfNotNull(if (n.left > 0) "${things(n.left)} left from before" else null)
                b.setContentTitle(if (title.isEmpty()) "Good morning" else (if (morning) "Today: " else "${n.part.label}: ") + title.joinToString(", "))
                    .setContentText(if (first != null) "Start with: ${first.step?.text ?: first.title}" else lines.first()).setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n"))).setAutoCancel(true)
                    // The morning opens the day, later ones the first task.
                    .setContentIntent(if (first != null && !morning) open(first.id) else PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                1
            }
            is Nudge.Ready -> {
                val e = n.event; b.setContentTitle("${e.title} at ${clockText(e.time)}").setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                    .setContentText(if (n.left == 0) "Time to go." else if (n.travel > 0) "Leave in ${n.left} minutes. Time to get ready." else "It starts in ${n.left} minutes. Time to get ready.")
                10 + (e.id % 80).toInt()
            }
            is Nudge.Evening -> {
                b.setContentTitle(if (n.done > 0) "You got ${things(n.done)} done today" else "The day is almost over").setContentText("Pick up to three things for tomorrow?").setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).setAction(MainActivity.EVENING), PendingIntent.FLAG_IMMUTABLE))
                3
            }
            is Nudge.Time -> { b.setContentTitle("${n.minutes} minutes are over").setContentText("Well done for starting. Go on, or take a break?").setAutoCancel(true).setContentIntent(open(n.task?.id ?: 0)); 2 }
        }
        notes.notify(number, b.build())
    }

    companion object {
        const val SNOOZED = 30
        private const val ASK = "com.slamj.klar.REMIND"; private const val DONE = "com.slamj.klar.DONE"; private const val SNOOZE = "com.slamj.klar.SNOOZE"; private const val NOT_TODAY = "com.slamj.klar.NOT_TODAY"
        private const val FIRST = 100; private const val EARLY = "early"
        private fun noteOf(id: Long) = FIRST + id.toInt()
        private fun send(c: Context, what: String, id: Long) = PendingIntent.getBroadcast(c, id.toInt(), Intent(c, Reminder::class.java).setAction(what).putExtra("task", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun channel(c: Context) = "reminders".also { c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(it, "Reminders", NotificationManager.IMPORTANCE_HIGH)) }

        /** Sets the one alarm, and takes away notifications of tasks that are done or moved. */
        fun set(c: Context, d: Data) {
            val alarms = c.getSystemService(AlarmManager::class.java); val ask = send(c, ASK, 0); val at = d.nextAlarm(ZonedDateTime.now(), Agenda.near)
            if (at == null) alarms.cancel(ask) else alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ask)
            val notes = c.getSystemService(NotificationManager::class.java); val today = today()
            val zone = java.time.ZoneId.systemDefault()
            notes.activeNotifications.filter { it.id >= FIRST }.forEach { n ->
                val t = d.task((n.id - FIRST).toLong())
                val keep = when {
                    t == null || !t.open -> false
                    n.tag == EARLY -> t.early(zone) == t.told
                    else -> t.day == today && t.go >= 0 && n.notification.extras.getLong("due") == moment(today, t.go, zone)
                }
                if (!keep) notes.cancel(n.tag, n.id)
            }
        }
        fun clear(c: Context, id: Long) = c.getSystemService(NotificationManager::class.java).run { cancel(noteOf(id)); cancel(EARLY, noteOf(id)) }
        /** With the app open, only what still waits for an answer stays. */
        fun opened(c: Context) = c.getSystemService(NotificationManager::class.java).run { cancel(1); cancel(2); cancel(3) }
        fun allowed(c: Context) = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
}
