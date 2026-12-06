package app.privatediary.desktop.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The text styles of docs/design/desktop-ui.md section 3 (px of the design = sp). Colours come from [AppColors]. */
@Immutable
data class AppType(
    /** 11, 600, letter spacing 0.08 em: group labels in capitals ("HỘP THƯ ĐI"). */
    val groupLabel: TextStyle,
    /** 11: weekday under the day number, shortcut hints. */
    val tiny: TextStyle,
    /** 12: save state, footers. */
    val caption: TextStyle,
    /** 13: excerpts, secondary lines. */
    val small: TextStyle,
    /** 13, 500: field labels. */
    val label: TextStyle,
    /** 14: body text of the interface. */
    val body: TextStyle,
    /** 14, 600: buttons. */
    val button: TextStyle,
    /** 15, 600: card titles. */
    val cardTitle: TextStyle,
    /** 17, 600: "Nhật Ký" next to the logo. */
    val brand: TextStyle,
    /** 20, 600: dialog and list titles. */
    val heading: TextStyle,
    /** Lora 36 / 1.2, 600: entry title. */
    val entryTitle: TextStyle,
    /** Lora 18 / 1.75: entry body (editor and preview). */
    val entryBody: TextStyle,
    /** Lora 26, 600: day number in the list. */
    val listDay: TextStyle,
    /** Lora 20: day number in dialog lists. */
    val dialogDay: TextStyle,
    /** Lora 32, 600: lock screen title. */
    val lockTitle: TextStyle,
) {
    companion object {
        /** The styles on the bundled families ([AppFonts]). */
        fun bundled(): AppType = of(AppFonts.ui, AppFonts.serif)

        fun of(uiFamily: FontFamily, serifFamily: FontFamily): AppType {
            fun style(family: FontFamily, size: Int, weight: FontWeight, line: Double) =
                TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = weight, lineHeight = (size * line).sp)
            fun ui(size: Int, weight: FontWeight = FontWeight.Normal, line: Double = UI_LINE) =
                style(uiFamily, size, weight, line)
            fun serif(size: Int, weight: FontWeight = FontWeight.Normal, line: Double = UI_LINE) =
                style(serifFamily, size, weight, line)
            return AppType(
                groupLabel = ui(size = 11, FontWeight.SemiBold).copy(letterSpacing = GROUP_LABEL_SPACING.em),
                tiny = ui(size = 11),
                caption = ui(size = 12),
                small = ui(size = 13),
                label = ui(size = 13, FontWeight.Medium),
                body = ui(size = 14),
                button = ui(size = 14, FontWeight.SemiBold),
                cardTitle = ui(size = 15, FontWeight.SemiBold),
                brand = ui(size = 17, FontWeight.SemiBold),
                heading = ui(size = 20, FontWeight.SemiBold, HEADING_LINE),
                entryTitle = serif(size = 36, FontWeight.SemiBold, ENTRY_TITLE_LINE),
                entryBody = serif(size = 18, line = ENTRY_BODY_LINE).copy(fontStyle = FontStyle.Normal),
                listDay = serif(size = 26, FontWeight.SemiBold, HEADING_LINE),
                dialogDay = serif(size = 20, line = HEADING_LINE),
                lockTitle = serif(size = 32, FontWeight.SemiBold, HEADING_LINE),
            )
        }

        private const val UI_LINE = 1.45
        private const val GROUP_LABEL_SPACING = 0.08
        private const val HEADING_LINE = 1.25
        private const val ENTRY_TITLE_LINE = 1.2
        private const val ENTRY_BODY_LINE = 1.75
    }
}

/** Material's typography on the interface typeface, for the Material components the app still uses. */
internal fun materialTypography(type: AppType): Typography {
    val family = type.body.fontFamily
    val base = Typography()
    fun TextStyle.onUi() = copy(fontFamily = family)
    return Typography(
        displayLarge = base.displayLarge.onUi(),
        displayMedium = base.displayMedium.onUi(),
        displaySmall = base.displaySmall.onUi(),
        headlineLarge = base.headlineLarge.onUi(),
        headlineMedium = base.headlineMedium.onUi(),
        headlineSmall = type.heading,
        titleLarge = type.heading,
        titleMedium = type.cardTitle,
        titleSmall = type.button,
        bodyLarge = type.body.copy(fontSize = 15.sp),
        bodyMedium = type.body,
        bodySmall = type.caption,
        labelLarge = type.button,
        labelMedium = type.label,
        labelSmall = type.tiny,
    )
}
