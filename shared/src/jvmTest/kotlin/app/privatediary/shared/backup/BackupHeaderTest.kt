package app.privatediary.shared.backup

import app.privatediary.shared.crypto.CountingSodium
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** SPEC 6.1, 7.2: the header is checked before any key derivation; unknown versions and oversized headers stop. */
class BackupHeaderTest {
    private val pw = randomPasswordText()
    private val file = writeBackup(sampleSource(1_000), passwordKeys(pw, RecoveryKey.generate()))

    /** [file] with its header JSON replaced (lengths fixed up; the AD no longer matches, which is fine here). */
    private fun withHeaderJson(transform: (String) -> String): ByteArray {
        val json = transform(file.copyOfRange(10, streamStart(file)).decodeToString()).encodeToByteArray()
        val len = json.size
        val prefix = file.copyOfRange(0, 6) +
            byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte())
        return prefix + json + file.copyOfRange(streamStart(file), file.size)
    }

    private fun verify(bytes: ByteArray, sodium: CountingSodium = CountingSodium()) =
        BackupReader(sodium).verify(ByteArrayInputStream(bytes), BackupSecret.WithPassword(Password.fromChars(pw)))

    @Test
    fun argon2ParametersOutOfRangeAreRejectedBeforeTheKdf() {
        val json = file.copyOfRange(10, streamStart(file)).decodeToString()
        val ops = Regex(""""ops":(\d+)""").find(json)!!.value
        val mem = Regex(""""mem":(\d+)""").find(json)!!.value
        for (bad in listOf(
            withHeaderJson { it.replace(ops, "\"ops\":1") },
            withHeaderJson { it.replace(ops, "\"ops\":11") },
            withHeaderJson { it.replace(mem, "\"mem\":${16L * 1024 * 1024}") },
            withHeaderJson { it.replace(mem, "\"mem\":${2L * 1024 * 1024 * 1024}") },
        )) {
            val sodium = CountingSodium()
            assertFailsWith<BackupException.UnsafeKdfParams> { verify(bad, sodium) }
            assertEquals(0, sodium.argon2Calls, "the KDF must not run")
        }
    }

    @Test
    fun headerOver64KiB() {
        val huge = withHeaderJson { it.dropLast(1) + ""","pad":"""" + "x".repeat(70_000) + """"}""" }
        assertFailsWith<BackupException.HeaderTooLarge> { verify(huge) }
        // A length field that claims more than the limit is rejected without reading (or allocating) it.
        val lying = file.copyOf().also {
            it[6] = 0x7F
            it[7] = -1
        }
        assertFailsWith<BackupException.HeaderTooLarge> { verify(lying) }
    }

    @Test
    fun newerVersion() {
        val v2 = file.copyOf().also { it[5] = 2 }
        val e = assertFailsWith<BackupException.NewerVersion> { verify(v2) }
        assertEquals(2, e.version)
    }

    @Test
    fun notABackup() {
        assertFailsWith<BackupException.NotABackup> { verify(file.copyOf().also { it[3] = 'P'.code.toByte() }) }
        assertFailsWith<BackupException.NotABackup> { verify(ByteArray(3)) }
    }

    @Test
    fun malformedFields() {
        val cases = listOf(
            withHeaderJson { it.replace("argon2id13", "argon2i13") },
            withHeaderJson { it.replace(""""salt":"""", """"salt":"AAAA""") },
            withHeaderJson { it.replace(""""wrap_recovery"""", """"wrap_other"""") },
            withHeaderJson { "not json" },
        )
        for (bad in cases) assertFailsWith<BackupException.MalformedHeader> { verify(bad) }
    }

    @Test
    fun aHeaderOfExactly64KiBPassesTheSizeCheck() {
        // Regression guard for the edge. JSON white space keeps the fields valid; the changed prefix then fails the
        // first chunk's AD (Corrupted), which shows the 64 KiB header got past the size check. One byte more stops.
        val json = file.copyOfRange(10, streamStart(file)).decodeToString()
        val pad = BackupLimits.HEADER_BYTES - json.encodeToByteArray().size
        assertFailsWith<BackupException.Corrupted> { verify(withHeaderJson { "{" + " ".repeat(pad) + it.drop(1) }) }
        assertFailsWith<BackupException.HeaderTooLarge> {
            verify(withHeaderJson { "{" + " ".repeat(pad + 1) + it.drop(1) })
        }
    }
}
