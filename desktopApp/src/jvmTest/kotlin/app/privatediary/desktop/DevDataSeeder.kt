package app.privatediary.desktop

import app.privatediary.desktop.outbox.DraftContent
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.LockReason
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.Executor
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Assume.assumeTrue

/**
 * Not a test: fills the data directory of the development build (`%LOCALAPPDATA%\PrivateDiary-dev`) with test drafts,
 * so a person (or a Claude advisor driving the machine with the owner's permission) can check the UI by eye
 * (7d-D part B). Runs only with `PD_SEED_DEV_DATA=1` and a test password in `PD_SEED_DEV_PASSWORD`; refuses a
 * directory that already holds files. Never touches `%LOCALAPPDATA%\PrivateDiary` (the installed app's data).
 * Test data only.
 */
class DevDataSeeder {
    @Test
    fun `seed the development data directory with test drafts`() {
        assumeTrue("set PD_SEED_DEV_DATA=1 to seed", System.getenv("PD_SEED_DEV_DATA") == "1")
        val password = checkNotNull(System.getenv("PD_SEED_DEV_PASSWORD")) { "PD_SEED_DEV_PASSWORD" }
        val dir = DataDirectory.locate(System.getenv(), development = true)
        check(dir.root.fileName.toString() == DataDirectory.DEV_APP_DIR_NAME) { "not the development directory" }
        check(!Files.exists(dir.root) || Files.list(dir.root).use { it.count() } == 0L) { "${dir.root} is not empty" }
        val session = DesktopSession(cleanupExecutor = Executor { it.run() })
        dir.acquireInstanceLock().use { lock ->
            val vault = DesktopVault(lock, session)
            vault.setup(password, "Laptop thử")
            session.withOutbox { outbox ->
                for ((i, d) in drafts.withIndex()) {
                    val id = outbox.newDraft(d).itemId
                    if (i < 2) {
                        val wide = photo(Color(40, 90, 160), "Ảnh thử ${i + 1}a")
                        val tall = photo(Color(200, 120, 40), "Ảnh thử ${i + 1}b")
                        outbox.addAttachment(id, wide, "image/jpeg", 1200, 800)
                        outbox.addAttachment(id, tall, "image/jpeg", 800, 1200)
                    }
                    if (i == 0 || i == 2) outbox.markReady(id)
                }
                assertEquals(drafts.size, outbox.list().size)
            }
            session.lock(LockReason.USER)
        }
    }

    private val drafts = listOf(
        draft("2026-12-15", "Bài thử: sáng ở Đà Lạt", DALAT, 4, "du lịch", "thử"),
        draft("2026-12-16", "Bài thử: ngày làm việc dài", "Họp ba cuộc liền. *Mệt* nhưng xong việc.", 2, "công việc"),
        draft("2026-12-17", "Bài thử: đọc sách", BOOK, 5, "sách", "thử"),
        draft("2026-11-28", "Bài thử: tháng trước", "Bài thử của tháng 11 để xem nhóm theo tháng.", null),
    )

    private companion object {
        val DALAT = """
            Trời **se lạnh**, uống cà phê bên hồ.

            - sương mù
            - thông
        """.trimIndent()
        val BOOK = """
            > Một câu trích dẫn thử.

            Đọc hết chương 3.
        """.trimIndent()
    }

    private fun draft(date: String, title: String, body: String, mood: Int?, vararg tags: String) = DraftContent(
        entryDate = date, tzOffsetMin = 420, title = title, body = body, mood = mood, isFavorite = mood == 5,
        tags = tags.toList(),
    )

    private fun photo(background: Color, label: String): ByteArray {
        val wide = label.endsWith("a")
        val image = BufferedImage(if (wide) 1200 else 800, if (wide) 800 else 1200, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = background
        g.fillRect(0, 0, image.width, image.height)
        g.color = Color.WHITE
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 72)
        g.drawString(label, 60, image.height / 2)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }
}
