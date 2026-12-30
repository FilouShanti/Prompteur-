package app.singprompter

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/** Icônes dessinées pour Singer Prompter, trait fin. Quelques-unes viennent de Lucide (licence ISC, lucide.dev). */
object Icons {
    private const val W = 1.3f
    private fun ic(w: Float, vararg d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        d.forEach { addPath(PathParser().parsePathString(it).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    }.build()
    val folder = ic(W, "M 3.5 7.5 a 2 2 0 0 1 2 -2 h 3.4 a 1 1 0 0 1 .8 .4 l 1.6 1.9 h 7.2 a 2 2 0 0 1 2 2 v 8.2 a 2 2 0 0 1 -2 2 h -13 a 2 2 0 0 1 -2 -2 z", "M 3.5 10.2 h 17")
    val folderPlus = ic(W, "M 3.5 7.5 a 2 2 0 0 1 2 -2 h 3.4 a 1 1 0 0 1 .8 .4 l 1.6 1.9 h 7.2 a 2 2 0 0 1 2 2 v 8.2 a 2 2 0 0 1 -2 2 h -13 a 2 2 0 0 1 -2 -2 z", "M 12 12 v 5 M 9.5 14.5 h 5")
    val image = ic(W, "M 6 5 H 18 A 2.5 2.5 0 0 1 20.5 7.5 V 16.5 A 2.5 2.5 0 0 1 18 19 H 6 A 2.5 2.5 0 0 1 3.5 16.5 V 7.5 A 2.5 2.5 0 0 1 6 5 Z", "M 3.8 16.5 l 4.7 -4.7 4 4 2.3 -2.3 5 5", "M 14.3 9.4 A 1.5 1.5 0 1 0 17.3 9.4 A 1.5 1.5 0 1 0 14.3 9.4 Z")
    val file = ic(W, "M 6.5 3.5 h 7 l 4.5 4.5 v 11.5 a 1 1 0 0 1 -1 1 H 6.5 a 1 1 0 0 1 -1 -1 v -15 a 1 1 0 0 1 1 -1 z", "M 13.5 3.5 V 8 H 18", "M 8.5 12.5 h 7 M 8.5 15.5 h 7 M 8.5 18 h 4")
    val pen = ic(W, "M 15.8 4.2 a 1.8 1.8 0 0 1 2.5 0 l 1.5 1.5 a 1.8 1.8 0 0 1 0 2.5 L 8.5 19.5 4 20 l .5 -4.5 z", "M 13.8 6.2 l 4 4")
    val trash = ic(W, "M 4.5 6.5 h 15", "M 9.5 6.5 V 5 a 1 1 0 0 1 1 -1 h 3 a 1 1 0 0 1 1 1 v 1.5", "M 6.5 6.5 l .8 12.6 a 1.5 1.5 0 0 0 1.5 1.4 h 6.4 a 1.5 1.5 0 0 0 1.5 -1.4 l .8 -12.6")
    val search = ic(W, "M 4.5 10.5 A 6 6 0 1 0 16.5 10.5 A 6 6 0 1 0 4.5 10.5 Z", "M 15 15 l 4.5 4.5")
    val plus = ic(W, "M 12 5 v 14 M 5 12 h 14")
    val back = ic(W, "M 14.5 5.5 L 8 12 l 6.5 6.5")
    val play = ic(W, "M 8.5 5.8 v 12.4 a .8 .8 0 0 0 1.2 .7 l 9.6 -6.2 a .8 .8 0 0 0 0 -1.4 L 9.7 5.1 a .8 .8 0 0 0 -1.2 .7 z")
    val pause = ic(W, "M 9 6 v 12 M 15 6 v 12")
    val az = ic(W, "M 4.5 17 l 3 -9.5 3 9.5 M 5.6 13.6 h 3.8", "M 13.5 8 h 5 l -5 8.5 h 5")
    val clock = ic(W, "M 3.5 12 A 8.5 8.5 0 1 0 20.5 12 A 8.5 8.5 0 1 0 3.5 12 Z", "M 12 7.5 V 12 l 3 2")
    val close = ic(W, "M18 6 6 18", "M6 6 18 18")
    val ok = ic(1.6f, "M20 6 9 17 4 12")
    val home = ic(W, "M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M10 20v-5h4v5")
    val up = ic(1.4f, "M8 14 12 10 16 14")
    val down = ic(1.4f, "M8 10 12 14 16 10")

    // les modes d'affichage
    val sun = ic(W, "M 8 12 A 4 4 0 1 0 16 12 A 4 4 0 1 0 8 12 Z", "M 12 3 v 2 M 12 19 v 2 M 3 12 h 2 M 19 12 h 2 M 5.6 5.6 l 1.4 1.4 M 17 17 l 1.4 1.4 M 5.6 18.4 l 1.4 -1.4 M 17 7 l 1.4 -1.4")
    val moon = ic(W, "M 20 14.5 A 8 8 0 1 1 9.5 4 A 6.5 6.5 0 0 0 20 14.5 Z")
    /** Comme le téléphone : un disque à moitié plein, moitié jour, moitié nuit. */
    val auto = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        addPath(PathParser().parsePathString("M 3.5 12 A 8.5 8.5 0 1 0 20.5 12 A 8.5 8.5 0 1 0 3.5 12 Z").toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = W)
        addPath(PathParser().parsePathString("M 12 3.5 A 8.5 8.5 0 0 1 12 20.5 Z").toNodes(), fill = SolidColor(Color.White))
    }.build()
    /** Une goutte d'encre : pleine de la couleur [ink], cernée de [line]. */
    fun drop(ink: Color, line: Color) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        addPath(PathParser().parsePathString("M 12 3.5 C 9 8 6.5 11 6.5 14.5 a 5.5 5.5 0 0 0 11 0 C 17.5 11 15 8 12 3.5 Z").toNodes(),
            fill = SolidColor(ink), stroke = SolidColor(line), strokeLineWidth = W, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()

    /** Logo : une note dont la hampe devient une ligne de paroles (or), deux lignes plus discrètes (gris). [w] : épaisseur du trait, plus fine quand il est affiché en grand. */
    fun logo(gold: Color, grey: Color, w: Float) = ImageVector.Builder(defaultWidth = 64.dp, defaultHeight = 64.dp, viewportWidth = 64f, viewportHeight = 64f).apply {
        fun p(d: String, c: Color) = addPath(PathParser().parsePathString(d).toNodes(), stroke = SolidColor(c), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        group(rotate = -22f, pivotX = 18f, pivotY = 47f) { p("M11.8 47A6.2 4.6 0 1 0 24.2 47A6.2 4.6 0 1 0 11.8 47Z", gold) }
        p("M23.8 45V14Q24 12 26 12H58", gold)
        p("M32 24H58M32 34H50", grey)
    }.build()
}
