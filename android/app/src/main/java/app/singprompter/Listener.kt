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
    /** Une ligne pour le journal de l'écoute ([Journal]) : ce que fait le téléphone, jamais ce qui est chanté. */
    fun note(what: String) {}
    /**
     * Ce qu'on demande en plus au moteur pour la chanson qui commence (voir [Trial]) : [hints], les paroles à lui
     * souffler ; [old], écouter à l'ancienne, une phrase à la fois et sans internet. Un téléphone qui ne sait pas
     * faire n'en tient pas compte.
     */
    fun setup(hints: List<String>, old: Ear.Way?) {}
    /**
     * La reconnaissance embarquée vient de refuser la langue [lang]. Le téléphone regarde ce qu'elle a en mémoire et
     * le note au journal ; avec [fetch], il lui demande aussi de télécharger cette langue, et [sent] est appelé une
     * fois cette demande partie (le téléphone peut alors poser la question à l'écran). [then] est appelé si la
     * langue devient utilisable : tout de suite sous le nom d'une autre région, ou une fois téléchargée.
     */
    fun missing(lang: String, fetch: Boolean, sent: () -> Unit, then: () -> Unit) {}
    /**
     * Ce que l'écoute retient d'une fois sur l'autre, même l'appli fermée : la façon d'écouter qui entend le mieux une
     * langue, et combien de fois le téléchargement d'une langue a été demandé. [recall] rend nul si rien n'est retenu
     * sous ce nom ; [remember] avec nul l'oublie.
     */
    fun recall(key: String): String? = null
    fun remember(key: String, value: String?) {}

    interface Engine {
        fun listen(lang: String)
        fun close()
    }

    interface Events {
        /** Le micro est ouvert ou du son arrive : le moteur écoute vraiment. */
        fun alive()
        /** Du son arrive, à ce niveau (celui que donne le moteur, en décibels, de -2 à 10 chez Google). */
        fun level(db: Float) = alive()
        /**
         * Mots reconnus dans la phrase en cours ; [final] à la fin de la phrase, ce qui termine l'écoute en cours.
         * [unsure] : les tout derniers mots, que le moteur donne à part tant qu'il peut encore les changer ; nul s'il
         * ne fait pas cette différence.
         */
        fun words(text: String?, final: Boolean, unsure: String? = null)
        /** Une phrase est finie et l'écoute continue : ce moteur sait écouter plusieurs phrases d'affilée. */
        fun phrase(text: String?)
        /** Le moteur a entendu la fin d'une phrase, son résultat suit. */
        fun endOfSpeech()
        /** L'écoute en cours s'arrête sur une erreur (codes de SpeechRecognizer.ERROR_*). */
        fun error(code: Int)
    }
}

/**
 * Version d'essai : les réglages d'écoute à comparer sur un vrai téléphone, numérotés de 1 à 5 dans le menu du logo.
 * Chacun ne change qu'une chose par rapport au premier, qui est ce que fait l'appli sur un téléphone dont la
 * reconnaissance embarquée n'a pas la langue de la chanson.
 *
 * [only] : la seule façon d'écouter permise tant qu'elle marche (nul : l'ordre habituel). [hints] : on souffle les
 * paroles au moteur. [old] : écoute à l'ancienne, une phrase à la fois et sans internet, comme la version 6.
 * [fetch] : on demande au téléphone de télécharger la langue qui manque à sa reconnaissance embarquée.
 */
enum class Trial(val only: Ear.Way? = null, val hints: Boolean = false, val old: Boolean = false, val fetch: Boolean = false) {
    /** Pas d'essai : l'appli choisit, comme toujours. */
    AUTO,
    /** 1. Le service de Google, sans internet. */
    OFFLINE(Ear.Way.OFFLINE),
    /** 2. Le même, avec les paroles soufflées. */
    HINTS(Ear.Way.OFFLINE, hints = true),
    /** 3. Le service de Google, par internet. */
    ONLINE(Ear.Way.ONLINE),
    /** 4. La reconnaissance embarquée du téléphone, qui télécharge la langue s'il le faut. */
    EMBEDDED(Ear.Way.EMBEDDED, fetch = true),
    /** 5. Le service que le téléphone a choisi lui-même, à l'ancienne : ce que faisait la version 6. */
    DEFAULT(Ear.Way.PHONE, old = true);

    /** Le numéro affiché dans le menu ; 0 quand il n'y a pas d'essai. */
    val number get() = ordinal

