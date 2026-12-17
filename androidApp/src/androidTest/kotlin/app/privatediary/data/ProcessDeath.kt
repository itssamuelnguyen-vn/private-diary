package app.privatediary.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidBackupEngine
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.backup.BackupSettingsSource
import app.privatediary.data.backup.RoomBackupSource
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BackupFolder
import app.privatediary.domain.DeleteResult
import app.privatediary.domain.StoreKeyfileGateway
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import org.junit.Assume.assumeTrue

/**
 * Process-death checks (owner, 2026-12-17): the app is killed half-way through a backup, a restore, adding a photo
 * or importing a package, then opened again. An instrumented test runs in the app's own process, so one test method
 * needs two `am instrument` calls, driven by `tool/process_death.ps1`:
 *
 * 1. `-e processDeath kill`: builds a test diary in its own files ([DB], [dir]), starts the operation and kills the
 *    process from inside it ([kill]: `am force-stop`, or `-e killWith signal` for SIGKILL, as the low-memory killer
 *    does). The call ends with "Process crashed": that is the expected outcome.
 * 2. `-e processDeath check`: opens the same diary again, as the app does after a restart, and checks what is left.
 *
 * Without the argument (CI, the usual connected run) every such test is skipped. Never touches the app's own diary.
 */
internal object ProcessDeath {
    const val DB = "test-death.db"
    private const val STAGE_ARG = "processDeath"
    private const val KILL_ARG = "killWith"
    private const val KILL = "kill"
    private const val CHECK = "check"
    private const val SIGNAL = "signal"
    private const val KILL_WAIT_MS = 30_000L

    val dir: File get() = File(TestApp.context.noBackupFilesDir, "test-death")
    val attDir: File get() = File(dir, "att")
    val docsDir: File get() = File(dir, "docs")
    private val stateFile: File get() = File(dir, "state.properties")

    /** The stage of this call; skips the test without the argument. */
    fun stage(): Boolean {
        val stage = InstrumentationRegistry.getArguments().getString(STAGE_ARG)
        assumeTrue("no processDeath argument (run by tool/process_death.ps1)", stage == KILL || stage == CHECK)
        return stage == KILL
    }

    /** A new, empty test area for the kill stage. */
    fun fresh() {
        clear()
        check(attDir.mkdirs() && docsDir.mkdirs())
    }

    fun clear() {
        dir.deleteRecursively()
        TestApp.context.deleteDatabase(DB)
    }

    // TEST FIXTURE ONLY: the random keys of the test diary, kept in the app's private test folder between the two
    // calls and deleted by the check stage. Never a real diary's.
    fun save(values: Map<String, String>) {
        val properties = Properties().apply { values.forEach { (k, v) -> setProperty(k, v) } }
        FileOutputStream(stateFile).use {
            properties.store(it, null)
            it.fd.sync()
        }
    }

    /** What the kill stage saved; fails when it never reached its kill point. */
    fun load(): Map<String, String> {
        check(stateFile.exists()) { "no kill stage before this check (run tool/process_death.ps1)" }
        return read().also { check(it["killed"] == "1") { "the kill stage did not reach its kill point" } }
    }

    private fun read(): Map<String, String> {
        if (!stateFile.exists()) return emptyMap()
        val properties = Properties().apply { FileInputStream(stateFile).use { load(it) } }
        return properties.stringPropertyNames().associateWith { properties.getProperty(it) }
    }

    /** Kills this process now: what a force stop or the low-memory killer does in the middle of the work. */
    fun kill(): Nothing {
        save(read() + ("killed" to "1"))
        if (InstrumentationRegistry.getArguments().getString(KILL_ARG) == SIGNAL) {
            Process.killProcess(Process.myPid())
        } else {
            // Not closed: the process is about to die; the command runs in the shell, outside it.
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("am force-stop " + TestApp.context.packageName)
        }
        Thread.sleep(KILL_WAIT_MS)
        error("the process was not killed")
    }

    fun keyfiles() = StoreKeyfileGateway(KeyfileStore(dir))

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun unhex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Every attachment file starts with the encrypted format's header (SPEC 6.4): nothing plain on the disk. */
    fun attachmentFilesAreEncrypted(): Boolean = attDir.listFiles().orEmpty().all { file ->
        val head = ByteArray(MAGIC.size)
        val read = file.inputStream().use { it.read(head) }
        read == MAGIC.size && head.contentEquals(MAGIC)
    }

    private val MAGIC = "PDAT".encodeToByteArray()

    fun attachmentFileNames(): Set<String> =
        attDir.listFiles().orEmpty().map { it.name.removeSuffix(".bin") }.toSet()
}

/** The test diary of [ProcessDeath]: a SQLCipher file of its own and its own session, like the app's. */
internal class DeathDiary(dek: ByteArray) : AutoCloseable {
    val session = SessionManager()
    val holder =
        DatabaseHolder(TestApp.context, session, fileName = ProcessDeath.DB, attachmentsDir = ProcessDeath.attDir)
    val files = AttachmentFiles(ProcessDeath.attDir)
    val settings = SecureSettings(holder)
    private val sodium = Sodium.primitives

    init {
        installDataLayer(session, AutosaveRegistry(), holder)
        check(session.open(dek.copyOf(), session.lockGeneration()))
    }

