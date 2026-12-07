package app.singprompter

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/** Lit le texte d'une capture d'écran, dans le téléphone (ML Kit, sans internet). */
object Ocr {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    /** Renvoie (toutes les lignes lues, lignes de paroles nettoyées). */
    suspend fun read(ctx: Context, uri: Uri): Pair<List<String>, List<String>> {
        val img = InputImage.fromFilePath(ctx, uri)
        val text = client.process(img).await()
        val lines = text.textBlocks.flatMap { it.lines }
            .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
        // regroupe les morceaux posés sur la même ligne visuelle
        val out = mutableListOf<String>()
        var lastTop = Int.MIN_VALUE; var lastH = 0
        for (l in lines) {
            val top = l.boundingBox?.top ?: 0
            val hgt = l.boundingBox?.height() ?: 0
            if (out.isNotEmpty() && Math.abs(top - lastTop) < maxOf(lastH, hgt) / 2) out[out.size - 1] = out.last() + " " + l.text
            else out.add(l.text)
            lastTop = top; lastH = hgt
        }
        return out to Lyrics.cleanOcr(out)
    }

    private val noise = Regex("^(\\d{1,2}[:h.]\\d{2}.*|\\d+ ?%|.*(paroles|lyrics|à suivre|up next|similaire|related).*)$", RegexOption.IGNORE_CASE)

    /** Sur une capture YouTube Music, le titre et l'artiste sont en haut : on s'en sert pour chercher la chanson. */
    fun titleHints(raw: List<String>): List<String> {
        val top = raw.take(6).map { it.trim() }.filter { it.length in 2..60 && !noise.matches(it) }.take(2)
        return when (top.size) { 0 -> emptyList(); 1 -> top; else -> listOf(top[0] + " " + top[1], top[0], top[1]) }
    }
}
