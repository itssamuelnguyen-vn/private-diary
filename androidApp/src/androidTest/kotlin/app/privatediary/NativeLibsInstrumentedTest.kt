package app.privatediary

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.SqlCipherSelfCheck
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 0 (SPEC 11.1): SQLCipher has FTS5. libsodium on Android is covered by crypto/SodiumAndroidInstrumentedTest.
 * Runs on a real device when a phone is plugged in
 * (`.\gradlew.bat connectedFullDebugAndroidTest`). No emulator.
 */
@RunWith(AndroidJUnit4::class)
class NativeLibsInstrumentedTest {

    @Test
    fun sqlcipherHasFts5() {
        val r = SqlCipherSelfCheck.run()
        assertTrue(r.cipherVersion.isNotEmpty(), "could not read cipher_version")
        assertTrue(r.hasFts5CompileOption, "PRAGMA compile_options lacks ENABLE_FTS5")
        assertTrue(r.fts5TableWorks, "FTS5 remove_diacritics: 'nhat ky' must find 'nhật ký'")
    }
}
