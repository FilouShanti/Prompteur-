package app.singprompter

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/** L'oreille du vrai téléphone : son service de reconnaissance vocale, ses minuteurs et son volume. */
class PhoneEar(private val ctx: Context) : Ear {
    private val main = Handler(Looper.getMainLooper())
    private val sound = Sound(ctx.applicationContext)

    /**
     * Le service vocal à qui parler d'abord, hors reconnaissance embarquée : celui de Google quand le téléphone l'a,
     * plutôt que celui que le téléphone a choisi. Sur un Samsung, ce choix est souvent le service de Bixby, qui joue
     * ses propres sons, très forts, et peut ne rien reconnaître du tout. Celui-là ne sert qu'en dernier recours
     * ([Ear.Way.PHONE]), si celui de Google ne marche pas. Nul : le téléphone n'a pas celui de Google.
     */
    private val service: ComponentName? by lazy {
        try {
            @Suppress("DEPRECATION")
            val all = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).mapNotNull { it.serviceInfo }
            // le service de Google a changé d'appli avec Android 13 : on prend d'abord celui de l'époque du téléphone
            val google = if (Build.VERSION.SDK_INT >= 33) listOf(SPEECH_SERVICES, GOOGLE_APP) else listOf(GOOGLE_APP, SPEECH_SERVICES)
            val pick = google.firstNotNullOfOrNull { p -> all.firstOrNull { it.packageName == p && !it.name.isNullOrEmpty() && it.enabled && it.applicationInfo?.enabled != false } }
                ?.let { ComponentName(it.packageName, it.name) }
            ("services vocaux : " + all.joinToString { it.packageName + "/" + it.name.orEmpty().substringAfterLast('.') }.ifEmpty { "aucun" } +
                " ; choisi : " + (pick?.packageName ?: "celui du téléphone") + " ; embarqué : " + (if (has(Ear.Way.EMBEDDED)) "oui" else "non") +
                " ; par défaut : " + chosenByPhone())
                .let { Log.i(TAG, it); Journal.fact(it) }
            pick
        } catch (_: Exception) { null }
    }

    /** Le service vocal que le téléphone a choisi lui-même ([Ear.Way.PHONE]), quand Android laisse lire ce réglage. */
    private fun chosenByPhone(): String = try {
        Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service")?.takeIf { it.isNotBlank() }
            ?.let { ComponentName.unflattenFromString(it) }?.let { it.packageName + "/" + it.className.substringAfterLast('.') } ?: "inconnu"
    } catch (_: Exception) { "illisible" }

    // ---------------------------------------------------------------- version d'essai
    private var hints = ArrayList<String>()   // les paroles à souffler au moteur
    private var old: Ear.Way? = null          // la façon d'écouter qui se fait à l'ancienne : une phrase à la fois, sans internet

    override fun setup(hints: List<String>, old: Ear.Way?) {
        // chaque ligne une seule fois, sans les lignes vides
        this.hints = ArrayList(hints.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_HINTS))
        this.old = old
        said = ""
    }

    // ---------------------------------------------------------------- langues de la reconnaissance embarquée
    private val checked = HashSet<String>()        // langues dont on a déjà demandé l'état
    private val retried = HashSet<String>()        // langues redemandées une fois parce que le téléphone dit les avoir
    private val tags = HashMap<String, String>()   // langue de la chanson -> la même langue, sous le nom de région que le téléphone a en mémoire
    private val asked = HashMap<String, Long>()    // langue dont le téléchargement vient d'être demandé -> quand

    /** La même langue, quelle que soit la région : « en-GB » pour « en-US ». */
    private fun same(a: String, b: String) = a.substringBefore('-').equals(b.substringBefore('-'), ignoreCase = true)
    private fun List<String>.twin(lang: String) = firstOrNull { it.equals(lang, ignoreCase = true) } ?: firstOrNull { same(it, lang) }

    override fun missing(lang: String, fetch: Boolean, sent: () -> Unit, then: () -> Unit) = support(lang, fetch, sent, then, again = true)

    /** [again] : si le téléphone répond qu'il ne connaît aucune langue, la question lui est reposée une fois. */
    private fun support(lang: String, fetch: Boolean, sent: () -> Unit, then: () -> Unit, again: Boolean) {
        // une fois par langue ; avec [fetch], à chaque refus : le téléchargement a pu être remis à plus tard ou décliné
        if (Build.VERSION.SDK_INT < 33) return
        if (!checked.add(lang) && !fetch) return
        val r = try { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) } catch (_: Exception) { return }
        fun done() { try { r.destroy() } catch (_: Exception) {} }
        // un téléphone qui ne répond jamais : on ne garde pas ce lien ouvert pour rien
        var answered = false
        main.postDelayed({ if (!answered) { answered = true; done() } }, SUPPORT_WAIT)
        try {
            r.checkRecognitionSupport(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang), ctx.mainExecutor, object : RecognitionSupportCallback {
                override fun onSupportResult(s: RecognitionSupport) {
                    if (answered) return
                    answered = true
                    val here = s.installedOnDeviceLanguages
                    val soon = s.pendingOnDeviceLanguages
                    val can = s.supportedOnDeviceLanguages
                    val twin = here.twin(lang)
                    val target = (soon + can).twin(lang)
                    note("embarqué, $lang : " + when {
                        twin != null && twin.equals(lang, ignoreCase = true) -> "installée"
                        twin != null -> "installée sous le nom $twin"
                        soon.twin(lang) != null -> "en cours de téléchargement"
                        target != null -> "téléchargeable"
                        else -> "inconnue"
                    } + " ; installées : " + here.take(15).joinToString(" ").ifEmpty { "aucune" } + (if (here.size > 15) " …" else "") +
                        " ; téléchargeables : ${can.size} ; par internet : ${s.onlineLanguages.size}")
                    when {
                        // Le téléphone dit avoir la langue, parfois sous le nom d'une autre région : on la redemande, sous ce
                        // nom. Une seule fois par langue : s'il la refuse encore, on n'insiste pas.
                        twin != null -> {
                            val fresh = retried.add(lang)
                            if (fresh && !twin.equals(lang, ignoreCase = true)) tags[lang] = twin
                            done()
                            if (fresh) then()
                        }
                        fetch && target != null -> fetch(r, lang, target, sent, then)
                        // Un service vocal tout juste réveillé répond parfois qu'il ne connaît aucune langue (vu sur les
                        // téléphones simulés) : on lui repose la question un peu plus tard, une fois.
                        fetch && again && here.isEmpty() && soon.isEmpty() && can.isEmpty() -> {
                            done()
                            note("embarqué, $lang : le téléphone ne sait pas encore ce qu'il peut télécharger, on lui redemande")
                            main.postDelayed({ support(lang, fetch, sent, then, again = false) }, SUPPORT_AGAIN)
                        }
                        else -> done()
                    }
                }
                override fun onError(error: Int) {
                    if (answered) return
                    answered = true
                    note("embarqué, $lang : le téléphone ne dit pas ce qu'il a (erreur $error)")
                    if (fetch) fetch(r, lang, lang, sent, then) else done()
                }
            })
        } catch (_: Exception) { answered = true; done() }
    }

    /**
     * Demande au téléphone de télécharger [target] pour sa reconnaissance embarquée ; il peut poser la question à
     * l'écran. [sent] est appelé une fois la demande partie.
     */
    private fun fetch(r: SpeechRecognizer, lang: String, target: String, sent: () -> Unit, then: () -> Unit) {
        fun done() { try { r.destroy() } catch (_: Exception) {} }
        // Une demande est déjà partie il y a peu, et le téléphone a peut-être sa question à l'écran : on ne la repose pas
        // à chaque chanson rouverte. Passé ce délai, on redemande : la question a pu être refermée sans réponse.
        val since = asked[target]?.let { now() - it }
        if (since != null && since < ASK_AGAIN) { note("embarqué : téléchargement de $target déjà demandé il y a ${since / 1000} s"); done(); return }
        asked[target] = now()
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, target)
        note("embarqué : téléchargement de $target demandé")
        try {
            if (Build.VERSION.SDK_INT < 33) done()
            // Android 13 : le téléphone télécharge sans rien nous dire de la suite
            else if (Build.VERSION.SDK_INT < 34) { r.triggerModelDownload(ask); done(); sent() }
            else {
                r.triggerModelDownload(ask, ctx.mainExecutor, object : ModelDownloadListener {
                    private var told = -25
                    override fun onProgress(percent: Int) { if (percent >= told + 25) { told = percent; note("embarqué : $target, $percent %") } }
                    override fun onSuccess() {
                        note("embarqué : $target installée")
                        asked.remove(target)
                        done()
                        if (!target.equals(lang, ignoreCase = true)) tags[lang] = target
                        then()
                    }
                    override fun onScheduled() { note("embarqué : téléchargement de $target remis à plus tard par le téléphone"); done() }
                    override fun onError(error: Int) { note("embarqué : téléchargement de $target impossible (erreur $error)"); asked.remove(target); done() }
                })
                // un téléphone qui ne dit jamais la suite : on ne garde pas ce lien ouvert pour toujours
                main.postDelayed({ done() }, FETCH_WAIT)
                sent()
            }
        } catch (_: Exception) { done() }
    }

    override fun has(way: Ear.Way): Boolean = try {
        when (way) {
            Ear.Way.EMBEDDED -> Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
            // un recours seulement quand les deux autres façons passent par le service de Google : sinon elles passent déjà par lui
            Ear.Way.PHONE -> service != null && SpeechRecognizer.isRecognitionAvailable(ctx)
            else -> service != null || SpeechRecognizer.isRecognitionAvailable(ctx)
        }
    } catch (_: Exception) { false }

    override fun open(way: Ear.Way, to: Ear.Events): Ear.Engine {
        val google = service.takeIf { way != Ear.Way.PHONE }
        val r = when {
            way == Ear.Way.EMBEDDED && Build.VERSION.SDK_INT >= 33 -> SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            google != null -> SpeechRecognizer.createSpeechRecognizer(ctx, google)
            else -> SpeechRecognizer.createSpeechRecognizer(ctx)
        }
        val who = when { way == Ear.Way.EMBEDDED -> "embarqué"; google != null -> google.packageName; else -> "service du téléphone" }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) = to.alive()
            override fun onBeginningOfSpeech() = to.alive()
            override fun onRmsChanged(v: Float) = to.level(v)
            override fun onPartialResults(b: Bundle?) {
                val text = text(b)
                val unsure = b?.getStringArrayList(UNSTABLE_TEXT)?.firstOrNull()
                when {
                    // un paquet sans paroles (la langue reconnue, par exemple) : le service vit, rien de plus
                    text.isNullOrEmpty() && unsure.isNullOrEmpty() -> to.alive()
                    // avant Android 13, une phrase finie arrive ici, marquée comme telle, et l'écoute continue
                    b?.getBoolean(FINAL_RESULT, false) == true -> to.phrase(text)
                    else -> to.words(text, false, unsure)
                }
            }
            // depuis Android 13 : une phrase est finie, l'écoute continue
            override fun onSegmentResults(b: Bundle) { text(b).let { if (it.isNullOrEmpty()) to.alive() else to.phrase(it) } }
            override fun onEndOfSegmentedSession() = to.words(null, true)
            override fun onResults(b: Bundle?) = to.words(text(b), true)
            override fun onEndOfSpeech() = to.endOfSpeech()
            override fun onError(error: Int) = to.error(error)
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        return object : Ear.Engine {
            override fun listen(lang: String) {
                // la reconnaissance embarquée peut avoir cette langue sous le nom d'une autre région
                val tag = if (way == Ear.Way.EMBEDDED) tags[lang] ?: lang else lang
                // une ligne par façon d'écouter et par langue, pas une par écoute
                ("$way en $tag : $who" + (if (way == old) ", à l'ancienne" else "") + (if (hints.isNotEmpty() && Build.VERSION.SDK_INT >= 33) ", ${hints.size} lignes soufflées" else ""))
                    .let { if (it != said) { said = it; note(it) } }
                r.startListening(request(tag, way))
            }
            override fun close() {
                try { r.cancel() } catch (_: Exception) {}
                try { r.destroy() } catch (_: Exception) {}
            }
        }
    }

    private fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    /**
     * Écoute continue, résultats au fil de l'eau, réglée comme le fait Chrome sur Android : le service garde le micro
     * ouvert cinq minutes au lieu de s'arrêter à chaque silence, et rend chaque phrase finie sans couper l'écoute. Sans
     * cela l'écoute redémarre à chaque fin de phrase, et l'appli n'entend rien pendant ce temps. La durée se donne en
     * nombre entier : le service ignore un nombre long. Un service qui ne connaît pas ces réglages écoute comme avant.
     *
     * Sans internet : pour la reconnaissance embarquée et [Ear.Way.OFFLINE], on demande au service de s'en passer.
     * Certains refusent alors net une langue qu'ils n'ont pas en mémoire, au lieu de passer par internet : d'où
     * [Ear.Way.ONLINE].
     *
     * Version d'essai ([setup]) : à l'ancienne, on ne demande pas la longue écoute et on reste sans internet, comme le
     * faisait la version 6. Cela ne vaut que pour la façon d'écouter de l'essai : si elle est impossible sur ce
     * téléphone, les autres écoutent comme d'habitude, sinon plus rien ne marcherait là où le service n'a pas la langue
     * en mémoire. Et les paroles peuvent être soufflées au service (Android 13 et plus), qui est libre de s'en servir
     * ou non.
     */
    private fun request(lang: String, way: Ear.Way) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        val oldStyle = way == old
        if (way == Ear.Way.EMBEDDED || way == Ear.Way.OFFLINE || oldStyle) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (!oldStyle) {
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, LONG_LISTEN)
            // depuis Android 13 : « une écoute en plusieurs phrases, qui dure le temps donné par ce réglage-là »
            if (Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
        }
        // le même souhait, dit aux services plus anciens
        putExtra(DICTATION_MODE, true)
        if (Build.VERSION.SDK_INT >= 33 && hints.isNotEmpty()) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, hints)
    }

    private var said = ""

    override fun note(what: String) {
        Log.i(TAG, what)
        Journal.note(now(), what)
    }

    override fun later(ms: Long, what: () -> Unit): () -> Unit {
        val r = Runnable(what)
        main.postDelayed(r, ms)
        return { main.removeCallbacks(r) }
    }

    override fun now() = SystemClock.elapsedRealtime()

    override fun quiet(on: Boolean) = sound.quiet(on)

    // ce que l'écoute retient d'une fois sur l'autre, à côté de ce que Sound retient du son coupé
    private val memory by lazy { ctx.applicationContext.getSharedPreferences("ear", Context.MODE_PRIVATE) }
    override fun recall(key: String): String? = try { memory.getString(key, null) } catch (_: Exception) { null }
    override fun remember(key: String, value: String?) {
        try { memory.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() } catch (_: Exception) {}
    }

    private companion object {
        /** Dans le journal du téléphone : la façon d'écouter, la langue et les refus du service. Jamais ce qui est chanté. */
        const val TAG = "SingerPrompter"
        /** Cinq minutes, le plus que le service de Google accepte. */
        const val LONG_LISTEN = 5 * 60 * 1000
        /** Le temps laissé au téléphone pour dire quelles langues sa reconnaissance embarquée a en mémoire. */
        const val SUPPORT_WAIT = 20_000L
        /** Délai avant de reposer cette question à un téléphone qui a répondu ne connaître aucune langue. */
        const val SUPPORT_AGAIN = 4_000L
        /** Le temps pendant lequel on ne redemande pas le téléchargement d'une langue. */
        const val ASK_AGAIN = 2 * 60_000L
        /** Le plus long temps qu'on attend la fin d'un téléchargement avant de lâcher le lien avec le téléphone. */
        const val FETCH_WAIT = 15 * 60_000L
        /** Le plus de lignes de paroles soufflées au moteur : de quoi couvrir une longue chanson. */
        const val MAX_HINTS = 300
        const val DICTATION_MODE = "android.speech.extra.DICTATION_MODE"
        /** Dans un résultat en cours : la fin dont le service doute encore, donnée à part. */
        const val UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"
        /** Dans un résultat en cours, avant Android 13 : cette phrase est finie. */
        const val FINAL_RESULT = "final_result"
        /** Le service vocal de Google depuis Android 13 (« Speech Recognition & Synthesis »), et celui d'avant (l'appli Google). */
        const val SPEECH_SERVICES = "com.google.android.tts"
        const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
    }
}

