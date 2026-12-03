package app.privatediary.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.UiTags
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Rendering Markdown never touches the network: remote images become a "[remote image: not loaded]" frame, links
 * are not previewed and open only when tapped (http/https only). A local socket counts every connection attempt.
 */
@RunWith(AndroidJUnit4::class)
class MarkdownViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var server: ServerSocket
    private val connections = AtomicInteger()

    @Before
    fun startServer() {
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            try {
                while (true) server.accept().use { connections.incrementAndGet() }
            } catch (expectedOnClose: SocketException) {
                // The server was closed at the end of the test.
            }
        }
    }

    @After
    fun stopServer() = server.close()

    private val base get() = "http://127.0.0.1:${server.localPort}"

    @Test
    fun remoteImagesAreNotLoadedAndLinksAreNotFetched() {
        val opened = mutableListOf<String>()
        val text = """
            |# Ảnh từ mạng
            |
            |![ảnh khối]($base/block.png)
            |
            |Chữ và ảnh inline ![x]($base/inline.png) ở giữa.
            |
            |[liên kết web]($base/page.html)
            |
            |[không phải web](intent://x#Intent;end)
        """.trimMargin()
        compose.setContent { MarkdownView(text, onOpenLink = { opened += it }) }
        compose.waitForIdle()
        Thread.sleep(1_000) // anything that would fetch has had time to connect
        compose.waitForIdle()

        val frames = compose.onAllNodesWithTag(UiTags.MARKDOWN_BLOCKED_IMAGE, useUnmergedTree = true)
            .fetchSemanticsNodes().size
        assertEquals(2, frames, "block and inline images are both replaced by the frame")
        assertEquals(0, connections.get(), "rendering made a network request")

        assertEquals(emptyList(), opened, "nothing is opened before a tap")

        compose.onNodeWithText("liên kết web", substring = true, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("$base/page.html"), opened, "a tap hands the web link to the browser")
        compose.onNodeWithText("không phải web", substring = true, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("$base/page.html"), opened, "a non-web scheme is never opened")
        assertEquals(0, connections.get(), "the app itself never fetched anything")
    }
}
