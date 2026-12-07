package app.singprompter

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import org.json.JSONObject

/**
 * IA embarquée (Gemini Nano, dans le téléphone, gratuite, sans internet) pour remettre les paroles
 * dans l'ordre, retirer les doublons des captures et regrouper en couplets/refrains.
 * Sur les téléphones qui ne l'ont pas, on garde le découpage automatique.
 */
object Nano {
    private val model by lazy { Generation.getClient() }

    /** À l'ouverture : si le modèle peut être téléchargé, on le fait en arrière-plan pour la prochaine fois. */
    suspend fun warmUp() {
        try { if (model.checkStatus() == FeatureStatus.DOWNLOADABLE) model.download().collect { } } catch (_: Throwable) {}
    }

    private suspend fun ready() = try { model.checkStatus() == FeatureStatus.AVAILABLE } catch (_: Throwable) { false }

    data class Result(val title: String, val artist: String, val sections: List<List<String>>)

    suspend fun structure(lines: List<String>): Result? {
        if (lines.size < 4 || !ready()) return null
        val src = lines.take(150)
        val numbered = src.mapIndexed { i, l -> "$i: $l" }.joinToString("\n")
        val prompt = """Here are song lyric lines, numbered. They come from screenshots or copy-paste: some lines may be duplicated (overlapping screenshots), out of order, or be interface text rather than lyrics.
Group them into the song's sections (verse, chorus, bridge) in the right order, using only the line NUMBERS. Remove accidental duplicates and lines that are not lyrics. If you recognise the song and know a chorus repeats, you may repeat its numbers.
Reply with JSON only: {"title":"song title or empty","artist":"artist or empty","sections":[[0,1,2,3],[4,5,6,7]]}

$numbered"""
        return try {
            val r = model.generateContent(generateContentRequest(TextPart(prompt)) { temperature = 0.1f; topK = 5 })
            val text = r.candidates.firstOrNull()?.text ?: return null
            val json = text.substring(text.indexOf('{').takeIf { it >= 0 } ?: return null, text.lastIndexOf('}') + 1)
            val o = JSONObject(json)
            val a = o.getJSONArray("sections")
            val secs = mutableListOf<List<String>>()
            val used = mutableSetOf<Int>()
            for (k in 0 until a.length()) {
                val s = a.getJSONArray(k)
                val sec = mutableListOf<String>()
                for (j in 0 until s.length()) { val n = s.optInt(j, -1); if (n in src.indices) { used.add(n); sec.addAll(Lyrics.splitLine(src[n])) } }
                if (sec.isNotEmpty()) secs.add(sec)
            }
            // garde-fou : si l'IA a laissé tomber trop de lignes, on ne lui fait pas confiance
            if (used.size < src.map(Lyrics::norm).toSet().size * 0.7) return null
            Result(o.optString("title"), o.optString("artist"), secs)
        } catch (_: Throwable) { null }
    }
}
