package app.privatediary.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidAutoBackupEnvironments
import app.privatediary.data.backup.AndroidRestoreReader
import app.privatediary.data.backup.AttachmentSweep
import app.privatediary.data.backup.RoomRestoreTransactions
import app.privatediary.data.backup.ThreadTicker
import app.privatediary.data.photo.AndroidPhotoCodec
import app.privatediary.data.transfer.AndroidPackageImportReader
import app.privatediary.data.transfer.StatFsFreeSpace
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.AttachmentStore
import app.privatediary.domain.AutoBackupConfig
import app.privatediary.domain.AutoBackupPeriod
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.BackupKeys
import app.privatediary.domain.BackupPasswordTries
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.NewPhoto
import app.privatediary.domain.PhotoSource
import app.privatediary.domain.PhotoStore
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.Restore
import app.privatediary.domain.RestoreMode
import app.privatediary.domain.SodiumKekSealing
import app.privatediary.domain.TempDekVault
import app.privatediary.domain.Watchdog
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageSource
import app.privatediary.shared.transfer.PackageWrap
import app.privatediary.shared.transfer.PackageWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app killed half-way (owner, 2026-12-17; SPEC 7.3, 7.5, 3.4, 5.4): each test runs twice, first killing the
 * process in the middle of the work, then checking the diary when it opens again ([ProcessDeath]). Run by
 * `tool/process_death.ps1` on a phone; skipped anywhere else.
 *
 * What must hold after every kill: the database opens and passes `integrity_check`; no entry is lost or half
 * written; every photo row still has its file and it decrypts; every file in the image folder is encrypted; an
 * orphan file is swept once its grace time is over; the cut-short work is reported once; and doing it again works.
 */
@RunWith(AndroidJUnit4::class)
class ProcessDeathInstrumentedTest {
    private val sodium = Sodium.primitives
    private val io = Dispatchers.IO

    @Test
    fun manualBackup() = runBlocking<Unit> {
        if (ProcessDeath.stage()) {
            val (diary, created) = newDiaryWithKeyfile()
            val ids = diary.seed(count = 20, images = 3, imageBytes = IMAGE_BYTES)
            keepKekCopies(diary, created)
            ProcessDeath.save(diaryState(created.dek, ids))
            val folder = FileFolder(ProcessDeath.docsDir)
            val uri = folder.create(folder.tree, "PrivateDiary-test.pdbak")
            val backup = manualBackup(diary, folder)
            backup.claim(uri)
            folder.outputHook = KILL_AFTER_BYTES to ProcessDeath::kill
            backup.run(uri, Reauthenticated())
            fail("the backup finished before the kill")
        }
        checkStage { state, diary ->
            val folder = FileFolder(ProcessDeath.docsDir)
            val backup = manualBackup(diary, folder)
            assertTrue(backup.hasInterrupted(), "the unfinished backup is known after the restart")
            val report = assertNotNull(backup.takeInterrupted())
            assertTrue(report.deleted, "the unfinished file is deleted")
            assertEquals(emptyList(), folder.names())
            assertNull(diary.settings.get(BackupKeys.LAST_BACKUP), "no backup time recorded for it")
            assertDiaryIntact(state, diary)
            val again = folder.create(folder.tree, "PrivateDiary-test-2.pdbak")
            backup.claim(again)
            assertIs<ManualBackup.Result.Done>(backup.run(again, Reauthenticated()))
        }
    }

