package app.singprompter

import java.text.Normalizer

object Lyrics {
    private val marks = Regex("\\p{Mn}+")
    private val apos = Regex("[’'`\\-]")
    private val nonWord = Regex("[^a-z0-9 ]+")
    private val spaces = Regex("\\s+")

    fun norm(s: String): String {
        val n = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")
        return n.replace(apos, " ").replace(nonWord, " ").replace(spaces, " ").trim()
    }

    fun words(s: String?): List<String> = if (s.isNullOrBlank()) emptyList() else norm(s).split(' ').filter { it.isNotEmpty() }

    const val MAX = 30
    private val cutRe = Regex("[,;:!?)]\\s|\\s(?:et|mais|ou|que|qui|quand|comme|and|but|or|when|that|cause|'cause|y|pero|que|e|ma|und|aber)\\s|\\s[-–]\\s", RegexOption.IGNORE_CASE)

    /** Coupe une ligne trop longue aux pauses naturelles du chant. */
    fun splitLine(line: String): List<String> {
        val t = line.trim()
        if (t.length <= MAX) return listOf(t)
        val mid = t.length / 2.0
        var cut = -1
        var best = Double.MAX_VALUE
        for (m in cutRe.findAll(t)) {
            val at = if (m.value.trim().firstOrNull()?.let { it in ",;:!?)" } == true) m.range.first + 1 else m.range.first
            val d = Math.abs(at - mid)
            if (d < best && at > 8 && t.length - at > 8) { best = d; cut = at }
        }
        if (cut < 0 || best > t.length * 0.3) {
            cut = t.lastIndexOf(' ', (mid + 4).toInt())
            if (cut < 8) cut = t.indexOf(' ', mid.toInt())
        }
        if (cut <= 0 || cut >= t.length) return listOf(t)
        return splitLine(t.substring(0, cut)) + splitLine(t.substring(cut))
    }

    private val timeTag = Regex("^\\s*\\[[0-9:.]+]")
    private val sectionTag = Regex("^\\[.*]$|^\\((refrain|chorus|couplet|verse|pont|bridge|x\\d)\\)$", RegexOption.IGNORE_CASE)

    /** Texte brut -> sections (séparées par des lignes vides ou des repères [Refrain]) de lignes courtes. */
    fun toSections(text: String): List<List<String>> {
        val raw = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        for (r in text.lines()) {
            val l = r.replace(timeTag, "").trim()
            if (l.isEmpty() || sectionTag.matches(l)) {
                if (cur.isNotEmpty()) raw.add(cur)
                cur = mutableListOf()
                continue
            }
            cur.add(l)
        }
        if (cur.isNotEmpty()) raw.add(cur)
        // texte collé sans lignes vides : on retrouve couplets et refrains tout seuls
        val secs = if (raw.size == 1 && raw[0].size > 8) autoSections(raw[0]) else raw
        return secs.map { sec -> sec.flatMap { splitLine(it) } }
    }

    /** Coupe un bloc continu en sections : autour des passages qui se répètent (refrains), sinon par 4 lignes. */
    fun autoSections(lines: List<String>): List<List<String>> {
        val n = lines.map(::norm)
        val pairs = HashMap<String, Int>()
        for (i in 0 until n.size - 1) pairs.merge(n[i] + "|" + n[i + 1], 1, Int::plus)
        val rep = BooleanArray(n.size)
        for (i in 0 until n.size - 1) if ((pairs[n[i] + "|" + n[i + 1]] ?: 0) > 1) { rep[i] = true; rep[i + 1] = true }
        val cuts = sortedSetOf<Int>()
        for (i in 1 until n.size) if (rep[i] != rep[i - 1]) cuts.add(i)
        // un refrain qui suit directement un autre refrain : on coupe là où le premier vers revient
        val firstRep = n.indices.firstOrNull { rep[it] }
        if (firstRep != null) for (i in firstRep + 2 until n.size) if (rep[i] && n[i] == n[firstRep]) cuts.add(i)
        val out = mutableListOf<List<String>>()
        var start = 0
        for (c in cuts + n.size) {
            val block = lines.subList(start, c)
            // les blocs trop longs sont coupés par 4 lignes
            if (block.size > 8) block.chunked(4).forEach { out.add(it) } else if (block.isNotEmpty()) out.add(block)
            start = c
        }
        return out
    }

