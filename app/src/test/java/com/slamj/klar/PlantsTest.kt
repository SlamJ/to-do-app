package com.slamj.klar

import org.junit.Assert.*
import org.junit.Test

class PlantsTest {
    private val today = 20_900L
    private fun job(due: Long?, done: Long? = null, key: String = "1:2") = PlantJob(key, "Water Monty", due, done)
    private fun Data.open() = tasks.filter { it.open }
    private val fresh = Data().plants(listOf(job(today)), today)

    @Test fun aJobBecomesOneTaskOnItsDay() {
        val t = fresh.tasks.single()
        assertEquals("Water Monty" to today, t.title to t.day); assertEquals("1:2", t.plant)
        assertEquals(fresh, fresh.plants(listOf(job(today)), today))
    }
    @Test fun overdueStaysOnTodayWithoutAsking() {
        val d = fresh.plants(listOf(job(today)), today + 3)
        assertEquals(today + 3, d.open().single().day); assertTrue(d.left(today + 3).isEmpty())
    }
    @Test fun aDayYouMovedItToStays() {
        val d = fresh.notToday(1, today).plants(listOf(job(today)), today)
        assertEquals(today + 1, d.open().single().day)
    }
    @Test fun tickingHereSaysDoneAndTheNextOneAppears() {
        val ticked = fresh.finish(1, today)
        assertEquals(listOf("done" to "1:2"), reports(fresh, ticked))
        val d = ticked.plants(listOf(job(today + 8, today)), today)
        assertEquals(today + 8, d.open().single().day); assertEquals(today, d.task(1)!!.done)
    }
    @Test fun aTickStaysWhenTheNextRoundFallsOnTheSameDay() {
        val d = Data().plants(listOf(job(today + 14)), today).finish(1, today).plants(listOf(job(today + 14, today)), today)
        assertEquals(today, d.task(1)!!.done); assertEquals(today + 14, d.open().single().day)
        assertEquals(d, d.plants(listOf(job(today + 14, today)), today))
    }
    @Test fun aTimeYouGaveStays() {
        val timed = fresh.edit(1) { it.copy(time = 600) }.finish(1, today)
        assertEquals(600, timed.plants(listOf(job(today + 8, today)), today).open().single().time)
    }
    @Test fun doneInSpiraStopsTheTimer() {
        val d = fresh.start(1, 5, 0).plants(listOf(job(today + 8, today)), today)
        assertNull(d.timer); assertNull(d.work)
    }
    @Test fun takingTheTickBackRemovesTheNextOne() {
        val d = fresh.finish(1, today).plants(listOf(job(today + 8, today)), today)
        val back = d.reopen(1)
        assertEquals(listOf("undo" to "1:2"), reports(d, back))
        assertEquals(listOf(1L), back.plants(listOf(job(today)), today).open().map { it.id })
    }
    @Test fun takenBackInSpira() {
        val d = fresh.finish(1, today).plants(listOf(job(today + 8, today)), today).plants(listOf(job(today)), today)
        assertEquals(listOf(1L), d.tasks.map { it.id }); assertTrue(d.tasks.single().open)
    }
    @Test fun doneInSpiraTicksItHere() {
        val d = fresh.plants(listOf(job(today + 8, today)), today)
        assertEquals(today, d.task(1)!!.done); assertEquals(today + 8, d.open().single().day)
    }
    @Test fun stillWetInSpiraJustMovesIt() {
        val d = fresh.plants(listOf(job(today + 2)), today)
        assertEquals(today + 2, d.tasks.single().day)
    }
    @Test fun farAheadIsNotShownYet() {
        assertTrue(Data().plants(listOf(job(today + 60)), today).tasks.isEmpty())
        val d = fresh.plants(listOf(job(today + 60, today)), today)
        assertEquals(today, d.tasks.single().done)
    }
    @Test fun aDoneOneOffAndAGonePlant() {
        assertEquals(today, fresh.plants(listOf(job(null, today)), today).tasks.single().done)
        assertTrue(fresh.plants(emptyList(), today).tasks.isEmpty())
        assertTrue(reports(fresh, fresh).isEmpty())
    }
    @Test fun lettingGoSkipsAndPuttingBackUndoes() {
        val gone = fresh.letGo(1, today)
        assertEquals(listOf("skip" to "1:2"), reports(fresh, gone))
        assertEquals(listOf("undo" to "1:2"), reports(gone, gone.putBack(fresh.tasks.single())))
    }
    @Test fun otherTasksSayNothingAndStay() {
        val d = fresh.add("Milk", null)
        assertTrue(reports(d, d.finish(2, today)).isEmpty())
        assertEquals("Milk", d.plants(emptyList(), today).tasks.single().title)
        assertEquals(d, read(d.write()))
    }
}
