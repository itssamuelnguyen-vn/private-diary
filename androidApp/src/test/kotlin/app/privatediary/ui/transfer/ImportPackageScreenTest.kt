package app.privatediary.ui.transfer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import app.privatediary.domain.FakeAttachmentStore
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.FakePackage
import app.privatediary.domain.FakePackageReader
import app.privatediary.domain.FakeRestoreStore
import app.privatediary.domain.FakeRestoreTransactions
import app.privatediary.domain.ImportPackage
import app.privatediary.domain.IncomingPackage
import app.privatediary.domain.StoreSettings
import app.privatediary.domain.entry
import app.privatediary.domain.pkgItem
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.ui.TakeIncomingPackage
import app.privatediary.ui.UiTags
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 5.4 (phase 5d): the confirmation list comes from pass 1 and marks the entries already on the phone; the
 * sender's device id is never shown; after the import the user is asked whether to delete the package file, and
 * it is deleted only on a yes (owner's addition A), with the file name when the provider refuses.
 */
@RunWith(AndroidJUnit4::class)
class ImportPackageScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val session = SessionManager()
    private val store = FakeRestoreStore()
    private val documents = FakeDocuments()
    private val reader = FakePackageReader(FakePackage(listOf(pkgItem("i1", title = "Đi biển"), pkgItem("i2"))))
    private val import = ImportPackage(
        reader, documents, FakeRestoreTransactions(store, session), FakeAttachmentStore(),
        StoreSettings(store, session), session, { Long.MAX_VALUE }, Dispatchers.Unconfined,
    )
    private val uri = "content://test/PrivateDiary-20261215-0900.pdpkg"
    private val name = "PrivateDiary-20261215-0900.pdpkg"

    private fun text(id: Int) = compose.activity.getString(id)

    /** Shows the screen with the package picked and checked. */
    private fun checked(): ImportPackageViewModel {
        // TEST FIXTURE ONLY — not a real secret
        check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
        documents.create(uri, name, byteArrayOf(1))
        val vm = ImportPackageViewModel(import)
        compose.setContent { ImportPackageScreen(vm, onBack = {}) }
        vm.picked(uri)
        compose.waitForIdle()
        // TEST FIXTURE ONLY — not a real secret
        vm.withPassword(Password.fromChars("chuyen-giao-thu"))
        compose.waitForIdle()
        return vm
    }

    @Test
    fun theListShowsTheEntriesMarksTheOnesAlreadyHereAndNeverTheSenderId() {
        store.insertEntry(entry("i2"))
        checked()
        compose.onNodeWithTag(UiTags.IMPORT_SUMMARY).assertExists()
        compose.onNodeWithText("Đi biển").assertExists()
        val skipped = compose.onAllNodesWithText(text(R.string.import_line_skipped), substring = true)
        assertEquals(1, skipped.fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("desktop-test", substring = true).fetchSemanticsNodes().size)
        val save = compose.activity.resources.getQuantityString(R.plurals.import_confirm, 1, 1)
        compose.onNodeWithText(save).assertExists()
    }

    @Test
    fun nothingNewToSaveDisablesTheButton() {
        store.insertEntry(entry("i1"))
        store.insertEntry(entry("i2"))
        checked()
        compose.onNodeWithTag(UiTags.IMPORT_CONFIRM).assertIsNotEnabled()
    }

    @Test
    fun afterTheImportThePackageIsDeletedOnlyOnAYes() {
        checked()
        compose.onNodeWithTag(UiTags.IMPORT_CONFIRM).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_DELETE_ASK).assertExists()
        assertTrue(documents.exists(uri), "deleted before the user answered")
        compose.onNodeWithTag(UiTags.IMPORT_DELETE).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_DELETED).assertExists()
        assertFalse(documents.exists(uri))
    }

    @Test
    fun keepingThePackageLeavesTheFile() {
        checked()
        compose.onNodeWithTag(UiTags.IMPORT_CONFIRM).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_KEEP).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(documents.exists(uri))
        assertEquals(0, compose.onAllNodesWithText(text(R.string.import_delete)).fetchSemanticsNodes().size)
    }

    @Test
    fun aProviderThatRefusesTheDeletionGetsTheFileNamedForTheUser() {
        checked()
        compose.onNodeWithTag(UiTags.IMPORT_CONFIRM).performScrollTo().performClick()
        compose.waitForIdle()
        documents.canDelete = false
        compose.onNodeWithTag(UiTags.IMPORT_DELETE).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_NOT_DELETED).assertExists()
        assertEquals(1, compose.onAllNodesWithText(name, substring = true).fetchSemanticsNodes().size)
        assertTrue(documents.exists(uri))
    }

    /** Shows the import screen as the app does, with the diary open. */
    private fun opened(incoming: IncomingPackage): ImportPackageViewModel {
        // TEST FIXTURE ONLY — not a real secret
        check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
        val vm = ImportPackageViewModel(import)
        compose.setContent {
            TakeIncomingPackage(incoming, vm)
            ImportPackageScreen(vm, onBack = {})
        }
        compose.waitForIdle()
        return vm
    }

    @Test
    fun aPackageFromAnotherAppStartsAtThePasswordAndIsNeverOfferedForDeletion() {
        documents.create(uri, name, byteArrayOf(1))
        val incoming = IncomingPackage(session)
        val vm = opened(incoming)
        compose.runOnIdle { incoming.offer(uri) }
        compose.onNodeWithTag(UiTags.IMPORT_PASSWORD).assertExists()
        // TEST FIXTURE ONLY — not a real secret
        vm.withPassword(Password.fromChars("chuyen-giao-thu"))
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_CONFIRM).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.IMPORT_DONE).assertExists()
        compose.onNodeWithTag(UiTags.IMPORT_ELSEWHERE).assertExists()
        compose.onNodeWithTag(UiTags.IMPORT_DELETE_ASK).assertDoesNotExist()
        assertTrue(documents.exists(uri))
    }

    @Test
    fun aSecondPackageIsIgnoredAndSaidWhileOneIsBeingImported() {
        val second = "content://test/second.pdpkg"
        documents.create(uri, name, byteArrayOf(1))
        documents.create(second, "second.pdpkg", byteArrayOf(1))
        val incoming = IncomingPackage(session)
        val vm = opened(incoming)
        compose.runOnIdle { incoming.offer(uri) }
        compose.runOnIdle { incoming.offer(second) }
        compose.onNodeWithTag(UiTags.IMPORT_IGNORED).assertExists()
        assertEquals(uri, (vm.step as ImportStep.AskPassword).uri)
        compose.runOnIdle { vm.cancel() }
        compose.onNodeWithTag(UiTags.IMPORT_IGNORED).assertDoesNotExist()
        compose.runOnIdle { incoming.offer(second) }
        compose.waitForIdle()
        assertEquals(second, (vm.step as ImportStep.AskPassword).uri)
    }

    @Test
    fun aFileThatIsNoPackageOrCannotBeReadIsRefused() {
        val incoming = IncomingPackage(session)
        opened(incoming)
        compose.runOnIdle { incoming.offer("content://test/gone") }
        compose.onNodeWithTag(UiTags.IMPORT_ERROR).assertExists()
        compose.onNodeWithTag(UiTags.IMPORT_PASSWORD).assertDoesNotExist()
    }
}
