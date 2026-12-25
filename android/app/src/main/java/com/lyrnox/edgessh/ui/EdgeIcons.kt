package com.lyrnox.edgessh.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Only the extra glyphs we use. Each 24 dp outline is parsed once, on first display. */
internal object EdgeIcons {
    private fun outline(name: String, path: String) = lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }

    val Terminal by outline("Terminal", "M4 6L10 12L4 18M12 18H20")
    val Code by outline("Code", "M7 7L2 12L7 17M17 7L22 12L17 17M14 4L10 20")
    val Server by outline("Server", "M3 4H21V10H3ZM3 14H21V20H3ZM6 7H7M6 17H7M16 7H18M16 17H18")
    val Keyboard by outline("Keyboard", "M2 5H22V19H2ZM5 9H6M9 9H10M14 9H15M18 9H19M6 12H7M11 12H13M17 12H18M8 15H16")
    val Copy by outline("Copy", "M8 8H20V21H8ZM15 5V3H4V16H5")
    val Paste by outline("Paste", "M8 5H5V21H19V5H16M9 3H15V7H9ZM9 12H15M9 16H13")
    val Visible by outline("Visible", "M2 12Q12 -3 22 12Q12 27 2 12ZM9 12A3 3 0 1 1 15 12A3 3 0 1 1 9 12Z")
    val Hidden by outline("Hidden", "M3 3L21 21M6 8Q4 9 2 12Q7 20 15 18M10 6Q17 4 22 12L19 15M9 10Q7 16 14 15")
    private const val FOLDER = "M2 5H9L11 7H22V19H2Z"
    val Folder by outline("Folder", FOLDER)
    val NewFolder by outline("NewFolder", FOLDER + "M9 13H15M12 10V16")
    val File by outline("File", "M5 3H14L19 8V21H5ZM14 3V9H19M9 13H15M9 17H13")
    val Link by outline("Link", "M10 7L12 5A5 5 0 0 1 19 12L17 14M7 10L5 12A5 5 0 0 0 12 19L14 17M8 16L16 8")
    val Rename by outline("Rename", "M4 16L16 4L20 8L8 20H4ZM13 7L17 11M13 20H21")
    val Up by outline("Up", "M5 11L12 4L19 11M12 4V20")
    val Upload by outline("Upload", "M7 9L12 4L17 9M12 4V15M4 15V20H20V15")
    val Download by outline("Download", "M7 10L12 15L17 10M12 4V15M4 15V20H20V15")
}
