package app.privatediary

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.SqlCipherSelfCheck
import app.privatediary.shared.crypto.SodiumSelfCheck
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Giai đoạn 0 (SPEC 11.1): chạy trên máy thật khi có điện thoại cắm vào
 * (`.\gradlew.bat connectedFullDebugAndroidTest`). Không dùng emulator.
 */
@RunWith(AndroidJUnit4::class)
class NativeLibsInstrumentedTest {

    @Test
    fun lazysodiumRunsOnAndroid() {
        assertNull(SodiumSelfCheck.run(), "bước libsodium bị lỗi")
    }

    @Test
    fun sqlcipherHasFts5() {
        val r = SqlCipherSelfCheck.run()
        assertTrue(r.cipherVersion.isNotEmpty(), "không đọc được cipher_version")
        assertTrue(r.hasFts5CompileOption, "PRAGMA compile_options không có ENABLE_FTS5")
        assertTrue(r.fts5TableWorks, "FTS5 remove_diacritics: 'nhat ky' phải tìm ra 'nhật ký'")
    }
}
