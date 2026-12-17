package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * SPEC 7.3 (phase 4b-4) and safety addition 1 of the 4b plan: at lock time, only when a backup is due, a copy of the
 * DEK goes to memory with a hard 60 s deadline and is wiped in every case; the backup is written as `.tmp`, checked in
 * full, renamed, and only then are the oldest documents the app itself made beyond N deleted. A run cut short is
 * cleaned up and reported by the next one.
 */
class AutoBackupTest {
    private val dispatcher = StandardTestDispatcher()
    private var elapsed = 1_000L
    private var wall = 1_800_000_000_000L
    private val ticker = FakeTicker()
    private val watchdog = Watchdog({ elapsed }, ticker)
    private val vault = TempDekVault({ elapsed }, watchdog)
    private val folder = FakeFolder()
    private val engine = FakeBackupEngine()
    private val settings = LockableSettings()
    private val environments = FakeEnvironments(settings, engine)
    private val tree = "content://tree/backups"
    private val runner = AutoBackupRunner(vault, environments, folder, watchdog, { elapsed }, { wall }, dispatcher) {
        ZoneOffset.UTC
    }

    // TEST FIXTURE ONLY — not a real secret
    private fun dek() = ByteArray(32) { 9 }

    private fun enable(period: AutoBackupPeriod = AutoBackupPeriod.DAILY, keep: Int = 3) {
        settings.values[BackupKeys.AUTO_CONFIG] = AutoBackupConfig(tree, period, keep).encode()
    }

    private fun handOff(): ByteArray = dek().also { vault.put(it) }

    @Test
    fun `with no run going on it is idle at once`() = runTest {
        assertTrue(runner.awaitIdle(1))
    }

    @Test
    fun `the vault gives the DEK once, within its deadline, and wipes it otherwise`() {
        val first = dek()
        vault.put(first)
        val second = dek()
        vault.put(second)
        assertTrue(first.all { it == 0.toByte() }, "a replaced copy is wiped")
        val taken = vault.take()
        assertTrue(taken?.dek === second)
        assertNull(vault.take(), "handed over once")
        val late = dek()
        vault.put(late)
        elapsed += TempDekVault.LIFETIME_MS
        assertNull(vault.take())
        assertTrue(late.all { it == 0.toByte() }, "past the deadline: wiped, not handed over")
        val forgotten = dek()
        vault.put(forgotten)
        elapsed += TempDekVault.LIFETIME_MS
        ticker.tick()
        assertTrue(forgotten.all { it == 0.toByte() }, "nobody took it: the watchdog wipes it at the deadline")
    }

    @Test
    fun `a DEK nobody took is wiped at the first tick after the phone wakes from deep sleep`() {
        val copy = dek()
        vault.put(copy)
        ticker.tick()
        assertFalse(copy.all { it == 0.toByte() }, "within its deadline")
        elapsed += DEEP_SLEEP_MS // the elapsed-realtime clock runs on; the timer thread does not tick while asleep
        assertFalse(copy.all { it == 0.toByte() }, "the known limit: nothing runs while the CPU sleeps")
        ticker.tick() // the first tick after waking
        assertTrue(copy.all { it == 0.toByte() }, "wiped as soon as the phone is awake, not 60 s of awake time later")
        assertNull(vault.take())
    }

    @Test
    fun `a deadline already past fires at once, and a closed one never fires`() {
        var fired = 0
        watchdog.schedule(elapsed - 1) { fired++ }
        assertEquals(1, fired, "past: at once")
        ticker.tick()
        assertEquals(1, fired, "once only")
        val closed = watchdog.schedule(elapsed + 1) { fired++ }
        closed.close()
        elapsed += DEEP_SLEEP_MS
        ticker.tick()
        assertEquals(1, fired)
    }

