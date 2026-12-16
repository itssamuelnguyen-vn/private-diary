package app.privatediary.ui.components

import android.app.Application
import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowToast

/** Review phase-3e-2 #9: with the Files app of Android turned off, a picker is said to be missing, never a crash. */
@RunWith(AndroidJUnit4::class)
class OpenPickerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val opened = mutableListOf<String?>()

    private fun launcher(missing: Boolean) = object : ActivityResultLauncher<String>() {
        override val contract: ActivityResultContract<String, *> = ActivityResultContracts.GetContent()

        override fun launch(input: String, options: ActivityOptionsCompat?) {
            if (missing) throw ActivityNotFoundException("test")
            opened += input
        }

        override fun unregister() = Unit
    }

    @Test
    fun aPickerThatIsThereOpens() {
        launcher(missing = false).openPicker(app, "a") { error("not missing") }
        assertEquals(listOf<String?>("a"), opened)
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun aMissingPickerIsSaidAndCountsAsCancelled() {
        var missing = 0
        launcher(missing = true).openPicker(app, "a") { missing++ }
        assertEquals(1, missing)
        assertEquals(app.getString(R.string.picker_missing), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun everyPickerIsOpenedThisWay() {
        val screens = File("src/main/kotlin").walk().filter { it.extension == "kt" && it.name != "AppPickers.kt" }
        val raw = screens.filter { file ->
            val text = file.readText()
            val picks = "OpenDocument" in text || "CreateDocument" in text
            // Everything that is launched there, except coroutines.
            picks && Regex("""(?<![sS]cope)\.launch\(""").containsMatchIn(text)
        }
        assertEquals(emptyList(), raw.map { it.name }.toList())
    }
}
