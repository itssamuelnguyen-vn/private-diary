package app.privatediary.desktop.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the operating system asks apps to be dark, updated as soon as the user changes it. */
interface SystemTheme {
    val dark: StateFlow<Boolean>

    /** A fixed value (no Windows, or tests); [set] changes it as Windows would. */
    class Fixed(dark: Boolean = false) : SystemTheme {
        private val mutableDark = MutableStateFlow(dark)
        override val dark: StateFlow<Boolean> = mutableDark.asStateFlow()

        fun set(dark: Boolean) {
            mutableDark.value = dark
        }
    }
}
