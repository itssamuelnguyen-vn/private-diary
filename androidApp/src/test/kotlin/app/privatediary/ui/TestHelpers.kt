package app.privatediary.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag

fun hasTagPrefix(prefix: String) = SemanticsMatcher("test tag starts with $prefix") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
}

fun ComposeTestRule.textOf(tag: String): String =
    onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().single()
        .config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""

/**
 * Like `waitUntil`, but lets the (paused) Robolectric main looper run between checks: work posted to the main
 * thread (Paging, ViewModel coroutines) is processed, so the tests do not depend on timing.
 */
fun ComposeTestRule.awaitIdleUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (true) {
        waitForIdle()
        if (condition()) return
        check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
        Thread.sleep(10)
    }
}