    @Test
    fun autoBackup() = runBlocking<Unit> {
        if (ProcessDeath.stage()) {
            val (diary, created) = newDiaryWithKeyfile()
            val ids = diary.seed(count = 20, images = 3, imageBytes = IMAGE_BYTES)
            keepKekCopies(diary, created)
            val folder = FileFolder(ProcessDeath.docsDir)
            val config = AutoBackupConfig(folder.tree, AutoBackupPeriod.DAILY, AutoBackupConfig.DEFAULT_KEEP)
            diary.settings.put(BackupKeys.AUTO_CONFIG, config.encode())
            ProcessDeath.save(diaryState(created.dek, ids))
            diary.close() // the app locked: the automatic backup opens the diary in its own session
            val (runner, vault) = autoBackupRunner(folder)
            vault.put(created.dek.copyOf())
            folder.outputHook = KILL_AFTER_BYTES to ProcessDeath::kill
            runner.runOnce()
            fail("the automatic backup finished before the kill")
        }
        checkStage { state, diary ->
            val folder = FileFolder(ProcessDeath.docsDir)
            val pending = assertNotNull(diary.settings.get(BackupKeys.AUTO_PENDING), "the cut-short document is known")
            assertTrue(!pending.startsWith(BackupKeys.AUTO_PENDING_CHECKED), "it was never checked")
            assertTrue(folder.names().single().endsWith(".tmp"), "only the temporary document is there")
            assertDiaryIntact(state, diary)
            diary.close()

            val (runner, vault) = autoBackupRunner(folder)
            vault.put(ProcessDeath.unhex(state.getValue("dek")))
            assertEquals(AutoBackupRunner.Outcome.DONE, runner.runOnce())
            DeathDiary(ProcessDeath.unhex(state.getValue("dek"))).use { reopened ->
                val name = folder.names().single()
                assertTrue(name.endsWith(".pdbak"), "the temporary document is gone, the new backup has its name")
                assertEquals(folder.uriOf(name), reopened.settings.get(BackupKeys.AUTO_DOCS))
                assertNull(reopened.settings.get(BackupKeys.AUTO_PENDING))
                assertNull(reopened.settings.get(BackupKeys.AUTO_ERROR), "the success clears the interruption")
            }
        }
    }

    @Test
    fun restoreReplace() = runBlocking<Unit> {
        if (ProcessDeath.stage()) {
            ProcessDeath.fresh()
            val dek = sodium.randomBytes(32)
            val diary = DeathDiary(dek).also { it.holder.createEmpty() }
            val inBackup = diary.seed(count = 5, images = 2, imageBytes = IMAGE_BYTES)
            val keks = BackupKeks(sodium.randomBytes(32), sodium.randomBytes(16), sodium.randomBytes(32))
            val folder = FileFolder(ProcessDeath.docsDir)
            val uri = folder.create(folder.tree, "backup.pdbak")
            folder.openOutput(uri).use { diary.engine().write(it, keks.wrap()) }
            val after = EntryRepository(diary.holder).create(title = "sau sao lưu", body = "x").id
            val inBackupState = "inBackup" to inBackup.joinToString(",")
            ProcessDeath.save(diaryState(dek, inBackup + after) + keks.state() + inBackupState)
            val restore = restore(diary, folder)
            assertIs<Restore.OpenResult.Ready>(restore.open(uri, keks.secret()))
            folder.inputHook = folder.bytes(uri).size * 3L / 4 to ProcessDeath::kill // pass 2, inside the images
            restore.run(RestoreMode.REPLACE)
            fail("the restore finished before the kill")
        }
        checkStage { state, diary ->
            val folder = FileFolder(ProcessDeath.docsDir)
            val restore = restore(diary, folder)
            assertDiaryIntact(state, diary)
            assertTrue(restore.takeInterrupted(), "reported once after the restart: the diary is unchanged")
            sweepOrphans(diary)
            val keks = BackupKeks.of(state)
            assertIs<Restore.OpenResult.Ready>(restore.open(folder.uriOf("backup.pdbak"), keks.secret()))
            assertIs<Restore.Result.Done>(restore.run(RestoreMode.REPLACE))
            assertEquals(state.getValue("inBackup").split(",").toSet(), diary.ids())
            assertEquals(2, diary.readAllImages())
        }
    }

    @Test
    fun addPhotoAfterItsFile() = addPhotoKilled(inTransaction = false)

    @Test
    fun addPhotoInItsTransaction() = addPhotoKilled(inTransaction = true)

