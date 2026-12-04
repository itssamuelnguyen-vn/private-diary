package app.privatediary.desktop.outbox

import app.privatediary.desktop.tempDir
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SPEC 5.3: the process may die at any file-system step of any outbox operation (above all while `index.bin` is
 * written); the next run must still open every draft that was saved before, and see each changed draft either as it
 * was or as it became, never damaged.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class OutboxCrashTest {
    private val root: Path = tempDir()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** Ids of two drafts made before the operation: [a] (with one attachment) and [b]. */
    private class Before(val a: String, val b: String, val att: String, val attData: ByteArray)

    private fun prepare(store: OutboxStore): Before {
        val a = store.newDraft(content(title = "A1")).itemId
        val data = imageBytes()
        val att = store.addAttachment(a, data, "image/jpeg", 4, 3).id
        val b = store.newDraft(content(title = "B1")).itemId
        store.markReady(b)
        return Before(a, b, att, data)
    }

    /**
     * Runs [operation] with a crash at step 1, 2, … of its file-system calls until it completes. After each crash a
     * new "process" opens the outbox and runs [check]; no `.tmp` file survives that open. Right after each crash,
     * before that open, the directory (half-written `.tmp` files included) holds no draft text, image bytes, DEK or
     * draft key in clear.
     */
    private fun crashEverywhere(operation: (OutboxStore, Before) -> Unit, check: (OutboxStore, Before) -> Unit) {
        var step = 1
        while (true) {
            val dir = root.resolve("run$step").resolve("outbox")
            val dek = newDek()
            val before = OutboxStore.initialize(dir, dek, "PC", options()).use(::prepare)
            val faulty = FaultyFileOps(step)
            val store = OutboxStore.open(dir, dek, options(files = faulty))
            faulty.armed = true
            val crashed = try {
                operation(store, before)
                false
            } catch (expected: SimulatedCrash) {
                true
            }
            val secrets = listOf(dek, before.attData.copyOfRange(100, 132)) + store.keyMaterial().map { it.copyOf() }
            PlaintextScan.assertClean(dir, listOf(content().body), secrets, "crash at step $step")
            // The crashed process never closes anything; the next run opens the directory as it is.
            OutboxStore.open(dir, dek, options()).use { reopened ->
                assertTrue(reopened.list().none { it.damaged }, "damaged draft after a crash at step $step")
                check(reopened, before)
            }
            assertFalse(outboxFiles(dir).any { it.endsWith(".tmp") }, "tmp left after step $step")
            if (!crashed) break
            step++
            check(step < MAX_STEPS) { "operation never completed" }
        }
        assertTrue(step > 1, "no crash point was exercised")
    }

    private fun assertBIntact(store: OutboxStore, before: Before) {
        val b = store.load(before.b)
        assertEquals("B1", b.content.title)
        assertEquals(DraftState.READY, b.state)
    }

    private fun assertAIntact(store: OutboxStore, before: Before) {
        assertEquals("A1", store.load(before.a).content.title)
        assertContentEquals(before.attData, store.readAttachment(before.a, before.att))
    }

    @Test
    fun `a crash while a new draft is created loses no earlier draft`() = crashEverywhere(
        operation = { store, _ -> store.newDraft(content(title = "C1")) },
        check = { store, before ->
            assertAIntact(store, before)
            assertBIntact(store, before)
            val others = store.list().map { it.itemId } - setOf(before.a, before.b)
            assertTrue(others.size <= 1)
            others.forEach { assertEquals("C1", store.load(it).content.title) }
        },
    )

    @Test
    fun `a crash while a draft is saved keeps the old or the new text`() = crashEverywhere(
        operation = { store, before -> store.save(before.a, content(title = "A2")) },
        check = { store, before ->
            assertTrue(store.load(before.a).content.title in setOf("A1", "A2"))
            assertContentEquals(before.attData, store.readAttachment(before.a, before.att))
            assertBIntact(store, before)
        },
    )

    @Test
    fun `a crash while the index is rewritten for a state change loses nothing`() = crashEverywhere(
        operation = { store, before -> store.markReady(before.a) },
        check = { store, before ->
            assertAIntact(store, before)
            assertBIntact(store, before)
        },
    )

    @Test
    fun `a crash while a draft is discarded leaves it whole or gone and keeps the others`() = crashEverywhere(
        operation = { store, before -> store.discard(before.a) },
        check = { store, before ->
            assertBIntact(store, before)
            if (store.list().any { it.itemId == before.a }) {
                assertAIntact(store, before)
            } else {
                assertTrue(outboxFiles(store.directory).none { it.startsWith(before.a) })
            }
        },
    )

    @Test
    fun `a crash while an attachment is added keeps the draft readable`() = crashEverywhere(
        operation = { store, before -> store.addAttachment(before.a, imageBytes(), "image/webp", null, null) },
        check = { store, before ->
            val a = store.load(before.a)
            assertEquals("A1", a.content.title)
            assertTrue(a.attachments.size in 1..2)
            a.attachments.forEach { store.readAttachment(before.a, it.id) }
            assertEquals(a.attachments.size + 1, outboxFiles(store.directory).count { it.startsWith(before.a) })
            assertBIntact(store, before)
        },
    )

    @Test
    fun `a crash while an attachment is removed keeps the draft readable`() = crashEverywhere(
        operation = { store, before -> store.removeAttachment(before.a, before.att) },
        check = { store, before ->
            val a = store.load(before.a)
            a.attachments.forEach { store.readAttachment(before.a, it.id) }
            assertBIntact(store, before)
        },
    )

    @Test
    fun `a crash while the device is renamed keeps every draft`() = crashEverywhere(
        operation = { store, _ -> store.renameDevice("Máy mới") },
        check = { store, before ->
            assertTrue(store.identity.name in setOf("PC", "Máy mới"))
            assertAIntact(store, before)
            assertBIntact(store, before)
        },
    )

    private companion object {
        const val MAX_STEPS = 50
    }
}
