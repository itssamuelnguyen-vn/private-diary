package app.privatediary.shared.crypto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * SPEC 7.3: the copies of KEK_pass (with its salt and Argon2id parameters) and KEK_rec kept in settings_secure for
 * backups, sealed with kdf(DEK, id 2, "pdbackup"); the salt and parameters of KEK_pass are part of the AD, every seal
 * has a new random nonce. Every way a stored copy can be wrong throws and returns no key.
 */
class KekCopiesTest {
    private val copies = KekCopies(sodium)
    private val dek = sodium.randomBytes(Dek.SIZE_BYTES)

    private fun passCopy() = PassKekCopy(
        sodium.randomBytes(KekCopies.KEK_BYTES), sodium.randomBytes(KekCopies.SALT_BYTES), KdfParams.ANDROID_DEFAULT,
    )

    private fun edit(stored: String, change: (MutableMap<String, JsonElement>) -> Unit): String {
        val map = Json.parseToJsonElement(stored).jsonObject.toMutableMap()
        change(map)
        return JsonObject(map).toString()
    }

    private fun MutableMap<String, JsonElement>.bytes(field: String): ByteArray =
        Base64.decode(getValue(field).jsonPrimitive.content)

    private fun MutableMap<String, JsonElement>.setBytes(field: String, bytes: ByteArray) {
        put(field, JsonPrimitive(Base64.encode(bytes)))
    }

    @Test
    fun `a KEK_pass copy round-trips with its salt and parameters`() {
        val original = passCopy()
        copies.openPass(dek, copies.sealPass(dek, original)).use { opened ->
            assertContentEquals(original.kek, opened.kek)
            assertContentEquals(original.salt, opened.salt)
            assertEquals(original.params, opened.params)
        }
    }

    @Test
    fun `a KEK_rec copy round-trips`() {
        val kek = sodium.randomBytes(KekCopies.KEK_BYTES)
        assertContentEquals(kek, copies.openRecovery(dek, copies.sealRecovery(dek, kek)))
    }

    @Test
    fun `every seal uses a new nonce`() {
        val copy = passCopy()
        val nonces = (1..100).map { Json.parseToJsonElement(copies.sealPass(dek, copy)).jsonObject["nonce"].toString() }
        assertEquals(100, nonces.toSet().size)
        val kek = sodium.randomBytes(KekCopies.KEK_BYTES)
        assertNotEquals(copies.sealRecovery(dek, kek), copies.sealRecovery(dek, kek))
    }

    @Test
    fun `the copy is sealed with the pdbackup subkey of the DEK, not with the DEK itself`() {
        val kek = sodium.randomBytes(KekCopies.KEK_BYTES)
        val stored = Json.parseToJsonElement(copies.sealRecovery(dek, kek)).jsonObject.toMutableMap()
        val sealed = Sealed(stored.bytes("nonce"), stored.bytes("ct"))
        val ad = "pd-kekcopy-v1|recovery".encodeToByteArray()
        val subkey = Kdf(sodium).derive(dek, KdfContext.BACKUP)
        assertContentEquals(kek, Aead(sodium).open(subkey, sealed, ad))
        assertFailsWith<CryptoException.AuthenticationFailed> { Aead(sodium).open(dek, sealed, ad) }
    }

    @Test
    fun `a wrong DEK is rejected`() {
        val other = sodium.randomBytes(Dek.SIZE_BYTES)
        val pass = copies.sealPass(dek, passCopy())
        assertFailsWith<CryptoException.AuthenticationFailed> { copies.openPass(other, pass) }
        val rec = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        assertFailsWith<CryptoException.AuthenticationFailed> { copies.openRecovery(other, rec) }
    }

    @Test
    fun `a flipped bit in the nonce or the ciphertext is rejected`() {
        val stored = copies.sealPass(dek, passCopy())
        for (field in listOf("nonce", "ct")) {
            for (index in listOf(0, 23)) {
                val tampered = edit(stored) { it.setBytes(field, it.bytes(field).withBitFlipped(index)) }
                assertFailsWith<CryptoException.AuthenticationFailed>("$field[$index]") {
                    copies.openPass(dek, tampered)
                }
            }
        }
    }

    @Test
    fun `a flipped bit in a KEK_rec copy is rejected`() {
        val stored = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        for (field in listOf("nonce", "ct")) {
            for (index in listOf(0, 23)) {
                val tampered = edit(stored) { it.setBytes(field, it.bytes(field).withBitFlipped(index)) }
                assertFailsWith<CryptoException.AuthenticationFailed>("$field[$index]") {
                    copies.openRecovery(dek, tampered)
                }
            }
        }
    }

