package app.privatediary.data.backup

import app.privatediary.shared.attachment.AttachmentCipher
import app.privatediary.shared.crypto.SecretStreamState
import app.privatediary.shared.crypto.SodiumPrimitives
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test

/**
 * SPEC 3.4 (review phase-3a #5, N1, N3). Nothing is really encrypted here (no libsodium in these tests;
 * AttachmentCipher is tested in shared): only when the file reaches the disk, and how a lost file is told from a read
 * error.
 */
class AttachmentFilesTest {
    private val dir: File = Files.createTempDirectory("att").toFile()

    /** The two calls `encrypt` makes; anything else fails. */
    private val noCrypto = Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(SodiumPrimitives::class.java),
    ) { _, method, args ->
        when (method.name) {
            "secretStreamInitPush" -> object : SecretStreamState { override fun close() = Unit }
            "secretStreamPush" -> (args[1] as ByteArray) + ByteArray(17)
            else -> error("not expected: ${method.name}")
        }
    } as SodiumPrimitives

    private val syncedSizes = mutableListOf<Long>()
    private var syncError: IOException? = null
    private val files = AttachmentFiles(dir, AttachmentCipher(noCrypto), { ByteArray(it) }, { "photo" }) {
        syncError?.let { e -> throw e }
        syncedSizes += dir.listFiles().orEmpty().single().length()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `a photo is on the disk before write returns`() {
        val stored = files.write("p1", ByteArray(100))
        assertEquals(listOf(File(dir, stored.fileName + ".bin").length()), syncedSizes)
        assertTrue(syncedSizes.single() > 100)
    }

    @Test
    fun `a photo that cannot be forced to the disk leaves no file`() {
        syncError = IOException("test")
        assertFailsWith<IOException> { files.write("p1", ByteArray(100)) }
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test
    fun `a missing file, a file too large and an unknown name are lost for good`() {
        assertFailsWith<AttachmentLostException> { files.read("missing", "p1", ByteArray(32)) }
        assertFailsWith<AttachmentLostException> { files.read("../keyfile", "p1", ByteArray(32)) }
        java.io.RandomAccessFile(File(dir, "big.bin"), "rw").use { it.setLength(AttachmentCipher.maxFileBytes() + 1L) }
        assertFailsWith<AttachmentLostException> { files.read("big", "p1", ByteArray(32)) }
    }
}
