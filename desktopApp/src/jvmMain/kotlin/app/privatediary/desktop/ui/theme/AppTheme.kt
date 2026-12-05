package app.privatediary.desktop.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

private val LocalAppColors = staticCompositionLocalOf { AppColors.Light }
private val LocalAppType = staticCompositionLocalOf { AppType.bundled() }

/**
 * The one theme of the desktop app (docs/design/desktop-ui.md sections 1–4): the colour tokens for [dark] or light,
 * the bundled typefaces, and Material 3 mapped onto both for the Material components still in use.
 */
@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) AppColors.Dark else AppColors.Light
    val type = remember { AppType.bundled() }
    val typography = remember(type) { materialTypography(type) }
    CompositionLocalProvider(LocalAppColors provides colors, LocalAppType provides type) {
        MaterialTheme(
            colorScheme = remember(colors) { colors.toMaterial() },
            typography = typography,
            shapes = SHAPES,
            content = content,
        )
    }
}

/** [AppTheme] following [controller]: the user's choice, and Windows' mode for "follow Windows", live. */
@Composable
fun AppTheme(controller: ThemeController, content: @Composable () -> Unit) {
    val mode by controller.mode.collectAsState()
    val systemDark by controller.system.dark.collectAsState()
    AppTheme(mode.isDark(systemDark), content)
}

/** The current tokens and text styles. */
object AppTheme {
    val colors: AppColors
        @Composable @ReadOnlyComposable
        get() = LocalAppColors.current

    val type: AppType
        @Composable @ReadOnlyComposable
        get() = LocalAppType.current
}

private val SHAPES = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

private fun AppColors.toMaterial(): ColorScheme {
    val scheme = if (isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentSoft,
        onPrimaryContainer = accentInk,
        inversePrimary = accentInk,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = selected,
        onSecondaryContainer = text,
        tertiary = gold,
        onTertiary = onAccent,
        tertiaryContainer = goldSoft,
        onTertiaryContainer = goldInk,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = side,
        onSurfaceVariant = muted,
        surfaceTint = accent,
        inverseSurface = text,
        inverseOnSurface = bg,
        error = danger,
        onError = if (isDark) bg else onAccent,
        errorContainer = dangerSoft,
        onErrorContainer = danger,
        outline = border,
        outlineVariant = border,
        scrim = scrim,
        surfaceBright = surface,
        surfaceDim = side,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = surface,
        surfaceContainerLow = bg,
        surfaceContainerLowest = surface,
    )
}
