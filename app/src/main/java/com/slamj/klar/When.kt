package com.slamj.klar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate

// Finds the day and time in what you write: "return the rental tomorrow at 10". Only English, like the app.
// Better to miss one than to guess wrong: "by Friday" and "for tomorrow" stay as they are.

private val dayNames = DayOfWeek.entries.map { it.name.lowercase() }
private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val numbers = listOf("a", "two", "three", "four", "five", "six", "seven")
private const val DAY = "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)"
private const val MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
private const val PART = "(?:\\s+(morning|afternoon|evening|night))?"
/** Takes the place of the day once it is found. */
private const val MARK = "\u0001"

private fun find(s: String) = Regex(s, RegexOption.IGNORE_CASE)
private val every = find("\\b(?:every|each)\\s+(day|weekday|weekend|$DAY(?:(?:\\s*,\\s*|\\s+and\\s+)$DAY)*)\\b$PART\\b")
private val near = find("\\b(?:(?:the\\s+)?(day\\s+after\\s+tomorrow)|(today|tomorrow))\\b$PART\\b(?!['’])")
private val tonight = find("\\b(tonight|this\\s+(?:morning|afternoon|evening))\\b(?!['’])")
private val inDays = find("\\bin\\s+(\\d{1,3}|an?|one|two|three|four|five|six|seven)\\s+(day|week)s?\\b(?!['’])")
private val dayMonth = find("\\b(?:on\\s+)?(?:$DAY,?\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?$MONTH\\b$PART\\b")
private val monthDay = find("\\b(?:on\\s+)?(?:$DAY,?\\s+)?$MONTH\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b(?![:.]\\d)$PART\\b")
private val weekday = find("\\b(?:(on|next|this)\\s+)?($DAY)\\b$PART\\b(?!['’])")

private const val NO_RANGE = "(?!\\s*[-–]\\s*\\d)"
private val times = listOf(
    find("\\b(?:at\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*([ap])(?:m\\b|\\.m\\b\\.?)$NO_RANGE"),
    find("\\b(?:at\\s+)?(\\d{1,2}):(\\d{2})\\b$NO_RANGE()"),
    find("\\bat\\s+(\\d{1,2})\\.(\\d{2})\\b$NO_RANGE()"),
    // "Look at 10 houses" is not a time, so a bare hour stands at the end or next to the day.
    find("\\bat\\s+(\\d{1,2})()()(?:\\s*o['’]?clock)?(?=\\s*(?:$|[,.;!]|$MARK))"),
    find("(?<=$MARK),?\\s+at\\s+(\\d{1,2})\\b()()$NO_RANGE"),
    find("(?<=$MARK)\\s+(\\d{1,2})()()$"),
)
private val noon = find("\\bat\\s+noon\\b")
private val limit = find("\\b(?:for|by|before|until|till|since|from|after|to)\\s+(?:the\\s+)?$")
private val range = Regex("\\d\\s*[-–]\\s*$")

