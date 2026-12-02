package app.privatediary.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

/** Giai đoạn 0: chỉ mở một cửa sổ trống. Giao diện thật làm ở Giai đoạn 5. */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "PrivateDiary") {
        // Trống.
    }
}
