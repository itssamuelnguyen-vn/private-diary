package app.privatediary.ui.backup

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import app.privatediary.shared.backup.BackupSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** docs/design/android-ui.md, Ngôn ngữ L2, L3: backup summaries count with plurals and print dates by language. */
@RunWith(AndroidJUnit4::class)
class BackupTextsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun summary(entries: Int, photos: Int) =
        BackupSummary(entries, photos, 0, 0, "2025-12-14", "2026-12-13", 0L)

    @Test
    @Config(qualifiers = "+vi")
    fun vietnameseSummary() {
        compose.setContent { Text(summaryText(summary(14, 0), R.string.restore_summary)) }
        compose.onNodeWithText("Bản sao lưu dùng được: 14 bài, 0 ảnh, từ 14/12/2025 đến 13/12/2026.").assertExists()
    }

    @Test
    @Config(qualifiers = "+en")
    fun englishSummaryUsesSingularAndPlural() {
        compose.setContent { Text(summaryText(summary(1, 2), R.string.restore_summary)) }
        compose.onNodeWithText("The backup file is usable: 1 entry, 2 photos, from Dec 14, 2025 to Dec 13, 2026.")
            .assertExists()
    }
}
