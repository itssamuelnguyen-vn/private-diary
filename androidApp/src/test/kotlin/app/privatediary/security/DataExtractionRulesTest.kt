package app.privatediary.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.R
import kotlin.test.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/** SPEC 9.1 (T4): neither a cloud backup, nor a transfer to a new phone or to an iPhone takes anything of the app. */
@RunWith(AndroidJUnit4::class)
class DataExtractionRulesTest {
    private val everyDomain = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    @Test
    fun `both kinds of backup exclude every domain, and include nothing`() {
        val parser = ApplicationProvider.getApplicationContext<Context>().resources.getXml(R.xml.data_extraction_rules)
        val excluded = mutableMapOf<String, MutableSet<String>>()
        val included = mutableListOf<String>()
        var section = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "cloud-backup", "device-transfer" -> section = parser.name
                "cross-platform-transfer" -> {
                    // Any other platform would make Android skip the section.
                    assertEquals("ios", parser.getAttributeValue(null, "platform"))
                    section = parser.name
                }
                "exclude" -> {
                    assertEquals(".", parser.getAttributeValue(null, "path"))
                    excluded.getOrPut(section) { mutableSetOf() } += parser.getAttributeValue(null, "domain")
                }
                "include" -> included += section
            }
        }
        assertEquals(
            listOf("cloud-backup", "device-transfer", "cross-platform-transfer").associateWith { everyDomain },
            excluded,
        )
        assertEquals(emptyList(), included)
    }
}