    @Test
    fun `the DEK is copied at lock time only when a backup is due`() = runTest(dispatcher) {
        var scheduled = 0
        val trigger = AutoBackupTrigger(settings, vault, { scheduled++ }, { wall })
        trigger.checkDue()
        trigger.handOff(dek())
        assertNull(vault.take(), "off: nothing copied")
        enable()
        settings.values[BackupKeys.AUTO_LAST] = (wall - 1_000).toString()
        trigger.checkDue()
        trigger.handOff(dek())
        assertNull(vault.take(), "not due: nothing copied")
        settings.values[BackupKeys.AUTO_LAST] = (wall - AutoBackupPeriod.DAILY.ms).toString()
        trigger.checkDue()
        val given = dek()
        trigger.handOff(given)
        val copy = vault.take()
        assertTrue(copy != null && copy.dek !== given && copy.dek.contentEquals(given), "a copy, not the array")
        assertEquals(1, scheduled)
        settings.locked = true
        trigger.checkDue()
        trigger.handOff(dek())
        assertNull(vault.take(), "a database that cannot be read means no backup, never a failed lock")
    }

    @Test
    fun `after stale keys, a lost folder or content to fix no DEK is handed off for a day`() = runTest(dispatcher) {
        val trigger = AutoBackupTrigger(settings, vault, {}, { wall })
        enable()
        for (error in listOf(AutoBackupError.KEYS_NEEDED, AutoBackupError.FOLDER, AutoBackupError.CONTENT)) {
            settings.values[BackupKeys.AUTO_ERROR] = "${wall - 1_000}|${error.name}"
            trigger.checkDue()
            trigger.handOff(dek())
            assertNull(vault.take(), "$error: a run that is sure to fail gets no DEK")
            settings.values[BackupKeys.AUTO_ERROR] = "${wall - AutoBackupTrigger.RETRY_MS}|${error.name}"
            trigger.checkDue()
            trigger.handOff(dek())
            assertTrue(vault.take() != null, "$error: tried again a day later")
        }
        settings.values[BackupKeys.AUTO_ERROR] = "${wall - 1_000}|${AutoBackupError.FAILED.name}"
        trigger.checkDue()
        trigger.handOff(dek())
        assertTrue(vault.take() != null, "other errors may pass at the next lock")
    }

    @Test
    fun `a due backup is written as tmp, checked, renamed, recorded, and the DEK wiped`() = runTest(dispatcher) {
        enable()
        val given = handOff()
        assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
        val name = "PrivateDiary-20270115-0800.pdbak"
        assertEquals(listOf(name), folder.names())
        assertEquals(listOf("$name.tmp"), folder.created, "written under a temporary name first")
        assertEquals(1, engine.verifications, "checked from the document before it counts")
        assertEquals(folder.uriOf(name), settings.values[BackupKeys.AUTO_DOCS])
        assertEquals(wall.toString(), settings.values[BackupKeys.AUTO_LAST])
        assertEquals(wall.toString(), settings.values[BackupKeys.LAST_BACKUP])
        assertNull(settings.values[BackupKeys.AUTO_PENDING])
        assertTrue(given.all { it == 0.toByte() }, "the temporary DEK is wiped when the run ends")
        assertTrue(environments.closed)
        assertTrue(engine.keysWereWipedAfterUse())
    }

    @Test
    fun `a provider that cannot rename gets the final name directly, still checked first`() = runTest(dispatcher) {
        enable()
        folder.canRename = false
        handOff()
        assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
        assertEquals(listOf("PrivateDiary-20270115-0800.pdbak"), folder.names())
    }

    @Test
    fun `rotation deletes only the oldest backups the app made, beyond the number kept`() = runTest(dispatcher) {
        enable(keep = 3)
        val userFile = folder.add("my-notes.pdbak")
        val mine = (1..3).map { folder.add("PrivateDiary-old-$it.pdbak") }
        settings.values[BackupKeys.AUTO_DOCS] = mine.joinToString("\n")
        handOff()
        assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
        assertFalse(folder.exists(mine[0]))
        assertTrue(folder.exists(mine[1]) && folder.exists(mine[2]) && folder.exists(userFile))
        assertEquals(3, settings.values.getValue(BackupKeys.AUTO_DOCS).split("\n").size)
    }