    @Test
    fun `a KEK_rec copy with a short ciphertext or a malformed field is rejected before decrypting`() {
        val stored = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        val bad = listOf(
            edit(stored) { it.setBytes("ct", it.bytes("ct").copyOf(KekCopies.KEK_BYTES + Aead.TAG_BYTES - 1)) },
            edit(stored) { it.setBytes("nonce", it.bytes("nonce").copyOf(Aead.NONCE_BYTES - 1)) },
            edit(stored) { it["extra"] = JsonPrimitive(1) },
            edit(stored) { it["v"] = JsonPrimitive(2) },
            edit(stored) { it.remove("ct") },
            edit(stored) { it["kdf"] = Json.parseToJsonElement("""{"alg":"argon2id13","ops":3,"mem":67108864}""") },
        )
        for ((i, text) in bad.withIndex()) {
            assertFailsWith<CryptoException.MalformedKekCopy>("case $i") { copies.openRecovery(dek, text) }
        }
    }

    @Test
    fun `Argon2id parameters below the SPEC limits are rejected before decrypting`() {
        val stored = copies.sealPass(dek, passCopy())
        for ((ops, mem) in listOf(1L to 64L * MIB, 3L to 16L * MIB)) {
            val weaker = edit(stored) {
                it["kdf"] = Json.parseToJsonElement("""{"alg":"argon2id13","ops":$ops,"mem":$mem}""")
            }
            assertFailsWith<CryptoException.KdfParamsOutOfRange>("ops $ops mem $mem") { copies.openPass(dek, weaker) }
        }
    }

    @Test
    fun `Base64 without padding or with non-zero pad bits is rejected`() {
        val stored = copies.sealPass(dek, passCopy())
        val salt = Json.parseToJsonElement(stored).jsonObject.getValue("salt").jsonPrimitive.content
        assertTrue(salt.endsWith("=="), "a 16-byte salt ends with two pad characters")
        // The last data character carries 2 data bits and 4 pad bits; flip the lowest pad bit.
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val lastData = alphabet.indexOf(salt[salt.length - 3])
        val padBitSet = alphabet[lastData xor 1]
        val variants = listOf(salt.dropLast(2), salt.dropLast(3) + padBitSet + "==")
        for ((i, text) in variants.withIndex()) {
            val changed = edit(stored) { it["salt"] = JsonPrimitive(text) }
            assertFailsWith<CryptoException.MalformedKekCopy>("variant $i") { copies.openPass(dek, changed) }
        }
    }

    @Test
    fun `a changed salt or Argon2id parameter is rejected, since both are in the AD`() {
        val stored = copies.sealPass(dek, passCopy())
        val newSalt = edit(stored) { it.setBytes("salt", sodium.randomBytes(KekCopies.SALT_BYTES)) }
        assertFailsWith<CryptoException.AuthenticationFailed> { copies.openPass(dek, newSalt) }
        for ((ops, mem) in listOf(4L to 64L * MIB, 3L to 32L * MIB)) {
            val newParams = edit(stored) {
                it["kdf"] = Json.parseToJsonElement("""{"alg":"argon2id13","ops":$ops,"mem":$mem}""")
            }
            assertFailsWith<CryptoException.AuthenticationFailed>("ops $ops mem $mem") {
                copies.openPass(dek, newParams)
            }
        }
    }

    @Test
    fun `a copy moved to the other slot is rejected`() {
        val pass = copies.sealPass(dek, passCopy())
        val rec = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        val passAsRec = edit(rec) { r ->
            val p = Json.parseToJsonElement(pass).jsonObject
            r["nonce"] = p.getValue("nonce")
            r["ct"] = p.getValue("ct")
        }
        assertFailsWith<CryptoException.AuthenticationFailed> { copies.openRecovery(dek, passAsRec) }
        val recAsPass = edit(pass) { p ->
            val r = Json.parseToJsonElement(rec).jsonObject
            p["nonce"] = r.getValue("nonce")
            p["ct"] = r.getValue("ct")
        }
        assertFailsWith<CryptoException.AuthenticationFailed> { copies.openPass(dek, recAsPass) }
    }

    @Test
    fun `a truncated copy is rejected before decrypting`() {
        val stored = copies.sealPass(dek, passCopy())
        val shortCt = edit(stored) {
            it.setBytes("ct", it.bytes("ct").copyOf(KekCopies.KEK_BYTES + Aead.TAG_BYTES - 1))
        }
        assertFailsWith<CryptoException.MalformedKekCopy> { copies.openPass(dek, shortCt) }
        val half = stored.substring(0, stored.length / 2)
        assertFailsWith<CryptoException.MalformedKekCopy> { copies.openPass(dek, half) }
        val rec = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        assertFailsWith<CryptoException.MalformedKekCopy> { copies.openRecovery(dek, rec.dropLast(1)) }
    }

