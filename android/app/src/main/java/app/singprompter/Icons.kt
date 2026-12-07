package app.singprompter

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Les icônes de l'appli, mêmes tracés que la version web. */
object Icons {
    private fun ic(vararg d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        d.forEach { addPath(PathParser().parsePathString(it).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    }.build()
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},$cy a$r,$r 0 1,0 ${2 * r},0 a$r,$r 0 1,0 ${-2 * r},0"

    val plus = ic("M12 5v14M5 12h14")
    val back = ic("M15 5l-7 7 7 7")
    val close = ic("M6 6l12 12M18 6L6 18")
    val ok = ic("M5 12.5l4.5 4.5L19 7.5")
    val image = ic("M6 4.5h12a2.5 2.5 0 012.5 2.5v10a2.5 2.5 0 01-2.5 2.5H6A2.5 2.5 0 013.5 17V7A2.5 2.5 0 016 4.5z", circle(9f, 10f, 1.8f), "M20.5 16l-5-5-9 8.5")
    val clip = ic("M20 11.5l-7.8 7.8a5 5 0 01-7.1-7.1l8-8a3.4 3.4 0 014.8 4.8l-8 8a1.7 1.7 0 01-2.4-2.4l7.4-7.4")
    val doc = ic("M14 3.5H7a2 2 0 00-2 2v13a2 2 0 002 2h10a2 2 0 002-2v-10z", "M14 3.5v5h5M8.5 13h7M8.5 16.5h5")
    val note = ic("M9 18V5l11-2v13", circle(6f, 18f, 3f), circle(17f, 16f, 3f))
    val trash = ic("M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3")
    val search = ic(circle(11f, 11f, 6.5f), "M16 16l4.5 4.5")
    val clock = ic(circle(12f, 12f, 8.5f), "M12 7.5V12l3 2")
    val az = ic("M4 16l3-9 3 9M5 13h4M13.5 7h6l-6 9h6")
    val folder = ic("M3.5 7.5a2 2 0 012-2h4l2 2.5h7a2 2 0 012 2v7.5a2 2 0 01-2 2h-13a2 2 0 01-2-2z")
    val folderPlus = ic("M3.5 7.5a2 2 0 012-2h4l2 2.5h7a2 2 0 012 2v7.5a2 2 0 01-2 2h-13a2 2 0 01-2-2z", "M12 11v5M9.5 13.5h5")
    val pen = ic("M4 20l1-4 11-11 3 3-11 11zM14 7l3 3")
    val home = ic("M4 11l8-6.5 8 6.5M6 9.5V19h12V9.5")
    val play = ic("M8 5.5v13l10-6.5z")
    val pause = ic("M9 6v12M15 6v12")
}
