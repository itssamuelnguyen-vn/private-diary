package app.privatediary.shared.crypto

import app.privatediary.shared.backup.refuseExisting
import app.privatediary.shared.backup.writeNew
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Golden files (SPEC 7.3): `fixtures/kekcopy-v1-pass.json` and `fixtures/kekcopy-v1-recovery.json` were written ONCE
 * by copy format version 1 and are committed. Every later version of the app must still open them: the copies in
 * settings_secure of a phone survive an app update.
 *
 * Regenerate only on purpose (it is a compatibility promise; it never overwrites):
 * `gradlew.bat :shared:jvmTest -PregenerateCryptoGolden --tests *KekCopyGoldenTest*`.
 */
class KekCopyGoldenTest {
    private fun resource(name: String): String =
        assertNotNull(javaClass.getResourceAsStream("/fixtures/$name"), "missing $name").use { it.readBytes() }
            .decodeToString()

    @Test
    fun `KEK copy format version 1 stays readable`() {
        KekCopies(sodium).openPass(dek(), resource(PASS_FILE)).use { copy ->
            assertContentEquals(passKek(), copy.kek)
            assertContentEquals(salt(), copy.salt)
            assertEquals(PARAMS, copy.params)
        }
        assertContentEquals(recoveryKek(), KekCopies(sodium).openRecovery(dek(), resource(RECOVERY_FILE)))
    }

    /** Pins the committed bytes: regenerated files (new random nonces) fail here, so they show in the diff. */
    @Test
    fun `the golden files are the ones committed`() {
        assertEquals(PASS_SHA256, Sha256(sodium).hash(resource(PASS_FILE).encodeToByteArray()).toHex())
        assertEquals(RECOVERY_SHA256, Sha256(sodium).hash(resource(RECOVERY_FILE).encodeToByteArray()).toHex())
    }

    /** Writes the fixtures; runs only with `-PregenerateCryptoGolden` (Gradle passes the directory). */
    @Test
    fun regenerate() {
        val dir = System.getProperty("crypto.golden.dir") ?: return
        val pass = File(dir, PASS_FILE)
        val recovery = File(dir, RECOVERY_FILE)
        refuseExisting(pass, recovery)
        val copies = KekCopies(sodium)
        val passText = copies.sealPass(dek(), PassKekCopy(passKek(), salt(), PARAMS))
        writeNew(pass) { it.write(passText.encodeToByteArray()) }
        writeNew(recovery) { it.write(copies.sealRecovery(dek(), recoveryKek()).encodeToByteArray()) }
    }

    private companion object {
        const val PASS_FILE = "kekcopy-v1-pass.json"
        const val RECOVERY_FILE = "kekcopy-v1-recovery.json"
        const val PASS_SHA256 = "fa5bc24cb9cc69f8c631f08c25d8e01c2789723382ba91aa865e1aedde8c4f79"
        const val RECOVERY_SHA256 = "22cf3acf263727d6a3f6d6898ba10766c0f37ed6fc4dadd698363f1591a9d319"

        /** The parameters the golden copy was written with (not a product default, which may change). */
        val PARAMS: KdfParams = KdfParams.of(3, 64L * 1024 * 1024)

        fun ByteArray.toHex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

        /** PUBLIC TEST FIXTURES (SPEC 6.7 exception): fixed byte patterns, not real secrets. */
        // TEST FIXTURE ONLY — not a real secret
        fun dek() = ByteArray(32) { (0x10 + it).toByte() }

        // TEST FIXTURE ONLY — not a real secret
        fun passKek() = ByteArray(32) { (0x60 + it).toByte() }

        // TEST FIXTURE ONLY — not a real secret
        fun salt() = ByteArray(16) { (0x30 + it).toByte() }

        // TEST FIXTURE ONLY — not a real secret
        fun recoveryKek() = ByteArray(32) { (0x80 + it).toByte() }
    }
}
