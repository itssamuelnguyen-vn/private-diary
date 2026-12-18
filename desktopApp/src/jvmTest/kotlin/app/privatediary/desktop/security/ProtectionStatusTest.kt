package app.privatediary.desktop.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Review 7e-D L7: a Windows protection that could not be turned on is reported, never silent. */
class ProtectionStatusTest {
    @Test
    fun `reported gaps are kept and listed once`() {
        val status = ProtectionStatus()
        assertEquals(emptySet(), status.gaps.value)
        status.report(ProtectionGap.LOCK_EVENTS)
        status.report(ProtectionGap.LOCK_EVENTS)
        status.report(ProtectionGap.CAPTURE)
        assertEquals(setOf(ProtectionGap.LOCK_EVENTS, ProtectionGap.CAPTURE), status.gaps.value)
    }

    @Test
    fun `the clipboard used without its owner window refuses to copy`() {
        assertFalse(RefusingClipboard().copy("mẫu"))
    }
}
