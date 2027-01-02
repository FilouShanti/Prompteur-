package app.singprompter

import android.Manifest
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Une voix dit les paroles, l'appli doit suivre. La voix est une voix de synthèse enregistrée (voix.py), une par langue.
 *
 * Cet essai ne tourne que sur un téléphone simulé à qui essais.sh sait faire entendre un son (mode « voix ») : quand
 * l'essai écrit « pret <langue> » dans le journal du téléphone, la voix est envoyée droit dans son micro (injecte.py),
 * et « fin <langue> » arrête l'envoi.
 */
@RunWith(AndroidJUnit4::class)
class VoixTest {
    @get:Rule val micro: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    @get:Rule val ui = createEmptyComposeRule()

    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

    private val args get() = InstrumentationRegistry.getArguments()
    /**
     * Pour une mesure, essais.sh peut imposer une façon d'écouter (« -e essai 4 »), éteindre le suivi au rythme
     * (« -e rythme 0 ») et ne faire dire que certaines langues (« -e langues pt-BR,en-US »). Sans cela, l'appli est
     * celle qu'on installe : elle choisit seule.
     */
    private val trial get() = Trial.of(args.getString("essai")?.toIntOrNull() ?: 0)
    private val pace: Boolean? get() = when (args.getString("rythme")) { "0" -> false; "1" -> true; else -> null }
    private val only get() = args.getString("langues")?.split(',')?.filter { it.isNotBlank() }
    /** Ce qui distingue, dans les remarques et les noms des photos, un passage fait pour une mesure. */
    private val tag get() = (if (trial == Trial.AUTO) "" else "-essai${trial.number}") + when (pace) { false -> "-sans-rythme"; true -> "-rythme"; null -> "" }

    /**
     * Quand la reconnaissance embarquée du téléphone n'a pas la langue de la chanson, l'appli demande au téléphone de la
     * télécharger, et Android pose alors la question à l'écran. L'essai répond oui, comme le ferait un chanteur : la
     * langue arrive pendant la chanson et l'appli s'en sert aussitôt. [fetched] : les langues pour lesquelles on a dit oui.
     */
    private val fetched = linkedSetOf<String>()
    private fun acceptDownload(lang: String) {
        if (!Phone.asksDownload()) return
        if (fetched.isEmpty()) Phone.shot("70-voix$tag-question")
        val label = Phone.answerDownload(true) ?: return
        fetched.add(lang)
        Phone.note("voix$tag $lang : Android demande s'il peut télécharger la langue, « $label » touché")
    }

    @Before fun fresh() { Phone.reset() }

    @Suppress("UNCHECKED_CAST")
    private fun <T> ActivityScenario<MainActivity>.read(f: (MainActivity) -> T): T {
        var v: T? = null
        onActivity { v = f(it) }
        return v as T
    }

    /** Durée de la voix, en millisecondes. */
    private fun length(asset: String): Int = MediaPlayer().run {
        assets.openFd(asset).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        prepare()
        duration.also { release() }
    }

    /** Ce qu'un passage de la voix a donné. */
    private class Sung(val started: Boolean, val words: Boolean, val place: Int)

