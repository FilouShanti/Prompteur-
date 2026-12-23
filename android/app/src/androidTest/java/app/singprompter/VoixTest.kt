package app.singprompter

import android.Manifest
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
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
 * Cet essai ne tourne que sur un téléphone simulé à qui l'on sait faire entendre un son (essais.sh, mode « voix »).
 * Deux façons, choisies par l'option « voix » :
 * - « joue » : l'essai dit lui-même les paroles par le haut-parleur du téléphone, dont le micro est branché sur sa
 *   propre sortie son. Il les joue sur le canal des alarmes, que l'appli ne coupe pas pendant l'écoute ;
 * - « injecte » : l'essai écrit « pret <langue> » dans le journal, et essais.sh envoie la voix droit dans le micro.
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

    private val mode get() = InstrumentationRegistry.getArguments().getString("voix") ?: "joue"

    /** La voix, prête à être jouée sur le canal des alarmes. */
    private fun voice(asset: String): MediaPlayer {
        val audio = Phone.ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        return MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            assets.openFd(asset).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            prepare()
        }
    }

    @Test fun une_voix_dit_les_paroles_et_l_appli_suit() {
        val langs = (assets.list("") ?: emptyArray()).filter { it.startsWith("voix-") && it.endsWith(".txt") }.map { it.removePrefix("voix-").removeSuffix(".txt") }.sorted()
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
                Phone.note("voix $lang ($mode) : écoute ${app.read { it.mic }} après ${(System.currentTimeMillis() - t0) / 1000} s")
                val player = voice("voix-$lang.ogg")
                val length = player.duration + if (mode == "injecte") 15_000 else 8_000
                if (mode == "injecte") Log.i("VOIX", "pret $lang") else player.start()
                var seen = ""
                val t1 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t1 < length) {
                    ui.waitForIdle()
                    val now = "vers ${app.read { it.place }}/$last, écoute ${app.read { it.mic }}, entendu « ${app.read { it.heard }.takeLast(8).joinToString(" ")} »"
                    if (now != seen) { seen = now; Phone.note("voix $lang ($mode), ${(System.currentTimeMillis() - t1) / 1000} s : $now") }
                    Thread.sleep(700)
                }
                player.release()
                ui.shot("70-voix-$mode-$lang")
                Phone.note("voix $lang ($mode) : arrivée au vers ${app.read { it.place }} sur $last")
            }
        }
    }
}
