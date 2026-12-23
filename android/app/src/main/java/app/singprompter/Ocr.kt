package app.singprompter

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Lit le texte d'une capture d'écran, dans le téléphone (ML Kit, sans internet). */
object Ocr {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /**
     * Une capture lue. [head] : ce qui est écrit en haut, sous la barre d'état (au-dessus des onglets de l'appli de
     * musique quand on les a reconnus : [tabbed]) ; [Lyrics.titleArtist] y cherche le titre et l'artiste.
     * [lines] : ses paroles nettoyées, avec "" aux blancs entre couplets.
     */
    class Shot(val head: List<String>, val tabbed: Boolean, val lines: List<String>)

    private class Row(val text: String, val top: Int, val bottom: Int, val h: Int)

    /**
     * On se sert de la position des lignes : la barre d'état et la barre de navigation sont ignorées, les lignes
     * coupées par le bord aussi, et les textes d'une autre taille que les paroles (titre, boutons) sont écartés.
     */
    suspend fun read(ctx: Context, uri: Uri): Shot = withContext(Dispatchers.Default) {
        val img = InputImage.fromFilePath(ctx, uri)
        val height = img.height.coerceAtLeast(1)
        val text = client.process(img).await()
        val lines = text.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }
            .sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
        // regroupe les morceaux posés sur la même ligne visuelle, puis les remet dans l'ordre de lecture, de gauche à droite
        val groups = mutableListOf<MutableList<Text.Line>>()
        for (l in lines) {
            val bb = l.boundingBox!!
            val first = groups.lastOrNull()?.first()?.boundingBox
            if (first != null && Math.abs(bb.top - first.top) < maxOf(first.height(), bb.height()) / 2) groups.last().add(l) else groups.add(mutableListOf(l))
        }
        val rows = groups.map { g ->
            Row(g.sortedBy { it.boundingBox!!.left }.joinToString(" ") { it.text }, g.first().boundingBox!!.top, g.maxOf { it.boundingBox!!.bottom }, g.first().boundingBox!!.height())
        }
        // la barre d'état (heure, batterie) n'est ni un titre ni des paroles
        val below = rows.filter { it.top > height * 0.045 }
        // l'écran de paroles d'une appli de musique : une rangée d'onglets sépare l'en-tête (titre, artiste) des paroles
        val tabs = below.indexOfLast { it.top < height * 0.4 && Lyrics.tabBar(it.text) }
        val head = (if (tabs >= 0) below.take(tabs) else below.take(6)).map { it.text }
        // barre de navigation et lignes coupées par le bord
        val inside = below.drop(tabs + 1).filter { it.bottom < height * 0.955 && it.top > it.h * 0.4 && it.bottom < height - it.h * 0.4 }
        if (inside.size < 3) return@withContext Shot(head, tabs >= 0, Lyrics.cleanOcr(inside.map { it.text }))
        // taille des paroles = la taille la plus fréquente
        val hs = inside.map { it.h }.sorted()
        val med = hs[hs.size / 2]
        val lyr = inside.filter { it.h >= med * 0.72 && it.h <= med * 1.4 }
        // un écart nettement plus grand que d'habitude entre deux lignes = un blanc entre deux couplets
        val gaps = lyr.zipWithNext { x, y -> y.top - x.top }.filter { it > 0 }.sorted()
        val pitch = if (gaps.isEmpty()) med * 2 else gaps[gaps.size / 3]
        val out = mutableListOf<String>()
        lyr.forEachIndexed { i, r ->
            if (i > 0 && r.top - lyr[i - 1].top > pitch * 1.55) out.add("")
            out.add(r.text)
        }
        Shot(head, tabs >= 0, Lyrics.cleanOcr(out))
    }
}
