package app.singprompter

import java.text.Normalizer

/**
 * Tout le travail sur le texte des paroles. Rien ici ne dépend du téléphone : ces fonctions sont
 * vérifiées par des tests automatiques (dossier src/test).
 *
 * Règle d'or : ce que l'utilisateur a tapé ou collé n'est jamais supprimé, recollé ni changé d'ordre.
 * Seul le texte lu sur une capture d'écran est nettoyé, parce que la lecture d'image fabrique des déchets.
 */
object Lyrics {
    private val marks = Regex("\\p{Mn}+")
    private val apos = Regex("[’'`\\-]")
    // \\p{Mc} : les signes voyelles des écritures indiennes font partie du mot
    private val nonWord = Regex("[^\\p{L}\\p{N}\\p{Mc} ]+")
    private val spaces = Regex("\\s+")

    /** Texte comparable : minuscules, sans accents ni ponctuation (toutes les écritures, pas seulement a-z). */
    fun norm(s: String): String {
        val low = s.lowercase().replace("œ", "oe").replace("æ", "ae").replace("ß", "ss")
        val n = Normalizer.normalize(low, Normalizer.Form.NFD).replace(marks, "")
        return n.replace(apos, " ").replace(nonWord, " ").replace(spaces, " ").trim()
    }

    fun words(s: String?): List<String> = if (s.isNullOrBlank()) emptyList() else norm(s).split(' ').filter { it.isNotEmpty() }

