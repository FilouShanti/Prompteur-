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
    fun splitLine(line: String, max: Int = MAX): List<String> {
        val t = line.trim()
        if (t.length <= max) return listOf(t)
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
        return splitLine(t.substring(0, cut), max) + splitLine(t.substring(cut), max)
    }

    private val timeTag = Regex("^\\s*\\[[0-9:.]+]")
    private val sectionTag = Regex("^\\[.*]$|^\\((refrain|chorus|couplet|verse|pont|bridge|x\\d)\\)$", RegexOption.IGNORE_CASE)

    /** Texte brut -> sections (séparées par des lignes vides ou des repères [Refrain]). Les lignes restent entières : l'écran les coupe à sa largeur. */
    fun toSections(text: String): List<List<String>> = sectionize(text.lines().map { it.replace(timeTag, "").trim() }.map { if (sectionTag.matches(it)) "" else it })

    /** Texte modifié à la main : on respecte exactement les lignes vides de l'utilisateur. */
    fun fromEdited(text: String): List<List<String>> {
        val out = mutableListOf<List<String>>(); var cur = mutableListOf<String>()
        for (r in text.lines()) { val l = r.trim(); if (l.isEmpty()) { if (cur.isNotEmpty()) out.add(cur); cur = mutableListOf() } else cur.add(l) }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** Lignes avec des "" pour les blancs -> couplets et refrains. */
    fun sectionize(lines: List<String>): List<List<String>> {
        val raw = mutableListOf<List<String>>(); var cur = mutableListOf<String>()
        for (l in lines) { if (l.isBlank()) { if (cur.isNotEmpty()) raw.add(cur); cur = mutableListOf() } else cur.add(l.trim()) }
        if (cur.isNotEmpty()) raw.add(cur)
        // des blancs fiables : on les garde, en recoupant seulement les blocs énormes
        if (raw.size >= 2 && raw.count { it.size <= 10 } * 2 >= raw.size) return raw.flatMap { if (it.size > 10) autoSections(it) else listOf(it) }
        return autoSections(raw.flatten())
    }

    /**
     * Bloc continu -> sections de 4 lignes (le cas le plus courant), en ouvrant une nouvelle section
     * quand revient le début d'un refrain déjà vu.
     */
    fun autoSections(lines: List<String>): List<List<String>> {
        if (lines.size <= 5) return if (lines.isEmpty()) emptyList() else listOf(lines)
        val n = lines.map(::norm)
        val pairs = HashMap<String, Int>()
        for (i in 0 until n.size - 1) pairs.merge(n[i] + "|" + n[i + 1], 1, Int::plus)
        // débuts de passages répétés (au moins deux lignes qui reviennent ensemble)
        val repStart = BooleanArray(n.size)
        for (i in 0 until n.size - 1) if ((pairs[n[i] + "|" + n[i + 1]] ?: 0) > 1 && (i == 0 || (pairs[n[i - 1] + "|" + n[i]] ?: 0) <= 1)) repStart[i] = true
        val out = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        for (i in lines.indices) {
            if (cur.size >= 4 || (repStart[i] && cur.size >= 2)) { out.add(cur); cur = mutableListOf() }
            cur.add(lines[i])
        }
        if (cur.isNotEmpty()) { if (cur.size == 1 && out.isNotEmpty()) out[out.size - 1] = out.last() + cur else out.add(cur) }
        return out
    }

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

    /** Deux lignes lues sur deux captures différentes : identiques à quelques erreurs de lecture près. */
    fun same(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x == y) return x.isNotEmpty()
        if (x.length < 6 || y.length < 6) return false
        return lev(x, y) <= maxOf(x.length, y.length) / 6
    }

    /** Ajoute b à a en retirant le chevauchement (captures d'écran qui se recouvrent). Les "" (blancs) sont gardés. */
    fun mergeLines(a: List<String>, b: List<String>): List<String> {
        val ai = a.indices.filter { a[it].isNotBlank() }; val bi = b.indices.filter { b[it].isNotBlank() }
        for (k in minOf(ai.size, bi.size, 25) downTo 1) {
            var ok = true
            for (i in 0 until k) if (!same(a[ai[ai.size - k + i]], b[bi[i]])) { ok = false; break }
            if (ok) return a + b.drop(bi[k - 1] + 1)
        }
        return if (a.isEmpty()) b else a + "" + b
    }

    /** Lignes collées par la largeur d'écran de l'appli d'origine ("I think I see my father" / "coming") : on les recolle. */
    fun joinWraps(lines: List<String>): List<String> {
        val txt = lines.filter { it.isNotBlank() }
        val lowerStarts = txt.count { it.first().isLowerCase() }
        if (txt.isEmpty() || lowerStarts * 2 > txt.size) return lines // paroles écrites tout en minuscules : on ne touche à rien
        val out = mutableListOf<String>()
        for (l in lines) {
            val prev = out.lastOrNull()
            if (l.isNotBlank() && prev != null && prev.isNotBlank() && l.first().isLowerCase() && prev.last() !in ".!?" && prev.length + l.length < 60) out[out.size - 1] = "$prev $l"
            else out.add(l)
        }
        return out
    }

    private val mixedCase = Regex("\\p{Ll}\\p{Lu}{2,}|\\p{Lu}{2,}\\p{Ll}{2,}\\p{Lu}|\\p{Ll}\\p{Lu}\\b")
    private val digitWord = Regex("\\p{L}\\d|\\d\\p{L}")
    private val clock = Regex("\\b\\d{1,2}[:h]\\d{2}\\b")
    private val glued = Regex("\\p{Ll}\\.\\p{Lu}")

    /** Ressemble à un nom (artiste) : 1 à 4 mots, tous avec une majuscule. */
    fun nameLike(x: String?): Boolean { if (x.isNullOrBlank()) return false; val w = x.trim().split(' '); return w.size in 1..4 && w.all { it.firstOrNull()?.isUpperCase() == true } }

    /** Ligne illisible (bout d'interface ou texte recouvert, mal lu). */
    fun garbage(l: String): Boolean = mixedCase.containsMatchIn(l) || digitWord.containsMatchIn(l) || clock.containsMatchIn(l) || glued.containsMatchIn(l)

    /**
     * Remet au propre des lignes de paroles : enlève les déchets de lecture, le titre et l'artiste
     * recopiés depuis l'en-tête des captures, recolle les lignes coupées, enlève les répétitions accidentelles.
     */
    fun tidy(lines: List<String>, title: String = "", artist: String = ""): List<String> {
        val nt = norm(title); val na = norm(artist)
        val src = lines.map { if (it.isBlank()) "" else it.trim() }
        val keep = mutableListOf<String>()
        fun header(x: String?) = nameLike(x) && norm(x!!) != nt
        // une paire "Titre / Artiste" (deux noms courts) qui revient : c'est l'en-tête des captures
        val pairCount = HashMap<String, Int>()
        for (i in 0 until src.size - 1) if (nameLike(src[i]) && nameLike(src[i + 1])) pairCount.merge(norm(src[i]) + "|" + norm(src[i + 1]), 1, Int::plus)
        val drop = HashSet<Int>()
        for (i in 0 until src.size - 1) if ((pairCount[norm(src[i]) + "|" + norm(src[i + 1])] ?: 0) >= 2) { drop.add(i); drop.add(i + 1) }
        var skip = -1
        for ((i, l) in src.withIndex()) {
            if (i == skip || i in drop) continue
            if (l.isEmpty()) { keep.add(""); continue }
            // en-tête "Titre / Artiste" d'une capture recopié au milieu des paroles
            if (nt.isNotEmpty() && norm(l) == nt && header(src.getOrNull(i + 1))) { skip = i + 1; continue }
            val n = norm(l)
            if (garbage(l)) continue
            if (na.isNotEmpty() && n == na) continue
            // le titre juste avant l'artiste
            if (nt.isNotEmpty() && n == nt && na.isNotEmpty() && src.getOrNull(i + 1)?.let { norm(it) == na } == true) continue
            keep.add(l)
        }
        val joined = joinWraps(keep)
        val out = mutableListOf<String>()
        for (l in joined) {
            if (l.isEmpty()) { if (out.isNotEmpty() && out.last().isNotEmpty()) out.add(""); continue }
            out.add(l)
        }
        while (out.lastOrNull() == "") out.removeAt(out.size - 1)
        return out
    }

    /** Remet en forme une chanson déjà enregistrée (avant la V3, les lignes étaient coupées et sans blancs fiables). */
    fun relayout(sections: List<List<String>>, title: String, artist: String): List<List<String>> {
        val flat = sections.flatMapIndexed { i, s -> if (i == 0) s else listOf("") + s }
        val t = tidy(flat, title, artist)
        // anciennes sections faites par paquets de 4 : pas fiables, on les refait à partir du texte nettoyé
        return autoSections(t.filter { it.isNotBlank() }).ifEmpty { sections }
    }

    private val ui = Regex("^(paroles|lyrics|source|musixmatch|lyricfind|à suivre|up next|connexe|related|suivant|traduire|translate|\\d{1,2}[:h]\\d{2}|\\d+ ?%)", RegexOption.IGNORE_CASE)
    private val letters = Regex("\\p{L}{2}")

    fun cleanOcr(lines: List<String>): List<String> = lines
        .map { it.replace(Regex("[|_~«»•·]"), " ").replace(spaces, " ").trim() }
        .filter { it.isEmpty() || (it.length >= 3 && letters.containsMatchIn(it) && !ui.containsMatchIn(it) && !it.lowercase().startsWith("paroles de") && !garbage(it)) }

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
