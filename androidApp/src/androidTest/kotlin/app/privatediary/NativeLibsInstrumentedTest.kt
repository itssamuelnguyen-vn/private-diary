package app.privatediary

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.SqlCipherSelfCheck
import app.privatediary.shared.crypto.SodiumSelfCheck
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 0 (SPEC 11.1): runs on a real device when a phone is plugged in
 * (`.\gradlew.bat connectedFullDebugAndroidTest`). No emulator.
 */
@RunWith(AndroidJUnit4::class)
class NativeLibsInstrumentedTest {

    @Test
    fun lazysodiumRunsOnAndroid() {
        assertNull(SodiumSelfCheck.run(), "libsodium step failed")
    }

    @Test
    fun sqlcipherHasFts5() {
        val r = SqlCipherSelfCheck.run()
        assertTrue(r.cipherVersion.isNotEmpty(), "could not read cipher_version")
        assertTrue(r.hasFts5CompileOption, "PRAGMA compile_options lacks ENABLE_FTS5")
        assertTrue(r.fts5TableWorks, "FTS5 remove_diacritics: 'nhat ky' must find 'nhật ký'")
    }
}
