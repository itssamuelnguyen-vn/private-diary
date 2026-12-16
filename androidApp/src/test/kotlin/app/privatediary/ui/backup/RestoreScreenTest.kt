package app.privatediary.ui.backup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.BackupPasswordTries
import app.privatediary.domain.FakeAttachmentStore
import app.privatediary.domain.FakeBackup
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.FakeRestoreReader
import app.privatediary.domain.FakeRestoreStore
import app.privatediary.domain.FakeRestoreTransactions
import app.privatediary.domain.PasswordGate
import app.privatediary.domain.Restore
import app.privatediary.domain.StoreSettings
import app.privatediary.domain.entry
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupSettings
import app.privatediary.ui.UiTags
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 7.5 step 4 (phase 4b-3): after the full check, Gộp or Thay thế; Thay thế only once "THAY THẾ" is typed. An
 * empty diary (a new phone) offers a single "Khôi phục".
 */
@RunWith(AndroidJUnit4::class)
class RestoreScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val session = SessionManager()
    private val store = FakeRestoreStore()
    private val documents = FakeDocuments()
    private val io = Dispatchers.Unconfined
    private val restore = Restore(
        FakeRestoreReader(
            FakeBackup(
                settings = BackupSettings(mapOf("mood_enabled" to "false")),
                entries = listOf(entry("from-backup")),
            ),
        ),
        documents,
        FakeRestoreTransactions(store, session),
        FakeAttachmentStore(),
        StoreSettings(store, session),
        BackupPasswordTries(
            documents,
            FakeKeyfiles(),
            PasswordGate(FailedAttempts(InMemoryAttemptStore(), FakeClock()), io),
            io,
        ),
        session,
        io,
    )
    private val uri = "content://test/b.pdbak"

    /** Shows the screen with the file picked and checked. */
    private fun checked(): RestoreViewModel {
        // TEST FIXTURE ONLY — not a real secret
        check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
        documents.create(uri, "b.pdbak")
        val vm = RestoreViewModel(restore)
        compose.setContent { RestoreScreen(vm, afterSetup = false, onDone = {}, onBack = {}) }
        vm.picked(uri)
        // TEST FIXTURE ONLY — not a real secret
        vm.withPassword(Password.fromChars("x".repeat(12)))
        compose.waitForIdle()
        return vm
    }

    @Test
    fun replaceNeedsTheWordsTypedAndMergeDoesNot() {
        store.insertEntry(entry("on-phone"))
        checked()
        compose.onNodeWithTag(UiTags.RESTORE_SUMMARY).assertExists()
        val replace = compose.onNodeWithTag(UiTags.RESTORE_REPLACE)
        replace.assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.RESTORE_REPLACE_CONFIRM).performTextReplacement("THAY")
        replace.assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.RESTORE_REPLACE_CONFIRM).performTextReplacement("thay thế")
        replace.assertIsEnabled()
        compose.onNodeWithTag(UiTags.RESTORE_MERGE).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.RESTORE_DONE).assertExists()
        compose.onNodeWithTag(UiTags.RESTORE_SETTINGS).assertDoesNotExist()
        assertEquals(setOf("on-phone", "from-backup"), store.entries.keys)
    }

    @Test
    fun anEmptyDiaryOffersASingleRestore() {
        checked()
        compose.onNodeWithTag(UiTags.RESTORE_MERGE).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.RESTORE_INTO_EMPTY).performClick()
        compose.waitForIdle()
        assertEquals(setOf("from-backup"), store.entries.keys)
        compose.onNodeWithTag(UiTags.RESTORE_SETTINGS).assertExists()
        assertEquals("false", store.settings["mood_enabled"])
    }
}
