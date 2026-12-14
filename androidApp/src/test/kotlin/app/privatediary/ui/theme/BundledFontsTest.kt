package app.privatediary.ui.theme

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * SPEC 9.3: the Android app bundles the very same font files as the desktop (same SHA-256), with their OFL licences.
 * The files are renamed only because `res/font` requires lower-case names.
 */
class BundledFontsTest {
    private val res = File("src/main/res")

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun `every bundled font matches the sha-256 recorded in the spec`() {
        val actual = EXPECTED.keys.associateWith { sha256(File(res, it)) }
        assertEquals(EXPECTED, actual)
    }

    @Test
    fun `res font holds exactly the recorded files`() {
        val files = File(res, "font").list().orEmpty().map { "font/$it" }.filter { it.endsWith(".ttf") }.toSet()
        assertEquals(EXPECTED.keys.filter { it.startsWith("font/") }.toSet(), files)
    }

    private companion object {
        val EXPECTED = mapOf(
            "font/bevietnampro_regular.ttf" to "cd1ef6e9d7db28ad5cdb88a65ccbe693870e60d340b791f349d248342b4fe4c3",
            "font/bevietnampro_medium.ttf" to "b60832bfa0fcd015158112c64d7e3fdad3b0c6287d1823f85a3103636e845268",
            "font/bevietnampro_semibold.ttf" to "bd8e27eb02720b9d91e59e4f10a90878643219f25ce6a8d9a4f06a8a88d3bb71",
            "font/bevietnampro_bold.ttf" to "7f738fe5c43c8872807b20e2d30d42163618de8a4daf7f48a939adac32c16847",
            "raw/ofl_bevietnampro.txt" to "6b7f8f73609a25ea78c891e34cf37b06f8a676b7ea986e941e43b009110f2a85",
            "font/lora_regular.ttf" to "c72a925082ba55885e7b4ead25d34a3c91fa44edda72a16a3a2983fc7fa7cef3",
            "font/lora_italic.ttf" to "1985f2fa49d675c3d88ca6a0b9161be38f955bec7efb025d2a5b68bc03e471fe",
            "font/lora_semibold.ttf" to "a9f5bbcebb6b53d53b6d7d571b2076f3db4931026693397200f69801b6701a81",
            "font/lora_bold.ttf" to "32baf740eac1bf3f257904a6cf89e4e067ca1566b375bf22f743a26fc88b3791",
            "font/lora_bolditalic.ttf" to "f448e41ab0bf529ec7bd4f8aef843eb4d33b5608c7ed0a53128ead588e6ea9e5",
            "raw/ofl_lora.txt" to "1d9a970809ac804b582a6ce7f0ebc4e7fefcbfd7ff6299cad35ee656a21be716",
        )
    }
}
