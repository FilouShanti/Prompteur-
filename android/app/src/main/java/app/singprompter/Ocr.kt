package app.singprompter

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Lit le texte d'une capture d'écran, dans le téléphone (ML Kit, sans internet). */
object Ocr {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Une capture lue. [raw] : tout le texte vu, de haut en bas. [lines] : ses paroles nettoyées, avec "" aux blancs entre couplets. */
    class Shot(val raw: List<String>, val lines: List<String>)

    private class Row(var text: String, val top: Int, var bottom: Int, val h: Int)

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
        // regroupe les morceaux posés sur la même ligne visuelle
        val rows = mutableListOf<Row>()
        for (l in lines) {
            val bb = l.boundingBox!!
            val last = rows.lastOrNull()
            if (last != null && Math.abs(bb.top - last.top) < maxOf(last.h, bb.height()) / 2) { last.text += " " + l.text; last.bottom = maxOf(last.bottom, bb.bottom) }
            else rows.add(Row(l.text, bb.top, bb.bottom, bb.height()))
        }
        val raw = rows.map { it.text }
        // barres du système et lignes coupées par le bord
        val inside = rows.filter { it.top > height * 0.045 && it.bottom < height * 0.955 && it.top > it.h * 0.4 && it.bottom < height - it.h * 0.4 }
        if (inside.size < 3) return@withContext Shot(raw, Lyrics.cleanOcr(inside.map { it.text }))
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
        Shot(raw, Lyrics.cleanOcr(out))
    }

    private val noise = Regex("^(\\d{1,2}[:h.]\\d{2}.*|\\d+ ?%|.*(paroles|lyrics|à suivre|up next|similaire|related).*)$")

    private fun header(raw: List<String>) = raw.take(6).map { it.trim() }.filter { it.length in 2..60 && !noise.matches(it.lowercase()) }

    /** En-tête « Titre / Artiste » en haut d'une capture, seulement s'il en a bien l'air. */
    fun topLines(raw: List<String>): List<String> {
        val top = header(raw)
        val i = top.indices.firstOrNull { it + 1 < top.size && top[it].split(' ').size <= 6 && Lyrics.nameLike(top[it + 1]) } ?: return emptyList()
        return listOf(top[i], top[i + 1])
    }

    /** Sur une capture YouTube Music, le titre et l'artiste sont en haut : on s'en sert pour chercher la chanson. */
    fun titleHints(raw: List<String>): List<String> {
        val top = header(raw).take(2)
        return when (top.size) { 0 -> emptyList(); 1 -> top; else -> listOf(top[0] + " " + top[1], top[0], top[1]) }
    }
}