/**
 * Le silence du téléphone pendant l'écoute. Son service vocal joue un bip à chaque écoute qui commence ou finit, et
 * Android ne laisse pas une appli l'éteindre : on coupe donc le son des trois réglages où ces bips passent selon les
 * téléphones (médias, système, notifications) tant que l'appli écoute, et on le remet ensuite. On ne coupe qu'un son
 * qui ne l'était pas, et on ne remet que celui qu'on a coupé nous-mêmes. On ne coupe ni les alarmes ni la sonnerie.
 * Mais sur beaucoup de téléphones, Android règle la sonnerie avec le son du système : elle se tait alors elle aussi
 * tant que l'appli écoute, et revient avec lui (les essais sur téléphone le vérifient).
 */
private class Sound(ctx: Context) {
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs = ctx.getSharedPreferences("ear", Context.MODE_PRIVATE)

    init {
        // l'appli a été fermée de force pendant qu'elle coupait le son : on le remet
        quiet(false)
        // et si elle plante, elle le remet avant de s'arrêter
        if (!hooked) {
            hooked = true
            val before = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try { quiet(false) } catch (_: Throwable) {}
                before?.uncaughtException(t, e)
            }
        }
    }

    /** Coupe ou remet le son. Renvoie vrai si un son vient tout juste d'être coupé. */
    @Synchronized fun quiet(on: Boolean): Boolean {
        var fresh = false
        for (s in STREAMS) if (on) { if (mute(s)) fresh = true } else unmute(s)
        return fresh
    }

    private fun mute(stream: Int): Boolean = try {
        // déjà muet : par nous, par le mode silencieux, ou par le propriétaire du téléphone (on n'y touchera pas)
        if (audio.isStreamMute(stream)) false
        else {
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            audio.isStreamMute(stream).also { if (it) prefs.edit().putBoolean("muted$stream", true).apply() }
        }
    } catch (_: Exception) { false }

    private fun unmute(stream: Int) {
        if (!prefs.getBoolean("muted$stream", false)) return
        try {
            // en mode silencieux ou vibreur, remettre le son du système ou des notifications ferait quitter ce mode au
            // téléphone : on attend qu'il en sorte. Il remet alors ces sons lui-même, et on le vérifiera la prochaine fois.
            if (stream != AudioManager.STREAM_MUSIC && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            // refusé (« ne pas déranger », par exemple) : on réessaiera
            if (!audio.isStreamMute(stream)) prefs.edit().putBoolean("muted$stream", false).apply()
        } catch (_: Exception) {}
    }

    private companion object {
        val STREAMS = intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION)
        /** Une seule fois par lancement de l'appli, même si l'écran est recréé. */
        @Volatile var hooked = false
    }
}
