package app.singprompter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Base de paroles gratuite et ouverte LRCLIB (lrclib.net) : sert seulement à retrouver le vrai titre,
 * l'artiste et l'ordre des couplets. On n'affiche que les lignes apportées par l'utilisateur.
 * Aucun coût, aucun serveur à nous ; sans internet, on s'en passe.
 */
object Online {
    /** Vrai dès qu'une réponse est arrivée : sans réseau, on retentera plus tard. */
    @Volatile var reachable = false

    data class Match(val title: String, val artist: String, val plain: String, val score: Double)

    private fun search(q: String): JSONArray? = try {
        val u = URL("https://lrclib.net/api/search?q=" + URLEncoder.encode(q.take(80), "UTF-8"))
        (u.openConnection() as HttpURLConnection).run {
            connectTimeout = 5000; readTimeout = 8000
            setRequestProperty("User-Agent", "SingerPrompter/1.0 (https://github.com/FilouShanti/Prompteur-)")
            if (responseCode != 200) null else JSONArray(inputStream.bufferedReader().use { it.readText() }).also { reachable = true }
        }
    } catch (_: Exception) { null }

    private fun contains(set: Set<String>, n: String) = n in set || (n.length > 10 && set.any { it.length > 10 && (it.contains(n) || n.contains(it)) })

    private fun overlap(lines: List<String>, plain: String): Double {
        val set = plain.lines().map(Lyrics::norm).filter { it.isNotEmpty() }.toSet()
        val ls = lines.map(Lyrics::norm).filter { it.isNotEmpty() }.distinct()
        return if (ls.isEmpty()) 0.0 else ls.count { contains(set, it) }.toDouble() / ls.size
    }

    suspend fun find(lines: List<String>, hints: List<String>): Match? = withContext(Dispatchers.IO) {
        val qs = LinkedHashSet<String>()
        hints.filter { it.isNotBlank() }.forEach { qs.add(it) }
        val counts = lines.map(Lyrics::norm).filter { it.split(' ').size >= 2 }.groupingBy { it }.eachCount()
        counts.entries.sortedByDescending { it.value }.take(2).forEach { qs.add(it.key.split(' ').take(6).joinToString(" ")) }
        lines.firstOrNull()?.let { qs.add(Lyrics.norm(it).split(' ').take(6).joinToString(" ")) }
        var best: Match? = null
        for (q in qs.take(5)) {
            val arr = search(q) ?: continue
            for (i in 0 until minOf(arr.length(), 8)) {
                val o = arr.getJSONObject(i)
                val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" } ?: continue
                val s = overlap(lines, plain)
                if (s > (best?.score ?: 0.0)) best = Match(o.optString("trackName"), o.optString("artistName"), plain, s)
            }
            if ((best?.score ?: 0.0) > 0.8) break
        }
        best?.takeIf { it.score >= 0.5 }
    }

    /** Remet les lignes de l'utilisateur dans l'ordre officiel, refrains répétés compris. */
    fun reorder(lines: List<String>, plain: String): List<List<String>> {
        val mine = LinkedHashMap<String, String>()
        lines.forEach { val n = Lyrics.norm(it); if (n.isNotEmpty() && n !in mine) mine[n] = it }
        val secs = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        for (l in plain.lines()) {
            val n = Lyrics.norm(l)
            if (n.isEmpty()) { if (cur.isNotEmpty()) secs.add(cur); cur = mutableListOf(); continue }
            val mineLine = mine[n] ?: mine.entries.firstOrNull { (k, _) -> k.length > 10 && n.length > 10 && (k.contains(n) || n.contains(k)) }?.value
            if (mineLine != null) cur.add(mineLine)
        }
        if (cur.isNotEmpty()) secs.add(cur)
        return secs
    }
}
