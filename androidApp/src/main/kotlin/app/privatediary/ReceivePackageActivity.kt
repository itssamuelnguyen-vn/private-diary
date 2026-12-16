package app.privatediary

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import app.privatediary.domain.IncomingPackage
import org.koin.core.context.GlobalContext

/**
 * "Open with" and "share" for a `.pdpkg` (SPEC 5.4, 9.1; phase 3f-2). Exported, draws nothing, reads nothing of the
 * file: it keeps the address in RAM ([IncomingPackage]), passes its own right to read it on to [MainActivity], brings
 * that to the front and is gone. So [MainActivity] itself never looks at an Intent of another app.
 *
 * Only a `content:` address is accepted, and none of this app's own. The right to read goes with the Intent that starts
 * [MainActivity] and lasts as long as that Activity; the Intent is otherwise the launcher's, so that the app has one
 * task and one Activity however it was opened.
 */
class ReceivePackageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = received(intent)
        if (uri != null) {
            GlobalContext.get().get<IncomingPackage>().offer(uri.toString())
            openApp(uri)
        } else {
            Toast.makeText(applicationContext, R.string.receive_package_refused, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    /**
     * A file that is shared is in the clip data, where Android puts it and where the right to read it goes along: no
     * extra of another app is unpacked here.
     */
    private fun received(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
        else -> null
    }?.takeIf(::isForeignContent)

    private fun isForeignContent(uri: Uri): Boolean {
        val authority = uri.authority.orEmpty().substringAfterLast('@')
        return uri.scheme == "content" && authority.isNotEmpty() && !authority.startsWith(packageName)
    }

    private fun openApp(uri: Uri) {
        val app = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(this, MainActivity::class.java)
            // The MainActivity there is, if any; a picker it had opened closes, as when the user cancels it.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val withFile = Intent(app).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        withFile.clipData = ClipData.newRawUri("", uri)
        try {
            startActivity(withFile)
        } catch (expected: SecurityException) {
            // The other app gave no right to read its file: the import screen says it cannot be read.
        }
        // Once more without the file: Android starts the app from Recents with the last of these. The one with the file
        // would fail there, since the right to read it is gone by then (review phase-3f-2 #1).
        startActivity(app)
    }
}
