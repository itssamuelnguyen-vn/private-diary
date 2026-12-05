package app.privatediary.desktop.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's icons (docs/design/desktop-ui.md section 4): thin outline strokes of 1.8 on a 24 grid, drawn here (no
 * icon library, no third-party logos). Colour comes from the caller (`Icon` tints with the content colour).
 */
object AppIcons {
    val Eye: ImageVector by lazy { icon("eye", EYE_OUTLINE, CIRCLE_9_12_3) }
    val EyeOff: ImageVector by lazy { icon("eye_off", EYE_OUTLINE, CIRCLE_9_12_3, "M4 4l16 16") }
    val Lock: ImageVector by lazy {
        icon(
            "lock",
            "M7 11h10a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1Z",
            "M8.5 11V8a3.5 3.5 0 0 1 7 0v3",
        )
    }

    /** A person with a shield: "open with the Windows account" (never the Windows logo, a trademark). */
    val AccountShield: ImageVector by lazy {
        icon(
            "account_shield",
            "M10 4a3 3 0 1 0 0 6a3 3 0 1 0 0-6Z",
            "M4 20c0-3.3 2.7-6 6-6 0.9 0 1.8 0.2 2.5 0.6",
            "M17.5 13 21 14.4v2.7c0 2.1-1.4 3.6-3.5 4.4-2.1-0.8-3.5-2.3-3.5-4.4v-2.7Z",
        )
    }
    val Settings: ImageVector by lazy {
        icon(
            "settings",
            "M4 7h9M18 7h2M4 17h3M12 17h8",
            "M15.5 4.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5Z",
            "M9.5 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5Z",
        )
    }
    val Plus: ImageVector by lazy { icon("plus", "M12 5v14M5 12h14") }
    val Phone: ImageVector by lazy {
        icon(
            "phone",
            "M8 3h8a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 16 21H8a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 8 3Z",
            "M11 18h2",
        )
    }
    val Calendar: ImageVector by lazy {
        icon(
            "calendar",
            "M5 5.5h14a1 1 0 0 1 1 1V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6.5a1 1 0 0 1 1-1Z",
            "M4 10h16M8 3.5v4M16 3.5v4",
        )
    }
    val Star: ImageVector by lazy { icon("star", STAR) }
    val StarFilled: ImageVector by lazy { icon("star_filled", STAR, filled = true) }
    val More: ImageVector by lazy {
        icon("more", DOT_6, DOT_12, DOT_18, filled = true)
    }
    val BulletList: ImageVector by lazy {
        icon("bullet_list", "M9 6.5h11M9 12h11M9 17.5h11", "M4.5 6.5h0.01M4.5 12h0.01M4.5 17.5h0.01", dotWidth = true)
    }
    val TaskList: ImageVector by lazy {
        icon("task_list", "M4 4.5h4.5V9H4Z", "M4 15.5l1.6 1.6 3-3.2", "M12 7h8M12 16h8")
    }
    val Quote: ImageVector by lazy { icon("quote", "M5 5.5v13", "M9 8.5h10M9 12.5h10M9 16.5h6") }
    val Image: ImageVector by lazy {
        icon(
            "image",
            "M5 4.5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1Z",
            "M4 16l4.5-4.5 4 4 2.5-2.5 5 5",
            "M15.5 7.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3Z",
        )
    }
    val Download: ImageVector by lazy { icon("download", "M12 4v11M7.5 10.5 12 15l4.5-4.5M5 19.5h14") }
    val Shield: ImageVector by lazy {
        icon("shield", "M12 3l7 2.6v5.6c0 4.4-3 8.1-7 9.8-4-1.7-7-5.4-7-9.8V5.6Z", "M9 12l2 2 4-4")
    }
    val Close: ImageVector by lazy { icon("close", "M6.5 6.5l11 11M17.5 6.5l-11 11") }
    val Check: ImageVector by lazy { icon("check", "M5 12.5l4.5 4.5L19 7.5") }
    val Drafts: ImageVector by lazy {
        icon(
            "drafts",
            "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z",
            "M14 3v5h5M9 13h6M9 17h4",
        )
    }
    val Send: ImageVector by lazy { icon("send", "M20.5 3.5 10 14", "M20.5 3.5 14 20.5l-4-6.5-6.5-4Z") }
    val Alert: ImageVector by lazy {
        icon("alert", "M12 4 21 19.5H3Z", "M12 10v4.5M12 17h0.01")
    }
    val Back: ImageVector by lazy { icon("back", "M15 5.5 8.5 12l6.5 6.5") }

    private const val STAR =
        "M12 3.5l2.6 5.3 5.8 0.8-4.2 4.1 1 5.8L12 16.8l-5.2 2.7 1-5.8-4.2-4.1 5.8-0.8Z"
    private const val EYE_OUTLINE = "M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12Z"
    private const val CIRCLE_9_12_3 = "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6Z"
    private const val DOT_6 = "M6 10.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
    private const val DOT_12 = "M12 10.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
    private const val DOT_18 = "M18 10.6a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0-2.8Z"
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
