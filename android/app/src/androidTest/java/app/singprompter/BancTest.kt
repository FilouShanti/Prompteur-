package app.singprompter

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.speech.ModelDownloadListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Banc de chansons chantées : le téléphone simulé écoute de vraies chansons, et l'essai note ce que l'écoute de
 * l'appli en tire. L'appli reste sur sa bibliothèque : l'écoute de l'appli (Listener et PhoneEar) est lancée telle quelle, avec le réglage
 * demandé, et chaque paquet de mots qu'elle donnerait au suivi est écrit dans le journal du téléphone (étiquette
 * BANC) avec son heure. android/banc/banc.sh recueille ce journal sur la machine qui fait l'essai, où note.py le
 * compare aux paroles. Rien de ce qui est entendu n'est publié : seuls des nombres sortent de là.
 *
 * Comme pour VoixTest, « pret <chanson> » dans le journal fait envoyer le son au micro (injecte.py), et « fin
 * <chanson> » l'arrête. Cet essai ne tourne que lancé par banc.sh.
 *
 * Ce qu'il écrit (étiquette BANC), l'heure étant celle du téléphone, en millisecondes depuis son démarrage :
 * « K heure chanson état » le son est demandé ; « H heure total incertains mots… » un paquet de mots ;
 * « S heure état » l'écoute change d'état ; « F heure chanson » le son est arrêté. Et pour chaque écoute lancée :
 * « W heure façon » elle est demandée, « A heure » son micro est ouvert, « P heure » une phrase est rendue,
 * « E heure » le moteur a entendu une fin de phrase, « X heure code » elle s'arrête sur une erreur.
 *
 * Deux autres essais préparent le téléphone avant les chansons : [la_reconnaissance_embarquee_telecharge_sa_langue] et
 * [le_service_de_google_telecharge_sa_langue] lui font télécharger la langue pour écouter sans internet.
 *
 * Arguments : -e essai <n° du réglage d'écoute> -e langue <en-US> -e chansons <s00:75,s03:75> (durée en secondes) ;
 * -e souffle 1 : les paroles (lues dans /data/local/tmp/banc/<chanson>.txt) sont soufflées au moteur.
 */
@RunWith(AndroidJUnit4::class)
class BancTest {
    @get:Rule val micro: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private fun log(what: String) { Log.i("BANC", what) }
    private fun now() = SystemClock.elapsedRealtime()

    /**
     * L'oreille de l'appli, observée : ce qui arrive à chaque écoute est noté ([said]), jamais les mots. Avec [lines],
     * ces paroles sont toujours soufflées au moteur, quel que soit le réglage d'écoute.
     */
    private class Spy(private val ear: Ear, private val lines: List<String>?, private val began: (Ear.Way) -> Unit,
                      private val said: (String) -> Unit) : Ear by ear {
        override fun setup(hints: List<String>, old: Ear.Way?) = ear.setup(lines ?: hints, old)
        override fun open(way: Ear.Way, to: Ear.Events): Ear.Engine {
            var fresh = false
            fun heardSound() { if (fresh) { fresh = false; said("A") } }
            val engine = ear.open(way, object : Ear.Events {
                override fun alive() { heardSound(); to.alive() }
                override fun level(db: Float) { heardSound(); to.level(db) }
                override fun words(text: String?, final: Boolean, unsure: String?) { if (final) said("P"); to.words(text, final, unsure) }
                override fun phrase(text: String?) { said("P"); to.phrase(text) }
                override fun endOfSpeech() { said("E"); to.endOfSpeech() }
                override fun error(code: Int) { said("X $code"); to.error(code) }
            })
            return object : Ear.Engine {
                override fun listen(lang: String) { fresh = true; began(way); engine.listen(lang) }
                override fun close() = engine.close()
            }
        }
    }

    /** Le réglage n°4 peut faire demander par Android s'il télécharge la langue : on dit oui, une fois. */
    private var accepted = false
    private var told = false
    private val download = By.text(Pattern.compile("(?i)download|t[ée]l[ée]charger"))
    private fun acceptDownload(wanted: Boolean) {
        if (!wanted || accepted) return
        val yes = try { Phone.device.findObject(download) } catch (_: Exception) { null } ?: return
        try { yes.click() } catch (_: Exception) { return }
        accepted = true
        Phone.note("banc : Android demande s'il peut télécharger la langue, accepté")
    }

