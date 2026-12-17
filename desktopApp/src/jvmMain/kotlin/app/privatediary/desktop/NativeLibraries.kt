package app.privatediary.desktop

import app.privatediary.desktop.ui.S
import app.privatediary.shared.crypto.Sodium
import com.sun.jna.Native
import javax.swing.JOptionPane

/**
 * SPEC 5.6: the native libraries of the app (JNA's jnidispatch.dll, libsodium.dll) are loaded before anything else. One
 * that is missing, damaged or blocked by Windows (Smart App Control) is named in a dialog, and the app exits. Before,
 * a missing jnidispatch.dll ended the app before any window, without a word, and a blocked libsodium only failed at
 * the unlock. The dialog holds no diary content; no window of the app exists yet.
 */
internal object NativeLibraries {
    /** The libraries that failed to load, by file name; empty when all work. */
    fun missing(
        loadJna: () -> Unit = { check(Native.POINTER_SIZE > 0) },
        loadSodium: () -> Unit = { check(Sodium.primitives.randomBytes(1).size == 1) },
    ): List<String> = listOfNotNull(
        "jnidispatch.dll".takeUnless { loads(loadJna) },
        "libsodium.dll".takeUnless { loads(loadSodium) },
    )

    private fun loads(load: () -> Unit): Boolean = try {
        load()
        true
    } catch (expected: LinkageError) {
        false // missing, damaged or blocked; NoClassDefFoundError on a second try
    } catch (@Suppress("TooGenericExceptionCaught") expected: RuntimeException) {
        false // the library file named by the shortcut is not there (installedSodium), or lazysodium gave up
    }

    /** Names [missing] in a plain dialog and returns when it is closed. */
    fun tell(missing: List<String>) {
        val text = S.NATIVE_MISSING.format(missing.joinToString(", "))
        JOptionPane.showMessageDialog(null, text, S.APP_TITLE.text, JOptionPane.ERROR_MESSAGE)
    }
}
