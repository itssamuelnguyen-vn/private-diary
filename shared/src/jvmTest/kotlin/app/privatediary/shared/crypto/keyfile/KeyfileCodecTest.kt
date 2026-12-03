package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CountingSodium
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.TEST_KDF
import app.privatediary.shared.crypto.randomPassword
import app.privatediary.shared.crypto.sodium
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** SPEC 6.2: keyfile.json v1 format and strict reading (the file is outside the database: untrusted input). */
class KeyfileCodecTest {
    private val service = KeyfileService(sodium)

    private fun sampleKeyfile(): Keyfile = randomPassword().use { service.create(it, TEST_KDF).keyfile }

    private fun json(kf: Keyfile): JsonObject =
        Json.parseToJsonElement(KeyfileCodec.encode(kf).decodeToString()).jsonObject

    private fun JsonObject.with(path: List<String>, value: JsonElement): JsonObject {
        val head = path.first()
        val newValue = if (path.size == 1) value else (this.getValue(head) as JsonObject).with(path.drop(1), value)
        return JsonObject(this.toMutableMap().apply { put(head, newValue) })
    }

    private fun JsonObject.without(key: String) = JsonObject(this.toMutableMap().apply { remove(key) })

    private fun JsonObject.bytes() = toString().encodeToByteArray()

    private fun b64(size: Int) = JsonPrimitive(Base64.encode(sodium.randomBytes(size)))

    private fun bio(alias: String, ivBytes: Int) =
        JsonObject(mapOf("alias" to JsonPrimitive(alias), "iv" to b64(ivBytes), "ct" to b64(48)))

    @Test
    fun encodesExactlyTheSpecShape() {
        val obj = json(sampleKeyfile())
        assertEquals(listOf("v", "kdf", "pass", "recovery", "bio"), obj.keys.toList())
        assertEquals(JsonPrimitive(1), obj["v"])
        assertEquals(JsonNull, obj["bio"])
        val kdf = obj.getValue("kdf").jsonObject
        assertEquals(JsonPrimitive("argon2id13"), kdf["alg"])
        assertEquals(JsonPrimitive(TEST_KDF.opsLimit), kdf["ops"])
        assertEquals(JsonPrimitive(TEST_KDF.memLimitBytes), kdf["mem"])
        assertEquals(listOf("salt", "nonce", "ct"), obj.getValue("pass").jsonObject.keys.toList())
        assertEquals(listOf("nonce", "ct"), obj.getValue("recovery").jsonObject.keys.toList())
    }

    @Test
    fun roundTripsIncludingBioSlot() {
        val kf = sampleKeyfile().withBio(BioSlot("pd_bio_v1", sodium.randomBytes(12), sodium.randomBytes(48)))
        val back = KeyfileCodec.decode(KeyfileCodec.encode(kf))
        assertEquals(kf.kdf, back.kdf)
        assertContentEquals(kf.pass.salt, back.pass.salt)
        assertContentEquals(kf.pass.wrapped.nonce, back.pass.wrapped.nonce)
        assertContentEquals(kf.pass.wrapped.ciphertext, back.pass.wrapped.ciphertext)
        assertContentEquals(kf.recovery.wrapped.nonce, back.recovery.wrapped.nonce)
        assertContentEquals(kf.recovery.wrapped.ciphertext, back.recovery.wrapped.ciphertext)
        assertEquals("pd_bio_v1", back.bio?.alias)
        assertContentEquals(kf.bio?.iv, back.bio?.iv)
        assertContentEquals(kf.bio?.ciphertext, back.bio?.ciphertext)
        assertNull(KeyfileCodec.decode(KeyfileCodec.encode(back.withBio(null))).bio)
    }

    @Test
    fun kdfParamsOutsideLimitsAreRejectedBeforeAnyKdfRuns() {
        val counting = CountingSodium()
        val obj = json(sampleKeyfile())
        val mib = 1024L * 1024
        val bad = listOf(1L to 64 * mib, 11L to 64 * mib, 3L to 32 * mib - 1, 3L to 1024 * mib + 1)
        for ((ops, mem) in bad) {
            val tampered = obj.with(listOf("kdf", "ops"), JsonPrimitive(ops))
                .with(listOf("kdf", "mem"), JsonPrimitive(mem))
            assertFailsWith<CryptoException.KdfParamsOutOfRange> { KeyfileCodec.decode(tampered.bytes()) }
        }
        assertEquals(0, counting.argon2Calls)
        assertEquals(KdfParams.MIN_OPS, TEST_KDF.opsLimit)
    }

    @Test
    fun unsupportedVersionIsRejected() {
        val obj = json(sampleKeyfile())
        assertFailsWith<CryptoException.UnsupportedKeyfileVersion> {
            KeyfileCodec.decode(obj.with(listOf("v"), JsonPrimitive(2)).bytes())
        }
    }

    @Test
    fun malformedContentIsRejected() {
        val obj = json(sampleKeyfile())
        val cases: List<Pair<String, ByteArray>> = listOf(
            "not JSON" to "{not json".encodeToByteArray(),
            "empty" to ByteArray(0),
            "array" to "[]".encodeToByteArray(),
            "missing v" to obj.without("v").bytes(),
            "v as string" to obj.with(listOf("v"), JsonPrimitive("1")).bytes(),
            "missing pass" to obj.without("pass").bytes(),
            "unknown field" to obj.with(listOf("hint"), JsonPrimitive("x")).bytes(),
            "other alg" to obj.with(listOf("kdf", "alg"), JsonPrimitive("argon2i13")).bytes(),
            "salt 15 B" to obj.with(listOf("pass", "salt"), b64(15)).bytes(),
            "salt 17 B" to obj.with(listOf("pass", "salt"), b64(17)).bytes(),
            "nonce 23 B" to obj.with(listOf("pass", "nonce"), b64(23)).bytes(),
            "ct 47 B" to obj.with(listOf("recovery", "ct"), b64(47)).bytes(),
            "ct 49 B" to obj.with(listOf("pass", "ct"), b64(49)).bytes(),
            "broken Base64" to obj.with(listOf("pass", "salt"), JsonPrimitive("@@@@")).bytes(),
            "bio iv 11 B" to obj.with(listOf("bio"), bio("pd_bio_v1", 11)).bytes(),
            "empty bio alias" to obj.with(listOf("bio"), bio("", 12)).bytes(),
            "over 64 KiB" to (obj.toString() + " ".repeat(KeyfileCodec.MAX_BYTES)).encodeToByteArray(),
        )
        for ((name, bytes) in cases) {
            assertFailsWith<CryptoException.MalformedKeyfile>(name) { KeyfileCodec.decode(bytes) }
        }
    }
}
