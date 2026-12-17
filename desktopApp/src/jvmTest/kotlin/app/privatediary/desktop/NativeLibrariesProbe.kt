package app.privatediary.desktop

import app.privatediary.shared.crypto.Sodium
import com.sun.jna.platform.win32.Kernel32

/** Run by [NativeLibrariesTest] in a JVM of its own: uses libsodium and JNA, then says so. */
object NativeLibrariesProbe {
    const val WORKS = "both libraries work"

    @JvmStatic
    fun main(args: Array<String>) {
        check(Sodium.primitives.randomBytes(1).size == 1)
        check(Kernel32.INSTANCE.GetCurrentProcessId() > 0)
        println(WORKS)
    }
}