    @Test fun le_telephone_ecoute_des_chansons() {
        val args = InstrumentationRegistry.getArguments()
        val inst = InstrumentationRegistry.getInstrumentation()
        val trial = Trial.of(args.getString("essai")?.toIntOrNull() ?: 0)
        val lang = args.getString("langue") ?: "en-US"
        val hinted = args.getString("souffle") == "1"
        // l'appli est à l'écran, sur sa bibliothèque, comme chez quelqu'un qui s'en sert : Android ne donne le micro
        // qu'à une appli qu'on voit. Son écoute à elle ne tourne pas, c'est celle de l'essai qui écoute.
        val app = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(1500)
        for (entry in (args.getString("chansons") ?: "").split(',').filter { it.isNotBlank() }) {
            val key = entry.substringBefore(':')
            val ms = (entry.substringAfter(':', "60").toLongOrNull() ?: 60) * 1000
            // une fenêtre « ne répond pas » du téléphone simulé prendrait la place de l'appli devant le micro
            Phone.calm()
            val hints = if (!hinted) null else
                Phone.device.executeShellCommand("cat /data/local/tmp/banc/${key.trimEnd('m')}.txt").lines().filter { it.isNotBlank() }
            val state = AtomicReference(Listener.State.OFF)
            val packets = AtomicInteger()
            val total = AtomicInteger()
            val ways = Collections.synchronizedList(ArrayList<Ear.Way>())
            val listener = AtomicReference<Listener>()
            inst.runOnMainSync {
                val ear = Spy(PhoneEar(inst.targetContext), hints, { way -> ways.add(way); log("W ${now()} $way") }) { what ->
                    val code = what.substringAfter(' ', "")
                    log(what.substringBefore(' ') + " ${now()}" + if (code.isEmpty()) "" else " $code")
                }
                val l = Listener(ear,
                    { h -> packets.incrementAndGet(); total.set(h.total); log("H ${now()} ${h.total} ${h.tail} ${h.words.joinToString(" ")}") },
                    { s -> state.set(s); log("S ${now()} $s") })
                listener.set(l)
                l.start(lang, trial, hints ?: emptyList())
            }
            // Le son part presque aussitôt : sur le téléphone simulé, un moteur qui ouvre le micro sans qu'aucun son
            // n'y arrive peut rester sans réaction. Si l'écoute n'est pas encore ouverte, le son l'attend, et note.py
            // en tient compte pour dater les mots.
            val t0 = now()
            while (state.get() != Listener.State.ON && now() - t0 < WAIT) Thread.sleep(50)
            log("K ${now()} $key ${state.get()}")
            Log.i("VOIX", "pret $key")
            val t1 = now()
            var opened = if (state.get() == Listener.State.ON) 0L else -1L
            while (now() - t1 < ms + MARGIN) {
                acceptDownload(trial.fetch)
                if (opened < 0 && state.get() == Listener.State.ON) opened = now() - t1
                // la reconnaissance embarquée écoute ailleurs que prévu et aucune question n'est à l'écran : on note ce qu'il montre, une fois
                if (trial.fetch && !accepted && !told && now() - t1 > 10_000 && synchronized(ways) { ways.lastOrNull() } != Ear.Way.EMBEDDED) {
                    told = true; Phone.note("banc, réglage ${trial.number}, $key : pas de question de téléchargement ; à l'écran, ${screen()}")
                }
                Thread.sleep(250)
            }
            Log.i("VOIX", "fin $key")
            inst.runOnMainSync { listener.get().stop(now = true) }
            log("F ${now()} $key")
            val by = synchronized(ways) { ways.groupingBy { it }.eachCount() }.entries.joinToString(", ") { "${it.key} ${it.value}" }
            Phone.note("banc, réglage ${trial.number}${if (hinted) " avec paroles soufflées" else ""}, $key : écoute " +
                (if (opened < 0) "JAMAIS ouverte" else "ouverte ${opened / 1000.0} s après le son") +
                ", écoutes lancées : ${by.ifEmpty { "aucune" }}, ${packets.get()} paquets de mots, ${total.get()} mots entendus")
            // le micro simulé met un moment à se libérer
            Thread.sleep(REST)
        }
        app.close()
    }