    @Test
    fun `a malformed copy is rejected before decrypting`() {
        val stored = copies.sealPass(dek, passCopy())
        val bad = listOf(
            edit(stored) { it["extra"] = JsonPrimitive(1) },
            edit(stored) { it.remove("salt") },
            edit(stored) { it["v"] = JsonPrimitive(2) },
            edit(stored) { it["v"] = JsonPrimitive("1") },
            edit(stored) { it["kdf"] = Json.parseToJsonElement("""{"alg":"argon2i13","ops":3,"mem":67108864}""") },
            edit(stored) { it.setBytes("salt", sodium.randomBytes(KekCopies.SALT_BYTES - 1)) },
            edit(stored) { it.setBytes("nonce", sodium.randomBytes(Aead.NONCE_BYTES - 1)) },
            edit(stored) { it["ct"] = JsonPrimitive("not base64 !") },
            "[]",
            "",
            " ".repeat(KekCopies.MAX_STORED_CHARS + 1),
        )
        for ((i, text) in bad.withIndex()) {
            assertFailsWith<CryptoException.MalformedKekCopy>("case $i") { copies.openPass(dek, text) }
        }
    }

    @Test
    fun `only the exact text that was written is accepted, not another spelling of it`() {
        // Review 4b-1 #6: duplicate keys, quoted or padded numbers and extra spaces all parse to the same values.
        val stored = copies.sealPass(dek, passCopy())
        val ops = Regex(""""ops":3""").find(stored)!!.value
        val v1 = """{"v":1,"""
        val variants = listOf(
            stored.replaceFirst(v1, """{"v":2,"v":1,"""),
            stored.replaceFirst(ops, """"ops":"3""""),
            stored.replaceFirst(ops, """"ops":03"""),
            stored.replaceFirst(ops, """"ops":3e0"""),
            stored.replaceFirst(v1, """{"v":01,"""),
            stored.replaceFirst(",", ", "),
            " $stored",
        )
        for ((i, text) in variants.withIndex()) {
            assertNotEquals(stored, text, "variant $i must differ")
            assertFailsWith<CryptoException.MalformedKekCopy>("variant $i") { copies.openPass(dek, text) }
        }
        val rec = copies.sealRecovery(dek, sodium.randomBytes(KekCopies.KEK_BYTES))
        assertFailsWith<CryptoException.MalformedKekCopy> { copies.openRecovery(dek, rec.replaceFirst(",", " ,")) }
    }

    @Test
    fun `Argon2id parameters outside the SPEC limits are rejected`() {
        val stored = copies.sealPass(dek, passCopy())
        val tooBig = edit(stored) {
            it["kdf"] = Json.parseToJsonElement("""{"alg":"argon2id13","ops":3,"mem":2147483648}""")
        }
        assertFailsWith<CryptoException.KdfParamsOutOfRange> { copies.openPass(dek, tooBig) }
    }

    @Test
    fun `keys and salts of the wrong size are refused when sealing`() {
        val good = passCopy()
        assertFailsWith<CryptoException.InvalidInput> { copies.sealPass(ByteArray(31), good) }
        assertFailsWith<CryptoException.InvalidInput> {
            copies.sealPass(dek, PassKekCopy(ByteArray(31), good.salt, good.params))
        }
        assertFailsWith<CryptoException.InvalidInput> {
            copies.sealPass(dek, PassKekCopy(good.kek, ByteArray(15), good.params))
        }
        assertFailsWith<CryptoException.InvalidInput> { copies.sealRecovery(dek, ByteArray(33)) }
    }

    @Test
    fun `a wiped (all-zero) KEK or DEK is never sealed`() {
        val good = passCopy()
        assertFailsWith<CryptoException.InvalidInput> {
            copies.sealPass(dek, PassKekCopy(ByteArray(KekCopies.KEK_BYTES), good.salt, good.params))
        }
        assertFailsWith<CryptoException.InvalidInput> { copies.sealRecovery(dek, ByteArray(KekCopies.KEK_BYTES)) }
        assertFailsWith<CryptoException.InvalidInput> { copies.sealPass(ByteArray(Dek.SIZE_BYTES), good) }
        assertFailsWith<CryptoException.InvalidInput> {
            copies.sealRecovery(ByteArray(Dek.SIZE_BYTES), sodium.randomBytes(KekCopies.KEK_BYTES))
        }
    }

    @Test
    fun `a closed KEK_pass copy can be neither read nor sealed`() {
        val copy = passCopy()
        copy.close()
        assertFailsWith<IllegalStateException> { copy.kek }
        assertFailsWith<IllegalStateException> { copies.sealPass(dek, copy) }
        copy.close()
    }

    @Test
    fun `a KEK_pass copy prints no secret and is wiped when closed`() {
        val copy = passCopy()
        val kek = copy.kek
        assertEquals("PassKekCopy(***)", copy.toString())
        copy.close()
        assertTrue(kek.all { it == 0.toByte() })
        assertFalse(copy.salt.all { it == 0.toByte() }, "the salt is not secret and stays")
    }

    private companion object {
        const val MIB = 1024L * 1024
    }
}
