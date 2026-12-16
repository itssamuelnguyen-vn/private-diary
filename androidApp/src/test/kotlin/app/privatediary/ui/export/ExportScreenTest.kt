package app.privatediary.ui.export

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.export.MarkdownZip
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.ExportPhoto
import app.privatediary.domain.FakeCrypto
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.FakeExportSource
import app.privatediary.domain.FakeKeyfiles
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.domain.PickerGate
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.exportEntry
import app.privatediary.domain.testKeeper
import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.components.AppPickers
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.ui.components.SaveKind
import app.privatediary.ui.settings.ReauthViewModel
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.5, 4.15 (phase 3e-2): nothing is created before the warning, the password and one more yes; the export then
 * goes straight into the document the user chose, and no file of the app holds any of it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ExportScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dispatcher = UnconfinedTestDispatcher()
    private val attempts = InMemoryAttemptStore()
    private val session = SessionManager()
    private val keyfiles = FakeKeyfiles()
    private val crypto = FakeCrypto(attempts)
    private val settings = FakeSecureSettings(session)
    private val keeper = testKeeper(settings, session, keyfiles, dispatcher)
    private val unlock =
        UnlockInteractor(keyfiles, crypto, FailedAttempts(attempts, FakeClock()), session, keeper, dispatcher)
    private val documents = FakeDocuments()
    private val source = FakeExportSource(
        exportEntry("Biển", photos = listOf(ExportPhoto("p1", "image/jpeg"), ExportPhoto("p2", "image/jpeg"))),
        exportEntry("Chợ"),
    ).apply { photos["p1"] = ByteArray(5_000) { 1 } }
    private val export = ExportMarkdown(source, MarkdownZip(), documents, settings, session, Dispatchers.Unconfined)
    private val gate = PickerGate(session, documents, CoroutineScope(Dispatchers.Unconfined))
    private val uri = "content://test/export"

    /** What the picker was asked to create. */
    private val asked = mutableListOf<Pair<SaveKind, String>>()

    @Before
    fun open() {
        // TEST FIXTURE ONLY — not a real secret
        check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))
    }

    private fun show(entryId: String? = null, answer: String? = uri, with: ExportMarkdown = export) {
        val vm = ExportViewModel(with, entryId) { LocalDate.of(2026, 12, 16) }
        val reauth = ReauthViewModel(unlock)
        val pickers = AppPickers(gate) { kind, name ->
            asked += kind to name
            if (answer != null) documents.create(answer, name)
            gate.onCreated(answer)
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppPickers provides pickers) {
                Themed { ExportScreen(vm, reauth, onBack = {}) }
            }
        }
    }

    private fun typePassword() {
        compose.onNodeWithTag(UiTags.CHECK_PASSWORD).performScrollTo().performTextInput("bất kỳ")
        compose.onNodeWithTag(UiTags.CHECK_SUBMIT).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun sayYes() = compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()

    private fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    /** Every file the app has anywhere, with its size and time. */
    private fun appFiles(): Map<String, Pair<Long, Long>> {
        val app = compose.activity.application
        val roots = listOfNotNull(app.dataDir, app.cacheDir, app.externalCacheDir, app.getExternalFilesDir(null))
        return roots.flatMap { it.walk().filter(File::isFile) }
            .associate { it.path to (it.length() to it.lastModified()) }
    }

    @Test
    fun nothingIsCreatedBeforeThePasswordAndOneMoreYes() {
        show()
        compose.onNodeWithText("NOT encrypted", substring = true).assertExists()
        crypto.passwordCorrect = false
        typePassword()
        compose.onNodeWithTag(UiTags.CHECK_ERROR).assertExists()
        assertEquals(1, attempts.stored.failures, "a wrong password is not counted")
        crypto.passwordCorrect = true
        typePassword()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, count(UiTags.DIALOG_CONFIRM))
        assertEquals(emptyList(), asked)
    }

    @Test
    fun theDiaryGoesIntoTheChosenDocumentAndNoFileOfTheAppChanges() {
        show()
        val before = appFiles()
        val during = mutableListOf<Map<String, Pair<Long, Long>>>()
        source.onEntry = { during += appFiles() }
        source.onPhoto = { during += appFiles() }
        typePassword()
        sayYes()
        compose.awaitIdleUntil { count(UiTags.EXPORT_DONE) == 1 }
        assertEquals(listOf(SaveKind.ZIP to "PrivateDiary-2026-12-16-markdown.zip"), asked)
        assertTrue(checkNotNull(documents.content(uri)).isNotEmpty())
        compose.onNodeWithTag(UiTags.EXPORT_LOST).assertExists() // p2 has no file
        assertEquals(4, during.size) // two entries, two photos
        assertTrue(during.all { it == before }, "a temporary file while it ran")
        assertEquals(before, appFiles(), "the export left something in a file of the app")
    }

    @Test
    fun oneEntryIsMarkdownOrAZipWhenItHasPhotos() {
        show(entryId = "e2")
        typePassword()
        sayYes()
        compose.awaitIdleUntil { count(UiTags.EXPORT_DONE) == 1 }
        assertEquals(listOf(SaveKind.MARKDOWN to "PrivateDiary-2026-12-16.md"), asked)
        assertTrue("# Chợ" in checkNotNull(documents.content(uri)).decodeToString())
    }

    @Test
    fun oneEntryWithPhotosIsAZip() {
        show(entryId = "e1")
        typePassword()
        sayYes()
        compose.awaitIdleUntil { count(UiTags.EXPORT_DONE) == 1 }
        assertEquals(SaveKind.ZIP, asked.single().first)
    }

    @Test
    fun givingUpInThePickerAsksForThePasswordAgain() {
        show(answer = null)
        typePassword()
        sayYes()
        compose.awaitIdleUntil { asked.size == 1 }
        compose.onNodeWithTag(UiTags.CHECK_PASSWORD).assertExists()
        assertFalse(documents.exists(uri))
    }

    @Test
    fun aCancelledExportIsClearedAwayBeforeAnotherCanBegin() {
        val release = CountDownLatch(1)
        // Far longer than the test takes, also on a slow machine: the export must not end by itself.
        source.onEntry = { if (it == 2) release.await(2, TimeUnit.MINUTES) }
        show(with = ExportMarkdown(source, MarkdownZip(), documents, settings, session, Dispatchers.IO))
        try {
            typePassword()
            sayYes()
            compose.awaitIdleUntil(SLOW_MS) { count(UiTags.EXPORT_BUSY) == 1 }
            compose.onNodeWithText("Cancel").performClick()
            compose.awaitIdleUntil(SLOW_MS) { count(UiTags.EXPORT_STOPPING) == 1 }
            assertEquals(0, count(UiTags.CHECK_PASSWORD))
            release.countDown()
            compose.awaitIdleUntil(SLOW_MS) { count(UiTags.CHECK_PASSWORD) == 1 }
            assertFalse(documents.exists(uri))
        } finally {
            release.countDown()
        }
    }

    @Test
    fun aFailureSaysWhatBecameOfTheFile() {
        source.onEntry = { if (it == 2) error("test") }
        documents.canDelete = false
        show()
        typePassword()
        sayYes()
        compose.awaitIdleUntil { count(UiTags.EXPORT_FAILED) == 1 }
        compose.onNodeWithText("Delete it yourself", substring = true).assertExists()
    }

    @Test
    fun anExportCutShortIsToldOnceAfterTheUnlock() {
        settings.values[ExportMarkdown.PENDING_KEY] = uri
        settings.values[ExportMarkdown.PENDING_NAME_KEY] = "a.zip"
        settings.values[ExportMarkdown.PENDING_STARTED_KEY] = uri
        documents.create(uri, "a.zip", byteArrayOf(1))
        compose.setContent { Themed { ExportInterruptedNotice(export, SessionState.Unlocked, ready = true) } }
        compose.awaitIdleUntil { count(UiTags.DIALOG_CONFIRM) == 1 }
        compose.onNodeWithText("a.zip", substring = true).assertExists()
        assertFalse(documents.exists(uri))
        sayYes()
        compose.awaitIdleUntil { count(UiTags.DIALOG_CONFIRM) == 0 }
    }

    private companion object {
        /** For a condition that waits for another thread, on a machine that is busy with other tests. */
        const val SLOW_MS = 30_000L
    }
}
