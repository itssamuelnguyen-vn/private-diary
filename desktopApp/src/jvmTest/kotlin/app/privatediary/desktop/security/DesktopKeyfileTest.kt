package app.privatediary.desktop.security

import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.keyfile.KeyfileService
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** SPEC 6.5: desktop_keyfile.json v1 and the DEK_desktop wrap (Argon2id, NFC, AD per slot). */
class DesktopKeyfileTest {
    private val keys = DesktopKeys(sodium, TEST_KDF)

    private fun create(pw: String) = password(pw).use { keys.create(it) }

    private fun unlock(kf: DesktopKeyfile, pw: String): ByteArray = password(pw).use { keys.unlock(kf, it) }

    private fun json(kf: DesktopKeyfile): JsonObject =
        Json.parseToJsonElement(DesktopKeyfileCodec.encode(kf).decodeToString()).jsonObject

    private fun decode(obj: JsonElement) = DesktopKeyfileCodec.decode(obj.toString().encodeToByteArray())

    private fun JsonObject.with(key: String, value: JsonElement) = JsonObject(this + (key to value))

    private fun JsonObject.without(key: String) = JsonObject(this - key)

    private fun JsonObject.withPass(field: String, value: JsonElement) =
        with("pass", JsonObject(getValue("pass").jsonObject + (field to value)))

    @Test
    fun `production parameters are the SPEC desktop ones`() {
        assertEquals(KdfParams.of(3, 256L * 1024 * 1024), DesktopKeys.DEFAULT_PARAMS)
        assertEquals(KdfParams.DESKTOP, DesktopKeys.DEFAULT_PARAMS)
    }

    @Test
    fun `create then unlock returns the same DEK`() {
        val pw = randomPasswordText()
        val created = create(pw)
        assertEquals(32, created.dek.size)
        assertEquals(TEST_KDF, created.keyfile.kdf)
        assertContentEquals(created.dek, unlock(created.keyfile, pw))
    }

    @Test
    fun `the file holds the v1 fields and a null dpapi slot only`() {
        val obj = json(create(randomPasswordText()).keyfile)
        assertEquals(setOf("v", "kdf", "pass", "dpapi"), obj.keys)
        assertEquals(JsonPrimitive(1), obj["v"])
        assertEquals(JsonNull, obj["dpapi"])
        assertEquals(JsonPrimitive("argon2id13"), obj.getValue("kdf").jsonObject["alg"])
        assertEquals(setOf("salt", "nonce", "ct"), obj.getValue("pass").jsonObject.keys)
    }

    @Test
    fun `encode then decode keeps every byte`() {
        val kf = create(randomPasswordText()).keyfile
        val bytes = DesktopKeyfileCodec.encode(kf)
        assertContentEquals(bytes, DesktopKeyfileCodec.encode(DesktopKeyfileCodec.decode(bytes)))
    }

    @Test
    fun `a wrong password is WrongPassword`() {
        val kf = create(randomPasswordText()).keyfile
        assertFailsWith<CryptoException.WrongPassword> { unlock(kf, randomPasswordText()) }
    }

    @Test
    fun `the same Vietnamese password typed composed or decomposed opens the keyfile`() {
        val composed = "mật khẩu " + randomPasswordText()
        val decomposed = java.text.Normalizer.normalize(composed, java.text.Normalizer.Form.NFD)
        assertFalse(composed == decomposed)
        val created = create(composed)
        assertContentEquals(created.dek, unlock(created.keyfile, decomposed))
    }

    @Test
    fun `a modified salt nonce or ciphertext byte does not open`() {
        val pw = randomPasswordText()
        val obj = json(create(pw).keyfile)
        for (field in listOf("salt", "nonce", "ct")) {
            val raw = Base64.decode(obj.getValue("pass").jsonObject.getValue(field).toString().trim('"'))
            raw[raw.size / 2] = (raw[raw.size / 2].toInt() xor 1).toByte()
            val tampered = decode(obj.withPass(field, JsonPrimitive(Base64.encode(raw))))
            assertFailsWith<CryptoException.WrongPassword>(field) { unlock(tampered, pw) }
        }
    }

