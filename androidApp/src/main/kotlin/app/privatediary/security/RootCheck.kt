package app.privatediary.security

import android.os.Build
import java.io.File

/**
 * A simple guess whether the phone is rooted (SPEC 9.1, T8), only to warn: an app with root access can read the diary
 * while it is unlocked. Easy to fool, so never a protection and never a reason to refuse anything.
 */
object RootCheck {
    /** Where an su binary usually is. */
    private val SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/system/app/Superuser.apk",
    )

    /** True when the system is signed with test keys or an su binary is found. */
    fun looksRooted(tags: String? = Build.TAGS, exists: (String) -> Boolean = { File(it).exists() }): Boolean =
        tags.orEmpty().contains("test-keys") || SU_PATHS.any(exists)
}
