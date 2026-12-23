package app.singprompter

/**
 * Ce que l'écoute demande au téléphone. Le vrai est [PhoneEar] ; les tests en branchent un faux, pour rejouer
 * ce qu'un téléphone fait de travers : service qui ne répond pas, occupé, sans réseau, langue absente.
 */
interface Ear {
    /** Le téléphone a-t-il ce moteur de reconnaissance ? [onDevice] : l'embarqué, qui marche sans internet. */
    fun has(onDevice: Boolean): Boolean
    /** Ouvre un moteur ; il raconte ce qui lui arrive à [to]. */
    fun open(onDevice: Boolean, to: Events): Engine
    /** Lance [what] dans [ms] millisecondes ; ce qui est renvoyé sert à l'annuler. */
    fun later(ms: Long, what: () -> Unit): () -> Unit
    /** L'heure, en millisecondes. */
    fun now(): Long
    /** Coupe ([beeps], [music]) ou remet le son : certains téléphones jouent un bip à chaque relance de l'écoute. */
    fun quiet(beeps: Boolean, music: Boolean)
    /** De la musique joue-t-elle sur le téléphone (la bande-son du chanteur, par exemple) ? */
    fun musicPlaying(): Boolean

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
 * repart d'un moteur neuf et, s'il le faut, essaie l'autre moteur. Personne n'a plus à faire pause puis lecture.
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
    }

    val available get() = ear.has(true) || ear.has(false)

    private var want = false
    private var lang = ""
    private var state = State.OFF

    private var engine: Ear.Engine? = null
    private var onDevice = false          // le moteur ouvert est-il l'embarqué ?
    private var serial = 0                // numéro du moteur ouvert : un moteur fermé ne peut plus rien nous dire
    private val works = HashMap<String, Boolean>()   // langue -> moteur qui a marché la dernière fois (true : l'embarqué)
    private val refused = HashSet<String>()          // langues que le moteur embarqué n'a pas
    private val barred = HashSet<Boolean>()          // moteurs à qui le téléphone refuse le micro (true : l'embarqué)

    // l'écoute en cours
    private var began = 0L                // heure de la demande d'écoute
    private var aliveAt: Long? = null     // premier signe de vie
    private var lastSign = 0L             // dernier signe de vie
    private var endAt: Long? = null       // fin de phrase entendue, résultat attendu
    private var heardNow = false          // des mots ont été reconnus
    private var checkedMusic = false

    private var fails = 0                 // écoutes d'affilée qui n'ont servi à rien : espace les essais
    private var faults = 0                // pannes du moteur d'affilée : à la deuxième, on essaie l'autre moteur
    private var muteStarts = 0            // démarrages d'affilée sans aucun signe de vie
    private var cancel: (() -> Unit)? = null
    private var musicMuted = false

    private var finals = listOf<String>() // mots des phrases terminées
    private var partial = listOf<String>()// mots de la phrase en cours
    private var skip = 0                  // mots de la phrase en cours à oublier (chantés avant un toucher sur une ligne)

    fun start(language: String) {
        if (!available || (want && language == lang)) return
        if (want) close()
        want = true; lang = language
        finals = emptyList(); partial = emptyList(); skip = 0; fails = 0; faults = 0; barred.clear()
        muteStarts = minOf(muteStarts, MUTE_STARTS - 1) // un moteur resté muet a droit à un nouvel essai par chanson
        // on coupe le son des bips, mais jamais celui d'une musique qui joue déjà
        musicMuted = !ear.musicPlaying()
        ear.quiet(beeps = true, music = musicMuted)
        show(State.STARTING)
        begin()
    }

    fun stop() {
        want = false
        timer(null)
        close()
        ear.quiet(beeps = false, music = false)
        show(State.OFF)
    }

    /** Toucher une ligne : les mots déjà chantés ne doivent pas ramener en arrière. */
    fun resetHeard() { finals = emptyList(); skip += partial.size; partial = emptyList() }

    // ------------------------------------------------------------------ une écoute

    private fun begin() {
        if (!want) return
        val embedded = pick()
        if (engine != null && embedded != onDevice) close()
        began = ear.now(); aliveAt = null; lastSign = began; endAt = null; heardNow = false; checkedMusic = false; skip = 0
        try {
            val e = engine ?: ear.open(embedded, Events(++serial)).also { engine = it; onDevice = embedded }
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

    /** Ce moteur existe, a le droit d'écouter et connaît la langue de la chanson. */
    private fun usable(embedded: Boolean) = ear.has(embedded) && embedded !in barred && !(embedded && lang in refused)

    /**
     * Quel moteur essayer : l'embarqué d'abord (il marche sans internet), puis celui qui a marché la dernière fois.
     * Une panne : on réessaie le même, à neuf. Deux d'affilée : on passe à l'autre, et ainsi de suite.
     */
    private fun pick(): Boolean {
        val embedded = usable(true); val other = usable(false)
        if (embedded != other) return embedded      // un seul des deux peut servir
        if (!embedded) return ear.has(true)          // aucun pour l'instant : on insiste, la langue finira peut-être d'arriver
        val liked = works[lang] ?: true
        return if (faults / 2 % 2 == 0) liked else !liked
    }

    /**
     * Fin d'une écoute. [worked] : elle a servi. [engineFault] : c'est le moteur qui a flanché. [wait] : délai de
     * base avant la suivante. [reopen] : repartir d'un moteur neuf.
     */
    private fun end(worked: Boolean, engineFault: Boolean, wait: Long, reopen: Boolean) {
        if (partial.isNotEmpty()) { finals = (finals + partial).takeLast(MEMORY); partial = emptyList() }
        if (worked) { fails = 0; faults = 0; works[lang] = onDevice } else { fails++; if (engineFault) faults++ }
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
        private val mine get() = id == serial && want

        override fun alive() {
            if (!mine) return
            muteStarts = 0
            sign()
        }

        private fun sign() {
            val now = ear.now()
            lastSign = now
            val since = aliveAt
            if (since == null) { aliveAt = now; show(State.ON); timer(SILENT) { watch() } }
            // une musique s'est mise à jouer alors qu'on avait coupé le son : on le lui rend
            else if (musicMuted && !checkedMusic && now - since >= 1000) {
                checkedMusic = true
                if (ear.musicPlaying()) { musicMuted = false; ear.quiet(beeps = true, music = false) }
            }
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
            when (code) {
                // le téléphone refuse le micro à ce moteur : on essaie l'autre s'il peut servir, sinon on s'arrête
                PERMISSION -> { barred.add(onDevice); if (usable(true) || usable(false)) end(worked = false, engineFault = false, wait = 120, reopen = true) else stop() }
                // rien entendu : c'est le cas normal entre deux phrases ou pendant un passage sans paroles
                SPEECH_TIMEOUT, NO_MATCH -> end(worked = heardNow || listened, engineFault = false, wait = 120, reopen = false)
                AUDIO -> end(worked = heardNow, engineFault = false, wait = 120, reopen = false)
                BUSY -> end(worked = heardNow, engineFault = false, wait = 400, reopen = true)
                LANG_UNSUPPORTED, LANG_UNAVAILABLE -> { if (onDevice) refused.add(lang); end(worked = false, engineFault = true, wait = 120, reopen = true) }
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