    @Test
    fun `an old backup that cannot be deleted stays listed`() = runTest(dispatcher) {
        enable(keep = 3)
        val mine = (1..3).map { folder.add("PrivateDiary-old-$it.pdbak") }
        settings.values[BackupKeys.AUTO_DOCS] = mine.joinToString("\n")
        folder.undeletable += mine[0]
        handOff()
        runner.runOnce()
        assertTrue(folder.exists(mine[0]))
        assertEquals(4, settings.values.getValue(BackupKeys.AUTO_DOCS).split("\n").size)
    }

    @Test
    fun `rotation goes past a backup that cannot be deleted and keeps it out of the count`() = runTest(dispatcher) {
        enable(keep = 3)
        val mine = (1..4).map { folder.add("PrivateDiary-old-$it.pdbak") }
        settings.values[BackupKeys.AUTO_DOCS] = mine.joinToString("\n")
        folder.undeletable += mine[0]
        handOff()
        assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
        assertTrue(folder.exists(mine[0]), "stuck: still listed, never counted")
        assertFalse(folder.exists(mine[1]), "the next oldest goes instead")
        assertTrue(folder.exists(mine[2]) && folder.exists(mine[3]))
        val listed = settings.values.getValue(BackupKeys.AUTO_DOCS).split("\n")
        assertEquals(listOf(mine[0], mine[2], mine[3], folder.uriOf("PrivateDiary-20270115-0800.pdbak")), listed)
    }

    @Test
    fun `turning it on for another folder forgets the backups of the old one`() = runTest(dispatcher) {
        val setup = AutoBackupSetup(settings, folder) { wall }
        val old = folder.add("PrivateDiary-old.pdbak")
        val other = "content://tree/elsewhere"
        val foreign = "$other/doc/PrivateDiary-elsewhere.pdbak"
        settings.values[BackupKeys.AUTO_DOCS] = listOf(foreign, old).joinToString("\n")
        setup.enable(tree, AutoBackupPeriod.DAILY, 3, Reauthenticated())
        assertEquals(old, settings.values[BackupKeys.AUTO_DOCS], "a document of another folder is never rotated")
        setup.enable(other, AutoBackupPeriod.DAILY, 3, Reauthenticated())
        assertNull(settings.values[BackupKeys.AUTO_DOCS])
    }

    @Test
    fun `the 60 s deadline stops the backup at its next write and deletes the document`() = runTest(dispatcher) {
        enable()
        val given = handOff()
        engine.duringWrite = { elapsed += TempDekVault.LIFETIME_MS }
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertEquals(0, engine.bytesWrittenAfterHook, "nothing written past the deadline")
        assertTrue(folder.names().isEmpty())
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|INTERRUPTED"))
        assertTrue(given.all { it == 0.toByte() })
    }

    @Test
    fun `the watchdog expires a run that hangs, and the next run cleans up and reports it`() = runTest(dispatcher) {
        enable()
        val given = handOff()
        engine.duringWrite = { // the deadline fires while a call hangs
            elapsed += TempDekVault.LIFETIME_MS
            ticker.tick()
        }
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertTrue(given.all { it == 0.toByte() }, "expired: the DEK is wiped")
        assertTrue(folder.names().isEmpty(), "its document is deleted at once")
        settings.locked = false
        handOff()
        engine.duringWrite = {}
        assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
        assertNull(settings.values[BackupKeys.AUTO_ERROR], "a later success clears the report")
    }

