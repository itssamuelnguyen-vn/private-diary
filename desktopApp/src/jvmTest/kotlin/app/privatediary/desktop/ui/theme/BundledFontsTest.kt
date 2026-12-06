package app.privatediary.desktop.ui.theme

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr

/**
 * docs/design/desktop-ui.md section 3, SPEC 9.3: both typefaces are bundled with their OFL licences, used exactly as
 * published (SHA-256 recorded in SPEC 9.3), and draw Vietnamese letters with their own glyphs.
 */
class BundledFontsTest {
    private val expectedSha256 = mapOf(
        "BeVietnamPro-Regular.ttf" to "cd1ef6e9d7db28ad5cdb88a65ccbe693870e60d340b791f349d248342b4fe4c3",
        "BeVietnamPro-Medium.ttf" to "b60832bfa0fcd015158112c64d7e3fdad3b0c6287d1823f85a3103636e845268",
        "BeVietnamPro-SemiBold.ttf" to "bd8e27eb02720b9d91e59e4f10a90878643219f25ce6a8d9a4f06a8a88d3bb71",
        "BeVietnamPro-Bold.ttf" to "7f738fe5c43c8872807b20e2d30d42163618de8a4daf7f48a939adac32c16847",
        "Lora-Regular.ttf" to "c72a925082ba55885e7b4ead25d34a3c91fa44edda72a16a3a2983fc7fa7cef3",
        "Lora-Italic.ttf" to "1985f2fa49d675c3d88ca6a0b9161be38f955bec7efb025d2a5b68bc03e471fe",
        "Lora-SemiBold.ttf" to "a9f5bbcebb6b53d53b6d7d571b2076f3db4931026693397200f69801b6701a81",
        "Lora-Bold.ttf" to "32baf740eac1bf3f257904a6cf89e4e067ca1566b375bf22f743a26fc88b3791",
        "Lora-BoldItalic.ttf" to "f448e41ab0bf529ec7bd4f8aef843eb4d33b5608c7ed0a53128ead588e6ea9e5",
    )

    /** SPEC 9.3 pins the licence files too (review phase-5c-ui #5). */
    private val licenceSha256 = mapOf(
        "OFL-BeVietnamPro.txt" to "6b7f8f73609a25ea78c891e34cf37b06f8a676b7ea986e941e43b009110f2a85",
        "OFL-Lora.txt" to "1d9a970809ac804b582a6ce7f0ebc4e7fefcbfd7ff6299cad35ee656a21be716",
    )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `every font file is bundled unmodified`() {
        assertEquals(expectedSha256.keys, AppFonts.FILES.map { it.fileName }.toSet())
        for ((name, sha) in expectedSha256) {
            val bytes = assertNotNull(AppFonts.read(name), name)
            assertEquals(sha, sha256(bytes), name)
        }
    }

    @Test
    fun `both OFL licence files are bundled unmodified`() {
        for ((name, sha) in licenceSha256) {
            val bytes = assertNotNull(AppFonts.read(name), name)
            assertTrue(bytes.decodeToString().contains("SIL Open Font License, Version 1.1"), name)
            assertEquals(sha, sha256(bytes), name)
        }
    }

    @Test
    fun `every font file has its own glyphs for Vietnamese letters`() {
        val letters = "ặ ỡ ự Đ".filter { it != ' ' }
        for (file in AppFonts.FILES) {
            val typeface = FontMgr.default.makeFromData(Data.makeFromBytes(checkNotNull(AppFonts.read(file.fileName))))
            val glyphs = checkNotNull(typeface) { file.fileName }.getUTF32Glyphs(letters.codePoints().toArray())
            assertTrue(glyphs.all { it.toInt() != 0 }, "${file.fileName} lacks one of $letters")
        }
    }
}
