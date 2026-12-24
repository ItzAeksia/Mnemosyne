package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Mnemosyne's own line icons, drawn on a 24 by 24 grid in the same style as Plutus. */
enum class Glyph(private val lines: String) {
    SEARCH("M10.5 4A6.5 6.5 0 1 0 10.5 17A6.5 6.5 0 1 0 10.5 4Z M15.3 15.3L20 20"),
    SETTINGS("M4 7H13 M19 7H20 M4 17H5 M11 17H20 M16 4.5A2.5 2.5 0 1 0 16 9.5A2.5 2.5 0 1 0 16 4.5Z M8 14.5A2.5 2.5 0 1 0 8 19.5A2.5 2.5 0 1 0 8 14.5Z"),
    BACK("M19 12H5 M11 6L5 12L11 18"),
    CLOSE("M6 6L18 18 M18 6L6 18"),
    CHECK("M5 12.5L10 17.5L19 7"),
    CHEVRON("M9 5.5L15.5 12L9 18.5"),
    PAUSE("M8.5 5.5V18.5 M15.5 5.5V18.5"),
    PLAY("M7.5 5L18.5 12L7.5 19Z"),
    DELETE("M4.5 6.5H19.5 M9.5 6.5V4H14.5V6.5 M6.5 6.5L7.5 20H16.5L17.5 6.5 M10.5 10.5V16 M13.5 10.5V16"),
    REPEAT("M4.5 11V10A3.5 3.5 0 0 1 8 6.5H19.5 M16.5 3.5L19.5 6.5L16.5 9.5 M19.5 13V14A3.5 3.5 0 0 1 16 17.5H4.5 M7.5 14.5L4.5 17.5L7.5 20.5"),
    SHARE("M12 15V4 M8 7.5L12 3.5L16 7.5 M6.5 11H5V20.5H19V11H17.5"),
    OPEN("M10 14L20 4 M14 4H20V10 M18 14V20H4V6H10"),
    LOCK("M5.5 11H18.5V20.5H5.5Z M8.5 11V8A3.5 3.5 0 0 1 15.5 8V11 M12 14.5V17"),
    PHOTO("M3.5 5H20.5V19H3.5Z M3.5 16L9 10.5L14 15.5L16.5 13L20.5 17 M15.5 8.2A1 1 0 1 0 15.5 10.2A1 1 0 1 0 15.5 8.2Z"),
    SHOT("M7 3.5H17V20.5H7Z M10 7.5H14 M10 11H14 M10 14.5H12"),
    ALBUM("M7 7.5H20.5V20.5H7Z M3.5 17V3.5H17"),
    CHARGE("M13 3L5.5 13.5H11.5L10.5 21L18.5 10H12.5Z");

    val image: ImageVector by lazy {
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(lines).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }
}
