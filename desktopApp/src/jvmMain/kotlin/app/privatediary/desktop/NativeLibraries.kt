package app.privatediary.desktop

import app.privatediary.desktop.ui.S
import app.privatediary.shared.crypto.Sodium
import com.sun.jna.Native
import javax.swing.JOptionPane
import javax.swing.SwingUtilities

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
    ): List<String> = when {
        // libsodium is reached through JNA: with JNA broken only jnidispatch.dll is named.
        !loads(loadJna) -> listOf("jnidispatch.dll")
        !loads(loadSodium) -> listOf("libsodium.dll")
        else -> emptyList()
    }

    private fun loads(load: () -> Unit): Boolean = try {
        load()
        true
    } catch (e: VirtualMachineError) {
        throw e // out of memory and the like: not a library problem
    } catch (@Suppress("TooGenericExceptionCaught") expected: Error) {
        false // missing, damaged or blocked (LinkageError); a jnidispatch of another version is a plain Error
    } catch (@Suppress("TooGenericExceptionCaught") expected: RuntimeException) {
        false // the library file named by the shortcut is not there (installedSodium), or lazysodium gave up
    }

    /** Names [missing] in a plain dialog and returns when it is closed. */
    fun tell(missing: List<String>) {
        val text = S.NATIVE_MISSING.format(missing.joinToString(", "))
        SwingUtilities.invokeAndWait {
            JOptionPane.showMessageDialog(null, text, S.APP_TITLE.text, JOptionPane.ERROR_MESSAGE)
        }
    }
}