    @Test
    fun `an Android keyfile pass slot does not open as a desktop slot`() {
        val pw = randomPasswordText()
        val android = password(pw).use { KeyfileService(sodium).create(it, TEST_KDF) }
        val crossed = DesktopKeyfile(android.keyfile.kdf, android.keyfile.pass)
        assertFailsWith<CryptoException.WrongPassword> { unlock(crossed, pw) }
    }

    @Test
    fun `change password uses a new salt and only the new password opens`() {
        val oldPw = randomPasswordText()
        val newPw = randomPasswordText()
        val created = create(oldPw)
        val changed = password(oldPw).use { o ->
            password(newPw).use { n -> keys.changePassword(created.keyfile, o, n) }
        }
        assertFalse(created.keyfile.pass.salt.contentEquals(changed.pass.salt))
        assertContentEquals(created.dek, unlock(changed, newPw))
        assertFailsWith<CryptoException.WrongPassword> { unlock(changed, oldPw) }
    }

    @Test
    fun `change password with a wrong old password is WrongPassword`() {
        val kf = create(randomPasswordText()).keyfile
        assertFailsWith<CryptoException.WrongPassword> {
            password(randomPasswordText()).use { o ->
                password(randomPasswordText()).use { n -> keys.changePassword(kf, o, n) }
            }
        }
    }

    @Test
    fun `malformed files are refused before any key derivation`() {
        val obj = json(create(randomPasswordText()).keyfile)
        val malformed = listOf(
            obj.with("extra", JsonPrimitive(1)),
            obj.without("dpapi"),
            obj.with("dpapi", JsonObject(mapOf("ct" to JsonPrimitive("AAAA")))),
            obj.without("pass"),
            obj.with("kdf", JsonObject(obj.getValue("kdf").jsonObject + ("alg" to JsonPrimitive("argon2i13")))),
            obj.withPass("salt", JsonPrimitive(Base64.encode(ByteArray(15)))),
            obj.withPass("nonce", JsonPrimitive(Base64.encode(ByteArray(23)))),
            obj.withPass("ct", JsonPrimitive(Base64.encode(ByteArray(47)))),
            obj.withPass("ct", JsonPrimitive("not base64!")),
            obj.with("v", JsonPrimitive("1")),
        )
        for (bad in malformed) {
            assertFailsWith<CryptoException.MalformedKeyfile>(bad.toString()) { decode(bad) }
        }
        val text = obj.toString()
        for (bytes in listOf(text.take(text.length / 2), "", "[]", "garbage").map { it.encodeToByteArray() }) {
            assertFailsWith<CryptoException.MalformedKeyfile> { DesktopKeyfileCodec.decode(bytes) }
        }
        assertFailsWith<CryptoException.MalformedKeyfile> {
            DesktopKeyfileCodec.decode(ByteArray(DesktopKeyfileCodec.MAX_BYTES + 1) { ' '.code.toByte() })
        }
    }

    @Test
    fun `another version is UnsupportedKeyfileVersion`() {
        val obj = json(create(randomPasswordText()).keyfile)
        for (v in listOf(0, 2)) {
            assertFailsWith<CryptoException.UnsupportedKeyfileVersion> { decode(obj.with("v", JsonPrimitive(v))) }
        }
    }

    @Test
    fun `KDF parameters outside SPEC 6_1 are refused`() {
        val obj = json(create(randomPasswordText()).keyfile)
        val kdf = obj.getValue("kdf").jsonObject
        val cases = listOf("ops" to 1L, "ops" to 11L, "mem" to 16L * 1024 * 1024, "mem" to 2048L * 1024 * 1024)
        for ((field, value) in cases) {
            val bad = obj.with("kdf", JsonObject(kdf + (field to JsonPrimitive(value))))
            assertFailsWith<CryptoException.KdfParamsOutOfRange>("$field=$value") { decode(bad) }
        }
    }

    @Test
    fun `toString never prints key material`() {
        val created = create(randomPasswordText())
        assertTrue("***" in created.toString())
        assertFalse(Base64.encode(created.keyfile.pass.wrapped.ciphertext) in created.keyfile.toString())
    }
}