    companion object { fun of(number: Int) = entries.getOrElse(number) { AUTO } }
}

/**
 * Ce que l'écoute donne au suivi : les derniers mots entendus. Les [tail] derniers peuvent encore changer, le téléphone
 * n'en est pas sûr. [total] : le nombre de mots entendus depuis le début de la chanson, ceux-là compris ; le suivi s'en
 * sert pour compter les mots d'un appel à l'autre, et le journal pour dire où on en est.
 */
data class Heard(val words: List<String> = emptyList(), val tail: Int = 0, val total: Int = 0)

/**
 * Écoute continue avec la reconnaissance vocale du téléphone, sans internet quand c'est possible.
 *
 * On demande au téléphone d'écouter plusieurs phrases d'affilée. Quand il ne sait pas, il coupe l'écoute après chaque
 * phrase : on la relance aussitôt, mais il n'entend rien pendant ce temps. Et un téléphone peut ne jamais démarrer
 * l'écoute sans rien dire (service endormi, langue en cours de téléchargement) : un chien de garde s'en aperçoit,
 * repart d'un moteur neuf et, s'il le faut, essaie une autre façon d'écouter ([Ear.Way]). Personne n'a plus à faire
 * pause puis lecture.
 *
 * L'appli ne fait aucun bruit : le son du téléphone est coupé tant qu'elle écoute, quoi qu'il joue. Il l'est un
 * instant avant la première écoute, et le reste un instant après la dernière, le temps que le service vocal se taise.
 */
class Listener(private val ear: Ear, private val onWords: (Heard) -> Unit, private val onState: (State) -> Unit) {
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

