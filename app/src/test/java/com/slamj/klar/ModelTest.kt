package com.slamj.klar

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ModelTest {
    private val zone = ZoneId.of("Europe/Stockholm")
    private val monday = LocalDate.of(2026, 12, 28).toEpochDay()
    private fun at(h: Int, m: Int = 0, day: Long = monday) = LocalDate.ofEpochDay(day).atTime(h, m).atZone(zone)
    private fun ms(h: Int, m: Int = 0, day: Long = monday) = at(h, m, day).toInstant().toEpochMilli()
    private fun one(t: Task) = Data(listOf(t), last = t.id, partsOn = false, wind = -1)
    private val pill = Task(1, "Pill", day = monday, time = 9 * 60)

    @Test fun everyLineBecomesATask() {
        val d = Data().add("Milk\n\n  Call Bo ", null)
        assertEquals(listOf("Milk", "Call Bo"), d.tasks.map { it.title }); assertEquals(listOf(1L, 2L), d.tasks.map { it.id }); assertEquals(2, d.last)
    }
    @Test fun lastStepFinishesTheTaskAndUntickingOpensIt() {
        var d = one(Task(1, "Clean", listOf(Step("a"), Step("b")), monday)).tick(1, 0, monday)
        assertTrue(d.task(1)!!.open); assertEquals("b", d.task(1)!!.step!!.text)
        d = d.tick(1, 1, monday); assertEquals(monday, d.task(1)!!.done); assertEquals(listOf("a", "b"), d.recipes.single().steps)
        d = d.tick(1, 1, monday); assertTrue(d.task(1)!!.open); assertEquals("b", d.task(1)!!.step!!.text)
    }
    @Test fun aRepeatComesBackWithFreshSteps() {
        val d = one(Task(1, "Bins", listOf(Step("a", true), Step("b")), monday, days = 1)).finish(1, monday)
        val next = d.tasks.single { it.open }
        assertEquals(monday + 7, next.day); assertTrue(next.steps.none { it.done })
        assertEquals(listOf(1L), d.reopen(1).tasks.map { it.id })
    }
    @Test fun finishingLateDoesNotRepeatInThePast() = assertEquals(monday + 11, one(Task(1, "x", day = monday, days = 1 shl 4)).finish(1, monday + 4).tasks.last().day)
    @Test fun aNewDayMovesDailyTasksAndAsksAboutTheRest() {
        val d = Data(listOf(Task(1, "daily", listOf(Step("a", true)), monday - 1, days = EVERY_DAY), Task(2, "once", day = monday - 1), Task(3, "Sundays", day = monday - 1, days = 64))).tidy(monday)
        assertEquals(monday, d.task(1)!!.day); assertFalse(d.task(1)!!.steps[0].done); assertEquals(listOf(2L, 3L), d.left(monday).map { it.id })
    }
    @Test fun lettingGo() {
        assertTrue(one(pill).letGo(1, monday).tasks.isEmpty())
        assertEquals(monday + 1, one(pill.copy(days = EVERY_DAY)).letGo(1, monday).task(1)!!.day)
        assertEquals(monday + 6, one(pill.copy(day = monday - 1, days = 64)).letGo(1, monday).task(1)!!.day)
        assertEquals(monday + 1, one(pill).notToday(1, monday).task(1)!!.day)
    }
    @Test fun aReminderComesBackUntilYouAnswer() {
        assertEquals(ms(9), one(pill).nextAlarm(at(8)))
        val (d, say) = one(pill).nudge(at(9)); assertEquals(listOf<Nudge>(Nudge.One(pill)), say)
        assertEquals(ms(9, 15), d.nextAlarm(at(9)))
        assertTrue(d.nudge(at(9, 10)).second.isEmpty()); assertEquals(1, d.nudge(at(9, 15)).second.size)
        assertNull(d.finish(1, monday).nextAlarm(at(9, 1)))
        assertEquals(ms(9, 0, monday + 1), d.notToday(1, monday).nextAlarm(at(9, 1)))
        assertEquals(ms(9, 40), d.snooze(1, ms(9, 40)).nextAlarm(at(9, 1)))
    }
    @Test fun aMissedReminderComesWhenThePhoneIsOnAgain() = assertEquals(1, one(pill).nudge(at(11)).second.size)
    @Test fun nothingAtNight() { val d = one(pill.copy(quiet = ms(0, 5, monday + 1))); assertNull(d.nextAlarm(at(23, 55))) }
    @Test fun startOfAPartOfTheDay() {
        val d = one(Task(1, "Laundry", day = monday, part = Part.AFTERNOON)).copy(partsOn = true)
        assertEquals(ms(13), d.nextAlarm(at(10)))
        val (e, say) = d.nudge(at(13)); assertEquals(Part.AFTERNOON, (say.single() as Nudge.Start).part)
        assertTrue(e.nudge(at(13, 1)).second.isEmpty())
        assertEquals(ms(9, 0, monday + 1), e.nextAlarm(at(13, 1)))
        assertEquals(1, (e.nudge(at(9, 0, monday + 1)).second.single() as Nudge.Start).left)
    }
    @Test fun theMorningTellsAboutTheWholeDay() {
        val d = Data(listOf(Task(1, "Dinner", day = monday, part = Part.EVENING), pill.copy(id = 2, time = 15 * 60)), last = 2); val dentist = Event("Dentist", monday, 14 * 60)
        assertEquals(ms(9), d.nextAlarm(at(7)))
        val say = d.nudge(at(9), listOf(dentist, Event("Other", monday + 1, -1))).second.single() as Nudge.Start
        assertEquals(listOf(2L, 1L), say.tasks.map { it.id }); assertEquals(listOf(dentist), say.events)
    }
    @Test fun theCalendarAloneWakesThePhoneInTheMorning() {
        val d = Data(calendar = true); assertEquals(ms(9), d.nextAlarm(at(8))); assertEquals(ms(9, 0, monday + 1), d.nextAlarm(at(9)))
        assertTrue(d.nudge(at(9)).second.isEmpty()); assertEquals(1, d.nudge(at(9), listOf(Event("x", monday, -1))).second.size)
    }
    @Test fun remindsYouToGetReadyAndToLeave() {
        val dentist = Event("Dentist", monday, 14 * 60, 5); val d = Data(calendar = true, partsOn = false)
        assertEquals(ms(13, 30), d.nextAlarm(at(13), listOf(dentist)))
        val far = d.copy(travel = mapOf(5L to 45)); assertEquals(ms(12, 45), far.nextAlarm(at(12, 30), listOf(dentist)))
        val (e, say) = far.nudge(at(12, 45), listOf(dentist)); assertEquals(listOf<Nudge>(Nudge.Ready(dentist, 45, 30)), say)
        assertTrue(e.nudge(at(12, 46), listOf(dentist)).second.isEmpty()); assertEquals(ms(13, 15), e.nextAlarm(at(12, 46), listOf(dentist)))
        assertEquals(listOf<Nudge>(Nudge.Ready(dentist, 45, 0)), e.nudge(at(13, 15), listOf(dentist)).second)
        assertTrue(d.nudge(at(15), listOf(dentist)).second.isEmpty()); assertNull(d.copy(ready = 0).nextAlarm(at(13), listOf(dentist)).takeIf { it == ms(13, 30) })
    }
    @Test fun theEveningAsksOnce() {
        val d = one(Task(1, "x")).copy(wind = 20 * 60); assertEquals(ms(20), d.nextAlarm(at(12)))
        val (e, say) = d.nudge(at(20)); assertEquals(listOf<Nudge>(Nudge.Evening(0)), say); assertTrue(e.nudge(at(20, 5)).second.isEmpty()); assertEquals(ms(20, 0, monday + 1), e.nextAlarm(at(20, 5)))
    }
    @Test fun countsTheTimeYouWork() {
        val d = one(pill).start(1, 5, ms(10)); assertEquals(20, minutes(d.finish(1, monday, ms(10, 20)).task(1)!!.spent))
        assertEquals(5, minutes(d.finish(1, monday, ms(15)).task(1)!!.spent))
        val twice = d.rest(ms(10, 3)).start(1, 5, ms(11)); assertEquals(10, minutes(twice.finish(1, monday, ms(11, 7)).task(1)!!.spent))
        assertEquals(20, d.finish(1, monday, ms(10, 20)).lastTook("pill"))
        assertNull(d.notToday(1, monday).timer)
    }
    @Test fun aRepeatStartsCountingAgain() = assertEquals(0L, one(pill.copy(days = EVERY_DAY)).start(1, 5, ms(10)).finish(1, monday, ms(10, 4)).tasks.last().spent)
    @Test fun learnsHowFarOffYouAre() {
        val t = (1L..5L).map { Task(it, "t", done = monday, guess = 10, spent = 20 * 60_000L) }; assertEquals(2.0, Data(t).factor()!!, .001); assertNull(Data(t.drop(1)).factor())
    }
    @Test fun tomorrowOffersWhatIsOpen() {
        val d = Data(listOf(Task(1, "later"), Task(2, "tonight", day = monday, time = 22 * 60), Task(3, "today", day = monday), Task(4, "next", day = monday + 1)))
        assertEquals(listOf(3L, 1L), d.forTomorrow(monday, 20 * 60).map { it.id })
    }
    @Test fun aPlannedTimeRingsThatDay() {
        val d = Data(partsOn = false, wind = -1).add(listOf(Task(0, "Return the rental", day = monday + 1, time = 10 * 60)), at(8))
        assertEquals(ms(10, 0, monday + 1), d.nextAlarm(at(12))); assertTrue(d.nudge(at(10)).second.isEmpty())
        assertEquals(listOf(1L), d.now(monday + 1, 9 * 60).map { it.id }); assertEquals(1, d.nudge(at(10, 0, monday + 1)).second.size)
    }
    @Test fun aTimeThatIsOverWaitsALittle() {
        fun quiet(day: Long, time: Int) = Data().add(listOf(Task(0, "x", day = day, time = time)), at(12)).tasks.single().quiet
        assertEquals(ms(12, 15), quiet(monday, 10 * 60)); assertEquals(0L, quiet(monday, 13 * 60)); assertEquals(0L, quiet(monday + 1, 10 * 60)); assertEquals(0L, quiet(monday, -1))
    }
    @Test fun aHeadsUpComesOnceAndThenItIsTimeToGo() {
        val t = Task(1, "Rental", day = monday, time = 10 * 60, travel = 30, before = 60); val d = one(t); assertEquals(ms(8, 30), d.nextAlarm(at(8)))
        val (e, say) = d.nudge(at(8, 30)); assertEquals(listOf<Nudge>(Nudge.Soon(t, 60)), say); assertTrue(e.nudge(at(8, 31)).second.isEmpty())
        assertEquals(ms(9, 30), e.nextAlarm(at(8, 31))); assertTrue(e.nudge(at(9, 30)).second.single() is Nudge.One)
        // The phone was off: late is fine, but not once it is time to go.
        assertEquals(listOf<Nudge>(Nudge.Soon(t, 15)), d.nudge(at(9, 15)).second); assertTrue(d.nudge(at(9, 45)).second.single() is Nudge.One)
    }
    @Test fun aHeadsUpCanComeTheDayBefore() {
        val d = one(Task(1, "Rental", day = monday + 1, time = 10 * 60, before = 1440)); assertEquals(ms(10), d.nextAlarm(at(8)))
        val (e, say) = d.nudge(at(10)); assertTrue(say.single() is Nudge.Soon); assertEquals(ms(10, 0, monday + 1), e.nextAlarm(at(10)))
        assertEquals(listOf(1L), d.today(monday + 1).map { it.id })
    }
    @Test fun aHeadsUpFollowsWhatYouChange() {
        val d = one(Task(1, "Rental", day = monday, time = 10 * 60)).plan(1, at(9, 30)) { it.copy(before = 60) }
        assertTrue(d.nudge(at(9, 30)).second.isEmpty()); assertEquals(ms(10), d.nextAlarm(at(9, 30)))
        assertEquals(ms(11), d.plan(1, at(9, 30)) { it.copy(time = 12 * 60) }.nextAlarm(at(9, 30)))
        val again = one(Task(1, "x", day = monday, time = 10 * 60, before = 60, days = EVERY_DAY)).nudge(at(9)).first.finish(1, monday); assertEquals(ms(9, 0, monday + 1), again.nextAlarm(at(9, 1)))
    }
    @Test fun theCalendarShowsRepeatsToCome() {
        val d = Data(listOf(Task(1, "Bins", day = monday, days = 1), Task(2, "Pill", day = monday, days = EVERY_DAY), Task(3, "Rental", day = monday + 2)))
        assertEquals(listOf(1L, 2L), d.repeatsOn(monday + 7).map { it.id }); assertTrue(d.repeatsOn(monday).isEmpty())
        assertEquals(listOf(monday, monday + 2, monday + 7), (monday..monday + 7).filter { d.marks(it) })
    }
    @Test fun nothingToDoNeverWakesThePhone() = assertNull(Data().nextAlarm(at(8)))
    @Test fun timerEnds() {
        val d = one(pill.copy(time = -1)).copy(timer = Timer(1, ms(10), 5)); assertEquals(ms(10), d.nextAlarm(at(9, 55)))
        val (e, say) = d.nudge(at(10)); assertTrue(say.single() is Nudge.Time); assertNull(e.timer)
    }
    @Test fun nowShowsOnlyThisPartAndEarlier() {
        val d = Data(listOf(Task(1, "e", day = monday, part = Part.EVENING), Task(2, "m", day = monday, part = Part.MORNING), Task(3, "a", day = monday, part = Part.AFTERNOON), Task(4, "t", day = monday, time = 13 * 60)))
        assertEquals(listOf(4L, 3L, 2L), d.now(monday, 14 * 60).map { it.id }); assertEquals(listOf(1L), d.laterToday(monday, 14 * 60).map { it.id })
    }
    @Test fun theFileKeepsEverything() {
        val d = Data(listOf(pill.copy(easy = true, guess = 5, spent = 6, before = 7, travel = 8, told = 9, steps = listOf(Step("a", true)), days = 3, quiet = 5, next = 2), Task(2, "å", done = monday)), listOf(Recipe("r", listOf("x", "y"))), 9, false, listOf(1, 2, 3), 4, 30, Timer(1, 7, 5), true, Work(1, 2, 3), 5, 6, 7, mapOf(8L to 9), 10)
        assertEquals(d, read(d.write())); assertEquals(Data(), read("""{"app":"klar","last":0,"starts":[540,780,1080],"tasks":[],"recipes":[]}"""))
    }

    private val four = listOf(480, 720, 960, 1200)
    private fun daily() = Data(partsOn = false, wind = -1)
        .schedule(Task(0, "Pill"), four, EVERY_DAY, monday, at(7))

    @Test fun fourIndependentRemindersRepeatAndSurviveBackup() {
        var d = daily()
        assertEquals(d, read(d.write()))
        for (time in four) {
            assertEquals(ms(time / 60), d.nextAlarm(at(time / 60)))
            val (next, notes) = d.nudge(at(time / 60))
            val task = (notes.single() as Nudge.One).task
            assertEquals(time, task.time)
            d = next.finish(task.id, monday)
        }
        assertEquals(4, d.tasks.count { it.done == monday })
        assertEquals(four, d.today(monday + 1).map { it.time })
        assertEquals(listOf(480), d.reopen(1).today(monday).map { it.time })
        assertEquals(four.drop(1), d.reopen(1).today(monday + 1).map { it.time })
    }

    @Test fun snoozingOrSkippingOnlyAffectsOneTime() {
        val d = daily().snooze(1, ms(12, 15))
        assertEquals(ms(12), d.nextAlarm(at(10)))
        assertEquals(720, (d.nudge(at(12)).second.single() as Nudge.One).task.time)
        assertEquals(four.drop(1), d.notToday(1, monday).today(monday).map { it.time })
    }

    @Test fun changingTimesKeepsProgressAndSnoozes() {
        val d = daily().finish(1, monday).snooze(2, ms(12, 30))
        val changed = d.schedule(d.task(2)!!, listOf(480, 720, 990), EVERY_DAY, monday, at(10))
        assertEquals(d.task(2), changed.task(2))
        assertEquals(listOf(720, 990), changed.today(monday).map { it.time })
        assertEquals(listOf(480), changed.today(monday + 1).map { it.time })
        assertEquals(3, changed.scheduleOf(changed.task(2)!!).size)
    }

    @Test fun pastTimesStartOnTheNextSelectedDay() {
        val d = one(pill).schedule(pill, four, 1, monday, at(13))
        assertEquals(four.takeLast(2), d.today(monday).map { it.time })
        assertEquals(four.take(2), d.today(monday + 7).map { it.time })
        assertEquals(4, d.last)
    }

    @Test fun unansweredLastReminderStillSchedulesTomorrow() {
        val d = daily().nudge(at(23, 55)).first
        assertEquals(ms(8, day = monday + 1), d.nextAlarm(at(23, 56)))
        assertEquals(480, (d.nudge(at(8, day = monday + 1)).second.single() as Nudge.One).task.time)
    }
}
