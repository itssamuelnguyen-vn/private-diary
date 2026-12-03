package app.privatediary

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.domain.KeyCrypto
import app.privatediary.domain.SodiumKeyCrypto
import app.privatediary.security.FailedAttempts
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

/** Shared setup for the instrumented tests: they run against the real app (Application, Koin, files). */
object TestApp {
    val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Smallest Argon2id parameters SPEC 6.1 allows: the real code path, but fast enough for UI tests. */
    val FAST_KDF: KdfParams = KdfParams.of(KdfParams.MIN_OPS, KdfParams.MIN_MEM_BYTES)

    inline fun <reified T : Any> get(): T = KoinPlatform.getKoin().get()

    /** No keyfile, no failed attempts, session locked, fast KDF. Call before launching MainActivity. */
    fun reset() {
        get<SessionManager>().lock()
        for (name in listOf("keyfile.json", "keyfile.json.prev", "keyfile.json.tmp")) {
            File(context.noBackupFilesDir, name).delete()
        }
        runBlocking { get<FailedAttempts>().onSuccess() }
        loadKoinModules(
            module {
                single<KeyCrypto> {
                    object : KeyCrypto by SodiumKeyCrypto() {
                        override fun calibrate(): KdfParams = FAST_KDF
                    }
                }
            },
        )
    }

    /** A random password (never hard-coded, SPEC 6.7) that passes the SPEC 4.1 policy. */
    fun randomPassword(): String =
        Sodium.primitives.randomBytes(16).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    class Installed(val password: String, val recoveryKey: String, val dek: ByteArray)

    /** Writes a keyfile directly, as onboarding would, without going through the UI. */
    fun installKeyfile(): Installed {
        val password = randomPassword()
        val created = Password.fromChars(password).use { KeyfileService().create(it, FAST_KDF) }
        KeyfileStore(context.noBackupFilesDir).write(created.keyfile)
        val display = created.recoveryKey.toDisplayString()
        created.recoveryKey.close()
        return Installed(password, display, created.dek)
    }

    fun keyfileStore() = KeyfileStore(context.noBackupFilesDir)

    /** Runs [block] on the main thread and returns its result. */
    fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    /** Polls [condition] every 100 ms on the test thread. */
    fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return condition()
    }
}

fun hasTestTagPrefix(prefix: String) = SemanticsMatcher("test tag starts with $prefix") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
}

fun ComposeTestRule.waitForTag(tag: String, timeoutMs: Long = 15_000) {
    waitUntil(timeoutMs) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
}

fun ComposeTestRule.textOfTag(tag: String): String =
    onAllNodesWithTag(tag).fetchSemanticsNodes().single().config[SemanticsProperties.Text].joinToString("")

/** After an unlock the app shows the timeline (phase 2b); lock, change password and fingerprint are in Settings. */
fun ComposeTestRule.openSettings(timeoutMs: Long = 30_000) {
    waitForTag(app.privatediary.ui.UiTags.TAB_SETTINGS, timeoutMs)
    onNodeWithTag(app.privatediary.ui.UiTags.TAB_SETTINGS).performClick()
    waitForTag(app.privatediary.ui.UiTags.HOME)
}
