package app.singprompter

/**
 * Le rythme du chanteur. Le téléphone n'entend qu'une partie des mots chantés, avec un temps de retard, et parfois
 * presque aucun pendant dix secondes : la ligne allumée attendait alors sur place, puis sautait d'un coup plusieurs
 * lignes plus loin. Ici, d'un mot reconnu pour de bon au suivant ([mark]), on mesure à quelle vitesse le chanteur
 * avance dans les paroles. On sait alors à peu près où il en est entre deux mots reconnus ([expected]), et la ligne
 * allumée avance à cette vitesse ([line]), de quelques lignes au plus tant qu'aucun mot ne le confirme.
 *
 * Un instrument joué près du téléphone sonne comme du chant. Le rythme ne fait donc avancer seul que juste après un mot
 * arrivé du téléphone, reconnu ou non ([tick], [word]) : pendant un passage sans paroles, la ligne allumée attend.
 *
 * Kotlin pur : l'heure et le son lui sont donnés, pour que les tests rejouent une chanson sans téléphone.
 */
class Pace(lines: List<String>) {
    /** La ligne de chaque mot des paroles. */
    private val lineOf: IntArray = lines.flatMapIndexed { i, l -> List(Lyrics.words(l).size) { i } }.toIntArray()
    private val lastLine = (lines.size - 1).coerceAtLeast(0)
    private var at = -1L                       // heure du dernier repère ; -1 : aucun, on n'avance pas seul
    private var pos = 0                        // le mot attendu à ce repère
    private var sung = 0L                      // temps chanté depuis ce repère, en millisecondes
    private var clock = -1L                    // heure jusqu'où le temps chanté est compté
    private var voiced = false                 // on entendait chanter au dernier [tick]
    private var pend = 0L                      // temps chanté en attente : plus aucun mot n'arrive du téléphone
    private var lost = 0L                      // temps chanté écarté : c'était un passage sans paroles
    private val rates = ArrayDeque<Double>()   // mots des paroles par seconde chantée, d'un repère au suivant

    private fun lineAt(word: Int) = if (word in lineOf.indices) lineOf[word] else lastLine

    /**
     * Le temps passe. [voice] : on entend chanter en ce moment ; un silence ne fait pas avancer. [fresh] : un mot vient
     * d'arriver du téléphone ; sinon ce temps attend le prochain mot ([word]) pour compter.
     */
    fun tick(now: Long, voice: Boolean, fresh: Boolean = true) {
        if (voice && clock >= 0) { val d = (now - clock).coerceIn(0L, GAP); sung += d; if (!fresh) pend += d }
        clock = now; voiced = voice
    }

    /**
     * Un mot arrive du téléphone, reconnu ou non : on chante. Le temps qui attendait compte, sauf si ce mot a trop
     * tardé ([late]) : c'était un passage sans paroles, pendant lequel le chanteur n'a pas avancé.
     */
    fun word(late: Boolean) { if (late) lost += pend; pend = 0L }

    /**
     * Un repère : le suivi vient de reconnaître un mot pour de bon, le mot attendu est maintenant [next]
     * ([Tracker.pos]). D'un repère au suivant, on mesure le rythme.
     */
    fun mark(now: Long, next: Int) {
        // le temps chanté depuis le dernier [tick] appartient à l'intervalle qui se ferme, pas au suivant
        if (voiced && clock >= 0) sung += (now - clock).coerceIn(0L, GAP)
        if (at >= 0 && next > pos && sung > SHORT && sung < LONG) {
            rates.addLast((next - pos) * 1000.0 / sung)
            if (rates.size > KEEP) rates.removeFirst()
        }
        at = now; pos = next; sung = 0L; pend = 0L; lost = 0L
        if (clock >= 0) clock = now
    }

    /** Le chanteur choisit une ligne, ou l'écoute s'arrête : on n'avance plus seul avant le prochain mot reconnu. */
    fun reset() { at = -1L; sung = 0L; pend = 0L; lost = 0L; clock = -1L; voiced = false }

    /** Mots par seconde chantée : la médiane des dernières mesures, qu'un saut du suivi ne fausse pas. Nul tant qu'on en a trop peu. */
    val rate: Double? get() = if (rates.size >= SAMPLES) rates.sorted()[rates.size / 2] else null

    private fun ahead(ms: Long): Int? {
        val r = rate ?: return null
        return if (at < 0) null else pos + (ms / 1000.0 * r).toInt()
    }

    /**
     * Le mot des paroles jusqu'où le chanteur a pu aller ; nul tant qu'on ne sait pas. Tout le temps chanté y compte,
     * même celui qui attend : le suivi cherche jusque-là, et retrouve ainsi le chanteur après un long passage mal entendu.
     */
    fun expected(): Int? = ahead(sung)

    /**
     * La ligne à allumer : [base], celle que donne le suivi, ou plus loin si le rythme dit que le chanteur y est déjà
     * ([LEAD] règle l'avance qu'on se donne). Jamais plus de [AHEAD] lignes au-delà de ce qui est sûr : si le rythme
     * trompe (un pont instrumental, une note tenue), on attend là le prochain mot reconnu.
     */
    fun line(base: Int): Int {
        val e = ahead(sung - lost - pend + LEAD) ?: return base
        return maxOf(base, minOf(lineAt(e), lineAt(pos) + AHEAD, base + AHEAD))
    }

    companion object {
        /**
         * L'avance qu'on se donne sur le rythme, pour rattraper le retard du téléphone à rendre un mot chanté. Aucune :
         * le rythme allume alors une ligne au moment où un téléphone qui entendrait tout l'aurait allumée, avec le même
         * retard. Avec 400 ms, un mot reconnu à l'avant-dernier mot d'une ligne allumait aussitôt la suivante, le
         * défaut que Philippe a signalé (« ça éclaire la phrase d'après, qui n'est pas encore venue »). À remonter si
         * les lignes s'allument tard ; les mesures sur des chansons chantées sont dans les notes du projet.
         */
        const val LEAD = 0L
        /** Lignes au plus au-delà de la dernière ligne sûre. */
        const val AHEAD = 3
        /** Il faut autant de mesures pour croire au rythme, et on garde les dernières. */
        const val SAMPLES = 3
        const val KEEP = 7
        /** Une mesure ne vaut qu'entre deux repères ni trop proches ni trop éloignés. */
        const val SHORT = 300L
        const val LONG = 12_000L
        /** Entre deux [tick], on ne compte jamais plus que ce temps : l'appli a pu dormir. */
        const val GAP = 1000L
    }
}

/**
 * Dit si l'on entend chanter, d'après le niveau du son que donne le moteur d'écoute (chez Google : de -2, le silence,
 * à 10). L'échelle change d'un téléphone à l'autre : on compare chaque niveau au plus faible et au plus fort entendus
 * depuis le début. Un instrument joué près du téléphone compte comme du chant : on ne sait pas les séparer.
 */
class Loud {
    private var lo = Float.NaN
    private var hi = Float.NaN

    /** Un niveau arrive ; renvoie vrai si c'est du son. Tant qu'on n'a pas entendu de différence, on le suppose. */
    fun add(db: Float): Boolean {
        lo = if (lo.isNaN()) db else minOf(lo, db)
        hi = if (hi.isNaN()) db else maxOf(hi, db)
        return hi - lo < RANGE || db > lo + SHARE * (hi - lo)
    }

    private companion object {
        /** En dessous de cet écart entre le plus faible et le plus fort, on n'a encore rien pour comparer. */
        const val RANGE = 3f
        /** Au-dessus de cette part de l'écart, c'est du son. */
        const val SHARE = 0.35f
    }
}