    /** Ajoute b à a en retirant le chevauchement (captures d'écran qui se recouvrent). */
    fun mergeLines(a: List<String>, b: List<String>): List<String> {
        val na = a.map(::norm); val nb = b.map(::norm)
        for (k in minOf(na.size, nb.size) downTo 1) {
            var ok = true
            for (i in 0 until k) if (na[na.size - k + i] != nb[i]) { ok = false; break }
            if (ok) return a + b.drop(k)
        }
        val tail = na.takeLast(8).toSet()
        return a + b.filterIndexed { i, _ -> !(i < 8 && nb[i] in tail) }
    }

    private val ui = Regex("^(paroles|lyrics|source|musixmatch|lyricfind|à suivre|up next|connexe|related|suivant|traduire|translate|\\d{1,2}[:h]\\d{2}|\\d+ ?%)", RegexOption.IGNORE_CASE)
    private val letters = Regex("\\p{L}{2}")

    fun cleanOcr(lines: List<String>): List<String> = lines
        .map { it.replace(Regex("[|_~«»•·]"), " ").replace(spaces, " ").trim() }
        .filter { it.length >= 3 && letters.containsMatchIn(it) && !ui.containsMatchIn(it) && !it.lowercase().startsWith("paroles de") }

    private val fr = setOf("je","tu","il","elle","nous","vous","les","des","est","une","et","pas","que","qui","mon","ma","ton","ta","sur","dans","pour","avec","le","la")
    private val en = setOf("the","you","and","is","are","my","your","me","i","it","in","on","to","of","we","love","oh")
    private val es = setOf("el","los","las","y","que","de","mi","tu","yo","con","por","para","una","amor","es")
    private val de = setOf("ich","du","und","der","die","das","nicht","ist","mein","dein","mit","ein","eine","wir")
    private val it_ = setOf("il","che","di","non","mi","ti","sono","una","per","con","amore","io","tu")
    private val pt = setOf("eu","voce","nao","que","de","meu","minha","com","uma","para","amor","os","as")

    fun guessLang(text: String): String {
        val w = words(text)
        val score = mapOf(
            "fr-FR" to w.count { it in fr }, "en-US" to w.count { it in en }, "es-ES" to w.count { it in es },
            "de-DE" to w.count { it in de }, "it-IT" to w.count { it in it_ }, "pt-BR" to w.count { it in pt })
        return score.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key ?: "fr-FR"
    }
}

/** Retrouve où l'on en est dans la chanson à partir des derniers mots entendus. */
class Tracker(lines: List<String>) {
    private data class Tok(val w: String, val line: Int)
    private val toks: List<Tok> = lines.flatMapIndexed { i, l -> Lyrics.words(l).map { Tok(it, i) } }
    var pos = 0

    fun jumpToLine(line: Int) { val k = toks.indexOfFirst { it.line >= line }; if (k >= 0) pos = k }

    private fun lev(a: String, b: String): Int {
        if (a == b) return 0
        var p = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val c = IntArray(b.length + 1); c[0] = i
            for (j in 1..b.length) c[j] = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            p = c
        }
        return p[b.length]
    }

    private fun sim(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 3 || b.length < 3) return 0.0
        val r = 1.0 - lev(a, b).toDouble() / maxOf(a.length, b.length)
        return if (r >= 0.67) r else 0.0
    }

    /** Renvoie la ligne à surligner, ou null si rien de sûr. */
    fun track(heard: List<String>): Int? {
        if (toks.isEmpty() || heard.isEmpty()) return null
        val r = heard.takeLast(10)
        val lo = maxOf(0, pos - 40); val hi = minOf(toks.size, pos + 120)
        val w = toks.subList(lo, hi)
        var prev = DoubleArray(w.size + 1)
        var best = -1.0; var bj = -1
        for (i in 1..r.size) {
            val row = DoubleArray(w.size + 1)
            for (j in 1..w.size) {
                val s = sim(r[i - 1], w[j - 1].w)
                row[j] = maxOf(0.0, prev[j - 1] + if (s > 0) 2 * s else -1.0, prev[j] - 0.7, row[j - 1] - 0.7)
            }
            if (i >= r.size - 2) for (j in 1..w.size) {
                if (row[j] < 3) continue
                val g = lo + j - 1
                val adj = row[j] - 0.025 * maxOf(0, g - pos) - 0.12 * maxOf(0, pos - g - 1)
                if (adj > best) { best = adj; bj = g }
            }
            prev = row
        }
        if (bj < 0) return null
        pos = bj + 1
        val ln = toks[bj].line
        // on allume la ligne suivante un peu avant la fin de la ligne chantée
        var left = 0; var k = bj + 1
        while (k < toks.size && toks[k].line == ln) { left++; k++ }
        val size = toks.count { it.line == ln }
        val next = toks.getOrNull(k)?.line
        return if (next != null && (left == 0 || (left == 1 && size >= 4))) next else ln
    }
}
