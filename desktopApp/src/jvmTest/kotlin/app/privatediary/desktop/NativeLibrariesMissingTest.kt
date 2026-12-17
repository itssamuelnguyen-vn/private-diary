package app.privatediary.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

/** SPEC 5.6: which native library the start-up check names; loaders stand in for JNA and libsodium. */
class NativeLibrariesMissingTest {
    private val ok = {}

    @Test
    fun `both libraries load and nothing is named`() {
        assertEquals(emptyList(), NativeLibraries.missing(ok, ok))
    }

    @Test
    fun `a library Windows blocks, or that is missing, is named`() {
        val blocked = { throw UnsatisfiedLinkError("An Application Control policy has blocked this file") }
        assertEquals(listOf("libsodium.dll"), NativeLibraries.missing(ok, blocked))
        assertEquals(listOf("jnidispatch.dll", "libsodium.dll"), NativeLibraries.missing(blocked, blocked))
    }

    @Test
    fun `a library file the shortcut names but that is gone is named too`() {
        val gone = { throw IllegalStateException("libsodium is missing from the app folder") }
        assertEquals(listOf("libsodium.dll"), NativeLibraries.missing(ok, gone))
        assertEquals(listOf("jnidispatch.dll"), NativeLibraries.missing({ throw NoClassDefFoundError("Native") }, ok))
    }
}