    /** Killed once the photo's file is written ([inTransaction]: inside the insert transaction instead). */
    private fun addPhotoKilled(inTransaction: Boolean) = runBlocking<Unit> {
        if (ProcessDeath.stage()) {
            ProcessDeath.fresh()
            val dek = sodium.randomBytes(32)
            val diary = DeathDiary(dek).also { it.holder.createEmpty() }
            val entry = EntryRepository(diary.holder).create(title = "có ảnh", body = "x").id
            val first = addPhotos(diary, diary.files, PhotoRepository(diary.holder)).add(entry, listOf("1"))
            assertIs<AddPhotos.Result.Done>(first)
            ProcessDeath.save(diaryState(dek, listOf(entry)) + ("entry" to entry))
            val killingFiles = object : AttachmentStore by diary.files {
                override fun write(attachmentId: String, plaintext: ByteArray) =
                    diary.files.write(attachmentId, plaintext).also { if (!inTransaction) ProcessDeath.kill() }
            }
            val photos = PhotoRepository(diary.holder)
            val killingRows = object : PhotoStore by photos {
                override suspend fun insert(photo: NewPhoto, max: Int, check: () -> Unit) =
                    photos.insert(photo, max) {
                        check()
                        ProcessDeath.kill() // inside the transaction, before the row is inserted
                    }
            }
            addPhotos(diary, killingFiles, if (inTransaction) killingRows else photos).add(entry, listOf("2"))
            fail("the photo was added before the kill")
        }
        checkStage { state, diary ->
            val entry = state.getValue("entry")
            val photos = PhotoRepository(diary.holder)
            assertEquals(1, photos.count(entry), "only the photo added before the kill")
            assertDiaryIntact(state, diary)
            assertEquals(1, ProcessDeath.attachmentFileNames().size - diary.referenced().size, "one orphan file")
            sweepOrphans(diary)
            assertIs<AddPhotos.Result.Done>(addPhotos(diary, diary.files, photos).add(entry, listOf("3")))
            assertEquals(2, photos.count(entry))
        }
    }

    @Test
    fun importPackage() = runBlocking<Unit> {
        if (ProcessDeath.stage()) {
            ProcessDeath.fresh()
            val dek = sodium.randomBytes(32)
            val diary = DeathDiary(dek).also { it.holder.createEmpty() }
            val ids = diary.seed(count = 3, images = 1, imageBytes = IMAGE_BYTES)
            // TEST FIXTURE ONLY: a random transfer password of this test diary
            val password = TestApp.randomPassword()
            val folder = FileFolder(ProcessDeath.docsDir)
            val uri = folder.create(folder.tree, "PrivateDiary-test.pdpkg")
            folder.openOutput(uri).use {
                val wrap = PackageWrap.TransferPassword(Password.fromChars(password), TestApp.FAST_KDF)
                PackageWriter().write(it, packageSource(), wrap)
            }
            ProcessDeath.save(diaryState(dek, ids) + ("transfer" to password))
            val import = import(diary, folder)
            assertIs<ImportPackage.OpenResult.Ready>(Password.fromChars(password).use { import.open(uri, it) })
            folder.inputHook = folder.bytes(uri).size - 2_000L to ProcessDeath::kill // pass 2, after the image
            import.run()
            fail("the import finished before the kill")
        }
        checkStage { state, diary ->
            val folder = FileFolder(ProcessDeath.docsDir)
            val import = import(diary, folder)
            assertDiaryIntact(state, diary)
            assertTrue(import.takeInterrupted(), "reported once after the restart: the diary is unchanged")
            sweepOrphans(diary)
            val uri = folder.uriOf("PrivateDiary-test.pdpkg")
            val transfer = state.getValue("transfer")
            assertIs<ImportPackage.OpenResult.Ready>(Password.fromChars(transfer).use { import.open(uri, it) })
            val done = assertIs<ImportPackage.Result.Done>(import.run())
            assertEquals(2, done.report.added)
        }
    }

