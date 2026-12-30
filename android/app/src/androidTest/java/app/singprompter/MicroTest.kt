package app.singprompter

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * La demande d'accès au micro, sur une appli tout juste installée. À lancer avant les autres essais (ils accordent
 * le micro d'office) : voir essais.sh.
 */
@RunWith(AndroidJUnit4::class)
class MicroTest {
    @get:Rule val ui = createEmptyComposeRule()

    // les boutons de la fenêtre d'Android « Autoriser Singer Prompter à enregistrer du son ? », selon les versions
    private val deny = By.res(Pattern.compile(".*:id/permission_deny.*button"))
    private val allow = By.res(Pattern.compile(".*:id/permission_allow_(foreground_only_)?button"))
    private val anyButton = By.res(Pattern.compile(".*:id/permission_.*button"))

    @Test fun refuser_le_micro_puis_l_accepter() {
        Phone.reset()
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            var available = false; var embedded = false; var own = false
            app.onActivity { available = it.listener.available; val ear = PhoneEar(it); embedded = ear.has(Ear.Way.EMBEDDED); own = ear.has(Ear.Way.PHONE) }
            Phone.note("reconnaissance vocale sur ce téléphone : présente=$available, embarquée (sans internet)=$embedded, service du téléphone en dernier recours après celui de Google=$own")
            ui.text(TITLE).performClick()

            if (!available) {
                // téléphone sans reconnaissance vocale : prompteur à la main, et on ne demande pas le micro pour rien
                assertNull("aucune demande de micro", Phone.device.wait(Until.findObject(anyButton), 3000))
                ui.await("l'écran de chant", label(R.string.edit_lyrics))
                assertFalse("pas de bouton d'écoute", ui.has(label(R.string.listen)) || ui.has(label(R.string.pause)))
                ui.tapLine(3); ui.waitForIdle()
                assertEquals(wordsOf(SONG), ui.lines().flatMap { wordsOf(it) })
                ui.shot("60-sans-reconnaissance-vocale")
                return
            }

            Phone.calm()
            val no = Phone.device.wait(Until.findObject(deny), 10_000) ?: Phone.failed("Android demande l'accès au micro à la première chanson")
            Phone.shot("60-demande-du-micro")
            no.click()
            Phone.note("micro : refus touché")
            ui.await("le bouton d'écoute, à l'arrêt", label(R.string.listen))
            Phone.note("micro : refusé, la chanson est affichée, bouton d'écoute à l'arrêt")

            // la chanson reste utilisable à la main, et toucher une ligne ne redemande rien
            ui.tapLine(3); ui.waitForIdle()
            assertNull("toucher une ligne ne redemande pas le micro", Phone.device.wait(Until.findObject(anyButton), 2500))
            assertEquals(wordsOf(SONG), ui.lines().flatMap { wordsOf(it) })
            Phone.note("micro : une ligne touchée, pas de nouvelle demande")
            ui.shot("61-micro-refuse")

            // le bouton d'écoute, lui, redemande : cette fois on accepte
            ui.button(R.string.listen).performClick()
            Phone.calm()
            val yes = Phone.device.wait(Until.findObject(allow), 10_000) ?: Phone.failed("le bouton d'écoute redemande le micro")
            yes.click()
            Thread.sleep(5000)
            ui.await("l'écran de chant", label(R.string.edit_lyrics))
            var state = Listener.State.OFF; var granted = false
            app.onActivity { state = it.mic; granted = it.hasMic() }
            assertTrue("le micro est accordé", granted)
            Phone.note("micro accepté : état de l'écoute 5 s après = $state")
            ui.shot("62-micro-accepte")
        }
    }
}
