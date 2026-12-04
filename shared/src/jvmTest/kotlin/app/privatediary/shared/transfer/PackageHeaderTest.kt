package app.privatediary.shared.transfer

import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupReader
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.passwordKeys
import app.privatediary.shared.backup.sampleSource
import app.privatediary.shared.backup.writeBackup
import app.privatediary.shared.crypto.CountingSodium
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * SPEC 5.4, 6.1: the header says how the package key is wrapped; it is checked before any key derivation, and the
 * whole prefix (magic, version, header with the wrap method) is the AD of the first chunk.
 */
class PackageHeaderTest {
    private val pw = newPassword()
    private val pass = writePackage(samplePackage(1_000), passwordWrap(pw))

    @Test
    fun `rejects a header whose wrap method was changed`() {
        newPhone().use { phone ->
            val device = writePackage(samplePackage(1_000), PackageWrap.ToDevice(phone.publicKey))
            // The fields no longer fit the method.
            val passToDevice = withHeaderJson(pass) { it.replace(""""wrap":"pass"""", """"wrap":"device"""") }
            val deviceToPass = withHeaderJson(device) { it.replace(""""wrap":"device"""", """"wrap":"pass"""") }
            val unknown = withHeaderJson(pass) { it.replace(""""wrap":"pass"""", """"wrap":"other"""") }
            for (bad in listOf(passToDevice, deviceToPass, unknown)) {
                assertFailsWith<PackageException.MalformedHeader> {
                    PackageReader().wrapMethod(ByteArrayInputStream(bad))
                }
            }
            assertFailsWith<PackageException.MalformedHeader> {
                verifyPackage(passToDevice, PackageSecret.DeviceKey(phone))
            }
            assertFailsWith<PackageException.MalformedHeader> { verifyPackage(deviceToPass, passwordSecret(pw)) }

            // A well-formed header of the other method, taken from another package (same password): the key it
            // unwraps is not this package's, and the prefix (AD of the first chunk) changed.
            val otherPass = writePackage(samplePackage(1_000), passwordWrap(pw))
            val swapped = withHeaderJson(device) { headerJsonOf(otherPass) }
            assertFailsWith<PackageException.Corrupted> { verifyPackage(swapped, passwordSecret(pw)) }
        }
    }

    @Test
    fun `rejects out-of-range Argon2id parameters before running the KDF`() {
        val json = headerJsonOf(pass)
        val ops = Regex(""""ops":(\d+)""").find(json)!!.value
        val mem = Regex(""""mem":(\d+)""").find(json)!!.value
        for (bad in listOf(
            withHeaderJson(pass) { it.replace(ops, "\"ops\":1") },
            withHeaderJson(pass) { it.replace(ops, "\"ops\":11") },
            withHeaderJson(pass) { it.replace(mem, "\"mem\":${16L * 1024 * 1024}") },
            withHeaderJson(pass) { it.replace(mem, "\"mem\":${2L * 1024 * 1024 * 1024}") },
        )) {
            val sodium = CountingSodium()
            assertFailsWith<PackageException.UnsafeKdfParams> {
                verifyPackage(bad, passwordSecret(pw), PackageReader(sodium))
            }
            assertEquals(0, sodium.argon2Calls, "the KDF must not run")
        }
    }

    @Test
    fun `rejects a header over 64 KiB without reading it`() {
        val huge = withHeaderJson(pass) { it.dropLast(1) + ""","pad":"""" + "x".repeat(70_000) + """"}""" }
        assertFailsWith<PackageException.HeaderTooLarge> { verifyPackage(huge, passwordSecret(pw)) }
        val lying = pass.copyOf().also {
            it[6] = 0x7F
            it[7] = -1
        }
        assertFailsWith<PackageException.HeaderTooLarge> { verifyPackage(lying, passwordSecret(pw)) }
    }

    @Test
    fun `reports a newer format version`() {
        val e = assertFailsWith<PackageException.NewerVersion> {
            verifyPackage(pass.copyOf().also { it[5] = 2 }, passwordSecret(pw))
        }
        assertEquals(2, e.version)
    }

    @Test
    fun `never opens a backup as a package or a package as a backup`() {
        assertFailsWith<PackageException.NotAPackage> {
            verifyPackage(pass.copyOf().also { it[3] = 'B'.code.toByte() }, passwordSecret(pw))
        }
        assertFailsWith<PackageException.NotAPackage> { verifyPackage(ByteArray(3), passwordSecret(pw)) }
        // The two formats share an envelope but never open as each other.
        val backup = writeBackup(sampleSource(1_000), passwordKeys(pw, RecoveryKey.generate()))
        assertFailsWith<PackageException.NotAPackage> { verifyPackage(backup, passwordSecret(pw)) }
        assertFailsWith<BackupException.NotABackup> {
            BackupReader().verify(ByteArrayInputStream(pass), BackupSecret.WithPassword(Password.fromChars(pw)))
        }
    }

    @Test
    fun `rejects malformed, unknown or mismatched header fields`() {
        newPhone().use { phone ->
            val device = writePackage(samplePackage(1_000), PackageWrap.ToDevice(phone.publicKey))
            val sealed = Regex(""""wrap_device":\{"ct":"([^"]+)"\}""").find(headerJsonOf(device))!!.groupValues[1]
            val b64 = java.util.Base64.getEncoder()
            val raw = java.util.Base64.getDecoder().decode(sealed)
            val kdf = Regex(""""kdf":(\{[^}]*\})""").find(headerJsonOf(pass))!!.groupValues[1]
            val passCases = listOf(
                withHeaderJson(pass) { it.replace("argon2id13", "argon2i13") },
                withHeaderJson(pass) { it.replace(""""salt":"""", """"salt":"AAAA""") },
                withHeaderJson(pass) { it.replace(""""nonce":"""", """"nonce":"AAAA""") },
                withHeaderJson(pass) { it.replace(""""wrap_pass"""", """"wrap_other"""") },
                withHeaderJson(pass) { it.dropLast(1) + ""","wrap_device":{"ct":"$sealed"}}""" },
                withHeaderJson(pass) { it.dropLast(1) + ""","created_at":1}""" },
                withHeaderJson(pass) { "not json" },
            )
            for (bad in passCases) {
                assertFailsWith<PackageException.MalformedHeader> { verifyPackage(bad, passwordSecret(pw)) }
            }
            val deviceCases = listOf(
                withHeaderJson(device) { it.replace(sealed, b64.encodeToString(raw.copyOf(79))) },
                withHeaderJson(device) { it.replace(sealed, b64.encodeToString(raw + byteArrayOf(0))) },
                withHeaderJson(device) { it.replace(sealed, "%%%") },
                withHeaderJson(device) { it.dropLast(1) + ""","kdf":$kdf}""" },
            )
            for (bad in deviceCases) {
                assertFailsWith<PackageException.MalformedHeader> {
                    verifyPackage(bad, PackageSecret.DeviceKey(phone))
                }
            }
        }
    }

    @Test
    fun `rejects an explicit null for a field of the other wrap method`() {
        newPhone().use { phone ->
            val device = writePackage(samplePackage(1_000), PackageWrap.ToDevice(phone.publicKey))
            val deviceWithNulls = withHeaderJson(device) { it.dropLast(1) + ""","kdf":null,"wrap_pass":null}""" }
            assertFailsWith<PackageException.MalformedHeader> {
                PackageReader().wrapMethod(ByteArrayInputStream(deviceWithNulls))
            }
            assertFailsWith<PackageException.MalformedHeader> {
                verifyPackage(deviceWithNulls, PackageSecret.DeviceKey(phone))
            }
        }
        val passWithNull = withHeaderJson(pass) { it.dropLast(1) + ""","wrap_device":null}""" }
        assertFailsWith<PackageException.MalformedHeader> {
            PackageReader().wrapMethod(ByteArrayInputStream(passWithNull))
        }
    }

    @Test
    fun `rejects Argon2id memory over 256 MiB in a package before running the KDF`() {
        // SPEC 5.4: a package is opened on the phone; the desktop always writes 256 MiB.
        val mem = Regex(""""mem":(\d+)""").find(headerJsonOf(pass))!!.value
        val bad = withHeaderJson(pass) { it.replace(mem, "\"mem\":${256L * 1024 * 1024 + 1024}") }
        val sodium = CountingSodium()
        assertFailsWith<PackageException.UnsafeKdfParams> {
            verifyPackage(bad, passwordSecret(pw), PackageReader(sodium))
        }
        assertEquals(0, sodium.argon2Calls, "the KDF must not run")
    }

    @Test
    fun `accepts Argon2id memory of exactly 256 MiB in a package header`() {
        val mem = Regex(""""mem":(\d+)""").find(headerJsonOf(pass))!!.value
        val edge = withHeaderJson(pass) { it.replace(mem, "\"mem\":${256L * 1024 * 1024}") }
        assertEquals(WrapMethod.PASSWORD, PackageReader().wrapMethod(ByteArrayInputStream(edge)))
    }

    @Test
    fun `refuses to write a package with Argon2id memory over 256 MiB`() {
        val params = KdfParams.of(KdfParams.MIN_OPS, 512L * 1024 * 1024)
        val sodium = CountingSodium()
        assertFailsWith<PackageException.UnsafeKdfParams> {
            java.io.ByteArrayOutputStream().use {
                PackageWriter(sodium).write(it, samplePackage(1_000), passwordWrap(pw, params))
            }
        }
        assertEquals(0, sodium.argon2Calls, "the KDF must not run")
    }

    @Test
    fun `lets a header of exactly 64 KiB past the size check`() {
        // Regression guard for the edge: the padded header is still valid JSON; one byte more is refused unread.
        val json = headerJsonOf(pass)
        val pad = PackageLimits.HEADER_BYTES - json.encodeToByteArray().size
        val edge = withHeaderJson(pass) { "{" + " ".repeat(pad) + it.drop(1) }
        assertEquals(WrapMethod.PASSWORD, PackageReader().wrapMethod(ByteArrayInputStream(edge)))
        val over = withHeaderJson(pass) { "{" + " ".repeat(pad + 1) + it.drop(1) }
        assertFailsWith<PackageException.HeaderTooLarge> { PackageReader().wrapMethod(ByteArrayInputStream(over)) }
    }
}
