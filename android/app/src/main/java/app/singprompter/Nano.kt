package app.singprompter

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * IA embarquée (Gemini Nano : dans le téléphone, gratuite, sans internet), sur les téléphones récents qui l'ont déjà.
 * On ne lui demande qu'une chose : où passent les blancs entre les couplets d'un texte d'un seul bloc. Elle ne peut
 * donc ni supprimer, ni déplacer, ni inventer une ligne. Partout ailleurs, le découpage automatique fait le travail.
 * On ne déclenche jamais nous-mêmes le téléchargement du modèle, très volumineux : on s'en sert s'il est déjà là.
 */
object Nano {
    private val model by lazy { Generation.getClient() }

    private const val MAX_LINES = 150

    /** Les numéros des lignes qui ouvrent un couplet ou un refrain (à valider avec [Lyrics.cut]), ou null sans IA ou sans réponse lisible. */
    suspend fun stanzas(lines: List<String>): List<Int>? {
        if (lines.size !in 6..MAX_LINES) return null
        return try {
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return null
            val numbered = lines.mapIndexed { i, l -> "$i: $l" }.joinToString("\n")
            val prompt = """Below are the lines of a song, numbered from 0, in the right order.
Split the song into its sections (verses, choruses, bridge). Do not change, remove or reorder anything: only give the numbers of the lines that START a section. A section usually has 2 to 8 lines, and a chorus that comes back starts a new section each time.
Reply with JSON only, like this: {"starts":[0,4,8,12]}

$numbered"""
            val r = model.generateContent(generateContentRequest(TextPart(prompt)) { temperature = 0.1f; topK = 5 })
            val text = r.candidates.firstOrNull()?.text ?: return null
            val from = text.indexOf('{'); val to = text.lastIndexOf('}')
            if (from < 0 || to < from) return null
            val a = JSONObject(text.substring(from, to + 1)).optJSONArray("starts") ?: return null
            List(a.length()) { a.optInt(it, -1) }
        } catch (e: CancellationException) { throw e } catch (_: Throwable) { null } // IA absente ou réponse illisible : on s'en passe
    }
}