        // Le choix de la façon d'écouter d'après ce qu'elle entend (voir [judge]).
        /** Il faut autant de mots chantés sous une façon d'écouter pour juger de ce qu'elle entend. */
        const val TRY = 40
        /**
         * Une façon d'écouter qui retrouve au moins cette part des mots chantés entend bien : on ne cherche pas mieux.
         * Sur le banc, la reconnaissance embarquée en retrouve 57 à 79 % selon la chanson (voix seule, en anglais).
         */
        const val FINE = 0.45f
        /** En dessous de cette part, on réessaie l'autre façon même si une comparaison a déjà été faite pour cette langue. */
        const val POOR = 0.30f
        /** L'autre façon d'écouter n'est essayée que tant de fois par langue : chaque essai coûte deux courtes coupures de l'écoute. */
        const val TRIES = 3
        /** Pour être préféré à la reconnaissance embarquée, le service de Google doit avoir retrouvé cette part de mots en plus. */
        const val EDGE = 0.10f
        /** Une façon d'écouter qui ne rend pas un seul mot pendant ce temps alors que son micro est ouvert : on essaie l'autre. */
        const val DEAF = 25_000L
        /** Le téléchargement d'une langue est demandé au plus tant de fois, une seule par lancement de l'appli. */
        const val ASKS = 2
    }

    val available get() = Ear.Way.entries.any { ear.has(it) }

    private var want = false
    private var lang = ""
    private var trial = Trial.AUTO
    private var state = State.OFF

    private var engine: Ear.Engine? = null
    private var way = Ear.Way.EMBEDDED    // la façon d'écouter du moteur ouvert
    private var serial = 0                // numéro du moteur ouvert : un moteur fermé ne peut plus rien nous dire
    private val works = HashMap<String, Ear.Way>()   // langue -> façon d'écouter qui a marché la dernière fois
    private val refused = HashSet<String>()          // langues que la reconnaissance embarquée n'a pas
    private val flows = HashSet<Ear.Way>()           // façons d'écouter qui continuent après une phrase : la fin d'une phrase n'y annonce plus la fin de l'écoute
    private val barred = HashSet<Int>()              // services à qui le téléphone refuse le micro (voir Ear.Way.service)

    // l'écoute en cours
    private var began = 0L                // heure de la demande d'écoute
    private var aliveAt: Long? = null     // premier signe de vie
    private var lastSign = 0L             // dernier signe de vie
    private var endAt: Long? = null       // fin de phrase entendue, résultat attendu
    private var heardNow = false          // des mots ont été reconnus
    private var wordsAt: Long? = null     // heure des premiers mots
    private var phrases = 0               // phrases finies sans que l'écoute s'arrête
    private var open = false              // faux entre la fin d'une écoute et le début de la suivante : le moteur n'a alors plus rien à nous dire

    private var fails = 0                 // écoutes d'affilée qui n'ont servi à rien : espace les essais
    private var faults = 0                // pannes du moteur d'affilée : toutes les deux pannes, on change de façon d'écouter
    private var muteStarts = 0            // démarrages d'affilée sans aucun signe de vie
    private var cancel: (() -> Unit)? = null
    private var hush: (() -> Unit)? = null // le son coupé qui attend d'être remis, après une pause

    private var finals = listOf<String>() // mots des phrases terminées
    private var partial = listOf<String>()// mots de la phrase en cours
    private var skip = 0                  // mots de la phrase en cours à oublier (chantés avant un toucher sur une ligne)
    private var total = 0                 // mots des phrases terminées, depuis le début de l'écoute
    private var runs = 0                  // écoutes lancées depuis le début, pour le journal

    // le choix de la façon d'écouter d'après ce qu'elle entend, pour la chanson en cours (voir judge)
    private var lead: Ear.Way? = null     // la façon d'écouter décidée pour cette chanson : elle passe devant les autres
    private var judged: Ear.Way? = null   // la façon d'écouter à qui vont les mots comptés en ce moment
    private val gotBy = IntArray(Ear.Way.entries.size)  // mots des paroles retrouvés sous chaque façon d'écouter
    private val sungBy = IntArray(Ear.Way.entries.size) // mots des paroles chantés sous chaque façon d'écouter
    private var tried = false             // l'autre façon a déjà été essayée pendant cette chanson
    private var from: Ear.Way? = null     // la façon d'écouter qu'on a quittée pour essayer l'autre
    private var settled = false           // plus rien à comparer pendant cette chanson
    private var runGot = 0                // les mêmes comptes pour l'écoute en cours, pour le journal
    private var runSung = 0
    private var swaps = 0                 // numéro du dernier changement demandé : un changement dépassé ne se fait pas
    private var deaf: (() -> Unit)? = null // le minuteur qui attend les premiers mots d'une façon d'écouter
    private var deafOnce = false          // ce minuteur a déjà fait changer de façon d'écouter pendant cette chanson
    private val asked = HashSet<String>() // langues dont le téléchargement a été demandé depuis le lancement de l'appli

    // version d'essai
    private var kept: Ear.Way? = null     // la façon d'écouter qui a donné des mots pendant cette chanson : on s'y tient
    private var strayed: Ear.Way? = null  // la façon d'écouter prise à la place de celle de l'essai, déjà notée au journal
    private val sound = Level()           // le niveau du son depuis le début de l'écoute en cours
    private val phraseSound = Level()     // et depuis la dernière phrase
    private var phraseAt = 0L             // heure de la dernière phrase rendue, ou du début de l'écoute

    /** Le niveau du son, tel que le moteur le donne : sa moyenne et son plus fort, pour le journal. */
    private class Level {
        private var sum = 0f; private var n = 0; private var max = 0f
        fun add(db: Float) { sum += db; max = if (n == 0) db else maxOf(max, db); n++ }
        fun clear() { sum = 0f; n = 0; max = 0f }
        /** Vide quand le moteur ne dit rien du son. */
        fun text() = if (n == 0) "" else ", son ${Math.round(sum / n)}, au plus ${Math.round(max)}"
        /** Combien de fois le moteur a donné le niveau du son : le suivi au rythme a besoin qu'il le dise souvent. */
        fun count() = if (n == 0) "" else ", $n niveaux"
    }

    /**
     * [trial] : le réglage d'écoute choisi dans la version d'essai. [lines] : les paroles, pour les souffler au moteur
     * quand l'essai le demande.
     */
    fun start(language: String, trial: Trial = Trial.AUTO, lines: List<String> = emptyList()) {
        if (!available || (want && language == lang && trial == this.trial)) return
        if (want) { if (open) report("autre chanson"); open = false; close() }
        // d'un essai à l'autre, un moteur ouvert ne doit pas garder les réglages d'avant, ni ce qu'on a appris de lui
        if (trial != this.trial) { close(); flows.clear() }
        want = true; lang = language; this.trial = trial
        finals = emptyList(); partial = emptyList(); skip = 0; total = 0; runs = 0; fails = 0; faults = 0; barred.clear()
        kept = null; strayed = null
        lead = null; from = null; judged = null; tried = false; deafOnce = false; settled = false; gotBy.fill(0); sungBy.fill(0); swaps++; unwatch()
        // l'essai de la reconnaissance embarquée la retente à chaque chanson : sa langue a pu finir d'arriver
        if (trial.fetch) refused.remove(language)
        ear.setup(if (trial.hints) lines else emptyList(), trial.only.takeIf { trial.old })
        ear.note("chanson en $language" + if (trial == Trial.AUTO) "" else ", essai n°${trial.number}")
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
        if (want && open) report("arrêtée")
        want = false
        timer(null); unwatch(); swaps++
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
        began = ear.now(); aliveAt = null; lastSign = began; endAt = null; heardNow = false; wordsAt = null; phrases = 0; skip = 0; open = true
        sound.clear(); phraseSound.clear(); phraseAt = began
        runs++; runGot = 0; runSung = 0
        trial.only?.let { if (next != it && next != strayed) { strayed = next; ear.note("essai n°${trial.number} : $it impossible ici, écoute par $next") } }
        try {
            val e = engine ?: ear.open(next, Events(++serial)).also { engine = it; way = next }
            e.listen(lang)
        } catch (_: Exception) {
            ear.note("$next : ouverture impossible")
            end(worked = false, engineFault = true, wait = 500, reopen = true); return
        }
        // pas de signe de vie : on le montre vite, puis on repart d'un moteur neuf, comme un pause puis lecture
        timer(SLOW) {
            show(State.STARTING)
            if (muteStarts < MUTE_STARTS) timer(patience(faults) - SLOW) { muteStarts++; end(worked = false, engineFault = true, wait = 0, reopen = true, why = "aucun signe de vie") }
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
        // Version d'essai : la façon d'écouter de l'essai passe devant. Si elle ne marche pas, les suivantes prennent
        // le relais comme d'habitude, et on se tient à celle qui a donné des mots jusqu'à la fin de la chanson.
        // Hors essai : la façon décidée pour cette chanson, sinon celle qui a le mieux entendu cette langue lors d'une
        // comparaison, sinon celle qui a marché la dernière fois.
        val first = if (trial.only == null) lead ?: best(lang) ?: works[lang] else kept ?: trial.only
        return can[(can.indexOf(first).coerceAtLeast(0) + faults / 2) % can.size]
    }

    // ------------------------------------------------------------------ choisir la façon d'écouter d'après ce qu'elle entend

    private fun best(l: String) = ear.recall("best-$l")?.let { name -> Ear.Way.entries.firstOrNull { it.name == name } }
    private fun rate(w: Ear.Way) = gotBy[w.ordinal].toFloat() / maxOf(1, sungBy[w.ordinal])
    private fun count(w: Ear.Way) = "${gotBy[w.ordinal]}/${sungBy[w.ordinal]}"
    /** Les deux façons d'écouter sans internet se comparent l'une à l'autre : celle d'en face, ou nul. */
    private fun rival(w: Ear.Way) = when (w) { Ear.Way.EMBEDDED -> Ear.Way.OFFLINE; Ear.Way.OFFLINE -> Ear.Way.EMBEDDED; else -> null }

    /**
     * Ce que le suivi a compté depuis la dernière fois ([Follow.score]) : [sung] mots des paroles ont été chantés, et
     * le téléphone en a rendu [got]. L'appli sait ainsi, sans rien demander à personne, si sa façon d'écouter entend
     * bien ce chanteur.
     *
     * Hors essai, elle s'en sert pour choisir entre les deux façons d'écouter sans internet, qui passent par deux
     * services différents du téléphone ([Ear.Way.EMBEDDED], [Ear.Way.OFFLINE]). Tant que celle qui écoute retrouve
     * assez de mots ([FINE]), rien ne bouge. Sinon l'autre est essayée une fois pendant la chanson, sur autant de mots
     * ([TRY]) : la reconnaissance embarquée reste, sauf si le service de Google a nettement mieux entendu ([EDGE]), et
     * le choix est retenu pour cette langue. Une fois cette comparaison faite, on n'y revient que si la façon retenue
     * entend très mal une chanson ([POOR]), et [TRIES] fois au plus par langue. Les deux autres façons d'écouter ne
     * sont que des recours : par internet, les mots d'une chanson arrivent avec des secondes de retard, quand ils
     * arrivent.
     */
    fun judge(got: Int, sung: Int) {
        if (!want || sung <= 0) return
        // le premier compte après un changement de façon d'écouter est à cheval sur les deux : on l'écarte
        if (judged != way) { judged = way; return }
        gotBy[way.ordinal] += got; sungBy[way.ordinal] += sung; runGot += got; runSung += sung
        if (trial.only == null && !settled) decide()
    }

    private fun decide() {
        val me = way
        val other = rival(me) ?: return
        if (sungBy[me.ordinal] < TRY) return
        if (sungBy[other.ordinal] >= TRY) {
            // Les deux ont écouté cette chanson. La reconnaissance embarquée est gardée, sauf si le service de Google a
            // nettement mieux entendu : sur de vraies chansons chantées, elle rend ses mots sans à-coups (banc du 2 janvier
            // 2027), et un écart de quelques mots sur une quarantaine ne prouve rien.
            val first = if (me.ordinal < other.ordinal) me else other
            val second = if (first == me) other else me
            val keep = if (!usable(other)) me else if (rate(second) > rate(first) + EDGE) second else first
            ear.remember("best-$lang", keep.name)
            ear.note("comparaison en $lang : $me ${count(me)}, $other ${count(other)}, on garde $keep")
            settled = true; lead = keep; from = null
            if (keep != me) swap("on revient à $keep")
            return
        }
        val known = best(lang) != null
        val leave = when {
            // l'autre ne peut pas écouter, a déjà eu son essai pendant cette chanson, ou on a assez essayé dans cette langue
            !usable(other) || tried || tries(lang) >= TRIES -> false
            // Rien n'est retenu pour cette langue : l'autre est essayée si celle-ci entend mal. Si c'est le service de
            // Google qui écoute, la reconnaissance embarquée a de toute façon droit à son essai : c'est elle qu'on préfère.
            !known -> rate(me) < FINE || !embedded(me)
            // la comparaison a déjà été faite : on n'y revient que si la façon retenue entend très mal cette chanson
            else -> rate(me) < POOR
        }
        if (!leave) {
            // la reconnaissance embarquée entend bien : on ne cherche pas mieux, et on le retient
            if (!known && embedded(me) && rate(me) >= FINE) ear.remember("best-$lang", me.name)
            settled = true; from = null
            return
        }
        tried = true; lead = other; from = me
        ear.remember("tries-$lang", "${tries(lang) + 1}")
        swap("$me ${count(me)}, on essaie $other")
    }

    /** Combien de fois l'autre façon d'écouter a été essayée dans cette langue, depuis l'installation. */
    private fun tries(l: String) = ear.recall("tries-$l")?.toIntOrNull() ?: 0

    /** Passe à la façon d'écouter décidée ([lead]), dès que l'écoute a fini ce qu'elle était en train de faire. */
    private fun swap(why: String) {
        val id = ++swaps
        ear.later(0) {
            if (id != swaps || !want || way == lead) return@later
            // entre deux écoutes, la suivante prendra d'elle-même la façon décidée
            if (open) end(worked = true, engineFault = false, wait = 0, reopen = true, why = why) else ear.note(why)
        }
    }

    /**
     * Le micro est ouvert. Tant qu'on ne sait rien de ce que le téléphone entend dans cette langue, une façon d'écouter
     * qui ne rend pas un seul mot en [DEAF] millisecondes laisse la place à l'autre, une fois par chanson : certaines
     * pourraient rester sourdes au chant sans signaler d'erreur. Si ce n'était qu'une longue introduction, rien n'est
     * perdu : la comparaison se fera quand le chant commencera.
     */
    private fun watchDeaf() {
        if (deaf != null || deafOnce || trial.only != null || total > 0 || partial.isNotEmpty() || best(lang) != null || tries(lang) >= TRIES) return
        val me = way
        val other = rival(me) ?: return
        deaf = ear.later(DEAF) {
            deaf = null
            if (!want || way != me || deafOnce || total > 0 || partial.isNotEmpty() || !usable(other)) return@later
            deafOnce = true; lead = other; from = me
            ear.remember("tries-$lang", "${tries(lang) + 1}")
            val why = "pas un mot en ${DEAF / 1000} s, on essaie $other"
            // entre deux écoutes, la suivante prendra d'elle-même la façon décidée
            if (open) end(worked = true, engineFault = false, wait = 0, reopen = true, why = why) else ear.note(why)
        }
    }

    private fun unwatch() { deaf?.invoke(); deaf = null }

    /** Hors essai, le téléchargement d'une langue n'est demandé qu'une fois par lancement de l'appli, et [ASKS] fois en tout. */
    private fun mayAsk(l: String) = l !in asked && asks(l) < ASKS
    private fun asks(l: String) = ear.recall("asked-$l")?.toIntOrNull() ?: 0
    /**
     * La demande est partie : c'est là qu'elle compte, pas avant. Un téléphone qui ne sait pas encore quelles langues il
     * peut télécharger n'a rien demandé à personne, et doit pouvoir le faire une autre fois.
     */
    private fun sent(l: String) { if (asked.add(l)) ear.remember("asked-$l", "${asks(l) + 1}") }

    /** Cette façon d'écouter marche. Hors essai, on la retient pour la langue ; pendant un essai, pour la chanson seulement. */
    private fun keep() { if (trial.only == null) works[lang] = way else kept = way }

    /**
     * Fin d'une écoute. [worked] : elle a servi. [engineFault] : c'est le moteur qui a flanché. [wait] : délai de
     * base avant la suivante. [reopen] : repartir d'un moteur neuf.
     */
    private fun end(worked: Boolean, engineFault: Boolean, wait: Long, reopen: Boolean, why: String = "") {
        report(why + if (reopen) (if (why.isEmpty()) "" else ", ") + "moteur neuf" else "")
        open = false
        if (partial.isNotEmpty()) { finals = (finals + partial).takeLast(MEMORY); total += partial.size; partial = emptyList() }
        if (worked) { fails = 0; faults = 0; keep() } else { fails++; if (engineFault) faults++ }
        // La façon d'écouter qu'on essayait à la place d'une autre ne marche pas : on revient tout de suite à celle
        // d'avant, sans passer par les recours.
        val back = from
        if (!worked && engineFault && back != null && way == lead && trial.only == null) {
            ear.note("$way ne marche pas, retour à $back")
            // le service de Google ne peut pas écouter cette langue : la reconnaissance embarquée est la seule, on le retient
            if (embedded(back) && best(lang) == null) ear.remember("best-$lang", back.name)
            lead = back; from = null; settled = true; faults = 0
        }
        // deux essais d'affilée pour rien : quelle que soit la raison, on repart d'un moteur neuf, comme un pause puis lecture
        if (reopen || fails >= 2) close()
        if (fails >= 2) show(State.STARTING)
        // un essai raté : on recommence tout de suite ; plusieurs d'affilée : de plus en plus espacés
        val delay = if (fails <= 1) wait else minOf(MAX_WAIT, maxOf(wait, 250L) shl minOf(fails - 2, 4))
        timer(delay) { begin() }
    }

    /** Une ligne du journal par écoute : sa façon, sa durée, quand le micro puis les mots sont arrivés, et pourquoi elle finit. */
    private fun report(why: String) {
        val t = ear.now() - began
        ear.note("$way n°$runs, $t ms" + (aliveAt?.let { ", micro à ${it - began}" } ?: ", micro muet") + (wordsAt?.let { ", mots à ${it - began}" } ?: ", sans un mot") +
            (if (phrases > 0) ", $phrases phrases" else "") + sound.text() + sound.count() + (if (runSung > 0) ", $runGot mots retrouvés sur $runSung chantés" else "") +
            (if (why.isEmpty()) "" else ", $why"))
    }

    private fun close() {
        serial++
        engine?.let { try { it.close() } catch (_: Exception) {} }
        engine = null
    }

    private inner class Events(private val id: Int) : Ear.Events {
        private val mine get() = id == serial && want && open
        private var splits = false   // ce moteur donne à part les mots dont il n'est pas encore sûr

        override fun alive() {
            if (!mine) return
            muteStarts = 0
            sign()
        }

        override fun level(db: Float) {
            if (!mine) return
            sound.add(db); phraseSound.add(db)
            alive()
        }

        private fun sign() {
            val now = ear.now()
            lastSign = now
            if (aliveAt == null) { aliveAt = now; show(State.ON); timer(SILENT) { watch() }; watchDeaf() }
        }

        /** Des mots arrivent : cette façon d'écouter marche, on la retient pour cette langue sans attendre la fin de l'écoute. */
        private fun proven() {
            if (wordsAt == null) wordsAt = ear.now()
            unwatch()
            heardNow = true; fails = 0; faults = 0; keep()
        }

        /** Nombre de mots par lesquels deux listes commencent pareil. */
        private fun same(a: List<String>, b: List<String>): Int {
            var n = 0
            while (n < a.size && n < b.size && a[n] == b[n]) n++
            return n
        }

        override fun words(text: String?, final: Boolean, unsure: String?) {
            if (!mine) return
            sign()
            if (!final) {
                if (unsure != null) splits = true
                // Le téléphone donne à part la fin dont il doute encore ; les deux bouts se recollent tels quels, car la
                // coupure peut tomber au milieu d'un mot.
                val firm = Lyrics.words(text)
                val all = if (unsure.isNullOrEmpty()) firm else Lyrics.words(text.orEmpty() + unsure)
                val w = all.drop(skip)
                if (w.isNotEmpty()) proven()
                // des mots arrivent encore : si la fin de l'écoute était annoncée, son résultat se fait attendre à partir d'ici
                if (endAt != null && w.isNotEmpty()) endAt = ear.now()
                // Les mots dont le téléphone n'est pas encore sûr : ceux qu'il donne à part, quand il le fait. Sinon ceux
                // qui viennent d'apparaître ou de changer : un mot redonné tel quel, à la même place, est tenu pour sûr.
                val tail = if (splits) minOf(all.size - same(firm, all), w.size) else w.size - same(partial, w)
                partial = w
                onWords(Heard((finals + w).takeLast(MEMORY), minOf(tail, MEMORY), total + w.size))
                return
            }
            // une écoute qui finit sans rien redonner alors que des mots étaient arrivés : on garde ces mots
            val w = Lyrics.words(text).drop(skip).ifEmpty { partial }
            if (w.isNotEmpty()) proven()
            finals = (finals + w).takeLast(MEMORY); total += w.size; partial = emptyList()
            onWords(Heard(finals, 0, total))
            end(worked = heardNow || ear.now() - began >= TOO_SHORT, engineFault = false, wait = 60, reopen = false)
        }

        override fun phrase(text: String?) {
            if (!mine) return
            sign()
            // l'écoute continue après cette phrase : la fin d'une phrase n'annonce donc plus la fin de l'écoute
            flows.add(way); endAt = null; phrases++
            // une phrase rendue vide alors que des mots étaient arrivés : on garde ces mots
            val w = Lyrics.words(text).drop(skip).ifEmpty { partial }
            skip = 0; partial = emptyList()
            // au journal : quand cette phrase est arrivée, combien de mots elle compte, et le son pendant qu'elle était dite
            val now = ear.now(); val d = (now - phraseAt) / 100
            ear.note("phrase $phrases : ${w.size} mots en ${d / 10}.${d % 10} s" + phraseSound.text())
            phraseAt = now; phraseSound.clear()
            if (w.isEmpty()) return
            proven()
            finals = (finals + w).takeLast(MEMORY); total += w.size
            onWords(Heard(finals, 0, total))
        }

        override fun endOfSpeech() {
            if (!mine) return
            sign()
            if (way in flows) return
            endAt = ear.now()
            timer(NO_RESULT) { watch() }
        }

        override fun error(code: Int) {
            if (!mine) return
            val listened = aliveAt != null && ear.now() - began >= TOO_SHORT
            // le moteur répond aussitôt, sans avoir écouté : il refuse, d'habitude faute d'avoir la langue en mémoire
            val flat = aliveAt == null && ear.now() - began < TOO_SHORT
            val why = "erreur $code"
            when (code) {
                // le téléphone refuse le micro à ce service : on essaie un autre s'il peut servir, sinon on s'arrête
                PERMISSION -> { barred.add(way.service); if (Ear.Way.entries.any { usable(it) }) end(worked = false, engineFault = false, wait = 120, reopen = true, why = why) else { report(why); open = false; stop() } }
                // rien entendu : c'est le cas normal entre deux phrases ou pendant un passage sans paroles
                SPEECH_TIMEOUT, NO_MATCH -> end(worked = heardNow || listened, engineFault = flat, wait = 120, reopen = false, why = why)
                AUDIO -> end(worked = heardNow, engineFault = false, wait = 120, reopen = false, why = why)
                BUSY -> end(worked = heardNow, engineFault = false, wait = 400, reopen = true, why = why)
                LANG_UNSUPPORTED, LANG_UNAVAILABLE -> {
                    // La reconnaissance embarquée n'a pas cette langue : on demande au téléphone de la télécharger (il pose
                    // la question à l'écran), et une autre façon d'écouter prend le relais en attendant.
                    if (embedded(way)) {
                        refused.add(lang); val l = lang; val t = trial
                        ear.missing(l, t.fetch || (t == Trial.AUTO && mayAsk(l)), { if (t == Trial.AUTO) sent(l) }) { arrived(l, t) }
                    }
                    end(worked = false, engineFault = true, wait = 120, reopen = true, why = why)
                }
                NETWORK, NETWORK_TIMEOUT -> end(worked = heardNow, engineFault = true, wait = 120, reopen = false, why = why)
                TOO_MANY -> end(worked = false, engineFault = true, wait = 2000, reopen = true, why = why)
                else -> end(worked = heardNow, engineFault = true, wait = 120, reopen = true, why = why)
            }
        }
    }

    /**
     * La reconnaissance embarquée peut maintenant écouter la langue [l] qu'elle refusait pendant l'essai [t] : on la
     * reprend tout de suite si c'est encore la chanson et l'essai en cours. Les essais qui imposent une autre façon
     * d'écouter n'y touchent pas : ils doivent rester comparables d'une fois à l'autre.
     */
    private fun arrived(l: String, t: Trial) {
        if (t.only != null && !t.fetch) return
        refused.remove(l)
        val current = want && l == lang && t == trial && !(open && embedded(way))
        if (current && open) end(worked = true, engineFault = false, wait = 0, reopen = true, why = "langue arrivée")
        // La façon d'écouter prise faute de mieux ne doit pas passer devant la reconnaissance embarquée à la prochaine
        // écoute. Hors essai, ce qu'on avait retenu pour cette langue ne vaut plus : la comparaison est à refaire.
        if (t.only == null) {
            works.remove(l); ear.remember("best-$l", null); ear.remember("tries-$l", null)
            if (want && l == lang && t == trial) { lead = null; from = null; tried = false; settled = false; swaps++; unwatch() }
        } else if (current) { kept = null; strayed = null }
    }

    /** Pendant l'écoute : un moteur qui se tait trop longtemps, ou qui ne rend pas son résultat, est relancé. */
    private fun watch() {
        val left = (endAt?.plus(NO_RESULT) ?: (lastSign + SILENT)) - ear.now()
        if (left > 0) timer(left) { watch() } else end(worked = true, engineFault = false, wait = 0, reopen = true, why = if (endAt != null) "résultat jamais venu" else "plus un signe")
    }

    private fun timer(ms: Long?, what: () -> Unit = {}) {
        cancel?.invoke()
        cancel = ms?.let { ear.later(it, what) }
    }

    private fun show(s: State) { if (s != state) { state = s; onState(s) } }
}

