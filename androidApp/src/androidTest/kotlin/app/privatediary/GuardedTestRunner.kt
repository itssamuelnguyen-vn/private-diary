package app.privatediary

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

/**
 * The instrumentation runner of every phone test. Tests delete keyfiles, databases and photos of the app they run in,
 * so before any test starts it stops the run unless that app is a debug or benchmark build (owner, 2026-12-18): never
 * the release package `app.privatediary`, which holds the real diary.
 */
class GuardedTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        val target = targetContext.packageName
        check(target in TEST_PACKAGES) { "Phone tests run only in $TEST_PACKAGES, not in $target" }
        super.onCreate(arguments)
    }

    private companion object {
        val TEST_PACKAGES = setOf("app.privatediary.debug", "app.privatediary.benchmark")
    }
}
