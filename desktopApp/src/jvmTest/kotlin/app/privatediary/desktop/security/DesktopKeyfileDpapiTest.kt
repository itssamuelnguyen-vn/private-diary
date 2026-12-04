package app.privatediary.desktop.security

import app.privatediary.desktop.FakeWindowsAccountKey
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Sealed
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * SPEC 5.1 step 4, 6.5 (phase 5c): the `dpapi` slot of desktop_keyfile.json v1 is
 * `{"blob","nonce","ct"}`: DPAPI protects a random KEK_dpapi (blob), which wraps DEK_desktop with XChaCha20-Poly1305
 * under AD `pd-desktop-keywrap-v1|dpapi`.
 */
class DesktopKeyfileDpapiTest {
    private val keys = DesktopKeys(sodium, TEST_KDF)
    private val account = FakeWindowsAccountKey()

    private fun created() = password(randomPasswordText()).use { keys.create(it) }

    private fun withSlot(created: DesktopKeys.Created): DesktopKeyfile =
        created.keyfile.withDpapi(keys.wrapForWindowsAccount(created.dek, account))

    private fun json(kf: DesktopKeyfile): JsonObject =
        Json.parseToJsonElement(DesktopKeyfileCodec.encode(kf).decodeToString()).jsonObject

    private fun decode(obj: JsonElement) = DesktopKeyfileCodec.decode(obj.toString().encodeToByteArray())

    private fun JsonObject.withSlotField(field: String, value: JsonElement?): JsonObject {
        val slot = getValue("dpapi").jsonObject
        val changed = if (value == null) slot - field else slot + (field to value)
        return JsonObject(this + ("dpapi" to JsonObject(changed)))
    }

    private fun b64(size: Int) = JsonPrimitive(Base64.encode(ByteArray(size) { 1 }))

    @Test
    fun `the Windows account slot unwraps the same DEK`() {
        val c = created()
        val kf = withSlot(c)
        assertContentEquals(c.dek, keys.unlockWithWindowsAccount(kf, account))
    }

    @Test
    fun `the slot is written as blob, nonce and ct and reads back`() {
        val c = created()
        val kf = withSlot(c)
        val obj = json(kf)
        assertEquals(setOf("blob", "nonce", "ct"), obj.getValue("dpapi").jsonObject.keys)
        val decoded = DesktopKeyfileCodec.decode(DesktopKeyfileCodec.encode(kf))
        assertContentEquals(c.dek, keys.unlockWithWindowsAccount(decoded, account))
        assertContentEquals(DesktopKeyfileCodec.encode(kf), DesktopKeyfileCodec.encode(decoded))
    }

    @Test
    fun `KEK_dpapi is new for every slot and never written in clear`() {
        val c = created()
        val a = keys.wrapForWindowsAccount(c.dek, account)
        val b = keys.wrapForWindowsAccount(c.dek, account)
        assertFalse(a.blob.contentEquals(b.blob))
        assertFalse(a.wrapped.nonce.contentEquals(b.wrapped.nonce))
    }

    @Test
    fun `a keyfile without the slot has a null dpapi and refuses a Windows account unlock`() {
        val kf = created().keyfile
        assertNull(kf.dpapi)
        assertFailsWith<CryptoException.AuthenticationFailed> { keys.unlockWithWindowsAccount(kf, account) }
    }

    @Test
    fun `the password slot cannot be opened as the Windows account slot (AD differs)`() {
        val c = created()
        val kf = withSlot(c)
        val passAsDpapi = Sealed(kf.pass.wrapped.nonce, kf.pass.wrapped.ciphertext)
        val swapped = kf.withDpapi(DpapiSlot(kf.dpapi!!.blob, passAsDpapi))
        assertFailsWith<CryptoException.AuthenticationFailed> { keys.unlockWithWindowsAccount(swapped, account) }
    }

    @Test
    fun `a wrong KEK from Windows fails authentication`() {
        val c = created()
        val kf = withSlot(c)
        val otherBlob = FakeWindowsAccountKey.MARKER + sodium.randomBytes(32)
        val wrong = kf.withDpapi(DpapiSlot(otherBlob, kf.dpapi!!.wrapped))
        assertFailsWith<CryptoException.AuthenticationFailed> { keys.unlockWithWindowsAccount(wrong, account) }
    }

    @Test
    fun `a Windows refusal is passed on with its error code`() {
        val kf = withSlot(created())
        account.failWith = 5
        val e = assertFailsWith<WindowsAccountKeyException> { keys.unlockWithWindowsAccount(kf, account) }
        assertEquals(5, e.errorCode)
    }

    @Test
    fun `a password change keeps the Windows account slot`() {
        val pw = randomPasswordText()
        val c = password(pw).use { keys.create(it) }
        val kf = c.keyfile.withDpapi(keys.wrapForWindowsAccount(c.dek, account))
        val changed =
            password(pw).use { old -> password(randomPasswordText()).use { keys.changePassword(kf, old, it) } }
        assertContentEquals(c.dek, keys.unlockWithWindowsAccount(changed, account))
    }

    @Test
    fun `wrong sizes, missing or unknown fields in the slot are refused`() {
        val obj = json(withSlot(created()))
        val bad = listOf(
            obj.withSlotField("nonce", b64(23)),
            obj.withSlotField("nonce", b64(25)),
            obj.withSlotField("ct", b64(47)),
            obj.withSlotField("ct", b64(49)),
            obj.withSlotField("blob", b64(0)),
            obj.withSlotField("blob", b64(DpapiSlot.MAX_BLOB_BYTES + 1)),
            obj.withSlotField("blob", JsonPrimitive("not base64!")),
            obj.withSlotField("blob", null),
            obj.withSlotField("nonce", null),
            obj.withSlotField("ct", null),
            obj.withSlotField("extra", JsonPrimitive("x")),
            JsonObject(obj + ("dpapi" to JsonPrimitive("x"))),
        )
        for (o in bad) assertFailsWith<CryptoException.MalformedKeyfile>(o.toString()) { decode(o) }
    }

    @Test
    fun `the largest allowed blob is accepted`() {
        val obj = json(withSlot(created())).withSlotField("blob", b64(DpapiSlot.MAX_BLOB_BYTES))
        assertEquals(DpapiSlot.MAX_BLOB_BYTES, decode(obj).dpapi?.blob?.size)
    }

    @Test
    fun `toString hides the slot`() {
        val slot = withSlot(created()).dpapi!!
        assertEquals("DpapiSlot(***)", slot.toString())
    }

    private fun assertFalse(value: Boolean) = kotlin.test.assertFalse(value)
}
