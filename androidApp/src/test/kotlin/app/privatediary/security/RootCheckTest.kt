package app.privatediary.security

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 9.1 (T8): the simple root guess. */
class RootCheckTest {
    @Test
    fun `a release system with no su looks fine`() {
        assertFalse(RootCheck.looksRooted("release-keys") { false })
        assertFalse(RootCheck.looksRooted(null) { false })
    }

    @Test
    fun `test keys look rooted`() {
        assertTrue(RootCheck.looksRooted("dev-keys,test-keys") { false })
    }

    @Test
    fun `an su binary in any usual place looks rooted`() {
        for (path in listOf("/system/xbin/su", "/sbin/su", "/data/local/bin/su", "/system/app/Superuser.apk")) {
            assertTrue(RootCheck.looksRooted("release-keys") { it == path }, path)
        }
    }
}
