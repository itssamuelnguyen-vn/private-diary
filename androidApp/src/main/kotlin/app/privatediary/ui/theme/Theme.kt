package app.privatediary.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.privatediary.data.DisplaySettings
import app.privatediary.ui.components.NoPersonalizedLearning

/**
 * The app theme (docs/design/android-ui.md sections 2–4): the desktop's colour tokens mapped onto Material 3, the
 * bundled fonts, rounded shapes. [mode] comes from the stored choice; [ThemeMode.SYSTEM] follows Android and changes
 * as soon as the user switches there.
 */
@Composable
fun DiaryTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DiaryColors.Dark else DiaryColors.Light
    CompositionLocalProvider(LocalDiaryColors provides colors, LocalDiaryStyles provides DiaryStyles) {
        MaterialTheme(colorScheme = colors.toColorScheme(), typography = DiaryTypography, shapes = DiaryShapes) {
            SystemBarIcons(dark)
            Surface {
                // SPEC 9.1 (T4): every text input of the app, present and future, gets the no-learning flag.
                NoPersonalizedLearning(content = content)
            }
        }
    }
}

/** The user's display settings (SPEC 4.15): the defaults while the app is locked. */
val LocalDisplaySettings: ProvidableCompositionLocal<DisplaySettings> = staticCompositionLocalOf { DisplaySettings() }

/** Never larger than the largest size of Android itself, which every screen is laid out for (SPEC 1.5). */
private const val MAX_FONT_SCALE = 2f

/**
 * Texts of [content] in the size chosen in the app times the one of the phone, at most [MAX_FONT_SCALE]. Every window
 * starts again from the phone's size, so the dialogs apply it too (security/SecureUi.kt).
 */
@Composable
fun AppFontScale(content: @Composable () -> Unit) {
    val own = LocalDisplaySettings.current.fontScale
    val phone = LocalDensity.current
    val density = if (own == 1f) {
        phone
    } else {
        Density(phone.density, (phone.fontScale * own).coerceAtMost(maxOf(MAX_FONT_SCALE, phone.fontScale)))
    }
    CompositionLocalProvider(LocalDensity provides density, content = content)
}

/** Largest text size of the clock and calendar pickers, whose boxes do not grow with it (UI review 2026-12-15). */
internal const val PICKER_MAX_FONT_SCALE = 1.3f

/** Like [AppFontScale], for a picker that would lose its buttons with larger text. */
@Composable
fun PickerFontScale(content: @Composable () -> Unit) = AppFontScale {
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(PICKER_MAX_FONT_SCALE))
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

/**
 * Status and navigation bar icons follow the app theme, not the system one: with "Light" chosen on a dark phone the
 * icons must turn dark (edge-to-edge, SPEC 1.5).
 */
@Composable
private fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** Shortcuts to the current theme's tokens and extra text styles. */
object Diary {
    val colors: DiaryColors
        @Composable @ReadOnlyComposable
        get() = LocalDiaryColors.current

    val styles: DiaryTextStyles
        @Composable @ReadOnlyComposable
        get() = LocalDiaryStyles.current
}

/** Buttons and inputs 12 dp, cards 16 dp, dialogs 28 dp (docs/design/android-ui.md section 4). */
private val DiaryShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
