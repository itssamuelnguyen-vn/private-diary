package app.privatediary.ui.search

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import app.privatediary.data.MATCH_END
import app.privatediary.data.MATCH_START

/**
 * [marked] (a title or a snippet of `SearchHit`) without its marks, the text between them in [style]. A mark without
 * its pair never fails and never shows: a cut snippet stays highlighted to its end, a lone end mark is dropped.
 */
internal fun snippetText(marked: String, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    var start = -1
    for (ch in marked) {
        when (ch) {
            MATCH_START -> if (start < 0) start = length
            MATCH_END -> {
                if (start in 0 until length) addStyle(style, start, length)
                start = -1
            }
            else -> append(ch)
        }
    }
    if (start in 0 until length) addStyle(style, start, length)
}
