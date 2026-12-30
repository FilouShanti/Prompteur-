package app.singprompter

/**
 * Ce que l'écoute demande au téléphone. Le vrai est [PhoneEar] ; les tests en branchent un faux, pour rejouer
 * ce qu'un téléphone fait de travers : service qui ne répond pas, occupé, sans réseau, langue absente.
 */
interface Ear {
    /**
     * Les façons d'écouter, de la préférée à la dernière : sans internet d'abord.
     * [EMBEDDED] : la reconnaissance embarquée du téléphone (Android 13 et plus), qui n'en sort jamais.
     * [OFFLINE] : son service de reconnaissance habituel, à qui l'on demande de travailler sans internet.
     * [ONLINE] : le même service, libre de passer par internet. Sur bien des téléphones, c'est la seule façon
     * d'écouter une langue qu'ils n'ont pas en mémoire.
     * [PHONE] : le dernier recours. Les deux façons précédentes passent par le service de Google quand le téléphone
     * l'a ; s'il ne marche pas (micro refusé à ce service, service en panne), il reste celui que le téléphone a
     * choisi lui-même, souvent celui de sa marque.
     *
     * [service] : le service du téléphone par lequel passe cette façon d'écouter. Le téléphone accorde ou refuse le
     * micro à chaque service séparément.
     */
    enum class Way(val service: Int) { EMBEDDED(0), OFFLINE(1), ONLINE(1), PHONE(2) }

    /** Le téléphone sait-il écouter de cette façon ? */
    fun has(way: Way): Boolean
    /** Ouvre un moteur qui écoute de cette façon ; il raconte ce qui lui arrive à [to]. */
    fun open(way: Way, to: Events): Engine
    /** Lance [what] dans [ms] millisecondes ; ce qui est renvoyé sert à l'annuler. */
    fun later(ms: Long, what: () -> Unit): () -> Unit
    /** L'heure, en millisecondes. */
    fun now(): Long
    /**
     * Coupe ([on]) ou remet le son du téléphone : son service vocal joue un bip à chaque écoute qui commence ou finit,
     * et Android ne laisse pas l'éteindre. Renvoie vrai si un son vient tout juste d'être coupé.
     */
    fun quiet(on: Boolean): Boolean

    interface Engine {
        fun listen(lang: String)
        fun close()
    }

    interface Events {
        /** Le micro est ouvert ou du son arrive : le moteur écoute vraiment. */
        fun alive()
        /** Mots reconnus ; [final] à la fin d'une phrase, ce qui termine l'écoute en cours. */
        fun words(text: String?, final: Boolean)
        /** Le moteur a entendu la fin d'une phrase, son résultat suit. */
        fun endOfSpeech()
        /** L'écoute en cours s'arrête sur une erreur (codes de SpeechRecognizer.ERROR_*). */
        fun error(code: Int)
    }
}

/**
 * Écoute continue avec la reconnaissance vocale du téléphone, sans internet quand c'est possible.
 *
 * Android coupe l'écoute après chaque phrase : on la relance aussitôt. Et un téléphone peut ne jamais démarrer
 * l'écoute sans rien dire (service endormi, langue en cours de téléchargement) : un chien de garde s'en aperçoit,
 * repart d'un moteur neuf et, s'il le faut, essaie une autre façon d'écouter ([Ear.Way]). Personne n'a plus à faire
 * pause puis lecture.
 *
 * L'appli ne fait aucun bruit : le son du téléphone est coupé tant qu'elle écoute, quoi qu'il joue. Il l'est un
 * instant avant la première écoute, et le reste un instant après la dernière, le temps que le service vocal se taise.
 */
class Listener(private val ear: Ear, private val onWords: (List<String>) -> Unit, private val onState: (State) -> Unit) {
    /** OFF : à l'arrêt. STARTING : le micro se prépare, ou n'arrive pas à écouter. ON : il écoute vraiment. */
    enum class State { OFF, STARTING, ON }