    @Test
    fun `a lock before the backup is listed keeps the checked document and records no success`() =
        runTest(dispatcher) {
            enable()
            handOff()
            settings.beforeWrite = { if (it == BackupKeys.AUTO_DOCS) settings.locked = true }
            assertFailsWith<SessionLockedException> { runner.runOnce() }
            val name = "PrivateDiary-20270115-0800.pdbak"
            assertEquals(listOf(name), folder.names(), "checked in full: never deleted by the bookkeeping")
            assertNull(settings.values[BackupKeys.AUTO_LAST])
            assertNull(settings.values[BackupKeys.LAST_BACKUP], "no success the app could not finish recording")
            val document = folder.uriOf(name)
            assertEquals(BackupKeys.AUTO_PENDING_CHECKED + document, settings.values[BackupKeys.AUTO_PENDING])
            settings.beforeWrite = {}
            settings.locked = false
            settings.values[BackupKeys.AUTO_LAST] = wall.toString() // not due: only the clean-up runs
            handOff()
            assertEquals(AutoBackupRunner.Outcome.NOT_DUE, runner.runOnce())
            assertTrue(folder.exists(document), "the next run takes the checked backup in, never deletes it")
            assertEquals(document, settings.values[BackupKeys.AUTO_DOCS])
            assertNull(settings.values[BackupKeys.AUTO_PENDING])
            assertNull(settings.values[BackupKeys.AUTO_ERROR], "nothing was interrupted")
        }

    @Test
    fun `a checked marker left from a folder no longer used is dropped, not listed`() = runTest(dispatcher) {
        enable()
        val elsewhere = "content://tree/elsewhere/doc/PrivateDiary-20270101-0800.pdbak"
        settings.values[BackupKeys.AUTO_PENDING] = BackupKeys.AUTO_PENDING_CHECKED + elsewhere
        settings.values[BackupKeys.AUTO_LAST] = wall.toString() // not due: only the clean-up runs
        handOff()
        assertEquals(AutoBackupRunner.Outcome.NOT_DUE, runner.runOnce())
        assertNull(settings.values[BackupKeys.AUTO_DOCS], "rotation here never touches the old folder")
        assertNull(settings.values[BackupKeys.AUTO_PENDING])
        assertNull(settings.values[BackupKeys.AUTO_ERROR])
    }

    @Test
    fun `a lock before the checked marker is written deletes the document and records nothing`() =
        runTest(dispatcher) {
            enable()
            handOff()
            var markerWrites = 0 // set for the .tmp, then the checked marker: lock at the checked marker
            settings.beforeWrite = { if (it == BackupKeys.AUTO_PENDING && ++markerWrites == 2) settings.locked = true }
            assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
            assertTrue(folder.names().isEmpty(), "not committed yet: the renamed document is deleted")
            assertNull(settings.values[BackupKeys.LAST_BACKUP])
            assertNull(settings.values[BackupKeys.AUTO_DOCS])
        }

    @Test
    fun `a lock once the backup is listed keeps it for good, and the next run leaves it alone`() =
        runTest(dispatcher) {
            enable()
            handOff()
            var markerWrites = 0 // set for the .tmp, then the checked marker, then dropped: lock at the drop
            settings.beforeWrite = { if (it == BackupKeys.AUTO_PENDING && ++markerWrites == 3) settings.locked = true }
            assertFailsWith<SessionLockedException> { runner.runOnce() }
            val document = folder.uriOf("PrivateDiary-20270115-0800.pdbak")
            assertEquals(document, settings.values[BackupKeys.AUTO_DOCS])
            settings.beforeWrite = {}
            settings.values[BackupKeys.AUTO_LAST] = wall.toString() // not due: only the clean-up runs
            handOff()
            assertEquals(AutoBackupRunner.Outcome.NOT_DUE, runner.runOnce())
            assertTrue(folder.exists(document), "a listed backup is the app's, never an unfinished one")
            assertNull(settings.values[BackupKeys.AUTO_PENDING])
            assertNull(settings.values[BackupKeys.AUTO_ERROR], "nothing was interrupted")
        }

