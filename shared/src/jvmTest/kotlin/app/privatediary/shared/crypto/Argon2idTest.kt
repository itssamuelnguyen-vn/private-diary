package app.privatediary.shared.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** SPEC 6.1 (parameters, limits when read from a file) and 10.1 group "Argon2id". */
class Argon2idTest {
    private val mib = 1024L * 1024

    @Test
    fun sameInputsGiveSameKeyAndDifferentSaltOrPasswordGivesDifferentKey() {
        val argon = Argon2id(sodium)
        val text = randomText()
        val salt = sodium.randomBytes(Argon2id.SALT_BYTES)
        val a = Password.fromChars(text).use { argon.deriveKey(it, salt, TEST_KDF) }
        val b = Password.fromChars(text).use { argon.deriveKey(it, salt, TEST_KDF) }
        val otherSalt = Password.fromChars(text).use {
            argon.deriveKey(it, sodium.randomBytes(Argon2id.SALT_BYTES), TEST_KDF)
        }
        val otherPassword = randomPassword().use { argon.deriveKey(it, salt, TEST_KDF) }
        assertEquals(Argon2id.KEY_BYTES, a.size)
        assertContentEquals(a, b)
        assertFalse(a.contentEquals(otherSalt))
        assertFalse(a.contentEquals(otherPassword))
    }

    @Test
    fun presetsMatchSpec() {
        assertEquals(KdfParams.of(3, 64 * mib), KdfParams.ANDROID_DEFAULT)
        assertEquals(KdfParams.of(4, 32 * mib), KdfParams.ANDROID_LOW)
        assertEquals(KdfParams.of(3, 256 * mib), KdfParams.DESKTOP)
    }

    @Test
    fun limitsAreInclusive() {
        KdfParams.of(2, 32 * mib)
        KdfParams.of(10, 1024 * mib)
    }

    @Test
    fun paramsOutsideLimitsAreRejected() {
        val bad = listOf(
            1L to 64 * mib, // ops < 2: security downgrade
            0L to 64 * mib,
            -3L to 64 * mib,
            11L to 64 * mib, // ops > 10: malicious file freezing the device
            3L to 32 * mib - 1, // mem < 32 MiB
            3L to 0L,
            3L to 1024 * mib + 1, // mem > 1 GiB
            3L to Long.MAX_VALUE,
        )
        for ((ops, mem) in bad) {
            assertFailsWith<CryptoException.KdfParamsOutOfRange>("ops=$ops mem=$mem") { KdfParams.of(ops, mem) }
        }
    }

    @Test
    fun wrongSaltSizeIsRejectedBeforeKdfRuns() {
        val counting = CountingSodium()
        val argon = Argon2id(counting)
        for (size in listOf(0, 15, 17, 32)) {
            assertFailsWith<CryptoException.InvalidInput> {
                randomPassword().use { argon.deriveKey(it, sodium.randomBytes(size), TEST_KDF) }
            }
        }
        assertEquals(0, counting.argon2Calls)
    }

    @Test
    fun calibrationFallsBackOnlyWhenSlowerThanBudget() {
        val preferred = KdfParams.ANDROID_DEFAULT
        val fallback = KdfParams.ANDROID_LOW
        assertEquals(fallback, Argon2id.chooseParams(1.6.seconds, preferred, fallback))
        assertEquals(fallback, Argon2id.chooseParams(1501.milliseconds, preferred, fallback))
        assertEquals(preferred, Argon2id.chooseParams(1.5.seconds, preferred, fallback))
        assertEquals(preferred, Argon2id.chooseParams(200.milliseconds, preferred, fallback))
    }

    @Test
    fun measureRunsTheKdfOnce() {
        val counting = CountingSodium()
        Argon2id(counting).measure(TEST_KDF)
        assertEquals(1, counting.argon2Calls)
    }
}
