package app.privatediary.ui.search

import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakeTagStore
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.describeSaved
import app.privatediary.ui.hasTagPrefix
import app.privatediary.ui.isOnScreen
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** SPEC 4.7, docs/design/android-ui.md section 5.6: the field, the filters, highlighted results, the three messages. */
@RunWith(AndroidJUnit4::class)
class SearchScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)
    private val vm = SearchViewModel(entries, tags, Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()

    private fun add(title: String, body: String = "", day: Int = 1, mood: Int? = null) = runBlocking {
        entries.create(title = title, body = body, entryDate = LocalDate.of(2026, 12, day), mood = mood)
    }

    private fun show(fontScale: Float = 1f) = compose.setContent {
        Themed(fontScale) { SearchScreen(vm, NoPhotoLoader, onOpen = { calls += "open:$it" }) }
    }

    private fun type(text: String) {
        compose.onNodeWithTag(UiTags.SEARCH_FIELD).performTextInput(text)
        compose.waitForIdle()
        // viewModelScope runs on Robolectric's main looper, whose clock only moves when told to.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SearchViewModel.DEBOUNCE_MS))
        compose.waitUntil(WAIT_MS) { vm.state != SearchState.Idle }
        compose.waitForIdle()
    }

    private fun cards() = compose.onAllNodes(hasTagPrefix(UiTags.ENTRY_CARD_PREFIX)).fetchSemanticsNodes().size

    @Test
    @Config(qualifiers = "+vi")
    fun theFieldIsReadyToTypeAndNothingIsSearchedYet() {
        add("a")
        show()
        compose.onNodeWithTag(UiTags.SEARCH_FIELD).assertIsFocused()
        compose.onNodeWithText("Gõ để tìm, hoặc chọn một bộ lọc.").assertIsDisplayed()
        assertEquals(0, cards())
        assertTrue(entries.searches.isEmpty())
    }

    @Test
    fun resultsShowTheMatchHighlightedAndOpen() {
        val found = add("Đi biển", body = "**Sóng** lớn ở biển Đông")
        add("Ở nhà")
        show()
        type("biển")
        assertEquals(1, cards())
        val node = compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + found.id).fetchSemanticsNode()
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        assertTrue(texts.any { it.text == "Sóng lớn ở biển Đông" }, "no plain snippet in $texts")
        val highlighted = texts.flatMap { t -> t.spanStyles.map { t.text.substring(it.start, it.end) } }
        assertEquals(listOf("biển", "biển"), highlighted)
        compose.onNodeWithTag(UiTags.ENTRY_CARD_PREFIX + found.id).performClick()
        compose.runOnIdle { assertEquals(listOf("open:" + found.id), calls) }
    }

    @Test
    fun aResultShowsItsFirstPhotoLikeTheTimeline() {
        val with = add("biển có ảnh")
        val without = add("biển", day = 2)
        entries.firstPhotos[with.id] = "p1"
        show()
        type("biển")
        compose.onNodeWithTag(UiTags.TIMELINE_THUMB_PREFIX + with.id, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(UiTags.TIMELINE_THUMB_PREFIX + without.id, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+vi")
    fun nothingFoundSaysSoAndClearingStartsAgain() {
        add("a")
        show()
        type("zzz")
        compose.onNodeWithText("Không tìm thấy bài nào.").assertIsDisplayed()
        compose.onNodeWithTag(UiTags.SEARCH_CLEAR).performClick()
        compose.waitUntil(WAIT_MS) { vm.state == SearchState.Idle }
        compose.onNodeWithText("Gõ để tìm, hoặc chọn một bộ lọc.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+vi")
    fun moreThanTheLimitIsSaid() {
        repeat(3) { add("bài $it", day = it + 1) }
        entries.searchLimit = 2
        show()
        type("bài")
        assertEquals(2, cards())
        compose.onNodeWithTag(UiTags.SEARCH_MORE).assertTextContains("Chỉ hiện 2 bài đầu. Hãy lọc thêm.")
    }

    @Test
    @Config(qualifiers = "+vi")
    fun aFailedSearchSaysSoInsteadOfCrashing() {
        entries.searchError = SQLiteException("test")
        show()
        type("a")
        compose.onNodeWithTag(UiTags.SEARCH_ERROR).assertIsDisplayed()
        compose.onNode(hasText("Không tìm được. Hãy thử lại.")).assertExists()
    }

    @Test
    fun theFiltersSearchWithoutText() {
        val happy = add("vui", mood = 5)
        add("buồn", mood = 1)
        runBlocking { tags.attach(happy.id, tags.getOrCreate("Nhà").id) }
        show()
        compose.onNodeWithTag(UiTags.SEARCH_MOOD).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SEARCH_MOOD_PREFIX + 5).performClick()
        compose.waitUntil(WAIT_MS) { vm.state != SearchState.Idle }
        compose.onNodeWithTag(UiTags.SEARCH_MOOD).assertIsSelected()
        assertEquals(1, cards())
        compose.onNodeWithTag(UiTags.SEARCH_TAG_PREFIX + "Nhà").performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SEARCH_TAG_PREFIX + "Nhà").assertIsSelected()
        assertEquals(1, cards())
        compose.onNodeWithTag(UiTags.SEARCH_MOOD).performScrollTo().performClick()
        compose.onNodeWithTag(UiTags.SEARCH_MOOD_ANY).performClick()
        compose.runOnIdle { assertEquals(null, vm.query.mood) }
    }

    @Test
    @Config(qualifiers = "+vi")
    fun theDateChipOpensThePickerAndShowsTheRange() {
        show()
        compose.onNodeWithTag(UiTags.SEARCH_DATE).performClick()
        compose.onNodeWithTag(UiTags.DATE_PICKER).assertIsDisplayed()
        compose.onNodeWithTag(UiTags.DATE_PICKER_CONFIRM).performClick()
        compose.runOnIdle { vm.setDates(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)) }
        compose.onNodeWithTag(UiTags.SEARCH_DATE).assertTextContains("1/12/2026 – 5/12/2026")
        compose.runOnIdle { vm.setDates(LocalDate.of(2026, 12, 1), null) }
        compose.onNodeWithTag(UiTags.SEARCH_DATE).assertTextContains("Từ 1/12/2026")
        compose.onNodeWithTag(UiTags.SEARCH_DATE).performClick()
        compose.onNodeWithTag(UiTags.SEARCH_DATE_CLEAR).performClick()
        compose.runOnIdle { assertEquals(null, vm.query.from) }
    }

    @Test
    fun atTheLargestFontTheFieldAndItsButtonsStayOnScreen() {
        show(fontScale = 2f)
        type("a")
        assertTrue(compose.isOnScreen(UiTags.SEARCH_FIELD), "field off screen")
        assertTrue(compose.isOnScreen(UiTags.SEARCH_CLEAR), "clear button off screen")
    }

    @Test
    fun nothingThatIsSearchedGoesIntoSavedState() {
        val registry = SaveableStateRegistry(restoredValues = null) { true }
        repeat(30) { add("bí mật $it", day = it % 28 + 1) }
        compose.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                Themed { SearchScreen(vm, NoPhotoLoader, onOpen = {}) }
            }
        }
        type("bí mật")
        val from = LocalDate.of(2026, 12, 1)
        compose.runOnIdle { vm.setDates(from, LocalDate.of(2026, 12, 28)) }
        compose.onNodeWithTag(UiTags.SEARCH_DATE).performClick() // the picker open, with the days searched
        compose.onNodeWithTag(UiTags.DATE_PICKER).assertIsDisplayed()
        val saved = describeSaved(compose.runOnUiThread { registry.performSave() })
        assertTrue(saved.length > 10, "nothing is saved at all, not even the scroll position: $saved")
        val millis = from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli().toString()
        for (secret in listOf("bí mật", "2026-12-01", millis)) assertFalse(secret in saved, "'$secret' is in $saved")
    }

    @Test
    fun theSearchViewModelHasNoSavedStateHandle() {
        val parameters = SearchViewModel::class.java.declaredConstructors.flatMap { it.parameterTypes.toList() }
        assertFalse(SavedStateHandle::class.java in parameters)
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
