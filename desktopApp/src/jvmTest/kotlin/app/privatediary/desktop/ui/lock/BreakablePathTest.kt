package app.privatediary.desktop.ui.lock

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 7d-D K20: the OneDrive folder in the warning wraps after a backslash, never after "C:". */
class BreakablePathTest {
    @Test
    fun `breaks are allowed after each backslash and held after the drive`() {
        val path = """C:\Users\Sammy\OneDrive"""
        val shown = breakablePath(path)
        assertEquals(path, shown.filterNot { it == WORD_JOINER || it == ZERO_WIDTH_SPACE })
        assertEquals(WORD_JOINER, shown[2], "no break between the drive and its backslash")
        val backslashes = path.count { it == BACKSLASH }
        assertEquals(backslashes, shown.count { it == ZERO_WIDTH_SPACE })
        shown.forEachIndexed { i, ch -> if (ch == ZERO_WIDTH_SPACE) assertTrue(shown[i - 1] == BACKSLASH) }
    }

    private companion object {
        const val WORD_JOINER = '\u2060'
        const val ZERO_WIDTH_SPACE = '\u200B'
        const val BACKSLASH = '\\'
    }
}
