package app.privatediary.desktop.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The colour tokens of the desktop app (docs/design/desktop-ui.md section 2), one set for light and one for dark.
 * Screens take every colour from here (through [AppTheme.colors]); no screen writes a colour value itself.
 */
@Immutable
data class AppColors(
    val isDark: Boolean,
    /** Writing area, lock screen. */
    val bg: Color,
    /** Navigation column, segmented button groups. */
    val side: Color,
    /** Inputs, dialogs, the floating format bar, secondary buttons. */
    val surface: Color,
    /** Rows of lists inside dialogs. */
    val row: Color,
    val text: Color,
    /** Secondary text, labels, secondary icons (4.5:1 on [bg]). */
    val muted: Color,
    val border: Color,
    /** Primary buttons, border of the selected field. */
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val accentInk: Color,
    /** Selected item in the navigation column and in lists. */
    val selected: Color,
    /** 4 dp halo around the focused input. */
    val ring: Color,
    /** Favourite star, selected mood. */
    val gold: Color,
    val goldSoft: Color,
    val goldInk: Color,
    val chipDraft: Color,
    val chipDraftInk: Color,
    val chipReady: Color,
    val chipReadyInk: Color,
    /** Password strength bar. */
    val good: Color,
    val goodInk: Color,
    val track: Color,
    val noteBg: Color,
    val noteInk: Color,
    /** Behind dialogs. */
    val scrim: Color,
    val danger: Color,
    /** Text on a `danger` button: the confirm button of a dialog that cannot be undone. */
    val onDanger: Color,
    /** Background of warning boxes and of the "damaged" label. */
    val dangerSoft: Color,
    /** "BẢN PHÁT TRIỂN" strip, development runs only. */
    val devBanner: Color,
    val onDevBanner: Color,
    /** Floating format bar: `0 1px 2px` and `0 10px 30px`. */
    val toolbarShadowNear: Color,
    val toolbarShadowFar: Color,
    /** Dialog: `0 24px 60px`. */
    val dialogShadow: Color,
) {
    companion object {
        private val INK = Color(0xFF221E2B)
        private val RED = Color(0xFFB3261E)

        val Light: AppColors = AppColors(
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
            ring = Color(0x1F4A3F7A), // rgba(74,63,122,.12)
            gold = Color(0xFFC08A1E),
            goldSoft = Color(0xFFF6E7C4),
            goldInk = Color(0xFF7A5410),
            chipDraft = Color(0xFFEFEAE2),
            chipDraftInk = Color(0xFF57505F),
            chipReady = Color(0xFFE2F1E6),
            chipReadyInk = Color(0xFF1E6A39),
            good = Color(0xFF2E8B57),
            goodInk = Color(0xFF1E6A39),
            track = Color(0xFFE6DFD3),
            noteBg = Color(0xFFF3EFFA),
            noteInk = Color(0xFF3D3366),
            scrim = Color(0x61221E2B), // rgba(34,30,43,.38)
            danger = RED,
            onDanger = Color(0xFFFFFFFF),
            dangerSoft = Color(0xFFF9EEED),
            devBanner = RED,
            onDevBanner = Color(0xFFFFFFFF),
            toolbarShadowNear = INK.copy(alpha = 0.06f),
            toolbarShadowFar = INK.copy(alpha = 0.10f),
            dialogShadow = INK.copy(alpha = 0.22f),
        )

        val Dark: AppColors = AppColors(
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
            ring = Color(0x2EB7A6F2), // rgba(183,166,242,.18)
            gold = Color(0xFFF2C46D),
            goldSoft = Color(0xFF3D3420),
            goldInk = Color(0xFFF2C46D),
            chipDraft = Color(0xFF2D2738),
            chipDraftInk = Color(0xFFCFC7D9),
            chipReady = Color(0xFF1D3326),
            chipReadyInk = Color(0xFF93D9A9),
            good = Color(0xFF7FCF98),
            goodInk = Color(0xFF93D9A9),
            track = Color(0xFF352E45),
            noteBg = Color(0xFF2B2540),
            noteInk = Color(0xFFE4DCF5),
            scrim = Color(0x9E08060E), // rgba(8,6,14,.62)
            danger = Color(0xFFF2B8B5),
            onDanger = Color(0xFF17141F),
            dangerSoft = Color(0xFF413443),
            devBanner = RED,
            onDevBanner = Color(0xFFFFFFFF),
            toolbarShadowNear = Color.Black.copy(alpha = 0.40f),
            toolbarShadowFar = Color.Black.copy(alpha = 0.35f),
            dialogShadow = Color.Black.copy(alpha = 0.55f),
        )
    }
}
