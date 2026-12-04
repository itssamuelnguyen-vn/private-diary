package app.privatediary.desktop

import app.privatediary.desktop.outbox.OutboxExporter
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.PlaintextScan
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.outbox.imageBytes
import app.privatediary.desktop.security.AutoLock
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.SessionState
import app.privatediary.desktop.security.SystemEvent
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.shared.transfer.PackageSink
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively
import kotlin.io.path.inputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The whole desktop core on a real data directory: setup, writing, images, Ready, export, auto-lock, unlock,
 * password change and "mark as sent". After every step the data directory holds no diary text, tag, image byte,
 * device name or password in clear (SPEC 5.3, 9.2, T7), and the package reads back through the 5a reader.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopEndToEndTest {
    private val temp: Path = tempDir()

    @AfterTest
    fun cleanUp() {
        temp.deleteRecursively()
    }

    @Test
    fun `a full desktop session leaves no plaintext on disk and a package the phone reads`() {
        val title = "E2E-TIÊU-ĐỀ-a81f"
        val body = "E2E-NỘI-DUNG-6d0c nhật ký viết trên laptop"
        val tag = "E2E-THẺ-29b7"
        val deviceName = "E2E-MÁY-f3e5"
        val pw = randomPasswordText()
        val newPw = randomPasswordText()
        val transferPw = randomPasswordText()
        val image = imageBytes(90_000)
        val markers = listOf(title, body, tag, deviceName, pw, newPw, transferPw)
        val raw = listOf(image.copyOfRange(10, 42), image.copyOfRange(80_000, 80_032))

        val dataDir = DataDirectory.locate(mapOf("LOCALAPPDATA" to temp.resolve("Local").toString()))
        val exportDir = Files.createDirectories(temp.resolve("Downloads"))
        val target = exportDir.resolve("PrivateDiary-e2e.pdpkg")
        val scan = { step: String -> PlaintextScan.assertClean(temp, markers, raw, step) }
        val clock = FakeClock()
        val session = DesktopSession(cleanupExecutor = Executor { it.run() })
        val autoLock = AutoLock(session, clock)
        val exporter = OutboxExporter(sodium = sodium)

        dataDir.acquireInstanceLock().use { instanceLock ->
            val vault = DesktopVault(instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = sodium))
            assertEquals(DesktopVault.StartupState.NeedsSetup, vault.startupState())
            vault.setup(pw, deviceName)
            scan("setup")
            val id = session.withOutbox { it.newDraft(content(title = title, body = body, tags = listOf(tag))).itemId }
            scan("new draft")
            session.withOutbox {
                it.save(id, content(title = "$title!", body = "$body!", tags = listOf(tag)))
                it.addAttachment(id, image, "image/jpeg", 1024, 768)
                it.markReady(id)
            }
            scan("save, image, ready")
            val receipt = session.withOutbox { exporter.exportWithPassword(it, target, transferPw, TEST_KDF) }
            scan("export")

            clock.advance(AutoLock.DEFAULT_IDLE_TIMEOUT_MS)
            autoLock.tick()
            assertEquals(SessionState.LOCKED, session.state.value)
            scan("idle lock")
            assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.unlock(newPw))
            assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
            assertEquals(DesktopVault.ChangeResult.Changed, vault.changePassword(pw, newPw))
            scan("unlock and change password")
            autoLock.onSystemEvent(SystemEvent.SESSION_LOCKED)
            assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(newPw))

            val sink = readPackage(target, transferPw)
            assertEquals(listOf(id), sink.items.map { it.itemId })
            assertEquals("$title!", sink.items.single().title)
            assertEquals(listOf(tag), sink.items.single().tags)
            assertEquals(image.toList(), sink.attachments.values.single().toList())

            session.withOutbox {
                val confirmation = exporter.prepareMarkSent(it, receipt)
                assertEquals(1, exporter.confirmMarkSent(it, confirmation))
                assertEquals(0, it.list().size)
            }
            scan("mark as sent")
            autoLock.onSystemEvent(SystemEvent.SUSPEND)
            scan("sleep lock")
        }
    }

    private class Sink : PackageSink {
        val items = mutableListOf<OutboxItem>()
        val attachments = mutableMapOf<String, ByteArray>()

        override fun begin(manifest: PackageManifest) = Unit

        override fun item(item: OutboxItem) {
            items += item
        }

        override fun attachment(info: PackageAttachmentInfo, data: InputStream) {
            attachments[info.id] = data.readBytes()
        }

        override fun commit() = Unit

        override fun abort() = Unit
    }

    private fun readPackage(file: Path, transferPw: String): Sink {
        val reader = PackageReader(sodium)
        val sink = Sink()
        password(transferPw).use { p ->
            val verified = file.inputStream().buffered().use { reader.verify(it, PackageSecret.TransferPassword(p)) }
            verified.use { v -> file.inputStream().buffered().use { reader.read(it, v.key, sink) } }
        }
        return sink
    }
}