/**
 * Le journal de l'écoute, gardé en mémoire tant que l'appli est ouverte : ce que le téléphone a fait pendant les
 * dernières chansons (façon d'écouter, durées, erreurs, lignes allumées). Jamais les paroles ni les mots entendus.
 * Un appui long sur le logo le copie, pour l'envoyer quand le suivi se passe mal.
 */
object Journal {
    // de quoi garder une dizaine d'essais d'une minute, au rythme compris (une note par ligne allumée)
    private const val KEEP = 2500
    private val lines = ArrayDeque<String>()
    private val facts = LinkedHashSet<String>()
    private var t0 = -1L

    /** Ce qui ne change pas d'une écoute à l'autre (les services vocaux du téléphone) : gardé en tête, une seule fois. */
    @Synchronized fun fact(what: String) { facts.add(what) }

    /** [now] : l'heure en millisecondes. Chaque ligne commence par les secondes écoulées depuis la première. */
    @Synchronized fun note(now: Long, what: String) {
        if (t0 < 0) t0 = now
        val d = (now - t0) / 100
        lines.addLast("${d / 10}.${d % 10} $what")
        while (lines.size > KEEP) lines.removeFirst()
    }

    /** L'en-tête [head], puis les dernières lignes, dans la limite de [max] caractères. */
    @Synchronized fun text(head: String, max: Int = 50_000): String {
        val top = listOf(head) + facts
        val kept = ArrayDeque<String>()
        var n = top.sumOf { it.length + 1 }
        for (l in lines.reversed()) { n += l.length + 1; if (n > max) break; kept.addFirst(l) }
        return (top + kept).joinToString("\n")
    }

    @Synchronized fun clear() { lines.clear(); facts.clear(); t0 = -1L }
}
