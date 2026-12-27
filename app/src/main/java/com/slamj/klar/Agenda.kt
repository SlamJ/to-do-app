package com.slamj.klar

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Instances

/** Reads the calendars that the phone already keeps in sync, such as Google Calendar. It never changes them. */
object Agenda {
    private const val DAY = 86_400_000L
    /** The calendar counts days from long ago. This is 1 January 1970. */
    private const val JULIAN = 2_440_588L

    /** Today and tomorrow, as last read. Kept here so that not every change reads the calendar. */
    var near = emptyList<Event>(); private set
    fun refresh(c: Context, d: Data) { near = if (d.calendar) read(c, today(), 2) else emptyList() }

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Events from [from] for [days] days, without hidden calendars and what you declined. */
    fun read(c: Context, from: Long, days: Int): List<Event> {
        if (!allowed(c)) return emptyList()
        val columns = arrayOf(Instances.TITLE, Instances.START_DAY, Instances.END_DAY, Instances.START_MINUTE, Instances.ALL_DAY, Instances.EVENT_ID)
        // A day more on both sides, because of time zones. The days below decide.
        val uri = Instances.CONTENT_URI.buildUpon().appendPath("${(from - 1) * DAY}").appendPath("${(from + days + 1) * DAY}").build()
        val where = "${Instances.VISIBLE} = 1 AND ${Instances.SELF_ATTENDEE_STATUS} != ${Attendees.ATTENDEE_STATUS_DECLINED} AND (${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Instances.STATUS_CANCELED})"
        val all = mutableListOf<Event>()
        runCatching { c.contentResolver.query(uri, columns, where, null, null)?.use { q -> while (q.moveToNext()) {
            val first = q.getLong(1) - JULIAN; val last = q.getLong(2) - JULIAN; val title = q.getString(0)?.trim().orEmpty().ifEmpty { "Event without a name" }
            for (day in maxOf(first, from)..minOf(last, from + days - 1)) all += Event(title, day, if (q.getInt(4) != 0 || day != first) -1 else q.getInt(3), q.getLong(5))
        } } }
        return all.distinct().sortedWith(compareBy({ it.day }, { it.time }))
    }
}

/** The calendar changed while the app was closed. Anyone may send this: it only looks again. */
class CalendarChanged : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val d = (c.applicationContext as KlarApp).store.data; if (d.calendar) { Agenda.refresh(c, d); Reminder.set(c, d) } }
}