    /** Nombre de lettres à changer pour passer d'un mot à l'autre. */
    fun lev(a: String, b: String): Int {
        if (a == b) return 0
        var p = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val c = IntArray(b.length + 1); c[0] = i
            for (j in 1..b.length) c[j] = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            p = c
        }
        return p[b.length]
    }

    const val MAX = 30
    private val cutRe = Regex("[,;:!?)]\\s|\\s(?:et|mais|ou|que|qui|quand|comme|and|but|or|when|that|cause|'cause|y|pero|e|ma|und|aber)\\s|\\s[-–]\\s", RegexOption.IGNORE_CASE)

    /** Idéogrammes, kanas, syllabes coréennes : des signes presque deux fois plus larges qu'une lettre latine. */
    private fun wide(c: Char) = c.code.let { it in 0x1100..0x115F || it in 0x2E80..0xA4CF || it in 0xAC00..0xD7A3 || it in 0xF900..0xFAFF || it in 0xFE30..0xFE4F || it in 0xFF00..0xFF60 || it in 0xFFE0..0xFFE6 }

    /**
     * Place que prend une ligne à l'écran, comptée en lettres latines ordinaires : un signe chinois, japonais ou
     * coréen en vaut presque deux, et une ligne écrite tout en capitales prend un quart de place en plus.
     */
    fun width(line: String): Int {
        var w = 0.0; var upper = 0; var lower = 0
        for (c in line) {
            w += if (wide(c)) 1.8 else 1.0
            if (c.isUpperCase()) upper++ else if (c.isLowerCase()) lower++
        }
        if (upper >= 4 && upper > lower * 2) w *= 1.25
        return Math.ceil(w).toInt()
    }

    /** Peut-on couper à cet espace ? Pas juste après un guillemet ouvrant ni juste avant une ponctuation (« reviens », déjà ?). */
    private fun cuttable(t: String, i: Int) = i > 0 && i < t.length - 1 && t[i] == ' ' && t[i - 1] !in "«([{¿¡“‘„" && t[i + 1] !in "»)]}?!:;,.…”’"

    /** Coupe une ligne trop longue pour l'écran, aux pauses naturelles du chant. */
    fun splitLine(line: String, max: Int = MAX): List<String> {
        val t = line.trim()
        if (width(t) <= max) return listOf(t)
        val mid = t.length / 2.0
        var cut = -1
        var best = Double.MAX_VALUE
        for (m in cutRe.findAll(t)) {
            val at = if (m.value.trim().firstOrNull()?.let { it in ",;:!?)" } == true) m.range.first + 1 else m.range.first
            val d = Math.abs(at - mid)
            if (d < best && at > 8 && t.length - at > 8 && cuttable(t, at)) { best = d; cut = at }
        }
        if (cut < 0 || best > t.length * 0.3) {
            cut = (minOf((mid + 4).toInt(), t.length - 1) downTo 8).firstOrNull { cuttable(t, it) }
                ?: (mid.toInt() until t.length).firstOrNull { cuttable(t, it) } ?: -1
        }
        if (cut <= 0 || cut >= t.length) return listOf(t)
        return splitLine(t.substring(0, cut), max) + splitLine(t.substring(cut), max)
    }

    // ------------------------------------------------------------------ texte tapé, collé ou venu d'un fichier

    private val timeTag = Regex("^\\s*\\[[0-9:.]+]")
    private val sectionTag = Regex("^\\[.*]$|^\\((refrain|chorus|couplet|verse|pont|bridge|x\\d)\\)$", RegexOption.IGNORE_CASE)

    /**
     * Lignes d'un texte tapé ou collé, telles quelles, avec "" aux lignes vides. Le minutage d'un fichier .lrc est retiré.
     * Un repère posé au-dessus de son couplet (« [Refrain] » suivi du refrain) devient un simple blanc ; seul sur sa
     * ligne, il remplace un passage que le chanteur connaît par cœur : il reste affiché.
     */
    fun typedLines(text: String): List<String> {
        val l = text.lines().map { it.replace(timeTag, "").trim() }
        return l.mapIndexed { i, x -> if (sectionTag.matches(x) && l.getOrNull(i + 1)?.let { it.isNotEmpty() && !sectionTag.matches(it) } == true) "" else x }
    }

    /** Texte modifié à la main dans l'appli : on respecte exactement les lignes vides de l'utilisateur. */
    fun fromEdited(text: String): List<List<String>> = blocks(text.lines())

    /** Lignes avec des "" pour les blancs -> blocs. */
    fun blocks(lines: List<String>): List<List<String>> {
        val out = mutableListOf<List<String>>(); var cur = mutableListOf<String>()
        for (r in lines) { val l = r.trim(); if (l.isEmpty()) { if (cur.isNotEmpty()) out.add(cur); cur = mutableListOf() } else cur.add(l) }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    // ------------------------------------------------------------------ couplets et refrains

    /**
     * Mise en couplets d'une chanson. [lines] : ses lignes, avec "" aux blancs. [official] : les paroles officielles,
     * quand la chanson a été reconnue à coup sûr. [typed] : texte tapé ou collé (sinon : lu sur des captures d'écran).
     */
    fun layout(lines: List<String>, official: String? = null, typed: Boolean = true): List<List<String>> {
        // un texte tapé qui a déjà ses couplets : ses blancs restent où ils sont
        val own = blocks(lines)
        if (typed && own.size > 1) return shape(own)
        val o = official?.let { follow(lines, it, reorder = !typed) } ?: return sectionize(lines)
        if (o.size > 1) return shape(o)
        // la version officielle n'a pas de couplets : on garde les blancs des captures, sauf si elles étaient en désordre
        val flat = o.flatten()
        return if (flat == lines.filter { it.isNotBlank() }) sectionize(lines) else autoSections(flat)
    }

    /**
     * Découpage proposé par l'IA du téléphone pour un texte d'un seul bloc : [starts] dit quelles lignes ouvrent un
     * couplet. Elle ne peut donc ni perdre ni déplacer une ligne. On refuse une réponse qui ne découpe rien ou qui
     * émiette le texte (une ligne par couplet).
     */
    fun cut(lines: List<String>, starts: List<Int>): List<List<String>>? {
        val at = starts.filter { it in 1 until lines.size }.toSortedSet()
        if (at.isEmpty()) return null
        val out = mutableListOf<List<String>>()
        var from = 0
        for (i in at) { out.add(lines.subList(from, i).toList()); from = i }
        out.add(lines.subList(from, lines.size).toList())
        return if (out.count { it.size == 1 } * 2 > out.size) null else shape(out)
    }

    /** Lignes avec des "" pour les blancs -> couplets et refrains. */
    fun sectionize(lines: List<String>): List<List<String>> {
        val raw = blocks(lines)
        // des blancs fiables : on les garde ; sinon on retrouve les couplets tout seuls
        return if (raw.size >= 2 && raw.count { it.size <= 10 } * 2 >= raw.size) shape(raw) else autoSections(raw.flatten())
    }

    /** Recoupe seulement les blocs énormes (plus de 10 lignes d'un seul tenant, illisibles en chantant). */
    fun shape(secs: List<List<String>>): List<List<String>> = secs.flatMap { if (it.size > 10) autoSections(it) else listOf(it) }.filter { it.isNotEmpty() }

    /**
     * Bloc continu -> sections de 4 lignes (le cas le plus courant), en ouvrant une nouvelle section
     * quand revient le début d'un passage déjà vu (refrain).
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

    /**
     * Pose sur les lignes de l'utilisateur les couplets de la version officielle [official].
     * Ses lignes restent les siennes, dans son ordre et avec ses reprises : on n'ajoute que les blancs.
     *
     * Une exception, si [reorder] (captures d'écran) : quand ses lignes ne suivent pas l'ordre officiel, c'est que les
     * captures ont été prises dans le désordre ou se recouvrent mal. On suit alors l'ordre officiel, sans perdre une
     * ligne : celles que la version officielle ne connaît pas (mot mal lu) restent derrière celle qui les précédait.
     *
     * Renvoie null si la version officielle n'a rien de commun avec ces lignes.
     */
    fun follow(lines: List<String>, official: String, reorder: Boolean): List<List<String>>? {
        val mine = lines.filter { it.isNotBlank() }
        val keys = mine.map(::norm)
        val song = retell(keys, official)
        if (song.isEmpty()) return null
        val firstAt = HashMap<String, Int>()
        song.forEachIndexed { i, (k, _) -> firstAt.putIfAbsent(k, i) }

        // où tombe chaque ligne dans la chanson officielle, en avançant ; sinon on repart du début (reprise, autre arrangement)
        val at = IntArray(mine.size) { -1 }
        var p = 0; var inOrder = true
        for (j in mine.indices) {
            if (keys[j] !in firstAt) continue
            var q = p
            while (q < song.size && song[q].first != keys[j]) q++
            if (q == song.size) { inOrder = false; q = firstAt.getValue(keys[j]) }
            at[j] = q; p = q + 1
        }

        val out = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        if (inOrder || !reorder) {
            // l'ordre de l'utilisateur ; un blanc quand on change de couplet officiel ou qu'on revient en arrière
            var last = -1
            for (j in mine.indices) {
                val q = at[j]
                if (q >= 0) {
                    if (cur.isNotEmpty() && last >= 0 && (q < last || song[q].second != song[last].second)) { out.add(cur); cur = mutableListOf() }
                    last = q
                }
                cur.add(mine[j])
            }
        } else {
            // l'ordre officiel, chaque ligne autant de fois que l'utilisateur l'a apportée, pas plus : les doublons des
            // captures qui se recouvrent disparaissent, et on n'invente pas un refrain qu'il n'a pas capturé
            val first = HashMap<String, Int>(); val left = HashMap<String, Int>()
            keys.forEachIndexed { i, k -> first.putIfAbsent(k, i); left.merge(k, 1, Int::plus) }
            // les lignes que la version officielle ne connaît pas restent derrière celle qui les précédait (-1 : tout au début)
            val extra = HashMap<Int, MutableList<String>>()
            var anchor = -1
            for (j in mine.indices) { if (at[j] >= 0) anchor = firstAt.getValue(keys[j]) else extra.getOrPut(anchor) { mutableListOf() }.add(mine[j]) }
            extra[-1]?.let { cur.addAll(it) }
            song.forEachIndexed { i, (k, stanza) ->
                if (cur.isNotEmpty() && i > 0 && stanza != song[i - 1].second) { out.add(cur); cur = mutableListOf() }
                if (left.getValue(k) > 0) { left[k] = left.getValue(k) - 1; cur.add(mine[first.getValue(k)]) }
                extra[i]?.let { cur.addAll(it) }
            }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** La chanson officielle racontée avec les lignes de l'utilisateur : (ligne comparable, numéro de couplet), dans l'ordre. */
    private fun retell(keys: List<String>, official: String): List<Pair<String, Int>> {
        val mine = keys.filterTo(LinkedHashSet()) { it.isNotEmpty() }
        val long = mine.filter { it.length > 10 }
        val song = mutableListOf<Pair<String, Int>>()
        var stanza = 0
        var wide: String? = null; var wideAt = -1 // ligne de l'utilisateur qui couvre plusieurs lignes officielles
        for (l in official.lines()) {
            val n = norm(l)
            if (n.isEmpty()) { stanza++; continue }
            if (n in mine) { song.add(n to stanza); wide = null; continue }
            if (n.length <= 10) continue
            // l'utilisateur a coupé plus fin : plusieurs de ses lignes tiennent dans cette ligne officielle
            val inside = long.filter { n.contains(it) }.sortedBy { n.indexOf(it) }
            if (inside.isNotEmpty()) { inside.forEach { song.add(it to stanza) }; wide = null; continue }
            // ou plus gros : une de ses lignes couvre plusieurs lignes officielles, elle ne compte qu'une fois par passage
            val around = long.firstOrNull { it.contains(n) } ?: continue
            val pos = around.indexOf(n)
            if (around != wide || pos <= wideAt) song.add(around to stanza)
            wide = around; wideAt = pos
        }
        return song
    }

    // ------------------------------------------------------------------ texte lu sur des captures d'écran

    /** Marque la place d'une ligne illisible qu'on a retirée : ce qui la suivait sur l'écran est peut-être sa fin. */
    const val GAP = "\u0000"

    private fun real(l: String) = l.isNotBlank() && l != GAP

    private val junkChars = Regex("[|_~«»•·]")
    /** Libellés des applis de musique (onglets, crédits des paroles), comparés en minuscules. */
    private val uiLabel = Regex("^(?:(?:paroles|lyrics|[àáâa] suivre|up next|similaires?|connexes?|related|suivant|traduire|translate)\\s*)+$|^source\\s*:|^paroles de |musixmatch|lyricfind")
    private val tabLabel = Regex("a suivre|up next|paroles|lyrics|similaires?|connexes?|related")

    /**
     * La rangée d'onglets d'une appli de musique (« À SUIVRE  PAROLES  SIMILAIRES ») : au moins deux libellés
     * différents et rien d'autre. Ce qui est au-dessus est l'en-tête (titre, artiste), les paroles sont en dessous.
     * Comparée sans accents : la lecture d'image rend volontiers « À » par « A » ou par « Á ».
     */
    fun tabBar(line: String): Boolean {
        val l = norm(line)
        return tabLabel.findAll(l).map { it.value }.toSet().size >= 2 && tabLabel.replace(l, "").isBlank()
    }

    /** Heure ou batterie de la barre d'état. */
    private val statusBar = Regex("^\\d{1,2}[:h]\\d{2}(?!\\d)|\\d ?%")
    private val letters = Regex("\\p{L}{2}")
    private val mixedCase = Regex("\\p{Ll}\\p{Lu}{2,}|\\p{Lu}{2,}\\p{Ll}{2,}\\p{Lu}|\\p{Ll}\\p{Lu}(?![\\p{L}\\p{N}])")
    private val glued = Regex("\\p{Ll}\\.\\p{Lu}")
    private val clock = Regex("(?<!\\d)\\d{1,2}[:h]\\d{2}(?!\\d)")
    private val realWord = Regex("(?<!\\p{L})\\p{L}{3,}(?!\\p{L})")

    private fun fewWords(l: String) = realWord.findAll(l).count() < 2

    /**
     * Ligne illisible : texte recouvert par un bouton ou barre d'état mal lue (« Or, hRVANOU corge to.See », « Nl80 12:13 l »).
     * Une vraie parole avec une heure (« Il est 5h30 ce matin ») ou un chiffre (« les années 80 ») n'en est pas une.
     */
    fun garbage(l: String): Boolean = mixedCase.containsMatchIn(l) || glued.containsMatchIn(l) || (clock.containsMatchIn(l) && fewWords(l))

    /** Lignes lues sur une capture : on retire les libellés de l'appli d'origine ; une ligne illisible laisse un repère [GAP]. */
    fun cleanOcr(lines: List<String>): List<String> = lines.mapNotNull { src ->
        val l = src.replace(junkChars, " ").replace(spaces, " ").trim()
        when {
            l.isEmpty() -> ""
            l.length < 3 || !letters.containsMatchIn(l) || uiLabel.containsMatchIn(l.lowercase()) || (fewWords(l) && statusBar.containsMatchIn(l)) -> null
            garbage(l) -> GAP
            else -> l
        }
    }

    /** Deux lectures de la même ligne sur deux captures : identiques à quelques erreurs de lecture près. */
    fun same(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x == y) return x.isNotEmpty()
        if (x.length < 6 || y.length < 6) return false
        return lev(x, y) <= maxOf(x.length, y.length) / 6
    }

    /** Les lignes sûres d'une capture : ni blanc, ni repère, ni bout de ligne illisible resté derrière son repère. */
    private fun solid(l: List<String>) = l.indices.filter { real(l[it]) && !(it > 0 && l[it - 1] == GAP && l[it].first().isLowerCase()) }

    /** Ajoute b à a en retirant le chevauchement (captures d'écran qui se recouvrent). Blancs et repères sont gardés. */
    fun mergeLines(a: List<String>, b: List<String>): List<String> {
        val ai = solid(a); val bi = solid(b)
        for (k in minOf(ai.size, bi.size, 25) downTo 1) {
            var ok = true
            for (i in 0 until k) if (!same(a[ai[ai.size - k + i]], b[bi[i]])) { ok = false; break }
            if (ok) return a + b.drop(bi[k - 1] + 1)
        }
        return if (a.isEmpty()) b else a + "" + b
    }

    /**
     * Les applis de musique coupent un vers trop long sur deux lignes d'écran (« I think I see my father » / « coming ») :
     * on les recolle. La suite d'une ligne illisible, inutilisable seule, est retirée avec elle.
     */
    fun joinWraps(lines: List<String>): List<String> {
        val txt = lines.filter(::real)
        // paroles écrites tout en minuscules : impossible de reconnaître une suite, on ne recolle rien
        if (txt.isEmpty() || txt.count { it.first().isLowerCase() } * 2 > txt.size) return lines.filter { it != GAP }
        val out = mutableListOf<String>()
        var afterGap = false
        for (l in lines) {
            if (l == GAP) { afterGap = true; continue }
            if (l.isBlank()) { out.add(""); continue }
            val lower = l.first().isLowerCase()
            if (afterGap && lower) continue
            afterGap = false
            val prev = out.lastOrNull()
            if (lower && !prev.isNullOrEmpty() && prev.last() !in ".!?" && prev.length + l.length < 90) out[out.size - 1] = "$prev $l" else out.add(l)
        }
        return out
    }

    /** Ressemble à un nom (artiste) : 1 à 4 mots, tous avec une majuscule. */
    fun nameLike(x: String?): Boolean { if (x.isNullOrBlank()) return false; val w = x.trim().split(' '); return w.size in 1..4 && w.all { it.firstOrNull()?.isUpperCase() == true } }

    private val clockRow = Regex("^(\\d{1,2}[:h.]\\d{2}.*|\\d+ ?%.*)$")
    private val labelWord = Regex("paroles|lyrics|(?<!\\p{L})[àáâa] suivre|up next|similaire|related")

    /**
     * Les lignes du haut d'une capture qui peuvent être un titre ou un nom : ni heure, ni batterie, ni texte illisible,
     * ni libellé de l'appli de musique. [tabbed] : ces lignes étaient au-dessus d'une rangée d'onglets reconnue ; aucune
     * n'est donc un libellé, et ce sont les plus proches des onglets qui comptent.
     */
    private fun headerLines(head: List<String>, tabbed: Boolean) = (if (tabbed) head.takeLast(6) else head.take(6)).map { it.trim() }.filter { l ->
        val low = l.lowercase()
        l.length in 2..60 && !clockRow.matches(low) && (tabbed || !labelWord.containsMatchIn(low)) && cleanOcr(listOf(l)).any { it.isNotEmpty() && it != GAP }
    }

    /**
     * En-tête « Titre / Artiste » en haut d'une capture ([head] : ses premières lignes, sous la barre d'état).
     * Juste au-dessus des onglets d'une appli de musique, ce sont les deux dernières lignes, quelle que soit leur écriture.
     * Sans onglets reconnus, seulement s'il en a bien l'air : une ligne courte suivie d'un nom.
     */
    fun titleArtist(head: List<String>, tabbed: Boolean): List<String> {
        val top = headerLines(head, tabbed)
        val pairs = top.indices.filter { it + 1 < top.size && top[it].split(' ').size <= 6 && nameLike(top[it + 1]) }
        val i = (if (tabbed) pairs.lastOrNull() ?: (top.size - 2).takeIf { it >= 0 } else pairs.firstOrNull()) ?: return emptyList()
        return listOf(top[i], top[i + 1])
    }

    /** De quoi chercher la chanson en ligne : le titre et l'artiste lus en haut de la capture. */
    fun titleHints(head: List<String>, tabbed: Boolean): List<String> {
        val top = if (tabbed) titleArtist(head, true).ifEmpty { headerLines(head, true).takeLast(2) } else headerLines(head, false).take(2)
        return when (top.size) { 0 -> emptyList(); 1 -> top; else -> listOf(top[0] + " " + top[1], top[0], top[1]) }
    }

    /**
     * Plusieurs captures d'une même chanson -> ses lignes, avec "" aux blancs entre couplets.
     * L'en-tête « Titre / Artiste » de l'appli de musique, recopié en haut des captures, est retiré quand on est sûr
     * que c'en est un : la chanson a été reconnue ([title] et [artist] viennent de la base de paroles), ou bien les
     * deux mêmes lignes ouvrent plusieurs captures. Dans le doute on garde : ce sont peut-être des paroles.
     *
     * [above] : pour chaque capture dont on a reconnu la rangée d'onglets, ce qui était écrit au-dessus (titre,
     * artiste). Son en-tête est déjà écarté : ses premières lignes sont des paroles, on n'y touche pas.
     * null (ou rien) : pas d'onglets reconnus sur cette capture, son en-tête est peut-être dans ses lignes.
     */
    fun fromShots(shots: List<List<String>>, title: String = "", artist: String = "", above: List<List<String>?> = emptyList()): List<String> {
        val nt = norm(title); val na = norm(artist)
        fun head(s: List<String>) = s.indices.filter { real(s[it]) }.take(2)
        val headed = BooleanArray(shots.size) { above.getOrNull(it) == null }
        val heads = shots.filterIndexed { n, _ -> headed[n] }
            .mapNotNull { s -> head(s).takeIf { it.size == 2 && nameLike(s[it[1]]) }?.let { norm(s[it[0]]) + "|" + norm(s[it[1]]) } }.groupingBy { it }.eachCount()
        // l'en-tête lu au-dessus des onglets d'une capture ouvre peut-être une autre capture, dont les onglets ont été mal lus
        val seen = above.filterNotNull().filter { it.size == 2 }
        var all = listOf<String>()
        for ((n, shot) in shots.withIndex()) {
            var s = shot
            // « Titre » suivi de « Artiste », n'importe où : ce ne sont pas des paroles
            if (nt.isNotEmpty() && na.isNotEmpty()) {
                val r = s.indices.filter { real(s[it]) }
                val drop = HashSet<Int>()
                for (i in 0 until r.size - 1) if (norm(s[r[i]]) == nt && norm(s[r[i + 1]]) == na) { drop.add(r[i]); drop.add(r[i + 1]) }
                if (drop.isNotEmpty()) s = s.filterIndexed { i, _ -> i !in drop }
            }
            val h = if (headed[n]) head(s) else emptyList()
            val h0 = h.getOrNull(0)?.let { norm(s[it]) }; val h1 = h.getOrNull(1)?.let { norm(s[it]) }
            if (h1 != null && ((heads["$h0|$h1"] ?: 0) >= 2 || seen.any { same(it[0], s[h[0]]) && same(it[1], s[h[1]]) }
                    || (nt.isNotEmpty() && h0 == nt && h1 != nt && nameLike(s[h[1]])))) s = s.drop(h[1] + 1)
            else if (na.isNotEmpty() && h0 == na) s = s.drop(h[0] + 1)
            all = mergeLines(all, s)
        }
        val out = mutableListOf<String>()
        for (l in joinWraps(all)) { if (l.isEmpty()) { if (out.isNotEmpty() && out.last().isNotEmpty()) out.add("") } else out.add(l) }
        while (out.lastOrNull() == "") out.removeAt(out.size - 1)
        return out
    }

    /**
     * Chanson enregistrée avant la version 3 (lignes coupées, déchets de lecture, pas de couplets) : remise en forme
     * une fois. Les versions suivantes ne créent plus de chansons dans cet état.
     */
    fun relayout(sections: List<List<String>>, title: String, artist: String): List<List<String>> {
        val nt = norm(title); val na = norm(artist)
        val src = sections.flatten().map { it.trim() }.filter { it.isNotEmpty() }
        // une paire « Titre / Artiste » (deux noms courts) qui revient : c'est l'en-tête des captures
        val pairCount = HashMap<String, Int>()
        for (i in 0 until src.size - 1) if (nameLike(src[i]) && nameLike(src[i + 1])) pairCount.merge(norm(src[i]) + "|" + norm(src[i + 1]), 1, Int::plus)
        val drop = HashSet<Int>()
        for (i in 0 until src.size - 1) {
            val a = norm(src[i]); val b = norm(src[i + 1])
            if ((pairCount["$a|$b"] ?: 0) >= 2 || (nt.isNotEmpty() && a == nt && (b == na || (nameLike(src[i + 1]) && b != nt)))) { drop.add(i); drop.add(i + 1) }
        }
        val kept = src.mapIndexedNotNull { i, l -> if (i in drop || (na.isNotEmpty() && norm(l) == na)) null else if (garbage(l)) GAP else l }
        return autoSections(joinWraps(kept).filter { it.isNotBlank() }).ifEmpty { sections }
    }

    // ------------------------------------------------------------------ langue

    /** Vraisemblance à partir de laquelle la langue des paroles est tenue pour reconnue. */
    private const val SURE = 0.5f
    /** En dessous de cette vraisemblance, le détecteur ne fait que deviner : même une langue du téléphone n'est pas retenue. */
    private const val LIKELY = 0.2f

    /** Le code d'une langue sans son pays, le même pour ses variantes (le norvégien s'écrit « nb », « nn » ou « no »). */
    private fun tongue(tag: String) = when (val l = tag.substringBefore('-').lowercase()) { "nb", "nn" -> "no"; "iw" -> "he"; "in" -> "id"; else -> l }

    /**
     * Dans quelle langue écouter une chanson. [found] : les langues possibles pour ses paroles d'après le détecteur de
     * langue ([Lang]), chacune avec sa vraisemblance de 0 à 1. [mine] : les langues du téléphone, la principale d'abord.
     *
     * Quand les paroles sont dans une langue du téléphone, on rend celle du téléphone, avec son pays (« en-GB » plutôt
     * que « en-US » sur un téléphone britannique) : c'est celle dont il a le plus de chances d'avoir la reconnaissance
     * vocale. Elle l'emporte aussi sur une langue voisine arrivée un peu devant (le croate et le bosniaque se
     * confondent), pourvu qu'elle soit elle-même vraisemblable. Sinon on rend le code de la langue reconnue (« it »). Quand rien ne ressort nettement, on rend null :
     * une nouvelle chanson prend alors la langue principale du téléphone, une chanson déjà enregistrée garde la sienne.
     */
    fun listenLang(found: List<Pair<String, Float>>, mine: List<String>): String? {
        val top = found.filter { it.first != "und" }.maxByOrNull { it.second } ?: return null
        return mine.firstOrNull { m -> found.any { tongue(it.first) == tongue(m) && it.second >= LIKELY && it.second >= top.second / 2 } }
            ?: top.first.takeIf { top.second >= SURE }
    }
}

/** Retrouve où l'on en est dans la chanson à partir des derniers mots entendus. */
class Tracker(lines: List<String>) {
    private data class Tok(val w: String, val line: Int)
    private val toks: List<Tok> = lines.flatMapIndexed { i, l -> Lyrics.words(l).map { Tok(it, i) } }
    var pos = 0

    fun jumpToLine(line: Int) { val k = toks.indexOfFirst { it.line >= line }; if (k >= 0) pos = k }

    private fun sim(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 3 || b.length < 3) return 0.0
        val r = 1.0 - Lyrics.lev(a, b).toDouble() / maxOf(a.length, b.length)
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