    @Test
    fun `a lock during rotation keeps the new backup and the old ones not yet deleted`() = runTest(dispatcher) {
        enable(keep = 3)
        val mine = (1..4).map { folder.add("PrivateDiary-old-$it.pdbak") }
        settings.values[BackupKeys.AUTO_DOCS] = mine.joinToString("\n")
        handOff()
        var docsWrites = 0
        settings.beforeWrite = { if (it == BackupKeys.AUTO_DOCS && ++docsWrites == 2) settings.locked = true }
        assertFailsWith<SessionLockedException> { runner.runOnce() }
        assertTrue(folder.exists(folder.uriOf("PrivateDiary-20270115-0800.pdbak")))
        assertEquals(wall.toString(), settings.values[BackupKeys.LAST_BACKUP], "recorded before rotating")
        assertFalse(folder.exists(mine[0]))
        assertTrue(folder.exists(mine[1]) && folder.exists(mine[2]) && folder.exists(mine[3]))
    }

    @Test
    fun `a run that hangs through deep sleep is expired at the first tick after waking, KEKs included`() =
        runTest(dispatcher) {
            enable()
            val given = handOff()
            var keksWipedAtDeadline = false
            engine.duringWrite = {
                elapsed += DEEP_SLEEP_MS
                ticker.tick() // the phone wakes while the provider call still hangs
                keksWipedAtDeadline = engine.keysWereWipedAfterUse()
            }
            assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
            assertTrue(given.all { it == 0.toByte() })
            assertTrue(keksWipedAtDeadline, "the KEKs are wiped at the deadline, not when the hanging call returns")
            assertTrue(folder.names().isEmpty())
        }

    @Test
    fun `a document left by a killed run is deleted and reported by the next one`() = runTest(dispatcher) {
        enable()
        val left = folder.add("PrivateDiary-20270101-0800.pdbak.tmp")
        settings.values[BackupKeys.AUTO_PENDING] = left
        settings.values[BackupKeys.AUTO_LAST] = wall.toString() // not due: only the clean-up runs
        handOff()
        assertEquals(AutoBackupRunner.Outcome.NOT_DUE, runner.runOnce())
        assertFalse(folder.exists(left))
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|INTERRUPTED"))
    }

    @Test
    fun `stale KEK copies are reported, and nothing is written`() = runTest(dispatcher) {
        enable()
        environments.keks = { BackupKeks.Missing(needPassword = true, needRecoveryKey = false) }
        handOff()
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertTrue(folder.names().isEmpty())
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|KEYS_NEEDED"))
    }

    /** SPEC 7.1, 7.3: what only the user can fix is found before a file is made, and waits a day. */
    @Test
    fun `a diary a backup refuses makes no file and is reported as content to fix`() = runTest(dispatcher) {
        enable()
        engine.checkError = BackupException.TagTooLong("t1")
        handOff()
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertTrue(folder.created.isEmpty(), "no document was made")
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|CONTENT"))
    }

    @Test
    fun `a failed check deletes the document and is reported`() = runTest(dispatcher) {
        enable()
        engine.verifyError = IOException("test: bad")
        handOff()
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertTrue(folder.names().isEmpty())
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|FAILED"))
        assertNull(settings.values[BackupKeys.AUTO_DOCS])
    }

    @Test
    fun `a folder that cannot be used is reported`() = runTest(dispatcher) {
        enable()
        folder.refuseCreate = true
        handOff()
        assertEquals(AutoBackupRunner.Outcome.FAILED, runner.runOnce())
        assertTrue(settings.values.getValue(BackupKeys.AUTO_ERROR).endsWith("|FOLDER"))
    }

    @Test
    fun `without a handed-off DEK nothing runs`() = runTest(dispatcher) {
        enable()
        assertEquals(AutoBackupRunner.Outcome.NO_KEY, runner.runOnce())
        assertFalse(environments.opened)
    }

