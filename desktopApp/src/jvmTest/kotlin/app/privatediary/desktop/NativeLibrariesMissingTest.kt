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
        // libsodium goes through JNA: with JNA broken only its library is named.
        assertEquals(listOf("jnidispatch.dll"), NativeLibraries.missing(blocked, blocked))
    }

    @Test
    fun `a library file the shortcut names but that is gone is named too`() {
        val gone = { throw IllegalStateException("libsodium is missing from the app folder") }
        assertEquals(listOf("libsodium.dll"), NativeLibraries.missing(ok, gone))
        assertEquals(listOf("jnidispatch.dll"), NativeLibraries.missing({ throw NoClassDefFoundError("Native") }, ok))
    }

    @Test
    fun `a jnidispatch of another version, a plain Error, is named`() {
        // What com.sun.jna.Native throws for a native library of another version.
        @Suppress("TooGenericExceptionThrown")
        val otherVersion = { throw Error("Incompatible JNA native library") }
        assertEquals(listOf("jnidispatch.dll"), NativeLibraries.missing(otherVersion, ok))
    }

    @Test
    fun `running out of memory is no library problem and goes up`() {
        kotlin.test.assertFailsWith<OutOfMemoryError> { NativeLibraries.missing({ throw OutOfMemoryError() }, ok) }
    }
}
