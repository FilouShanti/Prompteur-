package app.singprompter

/**
 * La ligne allumée pendant qu'on chante : ce que l'écran de chant fait des mots entendus. Elle vient des mots reconnus
 * ([Tracker]). Au rythme ([paced], ce que fait l'appli), elle avance aussi à la vitesse du chanteur entre deux mots
 * reconnus ([Pace]) ; sans lui, elle ne suit que les mots : les essais s'en servent pour comparer.
 *
 * Kotlin pur : l'écran donne les mots entendus et l'heure, puis allume [line]. Les fonctions qui peuvent
 * changer la ligne allumée renvoient ce qu'il y a à noter au journal, ou null ; jamais les paroles ni les mots entendus.
 */
class Follow(lines: List<String>, start: Int = 0, private val paced: Boolean = false) {
    private val tracker = Tracker(lines, paced).apply { jumpToLine(start) }
    private val pace = Pace(lines)
    /** Combien de mots les paroles comptent avant chaque ligne : le journal les met en face des mots entendus. */
    private val before = IntArray(lines.size + 1).also { a -> for (i in lines.indices) a[i + 1] = a[i] + Lyrics.words(lines[i]).size }

    /** La ligne allumée. */
    var line = start
        private set
    /** Au rythme : la ligne que donnent les mots reconnus. La ligne allumée peut avoir un peu d'avance sur elle, jamais de retard. */
    private var base = start
    /** Au rythme : un recul d'une ligne vient de ne pas être montré (on ne le note qu'une fois). */
    private var held = false
    private var wordAt = -1L   // heure du dernier mot arrivé du téléphone, reconnu ou non
    private var count = 0      // les mots entendus à ce moment-là
    private var toldSung = 0   // ce qui a déjà été rendu par [score]
    private var toldGot = 0

    /** Pour le journal, à l'ouverture de la chanson. */
    val opening = "paroles : ${lines.size} lignes, ${before[lines.size]} mots, on part de la ${start + 1}" + if (paced) ", suivi au rythme" else ""

    private fun rhythm() = pace.rate?.let { "${Math.round(it * 10) / 10.0} mots/s" } ?: "rythme inconnu"
    private fun byPace() = "ligne ${line + 1} au rythme, la ${base + 1} est sûre"

    /** Des mots arrivent du téléphone. [now] : l'heure, en millisecondes. */
    fun heard(h: Heard, now: Long): String? {
        // un mot de plus : on chante. Un résultat qui redit ou retire des mots n'en est pas un.
        if (paced && h.total > count) { pace.word(late = wordAt < 0 || now - wordAt > BREAK); wordAt = now }
        count = h.total
        val was = tracker.pos
        val l = tracker.track(h.words, h.tail, h.total, if (paced) pace.expected() else null)
        val words = "après ${before[l ?: 0]} mots, ${h.total} entendus" + if (h.tail > 0) ", les ${h.tail} derniers incertains" else ""
        if (!paced) {
            if (l == null || l == line) return null
            line = l
            return "ligne ${l + 1} $words"
        }
        // un mot reconnu pour de bon : un repère pour le rythme, et la ligne allumée se recale sur lui
        if (tracker.pos != was) pace.mark(now, tracker.pos)
        if (l != null) base = l
        val lit = pace.line(base)
        // Un recul d'une seule ligne n'est pas montré : le mot qui le demande a été chanté il y a un instant, et le
        // chanteur est sans doute déjà à la ligne allumée. Mesuré sur des chansons chantées : la ligne allumée
        // reculait trois fois par minute, cinq fois moins ainsi, et elle est aussi souvent la bonne.
        if (lit == line - 1) {
            if (held) return null
            held = true
            return "ligne ${lit + 1} $words, la ${line + 1} reste allumée"
        }
        held = false
        if (lit == line) return null
        line = lit
        return if (l != null && lit == l) "ligne ${lit + 1} $words, ${rhythm()}" else byPace()
    }

    /** Au rythme : le temps passe pendant que l'appli écoute. La ligne allumée n'y fait qu'avancer. */
    fun tick(now: Long): String? {
        if (!paced) return null
        pace.tick(now, fresh = wordAt >= 0 && now - wordAt <= ALONE)
        val lit = pace.line(base)
        if (lit <= line) return null
        line = lit; held = false
        return byPace()
    }

    /**
     * Ce que le téléphone a entendu du chant depuis la dernière fois qu'on l'a demandé : combien de mots des paroles
     * ont été chantés, et combien il en a retrouvé. L'écoute s'en sert pour savoir si sa façon d'écouter entend bien.
     */
    fun score(): Pair<Int, Int> {
        val r = (tracker.got - toldGot) to (tracker.sung - toldSung)
        toldGot = tracker.got; toldSung = tracker.sung
        return r
    }

    /** Au rythme : l'écoute s'arrête. Le chanteur reprendra à la ligne qu'il voit allumée, et rien n'avance seul d'ici là. */
    fun paused() {
        if (!paced) return
        pace.reset(); wordAt = -1L
        if (line > base) { tracker.jumpToLine(line); base = line }
    }

    /** Le chanteur touche une ligne : on repart de là. Le rythme déjà mesuré est gardé. */
    fun choose(i: Int) { line = i; base = i; held = false; tracker.jumpToLine(i); pace.reset() }

    /**
     * La page s'arrête de défiler sous le doigt, la ligne [i] à la hauteur de la ligne allumée : la voix reprendra de là.
     * D'ordinaire la ligne allumée ne change pas avant qu'un mot y soit reconnu. Au rythme, la ligne regardée s'allume
     * tout de suite, comme une ligne touchée ; si c'est déjà elle, rien n'a été choisi, la page a glissé avec la voix.
     */
    fun scrolled(i: Int) {
        if (!paced) tracker.jumpToLine(i) else if (i != line) choose(i)
    }

    private companion object {
        /**
         * Après un mot arrivé du téléphone, le rythme fait avancer seul pendant ce temps, pas plus. Sans cette limite,
         * pendant un passage sans paroles, la ligne allumée partait jusqu'à trois lignes en avant, juste avant que le
         * chant reprenne. Les mesures sur des chansons chantées sont dans les notes du projet.
         */
        const val ALONE = 1000L
        /** Plus de ce temps sans un mot : c'était un passage sans paroles, il ne compte pas comme du chant. */
        const val BREAK = 3000L
    }
}
