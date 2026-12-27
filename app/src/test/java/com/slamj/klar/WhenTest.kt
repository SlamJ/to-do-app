package com.slamj.klar

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WhenTest {
    private val monday = LocalDate.of(2026, 12, 28).toEpochDay()
    private fun read(s: String) = understand(s, monday, 12 * 60)
    private fun check(s: String, title: String, day: Long, time: Int = -1, part: Part = Part.ANY, days: Int = 0) = assertEquals(s, Task(0, title, day = day, time = time, part = part, days = days), read(s))
    private fun same(vararg all: String) = all.forEach { assertNull(it, read(it)) }

    @Test fun dayAndTime() {
        listOf("return the rental tomorrow at 10", "Return the rental at 10 tomorrow", "Tomorrow at 10 return the rental", "return the rental tomorrow 10", "Return the rental tomorrow at 10:00.", "Return the rental tomorrow, 10 a.m.", "Return the rental Tuesday at 10am")
            .forEach { check(it, "Return the rental", monday + 1, 600) }
    }
    @Test fun days() {
        check("Call Bo today", "Call Bo", monday); check("Call Bo the day after tomorrow", "Call Bo", monday + 2); check("Call Bo on friday", "Call Bo", monday + 4)
        check("Call Bo monday", "Call Bo", monday + 7); check("Call Bo next friday", "Call Bo", monday + 11); check("Call Bo in 3 days", "Call Bo", monday + 3); check("Call Bo in two weeks", "Call Bo", monday + 14); check("Call Bo in a week", "Call Bo", monday + 7)
    }
    @Test fun dates() {
        val d = LocalDate.of(2027, 1, 12).toEpochDay()
        listOf("Dentist 12 January at 14:30", "Dentist on January 12th at 2:30 pm", "Dentist Tuesday 12 jan 14:30", "Dentist at 14.30 on the 12th of January").forEach { check(it, "Dentist", d, 14 * 60 + 30) }
        check("Party 31 december", "Party", monday + 3); same("Party 31 february")
    }
    @Test fun partsOfTheDay() {
        check("Laundry tonight", "Laundry", monday, part = Part.EVENING); check("Laundry tomorrow morning", "Laundry", monday + 1, part = Part.MORNING)
        check("Film tonight at 8", "Film", monday, 20 * 60); check("Run tomorrow morning at 6", "Run", monday + 1, 6 * 60)
    }
    @Test fun onlyATime() {
        check("Call Bo at 3", "Call Bo", monday, 15 * 60); check("Call Bo at 9", "Call Bo", monday + 1, 9 * 60); check("Lunch at noon", "Lunch", monday + 1, 12 * 60); check("Train 18:05", "Train", monday, 18 * 60 + 5)
    }
    @Test fun repeats() {
        check("Bins every thursday at 8", "Bins", monday + 3, 8 * 60, days = 8); check("Pill every day at 9", "Pill", monday + 1, 9 * 60, days = EVERY_DAY); check("Gym every tuesday and friday", "Gym", monday + 1, days = 2 + 16)
    }
    @Test fun leavesTheRestAlone() = same("Milk", "Look at 10 houses", "Buy the Sunday paper", "Report by Friday", "Prepare for tomorrow at 10", "Plan tomorrow's lunch", "Buy 12 eggs", "tomorrow at 10", "Open until 14:30", "Try 25:00", "Clean 10:00-11:00", "Maybe 5 apples")
}
