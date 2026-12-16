package app.privatediary.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's icons (docs/design/android-ui.md section 4): outline strokes of 1.8 on a 24 grid, drawn here (no icon
 * library, no emoji, no Unicode symbols). Shapes shared with the desktop (`AppIcons`) use the same path data. Colour
 * comes from the caller (`Icon` tints with the content colour); every icon-only button gives its own description.
 */
object DiaryIcons {
    val Back: ImageVector by lazy { icon("back", "M15 5.5 8.5 12l6.5 6.5") }
    val ChevronRight: ImageVector by lazy { icon("chevron_right", "M9.5 5.5 16 12l-6.5 6.5") }
    val Up: ImageVector by lazy { icon("up", "M5.5 15 12 8.5l6.5 6.5") }
    val Down: ImageVector by lazy { icon("down", "M5.5 9 12 15.5 18.5 9") }
    val Close: ImageVector by lazy { icon("close", "M6.5 6.5l11 11M17.5 6.5l-11 11") }
    val Check: ImageVector by lazy { icon("check", "M5 12.5l4.5 4.5L19 7.5") }
    val Plus: ImageVector by lazy { icon("plus", "M12 5v14M5 12h14") }
    val More: ImageVector by lazy { icon("more", DOT_TOP, DOT_MIDDLE, DOT_BOTTOM, filled = true) }
    /**
     * A gear: on a phone the desktop's slider shape reads as "filter" (UI review 2026-12-15). Eight teeth on r 7.2–9.3
     * around a circle of r 3.
     */
    val Settings: ImageVector by lazy { icon("settings", GEAR, "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6Z") }
    val Search: ImageVector by lazy { icon("search", "M10.5 4.5a6 6 0 1 0 0 12a6 6 0 1 0 0-12Z", "M15 15l5 5") }
    val Stats: ImageVector by lazy { icon("stats", "M4 20h16", "M6.5 16.5v-4M12 16.5V5M17.5 16.5V9") }
    val Edit: ImageVector by lazy { icon("edit", "M15.5 4.5l4 4L9 19H5v-4Z", "M13.5 6.5l4 4") }
    val Delete: ImageVector by lazy {
        icon("delete", "M4.5 7h15M10 4h4", "M6.5 7l1 12a1 1 0 0 0 1 1h7a1 1 0 0 0 1-1l1-12", "M10 11v5.5M14 11v5.5")
    }
    val Star: ImageVector by lazy { icon("star", STAR) }
    val StarFilled: ImageVector by lazy { icon("star_filled", STAR, filled = true) }
    val Eye: ImageVector by lazy { icon("eye", EYE_OUTLINE, CIRCLE_9_12_3) }
    val EyeOff: ImageVector by lazy { icon("eye_off", EYE_OUTLINE, CIRCLE_9_12_3, "M4 4l16 16") }
    val Undo: ImageVector by lazy { icon("undo", "M9 6.5 4.5 11 9 15.5", "M4.5 11H15a4.5 4.5 0 0 1 0 9h-3") }
    val Redo: ImageVector by lazy { icon("redo", "M15 6.5l4.5 4.5L15 15.5", "M19.5 11H9a4.5 4.5 0 0 0 0 9h3") }
    val Focus: ImageVector by lazy { icon("focus", "M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5") }
    val Bold: ImageVector by lazy {
        icon("bold", "M7 4.5h5.5a3.5 3.5 0 0 1 0 7H7Z", "M7 11.5h6.5a4 4 0 0 1 0 8H7Z")
    }
    val Italic: ImageVector by lazy { icon("italic", "M10 4.5h8M6 19.5h8M14 4.5l-4 15") }
    val Heading: ImageVector by lazy { icon("heading", "M6 5v14M16 5v14M6 12h10") }
    val BulletList: ImageVector by lazy {
        icon("bullet_list", "M9 6.5h11M9 12h11M9 17.5h11", "M4.5 6.5h0.01M4.5 12h0.01M4.5 17.5h0.01", dotWidth = true)
    }
    val TaskList: ImageVector by lazy {
        icon("task_list", "M4 4.5h4.5V9H4Z", "M4 15.5l1.6 1.6 3-3.2", "M12 7h8M12 16h8")
    }
    val Quote: ImageVector by lazy { icon("quote", "M5 5.5v13", "M9 8.5h10M9 12.5h10M9 16.5h6") }
    val Rule: ImageVector by lazy { icon("rule", "M4 12h16", "M4 7h0.01M20 17h0.01", dotWidth = true) }
    val Image: ImageVector by lazy {
        icon(
            "image",
            "M5 4.5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1Z",
            "M4 16l4.5-4.5 4 4 2.5-2.5 5 5",
            "M15.5 7.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3Z",
        )
    }
    val Calendar: ImageVector by lazy {
        icon(
            "calendar",
            "M5 5.5h14a1 1 0 0 1 1 1V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6.5a1 1 0 0 1 1-1Z",
            "M4 10h16M8 3.5v4M16 3.5v4",
        )
    }
    val Lock: ImageVector by lazy {
        icon(
            "lock",
            "M7 11h10a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1Z",
            "M8.5 11V8a3.5 3.5 0 0 1 7 0v3",
        )
    }
    val Key: ImageVector by lazy {
        icon("key", "M8 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8Z", "M12 12h8.5M17.5 12v3M20.5 12v2.5")
    }
    val Shield: ImageVector by lazy {
        icon("shield", "M12 3l7 2.6v5.6c0 4.4-3 8.1-7 9.8-4-1.7-7-5.4-7-9.8V5.6Z", "M9 12l2 2 4-4")
    }
    val Alert: ImageVector by lazy { icon("alert", "M12 4 21 19.5H3Z", "M12 10v4.5M12 17h0.01") }
    val Fingerprint: ImageVector by lazy {
        icon(
            "fingerprint",
            "M6.5 8.5a6.5 6.5 0 0 1 11 0",
            "M8 12.5a4 4 0 0 1 8 0c0 2.6-.5 5-1.5 7",
            "M12 12.5c0 3-.8 5.4-2.3 7.3",
            "M5 12.5c0 1.6-.3 3-.9 4.2M19 12c0 1.3-.1 2.5-.4 3.6",
        )
    }
    val Laptop: ImageVector by lazy {
        icon("laptop", "M6 5.5h12a1 1 0 0 1 1 1V15H5V6.5a1 1 0 0 1 1-1Z", "M3 18.5h18")
    }
    val Tag: ImageVector by lazy { icon("tag", "M4 4h7.5l8.5 8.5-7.5 7.5L4 11.5Z", "M8 8h0.01", dotWidth = true) }
    val Book: ImageVector by lazy {
        icon("book", "M6 4.5h11.5a.5.5 0 0 1 .5.5v14.5H7.5A1.5 1.5 0 0 1 6 18Z", "M9 8.5h6M9 12h4")
    }
    val Language: ImageVector by lazy {
        icon(
            "language",
            "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z",
            "M3 12h18",
            "M12 3c2.4 2.6 3.5 5.6 3.5 9s-1.1 6.4-3.5 9c-2.4-2.6-3.5-5.6-3.5-9s1.1-6.4 3.5-9Z",
        )
    }
    val Theme: ImageVector by lazy { icon("theme", "M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10Z") }
    val Backup: ImageVector by lazy {
        icon("backup", "M12 15.5V5M7.5 9.5 12 5l4.5 4.5", "M5 15v3.5a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V15")
    }
    val Box: ImageVector by lazy { icon("box", BOX) }
    val BoxChecked: ImageVector by lazy { icon("box_checked", BOX, "M8 12.2l2.8 2.8 5.2-5.6") }
    val Info: ImageVector by lazy {
        icon("info", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z", "M12 11v5.5M12 7.5h0.01")
    }

    private const val BOX =
        "M6 4.5h12a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 18V6A1.5 1.5 0 0 1 6 4.5Z"
    private const val GEAR =
        "M19.03 10.43 L21.22 10.79 L21.22 13.21 L19.03 13.57 L18.08 15.86 L19.37 17.67 L17.67 19.37 L15.86 18.08 " +
            "L13.57 19.03 L13.21 21.22 L10.79 21.22 L10.43 19.03 L8.14 18.08 L6.33 19.37 L4.63 17.67 L5.92 15.86 " +
            "L4.97 13.57 L2.78 13.21 L2.78 10.79 L4.97 10.43 L5.92 8.14 L4.63 6.33 L6.33 4.63 L8.14 5.92 " +
            "L10.43 4.97 L10.79 2.78 L13.21 2.78 L13.57 4.97 L15.86 5.92 L17.67 4.63 L19.37 6.33 L18.08 8.14 Z"
    private const val STAR =
        "M12 3.5l2.6 5.3 5.8 0.8-4.2 4.1 1 5.8L12 16.8l-5.2 2.7 1-5.8-4.2-4.1 5.8-0.8Z"
    private const val EYE_OUTLINE = "M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12Z"
    private const val CIRCLE_9_12_3 = "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6Z"
    private const val DOT_TOP = "M12 4.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
    private const val DOT_MIDDLE = "M12 10.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
    private const val DOT_BOTTOM = "M12 16.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
    private const val SIZE = 24f
    private const val STROKE = 1.8f
    private const val DOT_STROKE = 2.8f

    /**
     * An icon of [paths] (SVG path data on a 24 grid): outline strokes, or filled shapes when [filled]. With
     * [dotWidth] the last path is drawn thicker, so zero-length segments become dots.
     */
    private fun icon(name: String, vararg paths: String, filled: Boolean = false, dotWidth: Boolean = false) =
        ImageVector.Builder(name, SIZE.dp, SIZE.dp, SIZE, SIZE).apply {
            paths.forEachIndexed { i, d ->
                val dot = dotWidth && i == paths.lastIndex
                addPath(
                    pathData = addPathNodes(d),
                    fill = if (filled) SolidColor(Color.Black) else null,
                    stroke = if (filled) null else SolidColor(Color.Black),
                    strokeLineWidth = if (dot) DOT_STROKE else STROKE,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
