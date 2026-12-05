package app.privatediary.desktop.ui

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

/** The app icon (icon.png on the classpath, decoded once with Skia): window icon, lock screen, navigation logo. */
object AppIconImage {
    private const val RESOURCE = "/icon.png"

    /** Null if the resource is missing (the app then simply shows no logo). */
    val painter: Painter? by lazy {
        AppIconImage::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes() }?.let { bytes ->
            BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
        }
    }
}
