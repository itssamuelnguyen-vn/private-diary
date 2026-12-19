package app.privatediary.security

import java.security.ProviderException
import javax.crypto.IllegalBlockSizeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Review findings 5b and 6 (review phase-1a (git history, 623a99b)), the parts that do not need a real Keystore. */
class KeystoreErrorsTest {

    @Test
    fun strongBoxFailureReportedAsProviderExceptionFallsBack() {
        // Finding 5b: some devices report a StrongBox failure as a plain ProviderException.
        val calls = mutableListOf<Boolean>()
        val strongBox = generateWithStrongBoxFallback { sb ->
            calls += sb
            if (sb) throw ProviderException("StrongBox failed")
        }
        assertFalse(strongBox)
        assertEquals(listOf(true, false), calls)
    }

    @Test
    fun strongBoxSuccessDoesNotFallBack() {
        val calls = mutableListOf<Boolean>()
        assertTrue(generateWithStrongBoxFallback { calls += it })
        assertEquals(listOf(true), calls)
    }

    @Test
    fun failureWithoutStrongBoxIsNotSwallowed() {
        assertFailsWith<ProviderException> {
            generateWithStrongBoxFallback { throw ProviderException("keystore error") }
        }
    }

    @Test
    fun doFinalErrorWithAnUnrelatedCauseIsAGenericFailureNotNotAuthenticated() {
        // Finding 6: only a missing authentication may map to NotAuthenticated (else the UI loops on the prompt).
        assertIs<BiometricKeyException.Failed>(classifyDoFinalError(IllegalBlockSizeException("hardware error")))
        val withCause = IllegalBlockSizeException("x").apply { initCause(IllegalStateException("keymint")) }
        assertIs<BiometricKeyException.Failed>(classifyDoFinalError(withCause))
    }
}
