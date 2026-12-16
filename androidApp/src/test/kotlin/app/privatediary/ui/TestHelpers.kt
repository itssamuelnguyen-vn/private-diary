package app.privatediary.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag

/** The name of an entry that keeps text whose own entry was changed, as the Vietnamese app writes it. */
fun testRecoveredTitle(title: String) = if (title.isBlank()) "Bản khôi phục" else "Bản khôi phục: $title"

fun hasTagPrefix(prefix: String) = SemanticsMatcher("test tag starts with $prefix") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
}

/** Everything inside what Compose saves (maps, lists, states, Bundles) as text, to look for what must not be there. */
fun describeSaved(value: Any?): String = when (value) {
    is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") { (k, v) -> "$k=${describeSaved(v)}" }
    is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]") { describeSaved(it) }
    is Array<*> -> describeSaved(value.asList())
    is androidx.compose.runtime.State<*> -> describeSaved(value.value)
    is android.os.Bundle -> @Suppress("DEPRECATION") describeSaved(value.keySet().associateWith { value.get(it) })
    else -> value.toString()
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

/**
 * Draws [content] in [DiaryTheme][app.privatediary.ui.theme.DiaryTheme] at [fontScale] (2f = the largest Android
 * font size, SPEC 4.16), so a test can check that nothing is pushed off a phone-sized screen.
 */
@androidx.compose.runtime.Composable
fun Themed(fontScale: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides
            androidx.compose.ui.unit.Density(density.density, fontScale),
    ) {
        app.privatediary.ui.theme.DiaryTheme(content = content)
    }
}

/** True when the node with [tag] is fully inside the window (not pushed off the edge). */
fun ComposeTestRule.isOnScreen(tag: String): Boolean {
    val node = onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull() ?: return false
    val root = onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().first().boundsInRoot
    val b = node.boundsInRoot
    return b.width > 0f && b.left >= root.left && b.right <= root.right && b.top >= root.top && b.bottom <= root.bottom
}
