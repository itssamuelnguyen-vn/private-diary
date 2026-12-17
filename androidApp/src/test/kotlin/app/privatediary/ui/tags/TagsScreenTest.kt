package app.privatediary.ui.tags

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.10: rename, colour, merge two tags, delete (entries stay). */
@RunWith(AndroidJUnit4::class)
class TagsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()

    @Test
    fun aNameOfMoreThan64CharactersCannotBeSaved() {
        val tag = runBlocking { tags.getOrCreate("Nhà") }
        val vm = TagsViewModel(tags, io = Dispatchers.Unconfined)
        compose.setContent { TagsScreen(vm, onBack = {}) }
        compose.waitForIdle()
        compose.onNodeWithTag(UiTags.TAG_RENAME_PREFIX + tag.id).performClick()
        compose.onNodeWithTag(UiTags.DIALOG_INPUT).performTextReplacement("a".repeat(65))
        compose.onNodeWithTag(UiTags.DIALOG_ERROR).assertExists()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.DIALOG_INPUT).performTextReplacement("a".repeat(64))
        compose.onNodeWithTag(UiTags.DIALOG_ERROR).assertDoesNotExist()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { tags.tags[tag.id]?.name == "a".repeat(64) }
    }

    @Test
    fun renameMergeColourDelete() {
        val (work, job, home) = runBlocking {
            Triple(tags.getOrCreate("Công việc"), tags.getOrCreate("Việc làm"), tags.getOrCreate("Nhà"))
        }
        tags.links += "e1" to job.id
        val vm = TagsViewModel(tags, io = Dispatchers.Unconfined)
        compose.setContent { TagsScreen(vm, onBack = {}) }
        compose.waitForIdle()

        compose.onNodeWithTag(UiTags.TAG_RENAME_PREFIX + home.id).performClick()
        compose.onNodeWithTag(UiTags.DIALOG_INPUT).performTextReplacement("công VIỆC")
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.onNodeWithTag(UiTags.DIALOG_ERROR).assertExists() // the name is taken
        compose.onNodeWithTag(UiTags.DIALOG_INPUT).performTextReplacement("Gia đình")
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { tags.tags[home.id]?.name == "Gia đình" }

        compose.onNodeWithTag(UiTags.TAG_COLOR_PREFIX + home.id + "_1").performClick()
        compose.awaitIdleUntil { tags.tags[home.id]?.color != null }

        compose.onNodeWithTag(UiTags.TAG_MERGE_PREFIX + job.id).performClick()
        compose.onNodeWithTag(UiTags.TAG_MERGE_TARGET_PREFIX + work.id).performClick()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { tags.tags[job.id] == null }
        assertEquals(setOf("e1" to work.id), tags.links.toSet())

        compose.onNodeWithTag(UiTags.TAG_DELETE_PREFIX + work.id).performClick()
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { tags.tags[work.id] == null }
        assertEquals(emptySet(), tags.links.toSet())
    }
}
