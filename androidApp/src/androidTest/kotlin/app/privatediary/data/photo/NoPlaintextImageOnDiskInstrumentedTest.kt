package app.privatediary.data.photo

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.EntryRepository
import app.privatediary.data.PhotoRepository
import app.privatediary.data.Uuid7
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.installDataLayer
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.NormalizedPhoto
import app.privatediary.domain.PhotoCodec
import app.privatediary.domain.PhotoSource
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CLAUDE.md, SPEC 3.4, 9.1 (phase 3a) on the phone: after adding photos to an entry and showing them, no file of
 * the app holds a plaintext image. Every file under cacheDir, codeCacheDir, filesDir, noBackupFilesDir, the
 * databases folder and the external cache is read: none starts like a JPEG, WebP or PNG, and none contains a piece
 * of any re-encoded photo.
 */
@RunWith(AndroidJUnit4::class)
class NoPlaintextImageOnDiskInstrumentedTest {
    private val context = TestApp.context
    private val fileName = "test-photos-" + Uuid7.generate() + ".db"
    private val attDir = File(context.noBackupFilesDir, "test-att-" + Uuid7.generate())
    private val dek = Sodium.primitives.randomBytes(32)
    private val outputs = mutableListOf<ByteArray>()
    private lateinit var session: SessionManager
    private lateinit var holder: DatabaseHolder

    @Before
    fun setUp() {
        session = SessionManager()
        holder = DatabaseHolder(context, session, fileName = fileName, attachmentsDir = attDir)
        installDataLayer(session, AutosaveRegistry(), holder)
        check(session.open(dek.copyOf(), session.lockGeneration()))
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        session.awaitCleanup(5_000)
        context.deleteDatabase(fileName)
        attDir.deleteRecursively()
    }

    @Test
    fun noPlaintextImageIsLeftOnDiskAfterAddingAndShowingPhotos() = runBlocking<Unit> {
        val pictures = mapOf(
            "content://test/1" to TestImages.jpegWithExif(3000, 1000),
            "content://test/2" to TestImages.pngWithTransparency(800, 600),
            "content://test/3" to TestImages.opaquePng(640, 480),
        )
        val source = PhotoSource { uri, _, check ->
            check()
            checkNotNull(pictures[uri]).copyOf()
        }
        val real = AndroidPhotoCodec()
        // Keeps a copy of every re-encoded photo, to look for it on disk afterwards.
        val recording = PhotoCodec { input ->
            real.normalize(input).also { outputs += it.bytes.copyOf() }
        }
        val store = PhotoRepository(holder)
        val files = AttachmentFiles(attDir)
        val sha256 = Sha256()
        val add = AddPhotos(
            session, store, files, recording, source,
            sha256Hex = { b -> sha256.hash(b).joinToString("") { "%02x".format(it) } },
            newId = { Uuid7.generate() },
            clock = System::currentTimeMillis,
            io = Dispatchers.IO,
        )
        val entry = EntryRepository(holder).create(title = "Ảnh", body = "")
        val result = add.add(entry.id, pictures.keys.toList())
        assertEquals(AddPhotos.Result.Done(added = 3, notImages = 0, tooLarge = 0, overLimit = 0), result)

        // Show them as the screens do: decrypted and decoded in RAM.
        val cache = PhotoCache<Bitmap>(session, 64L * 1024 * 1024, { it.allocationByteCount.toLong() }) { list ->
            list.forEach(Bitmap::drop)
        }
        val images = PhotoImages(store, files::read, real::decode, cache, Dispatchers.IO)
        for (photo in store.photos(entry.id)) assertIs<PhotoImage.Ready<Bitmap>>(images.load(photo.id, 2560))
        cache.clear()

        val found = appFiles().filter { looksPlain(it) }
        assertTrue(found.isEmpty(), "plaintext image files: ${found.map { it.name }}")
    }

    private fun appFiles(): List<File> = listOfNotNull(
        context.cacheDir, context.codeCacheDir, context.filesDir, context.noBackupFilesDir,
        context.getDatabasePath(fileName).parentFile, context.externalCacheDir,
    ).distinct().flatMap { dir -> dir.walkTopDown().filter { it.isFile }.toList() }

    private fun looksPlain(file: File): Boolean {
        if (file.length() > MAX_SCANNED) return false
        val bytes = file.readBytes()
        val jpeg = bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        val webp = bytes.size >= 12 && bytes.copyOfRange(0, 4).decodeToString() == "RIFF" &&
            bytes.copyOfRange(8, 12).decodeToString() == "WEBP"
        val png = bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes.copyOfRange(1, 4).decodeToString() == "PNG"
        val piece = outputs.any { out ->
            // The most varied piece: a run of one byte (a flat colour) is also in any empty database page.
            val start = (0..out.size - PIECE step PIECE).maxBy { i -> out.copyOfRange(i, i + PIECE).distinct().size }
            TestImages.contains(bytes, out.copyOfRange(start, start + PIECE))
        }
        return jpeg || webp || png || piece
    }

    private companion object {
        const val PIECE = 64
        const val MAX_SCANNED = 64L * 1024 * 1024
    }
}
