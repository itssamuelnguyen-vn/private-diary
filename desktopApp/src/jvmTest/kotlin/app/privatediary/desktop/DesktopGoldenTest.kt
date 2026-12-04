package app.privatediary.desktop

import app.privatediary.desktop.outbox.DraftContent
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.security.DesktopKeyfileCodec
import app.privatediary.desktop.security.DesktopKeys
import app.privatediary.shared.crypto.Sha256
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.copyToRecursively
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * Golden files of the desktop formats v1 (CONVENTION 2.5, 3.6): `desktop_keyfile.json`, `outbox/index.bin`, a draft
 * `<item_id>.bin` and its attachment `<item_id>.<att_id>.bin`. Every later version of the app must still open them.
 *
 * Regenerate only on purpose, never over existing files:
 * `gradlew :desktopApp:jvmTest -PregenerateDesktopGolden --tests *DesktopGoldenTest*`
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopGoldenTest {
    private val work: Path = tempDir()

    @AfterTest
    fun cleanUp() {
        work.deleteRecursively()
    }

    private val goldenContent = DraftContent(
        entryDate = "2026-12-04", tzOffsetMin = 420, title = "Golden: Đà Lạt", body = "Dòng *một*\nDòng hai",
        mood = 5, isFavorite = true, tags = listOf("du lịch", "Đà Lạt"),
    )

    /** Fixed bytes: JPEG magic, then a repeating pattern. */
    private val goldenImage: ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(70_000) { (it % 251).toByte() }

    private fun fixedIds(): () -> String {
        val ids = ArrayDeque(listOf(DEVICE_ID, ITEM_ID, ATTACHMENT_ID))
        return { ids.removeFirst() }
    }

    private fun goldenOptions() =
        OutboxOptions(sodium = sodium, nowMillis = FakeWallClock(CREATED_AT), newId = fixedIds())

    @Test
    fun `format version 1 stays readable`() {
        val regenerated = System.getProperty("desktop.golden.dir")?.let { Path.of(it).resolve(GOLDEN_DIR) }
        regenerated?.let(::generate)
        val source = regenerated
            ?: Path.of(checkNotNull(javaClass.getResource("/fixtures/$GOLDEN_DIR/$KEYFILE")).toURI()).parent
        source.copyToRecursively(work.resolve("d"), followLinks = false)
        val dir = work.resolve("d")

        val keyfile = DesktopKeyfileCodec.decode(dir.resolve(KEYFILE).readBytes())
        assertEquals(TEST_KDF, keyfile.kdf)
        val dek = password(PASSWORD).use { DesktopKeys(sodium, TEST_KDF).unlock(keyfile, it) }
        OutboxStore.open(dir.resolve("outbox"), dek, OutboxOptions(sodium = sodium)).use { store ->
            assertEquals(DEVICE_ID, store.identity.deviceId)
            assertEquals(DEVICE_NAME, store.identity.name)
            val draft = store.load(ITEM_ID)
            assertEquals(DraftState.READY, draft.state)
            assertEquals(goldenContent, draft.content)
            assertEquals(CREATED_AT, draft.createdAt)
            val att = draft.attachments.single()
            assertEquals(ATTACHMENT_ID, att.id)
            assertEquals("image/jpeg", att.mime)
            assertEquals(Pair(640, 480), att.width to att.height)
            val bytes = store.readAttachment(ITEM_ID, ATTACHMENT_ID)
            assertContentEquals(goldenImage, bytes)
            assertEquals(att.sha256, Sha256(sodium).hash(bytes).joinToString("") { "%02x".format(it) })
        }
    }

    /** Writes a fresh golden set into [target]; refuses if it exists (golden files are immutable). */
    private fun generate(target: Path) {
        check(!target.exists()) { "Golden files exist already; they must never be overwritten" }
        val tmp = work.resolve("gen")
        val created = password(PASSWORD).use { DesktopKeys(sodium, TEST_KDF).create(it) }
        Files.createDirectories(tmp)
        Files.write(tmp.resolve(KEYFILE), DesktopKeyfileCodec.encode(created.keyfile), StandardOpenOption.CREATE_NEW)
        OutboxStore.initialize(tmp.resolve("outbox"), created.dek, DEVICE_NAME, goldenOptions()).use { store ->
            val id = store.newDraft(goldenContent).itemId
            store.addAttachment(id, goldenImage, "image/jpeg", 640, 480)
            store.markReady(id)
        }
        Files.createDirectories(target.parent)
        tmp.copyToRecursively(target, followLinks = false, overwrite = false)
    }

    private companion object {
        const val GOLDEN_DIR = "desktop-v1"
        const val KEYFILE = "desktop_keyfile.json"

        // TEST FIXTURE ONLY — not a real secret
        const val PASSWORD = "golden desktop password v1 Đà Lạt"
        const val DEVICE_NAME = "Golden PC"
        const val DEVICE_ID = "01900000-0000-7000-8000-000000000003"
        const val ITEM_ID = "01900000-0000-7000-8000-000000000001"
        const val ATTACHMENT_ID = "01900000-0000-7000-8000-000000000002"
        const val CREATED_AT = 1_800_000_000_000L
    }
}
