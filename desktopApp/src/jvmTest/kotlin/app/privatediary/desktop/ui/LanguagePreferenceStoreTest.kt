package app.privatediary.desktop.ui

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** docs/design/android-ui.md, Ngôn ngữ D1, SPEC 5.5: `ui_language.json`, strict, Vietnamese whenever unreadable. */
class LanguagePreferenceStoreTest {
    private val dir = Files.createTempDirectory("lang")
    private val file = dir.resolve(LanguagePreferenceStore.FILE_NAME)
    private val store = LanguagePreferenceStore(file)

    @Test
    fun `a missing file means vietnamese`() = assertEquals("vi", store.read())

    @Test
    fun `a written language is read back`() {
        store.write("en")
        assertEquals("en", store.read())
        assertEquals("""{"version":1,"language":"en"}""", Files.readString(file))
    }

    @Test
    fun `anything but the exact two fields reads as vietnamese`() {
        for (text in listOf(
            """{"version":1,"language":"fr"}""",
            """{"version":"1","language":"en"}""",
            """{"version":1,"language":"en","x":1}""",
            """not json""",
        )) {
            Files.writeString(file, text)
            assertEquals("vi", store.read(), text)
        }
    }

    @Test
    fun `an unsupported language is never written`() {
        assertFailsWith<IllegalArgumentException> { store.write("fr") }
    }
}