/** What [line] says, as a task without a number yet, or null when it names no day or time. */
fun understand(line: String, today: Long, minute: Int): Task? {
    var day: Long? = null; var days = 0; var part = Part.ANY
    fun part(s: String) { part = when (s.lowercase()) { "morning" -> Part.MORNING; "afternoon" -> Part.AFTERNOON; "evening", "night" -> Part.EVENING; else -> part } }
    val week = LocalDate.ofEpochDay(today).dayOfWeek.value - 1
    fun date(d: Int, name: String): Long? = try {
        val at = LocalDate.of(LocalDate.ofEpochDay(today).year, monthNames.indexOf(name.take(3).lowercase()) + 1, d)
        (if (at.toEpochDay() < today) at.plusYears(1) else at).toEpochDay()
    } catch (e: DateTimeException) { null }

    val match = every.find(line)?.also { m ->
        val s = m.groupValues[1].lowercase()
        days = when (s) { "day" -> EVERY_DAY; "weekday" -> 31; "weekend" -> 96; else -> dayNames.indices.filter { dayNames[it] in s }.sumOf { 1 shl it } }; part(m.groupValues[2])
    } ?: near.find(line)?.also { m -> day = today + if (m.groupValues[1].isNotEmpty()) 2 else if (m.groupValues[2].equals("today", true)) 0 else 1; part(m.groupValues[3]) }
    ?: tonight.find(line)?.also { m -> day = today; part(if (m.value.equals("tonight", true)) "night" else m.value.substringAfterLast(' ').trim()) }
    ?: inDays.find(line)?.also { m -> val n = m.groupValues[1].lowercase().let { s -> s.toIntOrNull() ?: if (s == "one" || s == "an") 1 else numbers.indexOf(s) + 1 }; day = today + n * if (m.groupValues[2].equals("week", true)) 7 else 1 }
    ?: dayMonth.find(line)?.also { m -> day = date(m.groupValues[1].toInt(), m.groupValues[2]) ?: return null; part(m.groupValues[3]) }
    ?: monthDay.find(line)?.also { m -> day = date(m.groupValues[2].toInt(), m.groupValues[1]) ?: return null; part(m.groupValues[3]) }
    ?: weekday.findAll(line).firstOrNull { m ->
        // "Buy the Sunday paper" is not about when.
        val after = line.substring(m.range.last + 1).trim()
        m.groupValues[1].isNotEmpty() || m.groupValues[3].isNotEmpty() || m.range.first == 0 || after.isEmpty() || limit.containsMatchIn(line.substring(0, m.range.first)) || Regex("^(at\\s+)?\\d.*", RegexOption.IGNORE_CASE).matches(after)
    }?.also { m ->
        val w = dayNames.indexOf(m.groupValues[2].lowercase()); part(m.groupValues[3])
        day = when (m.groupValues[1].lowercase()) { "next" -> today - week + 7 + w; "this" -> today + Math.floorMod(w - week, 7); else -> today + 1 + Math.floorMod(w - week - 1, 7) }
    }
    if (match != null && limit.containsMatchIn(line.substring(0, match.range.first))) return null
    var rest = if (match == null) line else line.replaceRange(match.range, MARK)

    var time = -1
    noon.find(rest)?.let { time = 12 * 60; rest = rest.removeRange(it.range) }
    if (time < 0) times.firstNotNullOfOrNull { r -> r.find(rest)?.takeIf { m -> rest.substring(0, m.range.first).let { !limit.containsMatchIn(it) && !range.containsMatchIn(it) } } }?.let { m ->
        val (h, min, half) = m.destructured; val hour = h.toInt(); val minutes = min.ifEmpty { "0" }.toInt()
        val real = when {
            half.isNotEmpty() -> if (hour in 1..12) hour % 12 + (if (half.equals("p", true)) 12 else 0) else 24
            part == Part.EVENING && hour == 12 -> 24
            (part == Part.EVENING || part == Part.AFTERNOON) && hour in 1..11 -> hour + 12
            // At 3 is in the afternoon, unless you write 03:00 or say morning.
            hour in 1..6 && h.length == 1 && part != Part.MORNING -> hour + 12
            else -> hour
        }
        if (real < 24 && minutes < 60) { time = real * 60 + minutes; rest = rest.removeRange(m.range) }
    }
    if (match == null && time < 0) return null
    val over = time in 0..minute
    val on = if (days != 0) nextDay(days, if (over) today + 1 else today) else day ?: if (over) today + 1 else today
    val title = rest.replace(MARK, " ").replace(Regex("\\s+"), " ").replace(Regex("\\s+([,.;!?])"), "$1").trim(' ', ',', ';', ':', '-', '–').removeSuffix(".").trim()
    if (title.none { it.isLetterOrDigit() }) return null
    return Task(0, title.replaceFirstChar { it.uppercase() }, day = on, part = if (time >= 0) Part.ANY else part, time = time, days = days)
}
