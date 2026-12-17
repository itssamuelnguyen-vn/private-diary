@file:Suppress("ForbiddenImport") // A test reads the platform clipboard to check what the app put there.

package app.privatediary.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Parcel
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.hasTestTagPrefix
import app.privatediary.textOfTag
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Secret inputs (SPEC 6.6, 9.1):
 * - review finding 4: after submit, Ctrl+Z does not bring the password or recovery key back;
 * - review finding 5: the recovery key fields offer no Cut or Copy (Paste still works);
 * - the typed password, the typed and the displayed recovery key are not in the saved instance state.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SecretInputsInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun editableLength(tag: String): Int =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().single()
            .config.getOrNull(SemanticsProperties.EditableText)?.text?.length ?: 0

    private fun SemanticsNodeInteraction.undo() {
        performClick()
        performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
    }

    // --- Finding 4: undo history ---

    @Test
    fun wrongPasswordCannotBeRestoredWithUndo() {
        TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        node(UiTags.LOCK_PASSWORD).performTextInput(TestApp.randomPassword())
        node(UiTags.LOCK_SUBMIT).performClick()
        compose.waitForTag(UiTags.LOCK_ERROR, timeoutMs = 30_000)
        node(UiTags.LOCK_PASSWORD).undo()
        compose.waitForIdle()
        assertEquals(0, editableLength(UiTags.LOCK_PASSWORD), "Ctrl+Z restored the submitted password")
    }

    @Test
    fun mistypedRecoveryKeyCannotBeRestoredWithUndo() {
        val installed = TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_USE_RECOVERY)
        node(UiTags.LOCK_USE_RECOVERY).performClick()
        compose.waitForTag(UiTags.RECOVERY_INPUT)
        val almost = installed.recoveryKey.dropLast(1) + if (installed.recoveryKey.last() == 'A') "B" else "A"
        node(UiTags.RECOVERY_INPUT).performTextInput(almost)
        val password = TestApp.randomPassword()
        node(UiTags.PASSWORD).performTextReplacement(password)
        node(UiTags.PASSWORD_CONFIRM).performTextReplacement(password)
        node(UiTags.RECOVERY_SUBMIT).performScrollTo().performClick()
        compose.waitForTag(UiTags.RECOVERY_ERROR)
        for (tag in listOf(UiTags.RECOVERY_INPUT, UiTags.PASSWORD, UiTags.PASSWORD_CONFIRM)) {
            node(tag).undo()
            compose.waitForIdle()
            assertEquals(0, editableLength(tag), "Ctrl+Z restored the content of $tag")
        }
    }

    // --- Finding 5: clipboard ---

    @Test
    fun recoveryKeyFieldsOfferNoCutOrCopyButPaste() {
        TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_USE_RECOVERY)
        node(UiTags.LOCK_USE_RECOVERY).performClick()
        compose.waitForTag(UiTags.RECOVERY_INPUT)
        val clipboard = TestApp.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        TestApp.onMain { clipboard.setPrimaryClip(ClipData.newPlainText("test", "PUBLIC FIXTURE")) }

        val field = node(UiTags.RECOVERY_INPUT)
        field.performTextInput("ABCD EFGH IJKL")
        field.performTextInputSelection(TextRange(0, 14))
        compose.waitForIdle()
        val config = compose.onAllNodesWithTag(UiTags.RECOVERY_INPUT).fetchSemanticsNodes().single().config
        assertFalse(SemanticsActions.CopyText in config, "Copy is offered on the recovery key")
        assertFalse(SemanticsActions.CutText in config, "Cut is offered on the recovery key")
        assertTrue(SemanticsActions.PasteText in config, "Paste must stay possible")
        // Ctrl+C on a hardware keyboard does not reach the clipboard either.
        field.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        compose.waitForIdle()
        val clip = TestApp.onMain { clipboard.primaryClip?.getItemAt(0)?.text?.toString() }
        assertEquals("PUBLIC FIXTURE", clip)
    }

    // --- Saved instance state ---

    /**
     * The Activity's saved instance state, as bytes. Always the LAST step of a test: `ComponentActivity
     * .onSaveInstanceState` lowers its lifecycle to CREATED, after which the Compose test finds no UI (device run
     * 2026-12-04), and the app reacts to it as to a real stop (e.g. hides the recovery key, SPEC 4.1).
     */
    private fun savedStateBytes(): ByteArray {
        val bundle = Bundle()
        checkNotNull(scenario).onActivity {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(it, bundle)
        }
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            return parcel.marshall()
        } finally {
            parcel.recycle()
        }
    }

    private fun assertNotIn(saved: ByteArray, secret: String, what: String) {
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val found = saved.containsSequence(secret.toByteArray(charset))
            assertFalse(found, "$what found in the saved state ($charset)")
        }
    }

    @Test
    fun typedPasswordIsNotInTheSavedState() {
        TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        val typed = TestApp.randomPassword()
        node(UiTags.LOCK_PASSWORD).performTextInput(typed)
        assertNotIn(savedStateBytes(), typed, "the typed password")
    }

    @Test
    fun typedRecoveryKeyAndNewPasswordAreNotInTheSavedState() {
        val installed = TestApp.installKeyfile()
        launch()
        compose.waitForTag(UiTags.LOCK_USE_RECOVERY)
        node(UiTags.LOCK_USE_RECOVERY).performClick()
        compose.waitForTag(UiTags.RECOVERY_INPUT)
        val key = installed.recoveryKey
        val newPassword = TestApp.randomPassword()
        node(UiTags.RECOVERY_INPUT).performTextInput(key)
        node(UiTags.PASSWORD).performTextReplacement(newPassword)
        node(UiTags.PASSWORD_CONFIRM).performTextReplacement(newPassword)
        val saved = savedStateBytes()
        assertNotIn(saved, key, "the typed recovery key")
        assertNotIn(saved, key.replace(" ", ""), "the typed recovery key")
        assertNotIn(saved, newPassword, "the new password")
    }

    @Test
    fun newPasswordInOnboardingIsNotInTheSavedState() {
        launch()
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        node(UiTags.INTRO_CONTINUE).performClick()
        val password = TestApp.randomPassword()
        node(UiTags.PASSWORD).performTextReplacement(password)
        node(UiTags.PASSWORD_CONFIRM).performTextReplacement(password)
        assertNotIn(savedStateBytes(), password, "the new password")
    }

    /** Onboarding up to the displayed recovery key; returns its 14 groups. */
    private fun showRecoveryKey(): List<String> {
        launch()
        compose.waitForTag(UiTags.INTRO_CONTINUE)
        node(UiTags.INTRO_CONTINUE).performClick()
        val password = TestApp.randomPassword()
        node(UiTags.PASSWORD).performTextReplacement(password)
        node(UiTags.PASSWORD_CONFIRM).performTextReplacement(password)
        node(UiTags.PASSWORD_SUBMIT).performClick()
        compose.waitForTag(UiTags.RECOVERY_CONTINUE, timeoutMs = 30_000)
        return (0 until 14).map { compose.textOfTag(UiTags.RECOVERY_GROUP_PREFIX + it) }
    }

    @Test
    fun displayedRecoveryKeyIsNotInTheSavedState() {
        val groups = showRecoveryKey()
        val saved = savedStateBytes()
        assertNotIn(saved, groups.joinToString(""), "the recovery key")
        assertNotIn(saved, groups.joinToString(" "), "the recovery key")
        // A single 4-character group could appear by chance in binary data; three in a row cannot.
        assertNotIn(saved, groups.take(3).joinToString(""), "the first recovery key groups")
    }

    @Test
    fun recoveryKeyConfirmationFieldsOfferNoCutOrCopy() {
        showRecoveryKey()
        node(UiTags.RECOVERY_CONTINUE).performClick()
        compose.waitForTag(UiTags.CONFIRM_SUBMIT)
        val inputs = compose.onAllNodes(hasTestTagPrefix(UiTags.CONFIRM_INPUT_PREFIX)).fetchSemanticsNodes()
        assertTrue(inputs.isNotEmpty(), "no confirmation field")
        for (input in inputs) {
            assertFalse(SemanticsActions.CopyText in input.config)
            assertFalse(SemanticsActions.CutText in input.config)
        }
    }
}

private fun ByteArray.containsSequence(needle: ByteArray): Boolean =
    needle.isNotEmpty() && (0..size - needle.size).any { i -> needle.indices.all { j -> this[i + j] == needle[j] } }