    @Test
    fun `turning it on needs the app password and keeps the folder, turning it off gives it back`() =
        runTest(dispatcher) {
            val setup = AutoBackupSetup(settings, folder) { wall }
            kotlin.test.assertFailsWith<IllegalArgumentException> {
                setup.enable(tree, AutoBackupPeriod.WEEKLY, 7, null)
            }
            setup.enable(tree, AutoBackupPeriod.WEEKLY, 7, Reauthenticated())
            assertTrue(tree in folder.kept)
            assertEquals(AutoBackupConfig(tree, AutoBackupPeriod.WEEKLY, 7), setup.status().config)
            assertEquals("Backups", setup.status().folderName)
            setup.change(AutoBackupPeriod.DAILY, 14)
            assertEquals(AutoBackupConfig(tree, AutoBackupPeriod.DAILY, 14), setup.status().config)
            settings.values[BackupKeys.AUTO_ERROR] = "5|KEYS_NEEDED"
            assertEquals(5L to AutoBackupError.KEYS_NEEDED, setup.status().error)
            setup.disable()
            assertNull(setup.status().config)
            assertFalse(tree in folder.kept)
        }

    @Test
    fun `turning it on gives the folder back when it cannot be saved, and the old folder when it is replaced`() =
        runTest(dispatcher) {
            val setup = AutoBackupSetup(settings, folder) { wall }
            settings.beforeWrite = { if (it == BackupKeys.AUTO_CONFIG) throw IOException("test: database error") }
            assertFailsWith<IOException> { setup.enable(tree, AutoBackupPeriod.DAILY, 7, Reauthenticated()) }
            assertFalse(tree in folder.kept, "not turned on: no permission kept for nothing")
            settings.beforeWrite = {}
            setup.enable(tree, AutoBackupPeriod.DAILY, 7, Reauthenticated())
            val other = "content://tree/elsewhere"
            setup.enable(other, AutoBackupPeriod.DAILY, 7, Reauthenticated())
            assertEquals(setOf(other), folder.kept)
        }

    @Test
    fun `the reminder is due with no backup or none in 14 days`() = runTest(dispatcher) {
        val setup = AutoBackupSetup(settings, folder) { wall }
        assertTrue(setup.reminderDue())
        settings.values[BackupKeys.LAST_BACKUP] = (wall - AutoBackupSetup.REMINDER_MS + 1).toString()
        assertFalse(setup.reminderDue())
        settings.values[BackupKeys.LAST_BACKUP] = (wall - AutoBackupSetup.REMINDER_MS - 1).toString()
        assertTrue(setup.reminderDue())
    }

    @Test
    fun `the configuration survives encoding and a damaged value turns the feature off`() {
        val config = AutoBackupConfig("content://tree/a|b", AutoBackupPeriod.WEEKLY, 14)
        assertEquals(config, AutoBackupConfig.decode(config.encode()))
        assertNull(AutoBackupConfig.decode("v1|WEEKLY|5|content://x"), "not a choice")
        assertNull(AutoBackupConfig.decode("v2|WEEKLY|7|content://x"))
        assertNull(AutoBackupConfig.decode(null))
    }
}

/** A timer that ticks only when the test says one period of awake time passed (it never ticks in deep sleep). */
internal class FakeTicker : Ticker {
    private val ticks = mutableListOf<() -> Unit>()

    override fun every(periodMs: Long, tick: () -> Unit): AutoCloseable {
        ticks += tick
        return AutoCloseable { ticks -= tick }
    }

    fun tick() = ticks.toList().forEach { it() }
}

/** Three hours: a phone asleep in a pocket, screen off, no job started. */
private const val DEEP_SLEEP_MS = 3L * 60 * 60 * 1000