    /** Ouvre la chanson, attend que l'appli écoute, fait dire les paroles et regarde jusqu'où l'appli a suivi. */
    private fun sing(lang: String, title: String, text: String, last: Int, again: String = ""): Sung {
        // l'appli est neuve : si la langue manque à la reconnaissance embarquée, elle la demandera au téléphone
        Phone.reset(ask = true)
        if (trial != Trial.AUTO) Phone.trial(trial)
        pace?.let { Phone.pace(it) }
        Phone.seed(listOf(Phone.song(1, title, text, lang = lang)))
        return ActivityScenario.launch(MainActivity::class.java).use { app ->
            ui.text(title).performClick()
            ui.await("l'écran de chant", label(R.string.edit_lyrics), 30_000)
            // l'écoute met parfois plusieurs secondes à s'ouvrir
            val t0 = System.currentTimeMillis()
            while (app.read { it.mic } != Listener.State.ON && System.currentTimeMillis() - t0 < 25_000) { ui.waitForIdle(); acceptDownload(lang); Thread.sleep(500) }
            val started = app.read { it.mic } == Listener.State.ON
            Phone.note("voix $lang : écoute ${app.read { it.mic }} après ${(System.currentTimeMillis() - t0) / 1000} s")
            // pour une langue que le téléphone n'a pas en mémoire, l'appli essaie d'abord sans internet : on la laisse trouver
            repeat(6) { acceptDownload(lang); Thread.sleep(500) }
            // le téléphone simulé prend la voix un peu moins vite qu'elle n'est dite : on lui laisse de la marge
            val length = length("voix-$lang.ogg") + 25_000
            Log.i("VOIX", "pret $lang")
            var seen = ""
            var doneAt = 0L
            val t1 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t1 < length) {
                ui.waitForIdle()
                acceptDownload(lang)
                val place = app.read { it.place }
                val now = "vers $place/$last, écoute ${app.read { it.mic }}, entendu « ${app.read { it.heard }.words.takeLast(8).joinToString(" ")} »"
                if (now != seen) { seen = now; Phone.note("voix$tag$again $lang, ${(System.currentTimeMillis() - t1) / 1000} s : $now") }
                // arrivée au dernier vers : on laisse la voix finir sa phrase et on s'arrête là
                if (place >= last && doneAt == 0L) doneAt = System.currentTimeMillis()
                if (doneAt != 0L && System.currentTimeMillis() - doneAt > 5000) break
                Thread.sleep(700)
            }
            Log.i("VOIX", "fin $lang")
            ui.shot("70-voix$tag$again-$lang")
            Sung(started, app.read { it.heard }.words.isNotEmpty(), app.read { it.place })
        }
    }

    @Test fun une_voix_dit_les_paroles_et_l_appli_suit() {
        val langs = (assets.list("") ?: emptyArray()).filter { it.startsWith("voix-") && it.endsWith(".txt") }.map { it.removePrefix("voix-").removeSuffix(".txt") }.sorted()
            .filter { l -> only?.contains(l) ?: true }
        val reached = linkedMapOf<String, String>()
        val problems = mutableListOf<String>()
        var deaf = 0
        for (lang in langs) {
            val text = assets.open("voix-$lang.txt").bufferedReader().use { it.readText() }.trim()
            val title = text.lines().first()
            val last = text.lines().count { it.isNotBlank() } - 1
            var got = sing(lang, title, text, last)
            // L'appli écoutait et pas un mot n'est arrivé : c'est le micro du téléphone simulé qui n'a rien reçu, pas
            // l'appli qui a mal suivi. On recommence, deux fois au plus, et on le compte.
            var again = 0
            while (got.started && !got.words && again < 2) {
                again++; deaf++
                Phone.note("voix $lang : le téléphone simulé n'a pas entendu un seul mot, on recommence (reprise $again)")
                Thread.sleep(8000)
                got = sing(lang, title, text, last)
            }
            reached[lang] = "${got.place}/$last"
            when {
                !got.started -> problems.add("$lang : l'écoute n'a pas démarré")
                // la voix d'espeak est trop mécanique pour que tous les téléphones la comprennent : son résultat est noté, pas exigé
                lang in ROBOT -> {}
                got.place < last - 2 -> problems.add("$lang : l'appli n'a suivi que jusqu'au vers ${got.place} sur $last")
            }
        }
        Phone.note("voix$tag, vers atteint par langue : $reached" + if (deaf > 0) " ; reprises parce que le téléphone simulé n'entendait rien : $deaf" else "")
        // Des langues ont été téléchargées pendant leur chanson : la voix redit l'anglais et le français, cette fois pour
        // la reconnaissance embarquée dès le premier mot. Le journal de l'écoute dit ce qu'il en est ; noté, pas exigé.
        val again = listOf("en-US", "fr-FR").filter { it in fetched && it in langs }
        if (again.isNotEmpty()) {
            Thread.sleep(20_000)
            val after = linkedMapOf<String, String>()
            for (lang in again) {
                val text = assets.open("voix-$lang.txt").bufferedReader().use { it.readText() }.trim()
                val last = text.lines().count { it.isNotBlank() } - 1
                after[lang] = "${sing(lang, text.lines().first(), text, last, "-bis").place}/$last"
            }
            Phone.note("voix$tag, une fois la langue téléchargée, vers atteint : $after")
        }
        // un passage fait pour une mesure : ce qu'il donne est noté pour être lu, pas exigé
        if (trial != Trial.AUTO || pace != null) { if (problems.isNotEmpty()) Phone.note("voix$tag, à regarder : $problems"); return }
        assertTrue("l'appli n'a pas suivi la voix : $problems", problems.isEmpty())
    }

    private companion object {
        /** Les langues dont la voix d'essai vient d'espeak (voix.py). */
        val ROBOT = setOf("pt-BR")
    }
}
