package app.privatediary.security

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityManager

/**
 * The accessibility services other apps have turned on (SPEC 9.1, T3): such a service can read what is on the screen.
 * The only place that looks for them, for the settings and for the screens that show a recovery key.
 */
object AccessibilityServices {
    /**
     * A service that is on: [id] as Android names it, the [name] it gives itself, and the package of its [app], which a
     * service with a borrowed name cannot hide.
     */
    data class Running(val id: String, val name: String, val app: String)

    /** Those that came with the phone (TalkBack and the like, also once updated) are not listed. */
    fun ofOtherApps(context: Context): List<Running> {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return emptyList()
        val packages = context.packageManager
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .filterNot { it.resolveInfo.serviceInfo.applicationInfo.cameWithThePhone() }
            .map {
                val name = it.resolveInfo.loadLabel(packages).toString()
                Running(it.id, name, it.resolveInfo.serviceInfo.packageName)
            }
            .distinctBy { it.id }
    }

    private fun ApplicationInfo.cameWithThePhone() =
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
}
