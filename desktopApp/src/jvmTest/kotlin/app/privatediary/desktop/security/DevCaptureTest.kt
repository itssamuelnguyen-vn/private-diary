package app.privatediary.desktop.security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 9.2: capture exclusion is only lifted by an explicit opt-in inside a `gradlew run` development run. */
class DevCaptureTest {
    private fun allowed(vararg properties: Pair<String, String>): Boolean =
        DevCapture.isAllowed(properties.toMap()::get)

    @Test
    fun `capture stays blocked without any flag`() {
        assertFalse(allowed())
    }

    @Test
    fun `the opt-in alone does nothing outside a development run`() {
        assertFalse(allowed(DevCapture.ALLOW_CAPTURE to "true"))
    }

    @Test
    fun `a development run alone keeps capture blocked`() {
        assertFalse(allowed(DevCapture.DEV_RUN to "true"))
    }

    @Test
    fun `a development run with the opt-in allows capture`() {
        assertTrue(allowed(DevCapture.DEV_RUN to "true", DevCapture.ALLOW_CAPTURE to "true"))
    }

    @Test
    fun `only the exact value true counts`() {
        assertFalse(allowed(DevCapture.DEV_RUN to "true", DevCapture.ALLOW_CAPTURE to "1"))
        assertFalse(allowed(DevCapture.DEV_RUN to "yes", DevCapture.ALLOW_CAPTURE to "true"))
    }

    @Test
    fun `both properties carry the prefix the packaged launcher refuses`() {
        assertTrue(DevCapture.ALLOW_CAPTURE.startsWith("privatediary.dev."))
        assertTrue(DevCapture.DEV_RUN.startsWith("privatediary.dev."))
    }
}
