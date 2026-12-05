package app.privatediary.desktop

import app.privatediary.desktop.security.DesktopKeyfileCodec
import app.privatediary.desktop.security.DesktopKeys
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Golden file of `desktop_keyfile.json` v1 with the Windows account slot defined in phase 5c (SPEC 6.5;
 * CONVENTION 2.5, 3.6). The slot's blob comes from [FakeWindowsAccountKey] (a real DPAPI blob only opens on the
 * machine that made it), so this checks the format, not Windows. The 5b golden (`desktop-v1/`, `dpapi: null`) stays
 * as it is and is still read by [DesktopGoldenTest].
 *
 * Regenerate only on purpose, never over an existing file:
 * `gradlew :desktopApp:jvmTest -PregenerateDesktopGolden --tests *DesktopDpapiGoldenTest*`
 */
class DesktopDpapiGoldenTest {
    private val account = FakeWindowsAccountKey()
    private val keys = DesktopKeys(sodium, TEST_KDF)

    @Test
    fun `a v1 keyfile with a Windows account slot stays readable`() {
        val regenerated = System.getProperty("desktop.golden.dir")?.let { Path.of(it).resolve(GOLDEN_DIR) }
        regenerated?.let(::generate)
        val file = regenerated?.resolve(KEYFILE)
            ?: Path.of(checkNotNull(javaClass.getResource("/fixtures/$GOLDEN_DIR/$KEYFILE")).toURI())

        val keyfile = DesktopKeyfileCodec.decode(file.readBytes())
        assertEquals(TEST_KDF, keyfile.kdf)
        assertNotNull(keyfile.dpapi)
        val byPassword = password(PASSWORD).use { keys.unlock(keyfile, it) }
        val byAccount = keys.unlockWithWindowsAccount(keyfile, account)
        assertContentEquals(byPassword, byAccount)
        assertContentEquals(file.readBytes(), DesktopKeyfileCodec.encode(keyfile))
    }

    /** Writes a fresh golden keyfile into [target]; refuses if it exists (golden files are immutable). */
    private fun generate(target: Path) {
        check(!target.exists()) { "Golden files exist already; they must never be overwritten" }
        val created = password(PASSWORD).use { keys.create(it) }
        val keyfile = created.keyfile.withDpapi(keys.wrapForWindowsAccount(created.dek, account))
        Files.createDirectories(target)
        Files.write(target.resolve(KEYFILE), DesktopKeyfileCodec.encode(keyfile), StandardOpenOption.CREATE_NEW)
    }

    private companion object {
        const val GOLDEN_DIR = "desktop-v1-dpapi"
        const val KEYFILE = "desktop_keyfile.json"

        // TEST FIXTURE ONLY — not a real secret
        const val PASSWORD = "golden desktop password v1 dpapi Đà Lạt"
    }
}