    fun engine() = AndroidBackupEngine({
        RoomBackupSource(
            holder, files, "test", System::currentTimeMillis,
            BackupSettingsSource(settings, FakeDisplayOutside()),
        )
    })

    /** [count] entries, the first [images] with a random image of [imageBytes]; returns their ids. */
    suspend fun seed(count: Int, images: Int, imageBytes: Int, body: String = "nội dung thử"): List<String> {
        val entries = EntryRepository(holder)
        return List(count) { i ->
            entries.create(title = "Bài thử $i", body = body).id.also { id ->
                if (i < images) addImage(id, sodium.randomBytes(imageBytes))
            }
        }
    }

    /** As the app stores a photo: the encrypted file first, then its row with a fresh key (SPEC 3.4, 6.4). */
    suspend fun addImage(entryId: String, image: ByteArray) {
        val id = Uuid7.generate()
        val stored = files.write(id, image)
        val sha = Sha256(sodium).hash(image).joinToString("") { "%02x".format(it) }
        holder.withDb { db ->
            val row = ContentValues().apply {
                put("id", id)
                put("entry_id", entryId)
                put("kind", "image")
                put("mime", "image/jpeg")
                put("file_name", stored.fileName)
                put("file_key", stored.fileKey)
                put("size_bytes", image.size.toLong())
                put("sha256", sha)
                put("position", 0)
                put("created_at", System.currentTimeMillis())
            }
            db.openHelper.writableDatabase.insert("attachments", SQLiteDatabase.CONFLICT_ABORT, row)
        }
    }

    suspend fun ids(): Set<String> = holder.withDb { db ->
        db.query("SELECT id FROM entries", emptyArray()).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    /** The file names of the attachment rows. */
    suspend fun referenced(): Set<String> = holder.withDb { db ->
        db.query("SELECT file_name FROM attachments", emptyArray()).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    /** Every attachment row's file read and decrypted: no row lost its file. Returns how many. */
    suspend fun readAllImages(): Int = holder.withDb { db ->
        db.query("SELECT id, file_name, file_key FROM attachments", emptyArray()).use { c ->
            var n = 0
            while (c.moveToNext()) {
                files.read(c.getString(1), c.getString(0), c.getBlob(2)).fill(0)
                n++
            }
            n
        }
    }

    suspend fun integrity(): String = holder.withDb { db ->
        db.query("PRAGMA integrity_check", emptyArray()).use { c -> c.moveToFirst(); c.getString(0) }
    }

    override fun close() {
        session.lock()
        check(session.awaitCleanup(10_000)) { "lock cleanup did not finish" }
    }
}

/**
 * Documents and a "folder" as plain files under [dir] (what a Storage Access Framework provider holds), with a hook
 * that runs once a stream has passed a number of bytes: [outputHook] for writing, [inputHook] for reading.
 */
internal class FileFolder(private val dir: File) : BackupFolder {
    var outputHook: Pair<Long, () -> Unit>? = null
    var inputHook: Pair<Long, () -> Unit>? = null
    val tree = "test-tree:"

    fun uriOf(name: String) = PREFIX + name

    fun names(): List<String> = dir.list().orEmpty().sorted()

    fun bytes(uri: String): ByteArray = fileOf(uri).readBytes()

    private fun fileOf(uri: String): File {
        require(uri.startsWith(PREFIX)) { "not a test document" }
        return File(dir, uri.removePrefix(PREFIX))
    }

    override fun create(treeUri: String, name: String): String {
        check(File(dir, name).createNewFile()) { "document exists" }
        return uriOf(name)
    }

    override fun supportsRename(documentUri: String) = true

    override fun rename(documentUri: String, name: String): String {
        check(fileOf(documentUri).renameTo(File(dir, name))) { "not renamed" }
        return uriOf(name)
    }

    override fun folderName(treeUri: String) = "test"

    override fun contains(treeUri: String, documentUri: String) = documentUri.startsWith(PREFIX)

    override fun openOutput(uri: String): OutputStream {
        val out = FileOutputStream(fileOf(uri))
        val hook = outputHook ?: return out
        return object : FilterOutputStream(out) {
            var written = 0L

            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
                written += len
                if (written >= hook.first && outputHook != null) {
                    outputHook = null
                    out.flush()
                    out.fd.sync() // what reached the disk before the kill stays there
                    hook.second()
                }
            }
        }
    }

    override fun openInput(uri: String): InputStream {
        val input = FileInputStream(fileOf(uri))
        val hook = inputHook ?: return input
        return object : FilterInputStream(input) {
            var read = 0L

            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                read += maxOf(it, 0)
                if (read >= hook.first && inputHook != null) {
                    inputHook = null
                    hook.second()
                }
            }
        }
    }

    override fun delete(uri: String): DeleteResult {
        val file = fileOf(uri)
        return when {
            !file.exists() -> DeleteResult.GONE
            file.delete() -> DeleteResult.DELETED
            else -> DeleteResult.FAILED
        }
    }

    override fun keep(uri: String) = Unit

    override fun release(uri: String) = Unit

    override fun displayName(uri: String): String = uri.removePrefix(PREFIX)

    override fun size(uri: String): Long? = fileOf(uri).takeIf { it.exists() }?.length()

    private companion object {
        const val PREFIX = "test-doc:"
    }
}
