package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.WindowsAccountKey
import app.privatediary.desktop.security.WindowsAccountKeyException
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.platform.win32.Crypt32
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinCrypt.DATA_BLOB

/**
 * Windows DPAPI for the current user (SPEC 5.1 step 4, 6.5): `CryptProtectData` / `CryptUnprotectData` with
 * `CRYPTPROTECT_UI_FORBIDDEN`, no optional entropy and no description (the description would be stored in clear in
 * the blob). Native buffers holding a secret are zeroed before they are freed; the Java arrays returned belong to the
 * caller, who wipes them.
 */
class WindowsDpapi : WindowsAccountKey {
    override val isAvailable: Boolean = DesktopPlatform.isWindows

    override fun protect(secret: ByteArray): ByteArray {
        if (!isAvailable) throw WindowsAccountKeyException(0)
        val input = memoryOf(secret)
        val out = DATA_BLOB()
        try {
            val ok = Crypt32.INSTANCE.CryptProtectData(
                blobOf(input, secret.size), null, null, null, null, Win32.CRYPTPROTECT_UI_FORBIDDEN, out,
            )
            if (!ok) throw WindowsAccountKeyException(Native.getLastError())
            return out.pbData.getByteArray(0, out.cbData)
        } finally {
            input.clear()
            out.pbData?.let { Kernel32.INSTANCE.LocalFree(it) }
        }
    }

    override fun unprotect(blob: ByteArray): ByteArray {
        if (!isAvailable) throw WindowsAccountKeyException(0)
        val input = memoryOf(blob)
        val out = DATA_BLOB()
        try {
            val ok = Crypt32.INSTANCE.CryptUnprotectData(
                blobOf(input, blob.size), null, null, null, null, Win32.CRYPTPROTECT_UI_FORBIDDEN, out,
            )
            if (!ok) throw WindowsAccountKeyException(Native.getLastError())
            return out.pbData.getByteArray(0, out.cbData)
        } finally {
            out.pbData?.let {
                it.clear(out.cbData.toLong())
                Kernel32.INSTANCE.LocalFree(it)
            }
        }
    }

    override fun toString(): String = "WindowsDpapi"

    private fun memoryOf(bytes: ByteArray): Memory =
        Memory(maxOf(1, bytes.size).toLong()).apply { write(0, bytes, 0, bytes.size) }

    private fun blobOf(memory: Memory, size: Int): DATA_BLOB = DATA_BLOB().apply {
        cbData = size
        pbData = memory
    }
}