    companion object {
        // codes d'erreur d'Android (SpeechRecognizer.ERROR_*)
        const val NETWORK_TIMEOUT = 1; const val NETWORK = 2; const val AUDIO = 3; const val SERVER = 4; const val CLIENT = 5
        const val SPEECH_TIMEOUT = 6; const val NO_MATCH = 7; const val BUSY = 8; const val PERMISSION = 9
        const val TOO_MANY = 10; const val DISCONNECTED = 11; const val LANG_UNSUPPORTED = 12; const val LANG_UNAVAILABLE = 13

        /** Une relance en cours de chanson prend d'habitude un quart de seconde : au-delà de ce délai, on signale qu'elle traîne. */
        const val SLOW = 1000L
        /** Sans signe de vie au démarrage, on repart d'un moteur neuf : au bout de 4 s, puis 6, 8, 10. */
        fun patience(faults: Int) = minOf(4000L + 2000L * faults, 10_000L)
        /** Après autant de démarrages muets d'affilée, on laisse le moteur tranquille : certains ne préviennent pas qu'ils écoutent. */
        const val MUTE_STARTS = 3
        /** Écoute en cours sans le moindre signe : on la relance. */
        const val SILENT = 20_000L
        /** Fin de phrase entendue mais pas de résultat : on n'attend pas plus. */
        const val NO_RESULT = 5000L
        /** Une écoute plus courte que ça, sans un mot, n'a servi à rien. */
        const val TOO_SHORT = 400L
        /** Attente maximale entre deux essais quand rien ne marche. */
        const val MAX_WAIT = 4000L
        /** Derniers mots gardés pour retrouver la ligne chantée. */
        const val MEMORY = 30
        /** Un son tout juste coupé met un moment à se taire : on attend avant d'écouter, sinon le premier bip passe. */
        const val LEAD = 300L
        /** Après une pause, le son reste coupé ce temps-là : le service vocal peut encore jouer son bip de fin. */
        const val LINGER = 1000L
    }

    val available get() = Ear.Way.entries.any { ear.has(it) }

    private var want = false
    private var lang = ""
    private var state = State.OFF

    private var engine: Ear.Engine? = null
    private var way = Ear.Way.EMBEDDED    // la façon d'écouter du moteur ouvert
    private var serial = 0                // numéro du moteur ouvert : un moteur fermé ne peut plus rien nous dire
    private val works = HashMap<String, Ear.Way>()   // langue -> façon d'écouter qui a marché la dernière fois
    private val refused = HashSet<String>()          // langues que la reconnaissance embarquée n'a pas
    private val barred = HashSet<Int>()              // services à qui le téléphone refuse le micro (voir Ear.Way.service)

    // l'écoute en cours
    private var began = 0L                // heure de la demande d'écoute
    private var aliveAt: Long? = null     // premier signe de vie
    private var lastSign = 0L             // dernier signe de vie
    private var endAt: Long? = null       // fin de phrase entendue, résultat attendu
    private var heardNow = false          // des mots ont été reconnus
    private var open = false              // faux entre la fin d'une écoute et le début de la suivante : le moteur n'a alors plus rien à nous dire

    private var fails = 0                 // écoutes d'affilée qui n'ont servi à rien : espace les essais
    private var faults = 0                // pannes du moteur d'affilée : toutes les deux pannes, on change de façon d'écouter
    private var muteStarts = 0            // démarrages d'affilée sans aucun signe de vie
    private var cancel: (() -> Unit)? = null
    private var hush: (() -> Unit)? = null // le son coupé qui attend d'être remis, après une pause

    private var finals = listOf<String>() // mots des phrases terminées
    private var partial = listOf<String>()// mots de la phrase en cours
    private var skip = 0                  // mots de la phrase en cours à oublier (chantés avant un toucher sur une ligne)