/** settings_secure that refuses reads and writes once [locked] (the environment expired or closed). */
internal class LockableSettings : SecureSettingsStore {
    val values = mutableMapOf<String, String>()
    var locked = false

    /** Called with the key before every put and remove: a test locks here to cut a run at that exact write. */
    var beforeWrite: (String) -> Unit = {}

    private fun open() {
        if (locked) throw SessionLockedException()
    }

    override suspend fun get(key: String): String? = values[key].also { open() }

    override suspend fun put(key: String, value: String) {
        beforeWrite(key)
        open()
        values[key] = value
    }

    override suspend fun remove(key: String) {
        beforeWrite(key)
        open()
        values.remove(key)
    }
}

// TEST FIXTURE ONLY — not real secrets
internal class FakeEnvironments(private val settings: LockableSettings, private val engine: FakeBackupEngine) :
    AutoBackupEnvironments {
    var opened = false
    var closed = false
    var keks: () -> BackupKeks = {
        val pass = PassKekCopy(ByteArray(32) { 5 }, ByteArray(16) { 1 }, KdfParams.ANDROID_LOW)
        BackupKeks.Ready(pass, ByteArray(32) { 6 })
    }

    override fun open(dek: ByteArray): AutoBackupEnvironment {
        opened = true
        settings.locked = false
        return object : AutoBackupEnvironment {
            override val settings: SecureSettingsStore = this@FakeEnvironments.settings
            override val engine: BackupEngine = this@FakeEnvironments.engine

            override suspend fun keks() = this@FakeEnvironments.keks()

            override fun checkOpen() {
                if (this@FakeEnvironments.settings.locked) throw SessionLockedException()
            }

            override fun expire() {
                this@FakeEnvironments.settings.locked = true
                dek.fill(0)
            }

            override fun close() {
                expire()
                closed = true
            }
        }
    }
}

/** A Storage Access Framework tree: names under one folder; rename and delete like a provider would. */
internal class FakeFolder : BackupFolder {
    private val docs = linkedMapOf<String, ByteArrayOutputStream>()
    private val namesByUri = linkedMapOf<String, String>()
    val created = mutableListOf<String>()
    val undeletable = mutableSetOf<String>()
    var canRename = true
    var refuseCreate = false

    fun uriOf(name: String) = "content://tree/backups/doc/$name"

    fun add(name: String): String = uriOf(name).also {
        docs[it] = ByteArrayOutputStream()
        namesByUri[it] = name
    }

    fun names() = namesByUri.values.toList()

    fun exists(uri: String) = uri in docs

    override fun create(treeUri: String, name: String): String {
        if (refuseCreate) throw SecurityException("test: permission revoked")
        created += name
        return add(name)
    }

    override fun supportsRename(documentUri: String) = canRename

    override fun rename(documentUri: String, name: String): String {
        val data = docs.remove(documentUri) ?: throw IOException("gone")
        namesByUri.remove(documentUri)
        return add(name).also { docs[it] = data }
    }

    override fun openOutput(uri: String): OutputStream = docs[uri]?.also { it.reset() } ?: throw IOException("gone")

    override fun openInput(uri: String): InputStream =
        ByteArrayInputStream(docs[uri]?.toByteArray() ?: throw IOException("gone"))

    override fun delete(uri: String): DeleteResult = when {
        uri in undeletable -> DeleteResult.FAILED
        uri !in docs -> DeleteResult.GONE
        else -> DeleteResult.DELETED.also {
            docs.remove(uri)
            namesByUri.remove(uri)
        }
    }

    override fun keep(uri: String) {
        kept += uri
    }

    override fun release(uri: String) {
        kept -= uri
    }

    override fun displayName(uri: String): String? = namesByUri[uri]

    val kept = mutableSetOf<String>()

    override fun folderName(treeUri: String): String = "Backups"

    override fun contains(treeUri: String, documentUri: String) = documentUri.startsWith("$treeUri/doc/")
}
