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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Une voix dit les paroles, l'appli doit suivre. La voix est une voix de synthèse enregistrée (voix.py), une par langue.
 *
 * Cet essai ne tourne que sur un téléphone simulé à qui essais.sh sait faire entendre un son (mode « voix ») : quand
 * l'essai écrit « pret <langue> » dans le journal du téléphone, la voix est envoyée droit dans son micro.
 */
@RunWith(AndroidJUnit4::class)
class VoixTest {
    @get:Rule val micro: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    @get:Rule val ui = createEmptyComposeRule()

    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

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

    @Test fun une_voix_dit_les_paroles_et_l_appli_suit() {
        val langs = (assets.list("") ?: emptyArray()).filter { it.startsWith("voix-") && it.endsWith(".txt") }.map { it.removePrefix("voix-").removeSuffix(".txt") }.sorted()
        val reached = linkedMapOf<String, String>()
        for (lang in langs) {
            val text = assets.open("voix-$lang.txt").bufferedReader().use { it.readText() }.trim()
            val title = text.lines().first()
            val last = text.lines().count { it.isNotBlank() } - 1
            Phone.reset()
            Phone.seed(listOf(Phone.song(1, title, text, lang = lang)))
            ActivityScenario.launch(MainActivity::class.java).use { app ->
                ui.text(title).performClick()
                ui.await("l'écran de chant", label(R.string.edit_lyrics), 30_000)
                // l'écoute met parfois plusieurs secondes à s'ouvrir
                val t0 = System.currentTimeMillis()
                while (app.read { it.mic } != Listener.State.ON && System.currentTimeMillis() - t0 < 25_000) { ui.waitForIdle(); Thread.sleep(500) }
                Phone.note("voix $lang : écoute ${app.read { it.mic }} après ${(System.currentTimeMillis() - t0) / 1000} s")
                val length = length("voix-$lang.ogg") + 15_000
                Log.i("VOIX", "pret $lang")
                var seen = ""
                val t1 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t1 < length) {
                    ui.waitForIdle()
                    val now = "vers ${app.read { it.place }}/$last, écoute ${app.read { it.mic }}, entendu « ${app.read { it.heard }.takeLast(8).joinToString(" ")} »"
                    if (now != seen) { seen = now; Phone.note("voix $lang, ${(System.currentTimeMillis() - t1) / 1000} s : $now") }
                    Thread.sleep(700)
                }
                ui.shot("70-voix-$lang")
                reached[lang] = "${app.read { it.place }}/$last"
            }
        }
        Phone.note("voix, vers atteint par langue : $reached")
    }
}