    /** Ce qu'Android affiche : les textes à l'écran et la fenêtre qui a la main. Sert à savoir pourquoi une question attendue n'est pas là. */
    private fun screen(): String {
        val texts = try { Phone.device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }.filter { it.isNotBlank() } } catch (_: Exception) { emptyList() }
        val focus = try { Phone.device.executeShellCommand("dumpsys window").lines().filter { "mCurrentFocus" in it }.joinToString(" ") { it.trim() } } catch (_: Exception) { "" }
        return (if (texts.isEmpty()) "aucun texte" else texts.take(12).joinToString(" | ").take(300)) + " ; " + focus.take(200)
    }

    /**
     * Demande au service vocal de Google (celui qui écoute « sans internet » et « par internet ») de télécharger la
     * langue [langue], comme l'appli le demande à la reconnaissance embarquée. Sur le téléphone simulé, ce service n'a
     * aucune langue en mémoire : sans cela, l'écoute sans internet par ce service ne peut pas y être mesurée. L'essai
     * note ce que le service répond et ne fait jamais échouer le banc.
     */
    @Test fun le_service_de_google_telecharge_sa_langue() = fetchPack(embedded = false)

    /**
     * La même demande, faite à la reconnaissance embarquée du téléphone. L'appli la fait d'elle-même pendant une
     * chanson, mais le téléphone simulé n'y répond pas toujours (passage du 2 janvier 2027 : onze demandes sans qu'aucune
     * question n'apparaisse, et le banc a mesuré à la place l'écoute par internet). Ici on insiste, on note ce que
     * l'écran montre, et on ne passe aux chansons qu'une fois la langue installée, ou le temps écoulé.
     */
    @Test fun la_reconnaissance_embarquee_telecharge_sa_langue() = fetchPack(embedded = true)

    private fun fetchPack(embedded: Boolean) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val lang = InstrumentationRegistry.getArguments().getString("langue") ?: "en-US"
        val ctx = inst.targetContext
        val what = "banc, pack $lang " + if (embedded) "de la reconnaissance embarquée" else "du service de Google"
        if (Build.VERSION.SDK_INT < 34) { Phone.note("$what : ce téléphone est trop ancien pour le demander"); return }
        val app = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(1500)
        // Le téléphone simulé affiche parfois « Pixel Launcher isn't responding » par-dessus l'appli : tant que cette
        // fenêtre est là, Android ne pose pas sa question (vu le 2 janvier 2027, huit demandes sans suite). On la referme.
        Phone.calm()
        val end = AtomicReference<String?>(null)
        val rec = AtomicReference<SpeechRecognizer?>(null)
        val asks = AtomicInteger()
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        if (!embedded) ask.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        /** Regarde ce que le service a en mémoire ; avec [fetch], lui demande la langue si elle n'y est pas. */
        fun look(fetch: Boolean) = inst.runOnMainSync {
            try {
                val r = rec.get() ?: run {
                    if (embedded) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else {
                        @Suppress("DEPRECATION")
                        val info = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).mapNotNull { it.serviceInfo }
                            .firstOrNull { it.packageName == "com.google.android.tts" && !it.name.isNullOrEmpty() }
                        if (info == null) { end.set("le téléphone n'a pas ce service"); return@runOnMainSync }
                        SpeechRecognizer.createSpeechRecognizer(ctx, ComponentName(info.packageName, info.name))
                    }
                }.also { rec.set(it) }
                fun send() {
                    val n = asks.incrementAndGet()
                    try {
                        r.triggerModelDownload(ask, ctx.mainExecutor, object : ModelDownloadListener {
                            private var told = -25
                            override fun onProgress(percent: Int) { if (percent >= told + 25) { told = percent; Phone.note("$what : $percent %") } }
                            override fun onSuccess() { end.compareAndSet(null, "installé") }
                            override fun onScheduled() { Phone.note("$what : remis à plus tard par le téléphone (demande n°$n)") }
                            override fun onError(error: Int) { Phone.note("$what : demande n°$n refusée (erreur $error)") }
                        })
                        Phone.note("$what : téléchargement demandé (demande n°$n)")
                    } catch (e: Exception) { Phone.note("$what : demande n°$n impossible (${e.javaClass.simpleName})") }
                }
                r.checkRecognitionSupport(ask, ctx.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(s: RecognitionSupport) {
                        val here = s.installedOnDeviceLanguages
                        if (fetch) Phone.note("$what : installées ${here.size}" + (if (here.isEmpty()) "" else " (" + here.take(8).joinToString(" ") + ")") +
                            ", en cours ${s.pendingOnDeviceLanguages.size}, téléchargeables ${s.supportedOnDeviceLanguages.size}" +
                            (if (s.supportedOnDeviceLanguages.any { it.equals(lang, ignoreCase = true) }) " dont $lang" else "") + ", par internet ${s.onlineLanguages.size}")
                        if (here.any { it.equals(lang, ignoreCase = true) }) end.compareAndSet(null, if (asks.get() == 0) "déjà installé" else "installé")
                        else if (fetch) send()
                    }
                    override fun onError(error: Int) { if (fetch) { Phone.note("$what : le service ne dit pas ce qu'il a (erreur $error)"); send() } }
                })
            } catch (e: Exception) { Phone.note("$what : service injoignable (${e.javaClass.simpleName})") }
        }
        look(fetch = true)
        val t0 = now()
        var asked = t0; var looked = t0; var seen = false
        while (end.get() == null && now() - t0 < PACK_WAIT) {
            Phone.calm()
            acceptDownload(true)
            // pas de bouton « télécharger » au bout de 8 s : on note ce qu'Android affiche, pour savoir quoi toucher
            if (!accepted && !seen && now() - t0 > 8000) { seen = true; Phone.note("$what : à l'écran, ${screen()}") }
            // toujours aucune question : on redemande, le téléphone simulé n'est peut-être pas encore prêt à la poser
            if (!accepted && now() - asked > PACK_AGAIN) {
                asked = now()
                // Deux demandes sans suite : le service est peut-être resté sur un premier refus (le 2 janvier, onze demandes
                // de suite sont restées sans question). On le relance à neuf, une fois, avant de redemander.
                if (embedded && asks.get() == 2) {
                    inst.runOnMainSync { try { rec.getAndSet(null)?.destroy() } catch (_: Exception) {} }
                    try { Phone.device.executeShellCommand("am force-stop com.google.android.as") } catch (_: Exception) {}
                    Phone.note("$what : toujours aucune question, le service de reconnaissance embarquée est relancé à neuf")
                    Thread.sleep(3000)
                }
                look(fetch = true)
            }
            // la question est acceptée : on regarde de temps en temps si la langue est arrivée, au cas où on ne nous le dirait pas
            if (accepted && now() - looked > 5000) { looked = now(); look(fetch = false) }
            Thread.sleep(500)
        }
        Phone.note("$what : " + (end.get() ?: "aucune réponse en ${PACK_WAIT / 1000} s") + (if (accepted) ", question acceptée" else ", aucune question posée") +
            ", ${asks.get()} demandes en ${(now() - t0) / 1000} s" + if (end.get() == null && !seen) "" else if (end.get() == null) " ; à l'écran à la fin, ${screen()}" else "")
        inst.runOnMainSync { try { rec.get()?.destroy() } catch (_: Exception) {} }
        app.close()
    }

    private companion object {
        /** Temps laissé au service de Google pour télécharger une langue. */
        const val PACK_WAIT = 300_000L
        /** Sans question à l'écran au bout de ce temps, la langue est redemandée. */
        const val PACK_AGAIN = 40_000L
        /** On attend l'ouverture de l'écoute ce temps-là, pas plus : le chien de garde de l'écoute se réveille à 4 s. */
        const val WAIT = 1500L
        /** Après la fin du son, on laisse aux derniers mots le temps d'arriver, en millisecondes. */
        const val MARGIN = 6000L
        /** Pause entre deux chansons. */
        const val REST = 8000L
    }
}
