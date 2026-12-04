package app.privatediary.desktop

import app.privatediary.desktop.security.MonotonicClock
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.fromChars
import java.nio.file.Path
import kotlin.io.encoding.Base64
import kotlin.io.path.createTempDirectory

internal val sodium: SodiumPrimitives = Sodium.primitives

/** Smallest allowed Argon2id parameters (SPEC 6.1): fast, and still through the real limit checks. */
internal val TEST_KDF: KdfParams = KdfParams.of(KdfParams.MIN_OPS, KdfParams.MIN_MEM_BYTES)

/** A random password for one test: never a hard-coded secret. Long enough for the desktop length rule. */
internal fun randomPasswordText(): String = "pw-" + Base64.UrlSafe.encode(sodium.randomBytes(18))

internal fun password(text: String): Password = Password.fromChars(text)

internal fun tempDir(prefix: String = "pd-desktop-test"): Path = createTempDirectory(prefix)

/** Hand-driven monotonic clock: time only moves when the test says so. */
internal class FakeClock(var now: Long = 1_000_000L) : MonotonicClock {
    override fun nowMs(): Long = now

    fun advance(ms: Long) {
        now += ms
    }
}

/** Wall-clock milliseconds for created_at/updated_at, moved by hand. */
internal class FakeWallClock(var now: Long = 1_800_000_000_000L) : () -> Long {
    override fun invoke(): Long = now++
}