    fun start(language: String) {
        if (!available || (want && language == lang)) return
        if (want) close()
        want = true; lang = language
        finals = emptyList(); partial = emptyList(); skip = 0; fails = 0; faults = 0; barred.clear()
        muteStarts = minOf(muteStarts, MUTE_STARTS - 1) // un moteur resté muet a droit à un nouvel essai par chanson
        hush?.invoke(); hush = null // on reprend avant que le son soit revenu : il reste coupé
        show(State.STARTING)
        begin()
    }

    /**
     * Arrête l'écoute. Le son du téléphone revient un instant plus tard ; tout de suite avec [now], quand l'appli
     * quitte l'écran : si Android la ferme juste après, le téléphone ne doit pas rester muet.
     */
    fun stop(now: Boolean = false) {
        want = false
        timer(null)
        close()
        show(State.OFF)
        hush?.invoke(); hush = null
        if (now) ear.quiet(false) else hush = ear.later(LINGER) { hush = null; ear.quiet(false) }
    }

    /** Toucher une ligne : les mots déjà chantés ne doivent pas ramener en arrière. */
    fun resetHeard() { finals = emptyList(); skip += partial.size; partial = emptyList() }

    // ------------------------------------------------------------------ une écoute

    private fun begin(led: Boolean = false) {
        if (!want) return
        // le son est coupé avant chaque écoute, au cas où une touche de volume l'aurait remis ; s'il vient de l'être,
        // on lui laisse le temps de se taire
        if (!led && ear.quiet(true)) { timer(LEAD) { begin(led = true) }; return }
        val next = pick()
        if (engine != null && next != way) close()
        began = ear.now(); aliveAt = null; lastSign = began; endAt = null; heardNow = false; skip = 0; open = true
        try {
            val e = engine ?: ear.open(next, Events(++serial)).also { engine = it; way = next }
            e.listen(lang)
        } catch (_: Exception) {
            end(worked = false, engineFault = true, wait = 500, reopen = true); return
        }
        // pas de signe de vie : on le montre vite, puis on repart d'un moteur neuf, comme un pause puis lecture
        timer(SLOW) {
            show(State.STARTING)
            if (muteStarts < MUTE_STARTS) timer(patience(faults) - SLOW) { muteStarts++; end(worked = false, engineFault = true, wait = 0, reopen = true) }
        }
    }

    private fun embedded(w: Ear.Way) = w == Ear.Way.EMBEDDED

    /** Le téléphone sait écouter de cette façon, en a le droit et connaît la langue de la chanson. */
    private fun usable(w: Ear.Way) = ear.has(w) && w.service !in barred && !(embedded(w) && lang in refused)

    /**
     * Quelle façon d'écouter essayer : celle qui a marché la dernière fois pour cette langue, sinon la préférée
     * (sans internet d'abord). Une panne : on réessaie la même, à neuf. Deux d'affilée : on passe à la suivante,
     * et ainsi de suite, en boucle.
     */
    private fun pick(): Ear.Way {
        val can = Ear.Way.entries.filter { usable(it) }
        // aucune pour l'instant : on insiste, la langue finira peut-être d'arriver
        if (can.isEmpty()) return Ear.Way.entries.firstOrNull { ear.has(it) } ?: Ear.Way.ONLINE
        return can[(can.indexOf(works[lang]).coerceAtLeast(0) + faults / 2) % can.size]
    }

    /**
     * Fin d'une écoute. [worked] : elle a servi. [engineFault] : c'est le moteur qui a flanché. [wait] : délai de
     * base avant la suivante. [reopen] : repartir d'un moteur neuf.
     */
    private fun end(worked: Boolean, engineFault: Boolean, wait: Long, reopen: Boolean) {
        open = false
        if (partial.isNotEmpty()) { finals = (finals + partial).takeLast(MEMORY); partial = emptyList() }
        if (worked) { fails = 0; faults = 0; works[lang] = way } else { fails++; if (engineFault) faults++ }
        // deux essais d'affilée pour rien : quelle que soit la raison, on repart d'un moteur neuf, comme un pause puis lecture
        if (reopen || fails >= 2) close()
        if (fails >= 2) show(State.STARTING)
        // un essai raté : on recommence tout de suite ; plusieurs d'affilée : de plus en plus espacés
        val delay = if (fails <= 1) wait else minOf(MAX_WAIT, maxOf(wait, 250L) shl minOf(fails - 2, 4))
        timer(delay) { begin() }
    }

