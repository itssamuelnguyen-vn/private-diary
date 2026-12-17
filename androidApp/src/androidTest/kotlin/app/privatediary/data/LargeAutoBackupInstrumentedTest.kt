package app.privatediary.data

import android.os.StatFs
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.TestApp
import app.privatediary.data.backup.AndroidAutoBackupEnvironments
import app.privatediary.data.backup.ThreadTicker
import app.privatediary.domain.AutoBackupConfig
import app.privatediary.domain.AutoBackupPeriod
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.BackupKeys
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.SodiumKekSealing
import app.privatediary.domain.TempDekVault
import app.privatediary.domain.Watchdog
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 7.3, 10.4 (owner, 2026-12-17): the automatic backup of a large diary finishes within its deadline (60 s after
 * the lock, [TempDekVault.LIFETIME_MS]), timed. The real runner, the real SQLCipher file and image files, the real
 * deadline; only the folder is plain files ([FileFolder]). Run on the `benchmark` build with `-e bigBackup 1` (and
 * optionally `-e entries 1000 -e photos 500 -e photoKb 1750`); skipped without it. Needs about twice the photos'
 * size free (their files, then the backup).
 */
@RunWith(AndroidJUnit4::class)
class LargeAutoBackupInstrumentedTest {
    private val args = InstrumentationRegistry.getArguments()
    private val io = Dispatchers.IO

    @Test
    fun aLargeDiaryIsBackedUpAutomaticallyWithinTheDeadline() = runBlocking<Unit> {
        assumeTrue("no bigBackup argument", args.getString("bigBackup") != null)
        val entries = args.getString("entries")?.toInt() ?: DEFAULT_ENTRIES
        val photos = args.getString("photos")?.toInt() ?: DEFAULT_PHOTOS
        val photoBytes = (args.getString("photoKb")?.toInt() ?: DEFAULT_PHOTO_KB) * KB
        val needed = 2L * photos * photoBytes + MARGIN_BYTES
        val free = StatFs(TestApp.context.noBackupFilesDir.path).availableBytes
        assumeTrue("not enough free space: ${needed / MB} MB needed, ${free / MB} MB free", free > needed)
        ProcessDeath.fresh()
        try {
            val folder = FileFolder(ProcessDeath.docsDir)
            val dek = setUpDiary(folder, entries, photos, photoBytes)
            val watchdog = Watchdog(SystemClock::elapsedRealtime, ThreadTicker())
            val vault = TempDekVault(SystemClock::elapsedRealtime, watchdog)
            val environments = AndroidAutoBackupEnvironments(
                TestApp.context, ProcessDeath.keyfiles(), ProcessDeath.attDir, "test", FakeDisplayOutside(),
                fileName = ProcessDeath.DB,
            )
            val runner = AutoBackupRunner(
                vault, environments, folder, watchdog, SystemClock::elapsedRealtime, System::currentTimeMillis, io,
            )
            vault.put(dek) // what the lock hands over: the 60 s start now
            val start = SystemClock.elapsedRealtime()
            val outcome = runner.runOnce()
            val ms = SystemClock.elapsedRealtime() - start
            val size = folder.names().singleOrNull()?.let { File(ProcessDeath.docsDir, it).length() } ?: 0
            println(
                "PERF autobackup ${entries} entries, ${photos} photos of ${photoBytes / KB} KB, " +
                    "backup ${size / MB} MB: ${ms} ms, ${outcome}",
            )
            assertEquals(AutoBackupRunner.Outcome.DONE, outcome, "finished within the deadline")
            assertTrue(ms < TempDekVault.LIFETIME_MS, "${ms} ms")
        } finally {
            ProcessDeath.clear()
        }
    }

    /** The keyfile, the diary, the KEK copies and the folder setting; returns a copy of the DEK. */
    private suspend fun setUpDiary(folder: FileFolder, entries: Int, photos: Int, photoBytes: Int): ByteArray {
        val start = SystemClock.elapsedRealtime()
        val created = Password.fromChars(TestApp.randomPassword()).use {
            KeyfileService().create(it, TestApp.FAST_KDF)
        }
        created.recoveryKey.close()
        KeyfileStore(ProcessDeath.dir).write(created.keyfile)
        DeathDiary(created.dek).use { diary ->
            diary.holder.createEmpty()
            diary.seed(entries, photos, photoBytes, body = BODY)
            val keeper = KekCopyKeeper(
                diary.settings, SodiumKekSealing(), diary.session, ProcessDeath.keyfiles(),
                CoroutineScope(SupervisorJob() + io), io,
            )
            keeper.keepPassNow(created.passKek)
            keeper.keepRecoveryNow(created.recoveryKek)
            val config = AutoBackupConfig(folder.tree, AutoBackupPeriod.DAILY, AutoBackupConfig.DEFAULT_KEEP)
            diary.settings.put(BackupKeys.AUTO_CONFIG, config.encode())
        }
        println("PERF autobackup setup: ${SystemClock.elapsedRealtime() - start} ms")
        return created.dek
    }

    private companion object {
        const val DEFAULT_ENTRIES = 1_000
        const val DEFAULT_PHOTOS = 500
        const val DEFAULT_PHOTO_KB = 1_750 // a 2560 px photo after the pipeline; 500 of them made 877 MB (3a)
        const val KB = 1024
        const val MB = 1024L * 1024
        const val MARGIN_BYTES = 300 * MB
        val BODY = "Hôm nay trời đẹp, đi dạo bờ biển và ghi lại vài dòng. ".repeat(20)
    }
}
