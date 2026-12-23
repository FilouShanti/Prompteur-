package app.singprompter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Base de paroles gratuite et ouverte LRCLIB (lrclib.net) : sert seulement à retrouver le vrai titre, l'artiste
 * et les couplets d'une chanson. On n'affiche que les lignes apportées par l'utilisateur.
 * Aucun coût, aucun serveur à nous ; sans internet, on s'en passe.
 */
object Online {
    data class Match(val title: String, val artist: String, val plain: String, val score: Double)

    /** À partir de ce score (part des lignes retrouvées), la chanson est reconnue à coup sûr. */
    const val SURE = 0.7

    private fun search(q: String): JSONArray? {
        val c = try { URL("https://lrclib.net/api/search?q=" + URLEncoder.encode(q.take(80), "UTF-8")).openConnection() as HttpURLConnection } catch (_: Exception) { return null }
        return try {
            c.connectTimeout = 4000; c.readTimeout = 6000
            c.setRequestProperty("User-Agent", "SingerPrompter/1.0 (Android)")
            if (c.responseCode == 200) JSONArray(c.inputStream.bufferedReader().use { it.readText() }) else null
        } catch (_: Exception) { null } finally { c.disconnect() }
    }

    private fun contains(set: Set<String>, n: String) = n in set || (n.length > 10 && set.any { it.length > 10 && (it.contains(n) || n.contains(it)) })

    /** Les lignes de l'utilisateur qu'on retrouve dans ces paroles : leur nombre, et leur part. */
    private fun overlap(lines: List<String>, plain: String): Pair<Int, Double> {
        val set = plain.lines().map(Lyrics::norm).filter { it.isNotEmpty() }.toSet()
        val ls = lines.map(Lyrics::norm).filter { it.isNotEmpty() }.distinct()
        val hits = ls.count { contains(set, it) }
        return hits to (if (ls.isEmpty()) 0.0 else hits.toDouble() / ls.size)
    }

    /**
     * Cherche la chanson à partir du titre vu sur une capture ([hints]) et de quelques débuts de lignes.
     * Ne renvoie que ce qui ressemble vraiment (au moins la moitié des lignes, et au moins trois : une phrase banale
     * se retrouve dans bien des chansons), et n'insiste pas si le réseau est lent.
     */
    suspend fun find(lines: List<String>, hints: List<String>): Match? = withContext(Dispatchers.IO) {
        val qs = LinkedHashSet<String>()
        hints.filter { it.isNotBlank() }.forEach { qs.add(it) }
        val counts = lines.map(Lyrics::norm).filter { it.split(' ').size >= 2 }.groupingBy { it }.eachCount()
        counts.entries.sortedByDescending { it.value }.take(2).forEach { qs.add(it.key.split(' ').take(6).joinToString(" ")) }
        lines.firstOrNull()?.let { qs.add(Lyrics.norm(it).split(' ').take(6).joinToString(" ")) }
        var best: Match? = null
        val t0 = System.currentTimeMillis()
        for (q in qs.filter { it.isNotBlank() }.take(5)) {
            if (System.currentTimeMillis() - t0 > 8000) break
            val arr = search(q) ?: continue
            for (i in 0 until minOf(arr.length(), 8)) {
                val o = arr.optJSONObject(i) ?: continue
                val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" } ?: continue
                val (hits, s) = overlap(lines, plain)
                if (hits >= 3 && s > (best?.score ?: 0.0)) best = Match(o.optString("trackName"), o.optString("artistName"), plain, s)
            }
            if ((best?.score ?: 0.0) > 0.8) break
        }
        best?.takeIf { it.score >= 0.5 }
    }
}