    // --- the check stage -------------------------------------------------------------------------------------------

    /** Opens the test diary as the app does after a restart (the open-time clean-up runs), checks, then deletes it. */
    private suspend fun checkStage(block: suspend (Map<String, String>, DeathDiary) -> Unit) {
        try {
            val state = ProcessDeath.load()
            DeathDiary(ProcessDeath.unhex(state.getValue("dek"))).use { block(state, it) }
        } finally {
            ProcessDeath.clear()
        }
    }

    private suspend fun assertDiaryIntact(state: Map<String, String>, diary: DeathDiary) {
        assertEquals("ok", diary.integrity())
        assertEquals(state.getValue("ids").split(",").toSet(), diary.ids(), "no entry lost or half written")
        diary.readAllImages() // every row's file is there and decrypts
        assertTrue(ProcessDeath.attachmentFilesAreEncrypted(), "nothing plain in the image folder")
        assertTrue(diary.referenced().all { it in ProcessDeath.attachmentFileNames() })
    }

    /** The open-time sweep, as it will run once the grace time of the cut-short file is over. */
    private suspend fun sweepOrphans(diary: DeathDiary) {
        val referenced = diary.referenced()
        val later = System.currentTimeMillis() + AttachmentSweep.GRACE_MS + 60_000
        AttachmentSweep.sweep(ProcessDeath.attDir, referenced, later)
        assertEquals(referenced, ProcessDeath.attachmentFileNames(), "only the files of the rows are left")
    }

    // --- setup -----------------------------------------------------------------------------------------------------

    private fun diaryState(dek: ByteArray, ids: List<String>) =
        mapOf("dek" to ProcessDeath.hex(dek), "ids" to ids.joinToString(","))

    /** A keyfile in the test folder (the KEK copies of the backups must match it) and the diary of its DEK. */
    private fun newDiaryWithKeyfile(): Pair<DeathDiary, KeyfileService.Created> {
        ProcessDeath.fresh()
        val created = Password.fromChars(TestApp.randomPassword()).use { KeyfileService().create(it, TestApp.FAST_KDF) }
        created.recoveryKey.close()
        KeyfileStore(ProcessDeath.dir).write(created.keyfile)
        return DeathDiary(created.dek).also { it.holder.createEmpty() } to created
    }

    private fun keeper(diary: DeathDiary) = KekCopyKeeper(
        diary.settings, SodiumKekSealing(), diary.session, ProcessDeath.keyfiles(),
        CoroutineScope(SupervisorJob() + io), io,
    )

    private suspend fun keepKekCopies(diary: DeathDiary, created: KeyfileService.Created) {
        val keeper = keeper(diary)
        keeper.keepPassNow(created.passKek)
        keeper.keepRecoveryNow(created.recoveryKek)
    }

    private fun manualBackup(diary: DeathDiary, folder: FileFolder) = ManualBackup(
        keeper(diary), diary.engine(), folder, diary.settings, ProcessDeath.keyfiles(), diary.session, io,
    )

    private fun autoBackupRunner(folder: FileFolder): Pair<AutoBackupRunner, TempDekVault> {
        val watchdog = Watchdog(SystemClock::elapsedRealtime, ThreadTicker())
        val vault = TempDekVault(SystemClock::elapsedRealtime, watchdog)
        val environments = AndroidAutoBackupEnvironments(
            TestApp.context, ProcessDeath.keyfiles(), ProcessDeath.attDir, "test", FakeDisplayOutside(),
            fileName = ProcessDeath.DB,
        )
        val runner = AutoBackupRunner(
            vault, environments, folder, watchdog, SystemClock::elapsedRealtime, System::currentTimeMillis, io,
        )
        return runner to vault
    }