    private fun close() {
        serial++
        engine?.let { try { it.close() } catch (_: Exception) {} }
        engine = null
    }

    private inner class Events(private val id: Int) : Ear.Events {
        private val mine get() = id == serial && want && open

        override fun alive() {
            if (!mine) return
            muteStarts = 0
            sign()
        }

        private fun sign() {
            val now = ear.now()
            lastSign = now
            if (aliveAt == null) { aliveAt = now; show(State.ON); timer(SILENT) { watch() } }
        }

        override fun words(text: String?, final: Boolean) {
            if (!mine) return
            sign()
            val w = Lyrics.words(text).drop(skip)
            if (w.isNotEmpty()) heardNow = true
            if (!final) { partial = w; onWords((finals + w).takeLast(MEMORY)); return }
            finals = (finals + w).takeLast(MEMORY); partial = emptyList()
            onWords(finals)
            end(worked = heardNow || ear.now() - began >= TOO_SHORT, engineFault = false, wait = 60, reopen = false)
        }

        override fun endOfSpeech() {
            if (!mine) return
            sign()
            endAt = ear.now()
            timer(NO_RESULT) { watch() }
        }

        override fun error(code: Int) {
            if (!mine) return
            val listened = aliveAt != null && ear.now() - began >= TOO_SHORT
            // le moteur répond aussitôt, sans avoir écouté : il refuse, d'habitude faute d'avoir la langue en mémoire
            val flat = aliveAt == null && ear.now() - began < TOO_SHORT
            when (code) {
                // le téléphone refuse le micro à ce service : on essaie un autre s'il peut servir, sinon on s'arrête
                PERMISSION -> { barred.add(way.service); if (Ear.Way.entries.any { usable(it) }) end(worked = false, engineFault = false, wait = 120, reopen = true) else stop() }
                // rien entendu : c'est le cas normal entre deux phrases ou pendant un passage sans paroles
                SPEECH_TIMEOUT, NO_MATCH -> end(worked = heardNow || listened, engineFault = flat, wait = 120, reopen = false)
                AUDIO -> end(worked = heardNow, engineFault = false, wait = 120, reopen = false)
                BUSY -> end(worked = heardNow, engineFault = false, wait = 400, reopen = true)
                LANG_UNSUPPORTED, LANG_UNAVAILABLE -> { if (embedded(way)) refused.add(lang); end(worked = false, engineFault = true, wait = 120, reopen = true) }
                NETWORK, NETWORK_TIMEOUT -> end(worked = heardNow, engineFault = true, wait = 120, reopen = false)
                TOO_MANY -> end(worked = false, engineFault = true, wait = 2000, reopen = true)
                else -> end(worked = heardNow, engineFault = true, wait = 120, reopen = true)
            }
        }
    }

    /** Pendant l'écoute : un moteur qui se tait trop longtemps, ou qui ne rend pas son résultat, est relancé. */
    private fun watch() {
        val left = (endAt?.plus(NO_RESULT) ?: (lastSign + SILENT)) - ear.now()
        if (left > 0) timer(left) { watch() } else end(worked = true, engineFault = false, wait = 0, reopen = true)
    }

    private fun timer(ms: Long?, what: () -> Unit = {}) {
        cancel?.invoke()
        cancel = ms?.let { ear.later(it, what) }
    }

    private fun show(s: State) { if (s != state) { state = s; onState(s) } }
}
