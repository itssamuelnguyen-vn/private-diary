package app.privatediary.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

/** Review 7e-D L9: the installed app does not start while a Java options variable is set; a development run does. */
class JavaOptionsCheckTest {
    @Test
    fun `each Java options variable is named when the installed app starts`() {
        for (name in JavaOptionsCheck.VARIABLES) {
            val env = mapOf(name to "-XX:+HeapDumpOnOutOfMemoryError")
            assertEquals(listOf(name), JavaOptionsCheck.offending(env, true))
        }
    }

    @Test
    fun `empty or absent variables are fine`() {
        assertEquals(emptyList(), JavaOptionsCheck.offending(mapOf("_JAVA_OPTIONS" to " ", "PATH" to "x"), true))
    }

    @Test
    fun `a development run is not concerned`() {
        assertEquals(emptyList(), JavaOptionsCheck.offending(mapOf("_JAVA_OPTIONS" to "-Xmx1g"), false))
    }
}
