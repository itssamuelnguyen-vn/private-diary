package app.privatediary.desktop.security

/**
 * The Windows user account as a key holder (SPEC 5.1 step 4, 6.5): Windows DPAPI (`CryptProtectData` with
 * `CRYPTPROTECT_UI_FORBIDDEN`, no entropy, no description) protects KEK_dpapi so that only this Windows account on
 * this machine can unprotect it. Anyone who can sign in to that account can therefore open the app: the option is
 * off by default and the UI says so.
 *
 * Tests use a fake; the Windows implementation is `security.windows.WindowsDpapi`.
 */
interface WindowsAccountKey {
    /** False on other operating systems: the option is hidden. */
    val isAvailable: Boolean

    /** Protects [secret] for the current Windows account; never stores it. Throws [WindowsAccountKeyException]. */
    fun protect(secret: ByteArray): ByteArray

    /**
     * The secret protected in [blob]; the caller wipes it. Throws [WindowsAccountKeyException] when Windows refuses
     * (another account or machine, a reset Windows password, a damaged blob).
     */
    fun unprotect(blob: ByteArray): ByteArray

    companion object {
        /** No Windows account key (non-Windows platforms). */
        val NONE: WindowsAccountKey = object : WindowsAccountKey {
            override val isAvailable: Boolean = false

            override fun protect(secret: ByteArray): ByteArray = throw WindowsAccountKeyException(0)

            override fun unprotect(blob: ByteArray): ByteArray = throw WindowsAccountKeyException(0)
        }
    }
}

/** DPAPI failed. [errorCode] is the Win32 error code (0 when unavailable): shown to the user, never any data. */
class WindowsAccountKeyException(val errorCode: Int) : Exception("Windows account key failed: $errorCode")
