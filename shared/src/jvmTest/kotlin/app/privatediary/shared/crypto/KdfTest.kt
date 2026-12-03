package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** SPEC 6.1 (BLAKE2b KDF, 8-character context) and 6.2 (key tree contexts). */
class KdfTest {
    private val kdf = Kdf(sodium)

    @Test
    fun contextsMatchSpec() {
        assertEquals("pdrecov_", KdfContext.RECOVERY.label)
        assertEquals(1L, KdfContext.RECOVERY.subkeyId)
        assertEquals("pdsqlcph", KdfContext.SQLCIPHER.label)
        assertEquals(1L, KdfContext.SQLCIPHER.subkeyId)
        assertEquals("pdbackup", KdfContext.BACKUP.label)
        assertEquals(2L, KdfContext.BACKUP.subkeyId)
        KdfContext.entries.forEach { assertEquals(Kdf.CONTEXT_BYTES, it.label.encodeToByteArray().size) }
    }

    @Test
    fun deterministicAndSeparatedByContextAndId() {
        val master = sodium.randomBytes(Kdf.KEY_BYTES)
        val a = kdf.derive(master, KdfContext.RECOVERY)
        assertContentEquals(a, kdf.derive(master, KdfContext.RECOVERY))
        assertFalse(a.contentEquals(kdf.derive(master, KdfContext.SQLCIPHER)))
        assertFalse(a.contentEquals(kdf.deriveRaw(master, 2, KdfContext.RECOVERY.label, Kdf.KEY_BYTES)))
        assertFalse(a.contentEquals(kdf.derive(sodium.randomBytes(Kdf.KEY_BYTES), KdfContext.RECOVERY)))
    }

    @Test
    fun invalidInputsAreRejected() {
        assertFailsWith<CryptoException.InvalidInput> { kdf.derive(ByteArray(16), KdfContext.RECOVERY) }
        assertFailsWith<CryptoException.InvalidInput> {
            kdf.deriveRaw(sodium.randomBytes(Kdf.KEY_BYTES), 1, "short", Kdf.KEY_BYTES)
        }
        assertFailsWith<CryptoException.InvalidInput> {
            kdf.deriveRaw(sodium.randomBytes(Kdf.KEY_BYTES), 1, "pdrecov_", 8)
        }
    }
}

/**
 * Vectors computed INDEPENDENTLY with Python's hashlib.blake2b (not by this code):
 * crypto_kdf_derive_from_key = BLAKE2b(key=master, salt=LE64(id)||0^8, person=ctx||0^8).
 * PUBLIC FIXTURE: the master key is the bytes 0..31, not a real key (SPEC 6.7).
 * androidApp/src/androidTest has the same vectors to prove the Android binding gives the same results.
 */
class KnownAnswerTest {
    private val fixtureMaster = ByteArray(32) { it.toByte() }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test
    fun kdfMatchesIndependentBlake2b() {
        val kdf = Kdf(sodium)
        assertContentEquals(
            hex("8d801eb3dc5137a83751782b30dc3e036daec352b2c67f4b27f3466e72ab0bb4"),
            kdf.derive(fixtureMaster, KdfContext.RECOVERY),
        )
        assertContentEquals(
            hex("f5139e486e0b6136602befb8e6248d2db89b2d9f2ebf05d29cc30fa71cf32dff"),
            kdf.derive(fixtureMaster, KdfContext.SQLCIPHER),
        )
        assertContentEquals(
            hex("0c3934dd55358ac152be50248664c19d1a987456931dae8de06e5ea80911708b"),
            kdf.derive(fixtureMaster, KdfContext.BACKUP),
        )
    }

    @Test
    fun blake2bMatchesIndependentBlake2b() {
        assertContentEquals(
            hex("cb2f5160fc1f7e05a55ef49d340b48da2e5a78099d53393351cd579dd42503d6"),
            sodium.blake2b(32, fixtureMaster),
        )
    }

    @Test
    fun recoveryKeyDisplayMatchesSpecFormat() {
        // Base32(0..31) = AAAQEAYE...DYPQ (52 chars); check group = first 4 chars of Base32(BLAKE2b-256) = ZMXV.
        RecoveryKey.fromBytes(fixtureMaster.copyOf(), sodium).use { key ->
            assertEquals(
                "AAAQ EAYE AUDA OCAJ BIFQ YDIO B4IB CEQT CQKR MFYY DENB WHA5 DYPQ ZMXV",
                key.toDisplayString(),
            )
        }
    }
}