    private fun restore(diary: DeathDiary, folder: FileFolder) = Restore(
        AndroidRestoreReader(),
        folder,
        RoomRestoreTransactions(diary.holder),
        diary.files,
        diary.settings,
        BackupPasswordTries(folder, TestApp.get(), TestApp.get(), io),
        diary.session,
        io,
    )

    private fun import(diary: DeathDiary, folder: FileFolder) = ImportPackage(
        AndroidPackageImportReader(),
        folder,
        RoomRestoreTransactions(diary.holder),
        diary.files,
        diary.settings,
        diary.session,
        StatFsFreeSpace(ProcessDeath.attDir),
        io,
    )

    private fun addPhotos(diary: DeathDiary, files: AttachmentStore, store: PhotoStore): AddPhotos {
        val sha256 = Sha256()
        return AddPhotos(
            diary.session, store, files, AndroidPhotoCodec(), PhotoSource { _, _, _ -> jpeg() },
            sha256Hex = { bytes -> sha256.hash(bytes).joinToString("") { "%02x".format(it) } },
            newId = { Uuid7.generate() },
            clock = System::currentTimeMillis,
            io = io,
        )
    }

    /** A real JPEG for the photo pipeline (decoded, shrunk and re-encoded like a picked photo). */
    private fun jpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.rgb(sodium.randomBytes(1)[0].toInt() and 0xFF, 120, 200))
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
            .also { bitmap.recycle() }
    }

    /** Two items, one with an image, as the laptop exports them. */
    private fun packageSource(): PackageSource {
        val now = System.currentTimeMillis()
        val image = sodium.randomBytes(IMAGE_BYTES)
        val itemId = UUID.randomUUID().toString()
        val info = PackageAttachmentInfo(
            id = UUID.randomUUID().toString(), itemId = itemId, kind = "image", mime = "image/jpeg",
            size = image.size.toLong(), sha256 = ProcessDeath.hex(Sha256().hash(image)), createdAt = now,
        )
        val items = listOf(
            OutboxItem(
                itemId = itemId, entryDate = "2026-12-14", tzOffsetMin = 420, createdAt = now, updatedAt = now,
                title = "Từ laptop", body = "có ảnh", tags = listOf("thử"), attachmentIds = listOf(info.id),
            ),
            OutboxItem(
                itemId = UUID.randomUUID().toString(), entryDate = "2026-12-15", tzOffsetMin = 420,
                createdAt = now, updatedAt = now, title = "Không ảnh", body = "khác",
            ),
        )
        return object : PackageSource {
            override fun manifest() = PackageManifest(
                appVersion = "test", createdAt = now, deviceId = "desktop-test",
                counts = PackageCounts(items.size, 1), attachments = listOf(info),
            )

            override fun items() = items.asSequence()

            override fun openAttachment(id: String): InputStream = ByteArrayInputStream(image)
        }
    }

    // TEST FIXTURE ONLY: random keys of the test backup, not real secrets
    private class BackupKeks(val pass: ByteArray, val salt: ByteArray, val recovery: ByteArray) {
        fun wrap() = BackupWrapKeys.FromKeks(pass.copyOf(), salt.copyOf(), TestApp.FAST_KDF, recovery.copyOf())

        fun secret() = BackupSecret.WithKeks(pass.copyOf(), salt.copyOf(), TestApp.FAST_KDF, recovery.copyOf())

        fun state() = mapOf(
            "pass" to ProcessDeath.hex(pass),
            "salt" to ProcessDeath.hex(salt),
            "recovery" to ProcessDeath.hex(recovery),
        )

        companion object {
            fun of(state: Map<String, String>) = BackupKeks(
                ProcessDeath.unhex(state.getValue("pass")),
                ProcessDeath.unhex(state.getValue("salt")),
                ProcessDeath.unhex(state.getValue("recovery")),
            )
        }
    }

    private companion object {
        const val IMAGE_BYTES = 200_000
        const val KILL_AFTER_BYTES = 256L * 1024
        const val PHOTO_WIDTH = 1600
        const val PHOTO_HEIGHT = 1200
    }
}
