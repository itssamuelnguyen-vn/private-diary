package app.privatediary.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** SPEC 4.4: save 2 s after the last keystroke, and at once when the app goes to the background or locks. */
@OptIn(ExperimentalCoroutinesApi::class)
class AutosaverTest {
    private val saved = mutableListOf<String>()

    @Test
    fun savesTwoSecondsAfterTheLastEditOnly() = runTest {
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) { saved += it }
        saver.edit("a")
        advanceTimeBy(1_500)
        saver.edit("ab")
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(emptyList(), saved, "debounced: 1.5 s after the last edit")
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("ab"), saved)
    }

    @Test
    fun flushSavesThePendingTextAtOnceAndOnlyOnce() = runTest {
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) { saved += it }
        saver.edit("typed just before the lock")
        saver.flush()
        assertEquals(listOf("typed just before the lock"), saved)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, saved.size, "the debounced save does not run again")
        saver.flush()
        assertEquals(1, saved.size, "nothing pending")
    }

    @Test
    fun registryFlushesEveryOpenEditor() = runTest {
        val registry = AutosaveRegistry()
        val a = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) { saved += "A:$it" }
        val b = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) { saved += "B:$it" }
        registry.register(a)
        registry.register(b)
        a.edit("1")
        b.edit("2")
        registry.flushAll()
        assertEquals(setOf("A:1", "B:2"), saved.toSet())
        registry.release(a)
        registry.flushAll()
        assertEquals(2, saved.size, "nothing was pending in the editor that closed")
    }

    @Test
    fun typingWithoutAPauseIsSavedAtLeastEveryTenSeconds() = runTest {
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) { saved += it }
        val times = mutableListOf<Int>()
        repeat(70) { i -> // 35 seconds, a key every half second: the 2 s pause never comes
            val before = saved.size
            saver.edit("text $i")
            advanceTimeBy(500)
            runCurrent()
            if (saved.size > before) times += i
        }
        assertEquals(3, saved.size, "saved at keys $times")
        advanceTimeBy(2_100)
        runCurrent()
        assertEquals("text 69", saved.last())
    }

    @Test
    fun aFailedAutosaveIsToldAndTriedAgainWithoutAnotherKey() = runTest {
        var fail = true
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) {
            if (fail) error("disk full")
            saved += it
        }
        saver.edit("keep me")
        advanceTimeBy(2_100)
        runCurrent()
        assertTrue(saver.failed.value, "a failed save is not told (or crashed the editor)")
        fail = false
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(listOf("keep me"), saved)
        assertFalse(saver.failed.value)
    }

    @Test
    fun workOfAClosedEditorIsKeptUntilItIsSavedAndThenDropped() = runTest {
        var fail = true
        val registry = AutosaveRegistry()
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) {
            if (fail) error("disk full")
            saved += it
        }
        registry.register(saver)
        saver.edit("typed last")
        registry.release(saver)
        registry.flushAll()
        assertEquals(listOf<UnsavedWork>(saver), registry.waiting)
        fail = false
        registry.flushAll()
        assertEquals(listOf("typed last"), saved)
        assertEquals(emptyList(), registry.waiting)
        assertNull(saver.unsaved, "the text stays in RAM after it was saved")
    }

    @Test
    fun aFailedSaveKeepsTheTextPending() = runTest {
        var fail = true
        val saver = Autosaver<String>(backgroundScope, StandardTestDispatcher(testScheduler)) {
            if (fail) error("disk full")
            saved += it
        }
        saver.edit("keep me")
        assertTrue(runCatching { saver.flush() }.isFailure)
        fail = false
        saver.flush()
        assertEquals(listOf("keep me"), saved)
    }
}
