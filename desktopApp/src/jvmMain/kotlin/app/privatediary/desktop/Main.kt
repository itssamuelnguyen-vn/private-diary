package app.privatediary.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.jetbrains.skia.Image

private const val APP_TITLE = "Nhật Ký"
private const val ICON_RESOURCE = "icon.png"

/** Giai đoạn 0: chỉ mở một cửa sổ trống. Giao diện thật làm ở Giai đoạn 5. */
fun main() {
    val icon = loadIcon()
    application {
        Window(onCloseRequest = ::exitApplication, title = APP_TITLE, icon = icon) {
            // Trống.
        }
    }
}

/** Reads icon.png from the classpath and decodes it with Skia (no Compose resources library needed). */
private fun loadIcon(): Painter? {
    val bytes = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream(ICON_RESOURCE)
        ?.use { it.readBytes() }
        ?: return null
    return BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
}
