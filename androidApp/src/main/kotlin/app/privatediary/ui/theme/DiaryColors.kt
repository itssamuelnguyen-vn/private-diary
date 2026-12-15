package app.privatediary.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colour tokens of the app, the same values as the desktop (docs/design/desktop-ui.md section 2,
 * docs/design/android-ui.md section 2). Screens read every colour from here ([DiaryTheme.colors]) or from the
 * Material colour scheme built from it ([toColorScheme]); no screen writes a colour value itself.
 */
@Immutable
data class DiaryColors(
    val isDark: Boolean,
    /** Screen background, lock screen. */
    val bg: Color,
    /** Bottom bars, segmented groups. */
    val side: Color,
    /** Cards, inputs, dialogs, the format bar. */
    val surface: Color,
    /** Rows inside dialogs. */
    val row: Color,
    val text: Color,
    /** Secondary text, labels, secondary icons (4.5:1 on [bg]). */
    val muted: Color,
    val border: Color,
    /** Primary buttons, focused input border. */
    val accent: Color,
    val onAccent: Color,
    /** Tags, icon tiles of dialogs. */
    val accentSoft: Color,
    val accentInk: Color,
    /** Selected item, selected chip. */
    val selected: Color,
    /** Favourite star, selected mood. */
    val gold: Color,
    val goldSoft: Color,
    val goldInk: Color,
    /** Password strength bar. */
    val good: Color,
    val track: Color,
    /** Note boxes. */
    val noteBg: Color,
    val noteInk: Color,
    val scrim: Color,
    /** Errors and the confirm button of a dialog that cannot be undone. */
    val danger: Color,
    val onDanger: Color,
    /** Warning boxes. */
    val dangerSoft: Color,
) {
    companion object {
        private val INK = Color(0xFF221E2B)
        private val RED = Color(0xFFB3261E)

        val Light: DiaryColors = DiaryColors(
            isDark = false,
            bg = Color(0xFFFBF8F3),
            side = Color(0xFFF4EFE7),
            surface = Color(0xFFFFFFFF),
            row = Color(0xFFFBF8F3),
            text = INK,
            muted = Color(0xFF655E70),
            border = Color(0xFFE6DFD3),
            accent = Color(0xFF4A3F7A),
            onAccent = Color(0xFFFFFFFF),
            accentSoft = Color(0xFFECE7F6),
            accentInk = Color(0xFF46397A),
            selected = Color(0xFFE9E3F3),
            gold = Color(0xFFC08A1E),
            goldSoft = Color(0xFFF6E7C4),
            goldInk = Color(0xFF7A5410),
            good = Color(0xFF2E8B57),
            track = Color(0xFFE6DFD3),
            noteBg = Color(0xFFF3EFFA),
            noteInk = Color(0xFF3D3366),
            scrim = Color(0x61221E2B), // rgba(34,30,43,.38)
            danger = RED,
            onDanger = Color(0xFFFFFFFF),
            dangerSoft = Color(0xFFF9EEED),
        )

        val Dark: DiaryColors = DiaryColors(
            isDark = true,
            bg = Color(0xFF17141F),
            side = Color(0xFF1C1826),
            surface = Color(0xFF241F31),
            row = Color(0xFF2A2438),
            text = Color(0xFFF1ECE3),
            muted = Color(0xFFABA3B8),
            border = Color(0xFF352E45),
            accent = Color(0xFFB7A6F2),
            onAccent = Color(0xFF17141F),
            accentSoft = Color(0xFF2E2742),
            accentInk = Color(0xFFD3C8FB),
            selected = Color(0xFF2A2438),
            gold = Color(0xFFF2C46D),
            goldSoft = Color(0xFF3D3420),
            goldInk = Color(0xFFF2C46D),
            good = Color(0xFF7FCF98),
            track = Color(0xFF352E45),
            noteBg = Color(0xFF2B2540),
            noteInk = Color(0xFFE4DCF5),
            scrim = Color(0x9E08060E), // rgba(8,6,14,.62)
            danger = Color(0xFFF2B8B5),
            onDanger = Color(0xFF17141F),
            dangerSoft = Color(0xFF413443),
        )
    }
}

/** The Material 3 colour scheme of [DiaryColors] (docs/design/android-ui.md section 2), so stock components match. */
fun DiaryColors.toColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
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
        onTertiary = if (isDark) bg else surface,
        tertiaryContainer = goldSoft,
        onTertiaryContainer = goldInk,
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = side,
        onSurfaceVariant = muted,
        surfaceTint = accent,
        surfaceBright = surface,
        surfaceDim = side,
        surfaceContainerLowest = surface,
        surfaceContainerLow = side,
        surfaceContainer = side,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = row,
        outline = muted,
        outlineVariant = border,
        error = danger,
        onError = onDanger,
        errorContainer = dangerSoft,
        onErrorContainer = danger,
        scrim = scrim,
    )
}

/** The tokens of the current theme; set by [DiaryTheme]. */
val LocalDiaryColors = staticCompositionLocalOf { DiaryColors.Light }
