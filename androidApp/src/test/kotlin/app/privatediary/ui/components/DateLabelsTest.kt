package app.privatediary.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** docs/design/android-ui.md section 4: dates in the app's language from the string resources, never ISO. */
@RunWith(AndroidJUnit4::class)
class DateLabelsTest {
    private val sunday = LocalDate.of(2026, 12, 13)

    private fun labels(): DateLabels {
        val c = ApplicationProvider.getApplicationContext<Context>()
        val r = c.resources
        return DateLabels(
            r.configuration.locales[0],
            r.getString(R.string.date_long),
            r.getString(R.string.date_short_pattern),
            r.getString(R.string.date_numeric),
            r.getString(R.string.date_month_group),
            r.getString(R.string.date_short),
            r.getStringArray(R.array.weekdays_short).toList(),
        )
    }

    @Test
    @Config(qualifiers = "vi")
    fun `vietnamese dates read like a sentence`() {
        val l = labels()
        assertEquals("Chủ Nhật, 13 tháng 12, 2026", l.long(sunday))
        assertEquals("CN, 13/12", l.short(sunday))
        assertEquals("13/12/2026", l.numeric(sunday))
        assertEquals("THÁNG 12, 2026", l.month(sunday))
        assertEquals("CN", l.weekdayShort(sunday))
    }

    @Test
    @Config(qualifiers = "en")
    fun `english dates use english words and order`() {
        val l = labels()
        assertEquals("Sunday, December 13, 2026", l.long(sunday))
        assertEquals("Sun, Dec 13", l.short(sunday))
        assertEquals("Dec 13, 2026", l.numeric(sunday))
        assertEquals("DECEMBER 2026", l.month(sunday))
    }

    @Test
    fun `a damaged entry date parses to null`() {
        assertNull(DateLabels.parse("2026-13-40"))
        assertEquals(sunday, DateLabels.parse("2026-12-13"))
    }
}
