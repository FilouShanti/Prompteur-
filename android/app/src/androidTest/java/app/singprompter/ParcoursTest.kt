package app.singprompter

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.json.JSONObject
import org.junit.runner.RunWith
import java.io.File

/** Chanson écrite pour les essais (aucune chanson connue : la recherche en ligne ne la trouve pas). */
val SONG = """
    Morning on the river
    Light across the water
    I row against the current and I sing to keep the time
    The valley wakes up slowly

    Oh, carry me home
    Carry me home tonight
    Oh, carry me home
    The river knows the way

    Evening on the river
    Stars across the water
    The oars are getting heavy but the song is keeping time
    The valley falls asleep

    Oh, carry me home
    Carry me home tonight
    Oh, carry me home
    The river knows the way
""".trimIndent()

const val TITLE = "Morning on the river"

/** Les parcours d'un chanteur dans l'appli, du premier lancement au concert. */
@RunWith(AndroidJUnit4::class)
class ParcoursTest {
    @get:Rule val micro: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    @get:Rule val ui = createEmptyComposeRule()
    private var app: ActivityScenario<MainActivity>? = null

    @Before fun fresh() { Phone.reset() }

    @After fun close() {
        app?.close()
        Phone.device.setOrientationNatural(); Phone.device.unfreezeRotation()
    }

    private fun open(intent: Intent? = null): ActivityScenario<MainActivity> {
        val s = if (intent == null) ActivityScenario.launch(MainActivity::class.java) else ActivityScenario.launch<MainActivity>(intent)
        app = s
        return s
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> ActivityScenario<MainActivity>.read(f: (MainActivity) -> T): T {
        var v: T? = null
        onActivity { v = f(it) }
        return v as T
    }

    private fun onPlayScreen(ms: Long = 30_000) = ui.await("l'écran de chant", label(R.string.edit_lyrics), ms)
    private fun onLibrary() = ui.await("la bibliothèque", label(R.string.add_song))

    private fun shareText(text: String) = Intent(Intent.ACTION_SEND).setClass(Phone.ctx, MainActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    // ---------------------------------------------------------------- le parcours principal

    @Test fun coller_des_paroles_chanter_corriger() {
        val app = open()
        onLibrary()
        ui.waitForIdle()
        assertFalse("au lancement aucun champ n'a la main : le clavier ne s'ouvre pas tout seul", ui.has(NAME_FIELD))
        ui.shot("01-premier-lancement")
        ui.button(R.string.add_song).performClick()
        ui.button(R.string.lyrics).performTextInput(SONG)
        ui.shot("02-paroles-collees")
        ui.button(R.string.done).performClick()
        onPlayScreen()

        // chaque mot tapé est à l'écran, dans l'ordre, sans un mot de plus
        assertEquals(wordsOf(SONG), ui.lines().flatMap { wordsOf(it) })
        val song = app.read { it.current!! }
        assertEquals("les couplets tapés sont gardés", 4, song.sections.size)
        assertEquals(TITLE, song.title)
        assertEquals("l'anglais est reconnu", "en", song.lang.take(2))
        ui.shot("03-chant")

        // l'écoute : selon le téléphone elle marche, n'existe pas, ou échoue ; dans tous les cas l'appli tient debout
        Thread.sleep(4000)
        Phone.note("écoute : moteur présent=${app.read { it.listener.available }}, état 4 s après l'ouverture=${app.read { it.mic }}")
        if (app.read { it.listener.available }) assertTrue(ui.has(label(R.string.pause)) || ui.has(label(R.string.listen)))
        else assertFalse("pas de bouton d'écoute sans reconnaissance vocale", ui.has(label(R.string.pause)) || ui.has(label(R.string.listen)))

        // toucher une ligne du doigt : on repart de là, et c'est bien ce vers qui est retenu (pas son voisin)
        ui.onAllNodes(hasText("Oh, carry me home") and LINE)[0].performScrollTo().performClick()
        ui.waitForIdle()
        val place = app.read { it.place }
        assertEquals("le vers touché est retenu", 4, place)
        ui.shot("04-chant-apres-un-toucher")

        // corriger les paroles : un mot changé, un couplet coupé en deux
        ui.button(R.string.edit_lyrics).performClick()
        val field = ui.button(R.string.lyrics)
        assertEquals(SONG, field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        val edited = SONG.replace("The valley wakes up slowly", "The valley wakes, and so do I").replace("Carry me home tonight\nOh, carry me home\nThe river knows the way\n\nEvening", "Carry me home tonight\n\nOh, carry me home\nThe river knows the way\n\nEvening")
        field.performTextReplacement(edited)
        ui.shot("05-correction")
        ui.button(R.string.save).performClick()
        onPlayScreen()
        assertEquals(wordsOf(edited), ui.lines().flatMap { wordsOf(it) })
        assertEquals(5, app.read { it.current!!.sections.size })
        assertEquals(Song.EDITED, app.read { it.current!!.fmt })
        assertEquals("on revient au vers où l'on était", place, app.read { it.place })
        ui.shot("06-apres-correction")

        // retour : la chanson est dans la bibliothèque, et elle y est encore après avoir fermé l'appli
        ui.button(R.string.back).performClick()
        ui.text(TITLE)
        ui.shot("07-bibliotheque")
        app.close()
        open()
        ui.text(TITLE).performClick()
        onPlayScreen()
        assertEquals(wordsOf(edited), ui.lines().flatMap { wordsOf(it) })
    }

    // ---------------------------------------------------------------- le silence

    /**
     * Les réglages de son du téléphone, true = muet : médias, système et notifications, que l'appli coupe tant qu'elle
     * écoute ; puis la sonnerie, qu'elle ne coupe pas elle-même mais qui, sur bien des téléphones, suit le son du système.
     */
    private fun sounds(): List<Boolean> {
        val audio = Phone.ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_RING).map { audio.isStreamMute(it) }
    }

    /** Les trois sons que l'appli coupe sont-ils muets ? */
    private fun quiet() = sounds().take(3).all { it }

    private val whichSounds = "médias, système, notifications, sonnerie ; true = muet"

    private fun awaitQuiet(what: String) {
        val end = System.currentTimeMillis() + 6000
        while (!quiet() && System.currentTimeMillis() < end) Thread.sleep(50)
        if (!quiet()) Phone.failed("$what : trouvé ${sounds()} ($whichSounds)")
    }

    /** Tout est-il redevenu comme avant, sonnerie comprise ? */
    private fun awaitRestored(what: String, before: List<Boolean>) {
        val end = System.currentTimeMillis() + 6000
        while (sounds() != before && System.currentTimeMillis() < end) Thread.sleep(50)
        if (sounds() != before) Phone.failed("$what : attendu $before, trouvé ${sounds()} ($whichSounds)")
    }

    /** L'appli ne fait aucun bruit : le service vocal du téléphone joue un bip à chaque écoute, elle coupe donc le son tant qu'elle écoute. */
    @Test fun le_son_du_telephone_est_coupe_pendant_l_ecoute_puis_remis() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        val before = sounds()
        if (before.any { it }) Phone.note("son : avant l'essai, le téléphone simulé avait déjà des sons coupés, auxquels l'appli ne doit pas toucher : $before ($whichSounds)")
        val app = open()
        ui.text(TITLE).performClick()
        onPlayScreen()
        if (!app.read { it.listener.available }) {
            Thread.sleep(1500)
            assertEquals("sans reconnaissance vocale, l'appli ne touche pas au son du téléphone", before, sounds())
            Phone.note("son : pas de reconnaissance vocale sur ce téléphone, l'appli n'a rien coupé (avant et après : $before)")
            return
        }
        awaitQuiet("pendant l'écoute, le son du téléphone est coupé")
        // la sonnerie : l'appli ne la coupe pas elle-même, mais elle peut suivre le son du système
        val ring = sounds()[3]
        // il le reste d'une relance de l'écoute à l'autre
        repeat(8) { Thread.sleep(500); if (!quiet()) Phone.failed("le son est revenu pendant l'écoute : ${sounds()} ($whichSounds), écoute ${app.read { it.mic }}") }

        // pause : il revient, un instant plus tard
        ui.button(R.string.pause).performClick()
        val lingered = quiet()
        awaitRestored("après la pause, le son du téléphone est remis comme il était", before)
        // lecture : il est recoupé ; retour à la bibliothèque : il revient
        ui.button(R.string.listen).performClick()
        awaitQuiet("à la reprise, le son du téléphone est recoupé")
        ui.button(R.string.back).performClick()
        onLibrary()
        awaitRestored("de retour à la bibliothèque, le son du téléphone est remis", before)

        // l'appli quitte l'écran en pleine écoute : le son revient tout de suite, sans attendre
        ui.text(TITLE).performClick()
        onPlayScreen()
        awaitQuiet("pendant l'écoute, le son du téléphone est coupé")
        app.moveToState(Lifecycle.State.CREATED)
        assertEquals("dès que l'appli quitte l'écran, le son du téléphone est remis ($whichSounds)", before, sounds())
        app.moveToState(Lifecycle.State.RESUMED)
        awaitQuiet("au retour dans l'appli, l'écoute reprend et le son est recoupé")
        app.close()
        assertEquals("appli fermée, le son du téléphone est remis ($whichSounds)", before, sounds())
        val ringSays = when { before[3] -> "déjà muette avant l'essai"; ring -> "muette elle aussi (sur ce téléphone elle suit le son du système), puis remise"; else -> "pas touchée" }
        Phone.note("son : coupé pendant l'écoute, remis après, sonnerie comprise (avant et après : $before ; encore coupé juste après la pause : $lingered). Sonnerie pendant l'écoute : $ringSays")
    }

    // ---------------------------------------------------------------- les modes d'affichage

    /** Attend que le fond de l'écran soit celui du mode [p], en regardant un point où il n'y a jamais rien d'écrit. */
    private fun awaitBackground(what: String, p: Palette, x: Float, y: Float) {
        fun near(c: Int) = listOf(16, 8, 0).all { s -> Math.abs(((c shr s) and 0xFF) - ((p.bg shr s).toInt() and 0xFF)) <= 6 }
        var seen = 0
        // pendant un essai, l'appli ne se redessine que lorsque l'essai le lui demande (waitForIdle) : sans cela, la photo montre l'écran d'avant
        repeat(25) { ui.waitForIdle(); seen = Phone.pixel(x, y); if (near(seen)) return; Thread.sleep(200) }
        Phone.failed("$what : le fond de l'écran est #%06X, on attendait #%06X".format(seen, p.bg and 0xFFFFFF))
    }

    private fun awaitStatusIcons(what: String, app: ActivityScenario<MainActivity>, dark: Boolean) {
        try { ui.waitUntil(5_000) { app.read { it.darkStatusIcons() } == dark } }
        catch (e: ComposeTimeoutException) { Phone.failed("$what : l'heure et la batterie du téléphone devraient être ${if (dark) "sombres sur ce fond clair" else "claires sur ce fond sombre"}") }
    }

    @Test fun le_logo_ouvre_le_menu_des_modes_d_affichage() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG, "The River Band")), listOf(Folder("f1", "Concert du samedi", null)))
        var app = open()
        onLibrary()
        // un point de la bibliothèque où il n'y a rien : sous la liste, loin du bouton +
        val x = .12f; val y = .8f
        assertEquals("tant qu'on n'a rien choisi, l'appli fait comme le téléphone", Mode.AUTO, app.read { it.mode })
        awaitBackground("au premier lancement, sur un téléphone réglé en ${if (Phone.dark()) "sombre" else "clair"}", Look.palette(Mode.AUTO, Phone.dark()), x, y)
        awaitStatusIcons("au premier lancement", app, !Phone.dark())
        assertFalse("le menu des modes est fermé tant qu'on n'a pas touché le logo", ui.has(label(R.string.mode_day)))

        ui.button(R.string.display).performClick()
        ui.button(R.string.mode_auto)
        assertTrue("dans le menu, « comme le téléphone » est marqué comme choisi", ui.onNode(label(R.string.mode_auto)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true)
        ui.shot("60-menu-des-modes")

        for ((m, id, name) in listOf(Triple(Mode.DAY, R.string.mode_day, "jour"), Triple(Mode.BLUE, R.string.mode_blue, "bleu"), Triple(Mode.NIGHT, R.string.mode_night, "nuit"))) {
            if (!ui.has(label(id))) ui.button(R.string.display).performClick()
            ui.button(id).performClick()
            ui.waitForIdle()
            val p = Look.palette(m, Phone.dark())
            assertEquals(m, app.read { it.mode })
            assertSame(p, app.read { it.look })
            // l'écran change aussitôt, le menu reste ouvert, et le mode touché y est marqué comme choisi
            awaitBackground("mode $name", p, x, y)
            awaitStatusIcons("mode $name", app, !p.dark)
            assertTrue("mode $name : marqué comme choisi dans le menu", ui.onNode(label(id)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true)
            ui.shot("61-mode-$name-bibliotheque")
            // l'écran de chant prend les couleurs du mode
            ui.text(TITLE).performClick()
            onPlayScreen()
            ui.tapLine(5); ui.waitForIdle()
            awaitBackground("mode $name, écran de chant", p, .01f, .5f)
            ui.shot("62-mode-$name-chant")
            ui.button(R.string.back).performClick()
            onLibrary()
            assertFalse("au retour dans la bibliothèque, le menu est refermé", ui.has(label(id)))
        }

        // le choix est gardé : appli fermée puis rouverte, elle revient dans le dernier mode choisi (nuit)
        app.close()
        app = open()
        onLibrary()
        assertEquals("le mode choisi est gardé d'un lancement à l'autre", Mode.NIGHT, app.read { it.mode })
        awaitBackground("appli rouverte en mode nuit", Look.night, x, y)
        awaitStatusIcons("appli rouverte en mode nuit", app, false)

        // le bouton retour du téléphone referme le menu sans quitter l'appli ; toucher de nouveau le logo aussi
        ui.button(R.string.display).performClick()
        ui.button(R.string.mode_day)
        Phone.back()
        ui.awaitGone("le menu des modes", label(R.string.mode_day))
        onLibrary()
        ui.button(R.string.display).performClick()
        ui.button(R.string.mode_day)
        ui.button(R.string.display).performClick()
        ui.awaitGone("le menu des modes", label(R.string.mode_day))

        // « comme le téléphone » : retour au mode automatique
        ui.button(R.string.display).performClick()
        ui.button(R.string.mode_auto).performClick()
        awaitBackground("retour au mode « comme le téléphone »", Look.palette(Mode.AUTO, Phone.dark()), x, y)
        assertEquals(Mode.AUTO, app.read { it.mode })
        Phone.note("modes : jour, bleu, nuit et « comme le téléphone » essayés par le menu du logo ; fond et barre du téléphone vérifiés à chaque fois")
    }

    // ---------------------------------------------------------------- la version d'essai

    /** Le rond numéroté [n] du menu, et s'il est cerclé. */
    private fun trial(n: Int) = hasContentDescription("essai $n")
    private fun chosen(n: Int) = ui.onNode(trial(n)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true

    @Test fun le_menu_propose_six_ronds_a_l_essai() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        var app = open()
        onLibrary()
        assertEquals("au premier lancement, aucun essai n'est choisi", Trial.AUTO, app.read { it.trial })
        ui.button(R.string.display).performClick()
        for (n in 1..6) { ui.await("le rond de l'essai $n", trial(n)); assertFalse("essai $n : pas cerclé avant qu'on le touche", chosen(n)) }
        assertFalse("au premier lancement, le suivi au rythme est éteint", app.read { it.paced })
        ui.shot("63-essais-aucun-choisi")

        // toucher un rond le choisit, le menu reste ouvert ; un autre rond le remplace
        ui.onNode(trial(2)).performClick(); ui.waitForIdle()
        assertEquals(Trial.HINTS, app.read { it.trial }); assertTrue("essai 2 cerclé", chosen(2))
        ui.onNode(trial(3)).performClick(); ui.waitForIdle()
        assertEquals(Trial.ONLINE, app.read { it.trial }); assertTrue("essai 3 cerclé", chosen(3)); assertFalse("essai 2 plus cerclé", chosen(2))
        ui.shot("64-essai-3-choisi")
        // le sixième rond est à part : le suivi au rythme s'ajoute au réglage d'écoute choisi
        ui.onNode(trial(6)).performClick(); ui.waitForIdle()
        assertTrue("le suivi au rythme est allumé", app.read { it.paced }); assertTrue("essai 6 cerclé", chosen(6))
        assertEquals(Trial.ONLINE, app.read { it.trial }); assertTrue("essai 3 toujours cerclé", chosen(3))
        ui.shot("65-essais-3-et-6-choisis")

        // la chanson s'ouvre avec ce réglage, et le journal le dit
        ui.text(TITLE).performClick()
        onPlayScreen()
        Thread.sleep(3000)
        ui.button(R.string.back).performClick()
        onLibrary()
        ui.button(R.string.display).performTouchInput { longClick() }
        ui.waitForIdle()
        val clip = app.read { (it.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString() } ?: ""
        Phone.note("journal de l'essai n°3 :\n$clip")
        assertTrue("l'en-tête du journal dit l'essai choisi : $clip", clip.lines().first().endsWith(", essai n°3 choisi, suivi au rythme"))
        assertTrue("le journal dit que la chanson a été suivie au rythme : $clip", clip.lines().any { it.contains("paroles : ") && it.endsWith(", suivi au rythme") })
        if (app.read { it.listener.available }) assertTrue("le journal dit avec quel essai la chanson a été écoutée : $clip", clip.contains("chanson en en-US, essai n°3"))

        // le choix est gardé d'un lancement à l'autre
        app.close()
        app = open()
        onLibrary()
        assertEquals("l'essai choisi est gardé d'un lancement à l'autre", Trial.ONLINE, app.read { it.trial })
        ui.button(R.string.display).performClick()
        ui.await("le rond de l'essai 3", trial(3)); assertTrue("essai 3 encore cerclé", chosen(3))
        assertTrue("le suivi au rythme est gardé d'un lancement à l'autre", app.read { it.paced }); assertTrue("essai 6 encore cerclé", chosen(6))
        // toucher de nouveau le rond choisi rend la main à l'appli
        ui.onNode(trial(3)).performClick(); ui.waitForIdle()
        assertEquals(Trial.AUTO, app.read { it.trial }); assertFalse("essai 3 plus cerclé", chosen(3))
        assertTrue("le sixième rond ne dépend pas des cinq autres", chosen(6))
        ui.onNode(trial(6)).performClick(); ui.waitForIdle()
        assertFalse("le suivi au rythme est éteint", app.read { it.paced }); assertFalse("essai 6 plus cerclé", chosen(6))
        Phone.note("version d'essai : cinq ronds numérotés dans le menu, choix gardé d'un lancement à l'autre, journal renseigné")
    }

    @Test fun un_appui_long_sur_le_logo_copie_le_journal_de_l_ecoute_sans_les_paroles() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        val app = open()
        ui.text(TITLE).performClick()
        onPlayScreen()
        // le temps que l'écoute démarre, si ce téléphone sait écouter ; puis un vers touché, pour que le journal le raconte
        Thread.sleep(3000)
        ui.tapLine(2)
        ui.waitForIdle()
        ui.button(R.string.back).performClick()
        onLibrary()
        ui.button(R.string.display).performTouchInput { longClick() }
        ui.waitForIdle()
        assertFalse("un appui long sur le logo n'ouvre pas le menu des modes", ui.has(label(R.string.mode_day)))
        val clip = app.read { (it.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString() } ?: ""
        Phone.note("journal copié par un appui long sur le logo :\n$clip")
        assertTrue("le journal commence par la version de l'appli et le téléphone : $clip", clip.startsWith("Singer Prompter ") && clip.lines().first().contains("Android ${Build.VERSION.RELEASE}"))
        assertTrue("le journal raconte la chanson ouverte et le vers touché : $clip", clip.contains("paroles : ") && clip.contains("ligne 3 touchée"))
        if (app.read { it.listener.available }) assertTrue("le journal dit quels services vocaux a le téléphone : $clip", clip.contains("services vocaux : "))
        // ni les paroles ni leur titre : seuls des comptes et des heures
        val inJournal = Lyrics.words(clip).toSet()
        for (w in Lyrics.words(SONG + " " + TITLE).filter { it.length >= 4 }.distinct()) assertFalse("« $w », un mot des paroles, est dans le journal : $clip", w in inJournal)
    }

    @Test fun le_mode_automatique_suit_le_telephone_meme_en_pleine_chanson() {
        if (Build.VERSION.SDK_INT < 29) { Phone.note("modes : avant Android 10 le téléphone n'a pas de réglage sombre, le mode automatique reste en jour"); return }
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        val was = Phone.dark()
        try {
            val app = open()
            ui.text(TITLE).performClick()
            onPlayScreen()
            ui.tapLine(5); ui.waitForIdle()
            val same = app.read { System.identityHashCode(it) }
            val verse = app.read { it.place }
            for (dark in listOf(!was, was)) {
                Phone.setDark(dark)
                try { ui.waitUntil(10_000) { app.read { it.look.dark } == dark } }
                catch (e: ComposeTimeoutException) { Phone.failed("le téléphone est passé en ${if (dark) "sombre" else "clair"} et l'appli ne l'a pas suivi") }
                val p = Look.palette(Mode.AUTO, dark)
                awaitBackground("téléphone passé en ${if (dark) "sombre" else "clair"} pendant une chanson", p, .01f, .5f)
                awaitStatusIcons("téléphone passé en ${if (dark) "sombre" else "clair"}", app, !dark)
                ui.shot("63-telephone-${if (dark) "sombre" else "clair"}-chant")
                // rien n'est interrompu : même écran, même vers, pas de redémarrage de l'appli
                assertEquals("l'appli n'a pas redémarré", same, app.read { System.identityHashCode(it) })
                assertEquals(Screen.PLAY, app.read { it.screen })
                assertEquals("on est resté au même vers", verse, app.read { it.place })
            }
            Phone.note("modes : le mode « comme le téléphone » a suivi le téléphone en pleine chanson, dans les deux sens, sans rien interrompre")
        } finally { Phone.setDark(was) }
    }

    @Test fun un_texte_colle_d_un_seul_bloc_recoit_des_couplets() {
        // pas de ligne vide : l'appli pose les blancs elle-même (et interroge l'IA du téléphone s'il en a une)
        val flat = SONG.lines().filter { it.isNotBlank() }
        val app = open(shareText(flat.joinToString("\n")))
        ui.button(R.string.done).performClick()
        onPlayScreen()
        val song = app.read { it.current!! }
        assertEquals("aucune ligne perdue ni déplacée", flat, song.sections.flatten())
        assertEquals("des couplets de quatre lignes", listOf(4, 4, 4, 4), song.sections.map { it.size })
    }

    // ---------------------------------------------------------------- la bibliothèque

    @Test fun ranger_renommer_chercher_trier_supprimer() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG), Phone.song(2, "Black is the colour", "Black is the colour\nOf my true love's hair"), Phone.song(3, "Zebra crossing blues", "Zebra\nCrossing")))
        var app = open()
        onLibrary()

        // un dossier
        ui.button(R.string.new_folder).performClick()
        ui.await("le champ du nom", NAME_FIELD).performTextInput("Concert")
        ui.onNode(NAME_FIELD).performImeAction()
        ui.text("Concert")
        ui.waitForIdle()
        assertFalse("le dossier nommé, le clavier se referme : aucun champ ne reprend la main", ui.has(NAME_FIELD))

        // appui long sur une chanson : ses actions apparaissent, et le bouton + s'efface pour ne pas les recouvrir
        ui.text("Black is the colour").performTouchInput { longClick() }
        ui.button(R.string.move)
        assertFalse("le bouton + ne recouvre pas les actions", ui.has(label(R.string.add_song)))
        ui.shot("10-appui-long")
        ui.button(R.string.move).performClick()
        ui.button(R.string.cancel)
        ui.shot("11-choisir-un-dossier")
        ui.text("Concert").performClick()
        onLibrary()
        ui.awaitGone("la chanson rangée", hasText("Black is the colour"))
        ui.text("Concert").performClick()
        ui.text("Black is the colour")
        ui.shot("12-dans-le-dossier")
        ui.text("Concert").performClick() // toucher le dossier ouvert : on remonte
        ui.text(TITLE)

        // renommer
        ui.text("Zebra crossing blues").performTouchInput { longClick() }
        ui.button(R.string.rename).performClick()
        ui.await("le champ du nom", NAME_FIELD).performTextReplacement("Zebra blues")
        ui.onNode(NAME_FIELD).performImeAction()
        ui.text("Zebra blues")

        // chercher : on trouve aussi ce qui est rangé dans un dossier
        ui.button(R.string.search).performTextInput("BLACK")
        ui.text("Black is the colour")
        assertFalse(ui.has(hasText(TITLE)))
        ui.shot("13-recherche")
        ui.button(R.string.clear).performClick()
        ui.text(TITLE)

        // trier par nom, puis inverser
        fun y(t: String) = ui.text(t).fetchSemanticsNode().positionInRoot.y
        ui.button(R.string.sort).performClick()
        assertTrue("ordre alphabétique", y(TITLE) < y("Zebra blues"))
        ui.button(R.string.order).performClick()
        assertTrue("ordre inverse", y(TITLE) > y("Zebra blues"))

        // supprimer une chanson, puis le dossier : ce qu'il contenait remonte, rien n'est perdu
        ui.text("Zebra blues").performTouchInput { longClick() }
        ui.button(R.string.delete).performClick()
        ui.awaitGone("la chanson supprimée", hasText("Zebra blues"))
        ui.text("Concert").performTouchInput { longClick() }
        ui.button(R.string.delete).performClick()
        ui.text("Black is the colour")

        // tout est enregistré
        app.close()
        app = open()
        ui.text("Black is the colour"); ui.text(TITLE)
        assertFalse(ui.has(hasText("Zebra blues")) || ui.has(hasText("Concert")))
        assertEquals(2, app.read { it.store.songs.size })
    }

    // ---------------------------------------------------------------- l'écran tourne, l'appli passe en arrière-plan, Android la ferme

    @Test fun tourner_l_ecran_quitter_revenir() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        val app = open()
        ui.text(TITLE).performClick()
        onPlayScreen()
        ui.tapLine(9)
        ui.waitForIdle()
        val place = app.read { it.place }

        Phone.device.setOrientationLeft()
        Thread.sleep(2500)
        onPlayScreen()
        assertEquals(wordsOf(SONG), ui.lines().flatMap { wordsOf(it) })
        assertEquals("même vers après la rotation", place, app.read { it.place })
        // téléphone couché : ni bouton ni parole sous les touches du téléphone ou l'encoche de la caméra
        val (left, _, right, _) = app.read { it.reserved() }
        val width = ui.onRoot().fetchSemanticsNode().size.width
        Phone.note("paysage : écran de $width px, réservé à gauche=$left px, à droite=$right px")
        val onScreen = listOf(R.string.back, R.string.edit_lyrics).map { ui.button(it).fetchSemanticsNode().boundsInRoot } + ui.onAllNodes(LINE)[9].fetchSemanticsNode().boundsInRoot
        for (b in onScreen) assertTrue("rien sous les bords réservés par le téléphone : $b", b.left >= left && b.right <= width - right)
        ui.shot("20-chant-en-paysage")
        Phone.device.setOrientationNatural()
        Thread.sleep(2500)
        onPlayScreen()

        // l'appli passe en arrière-plan puis revient
        app.moveToState(Lifecycle.State.CREATED)
        app.moveToState(Lifecycle.State.RESUMED)
        onPlayScreen()
        assertEquals(place, app.read { it.place })

        // Android ferme l'appli en arrière-plan : au retour, même chanson, même vers
        app.recreate()
        onPlayScreen()
        assertEquals(TITLE, app.read { it.current?.title })
        assertEquals(place, app.read { it.place })
        assertEquals(wordsOf(SONG), ui.lines().flatMap { wordsOf(it) })

        // pareil pendant une correction et pendant une saisie
        ui.button(R.string.edit_lyrics).performClick()
        ui.button(R.string.lyrics).performTextReplacement("Just one line\nAnd another")
        app.recreate()
        assertEquals("Just one line\nAnd another", ui.button(R.string.lyrics).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        ui.button(R.string.cancel).performClick()
        onPlayScreen()
        ui.button(R.string.back).performClick()
        ui.button(R.string.add_song).performClick()
        ui.button(R.string.lyrics).performTextInput("Half a song")
        app.recreate()
        assertEquals("Half a song", ui.button(R.string.lyrics).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    // ---------------------------------------------------------------- partager vers l'appli

    @Test fun partager_un_texte_depuis_une_autre_appli() {
        val app = open(shareText(SONG))
        assertEquals(SONG, ui.button(R.string.lyrics).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        ui.button(R.string.done).performClick()
        onPlayScreen()
        assertEquals(TITLE, app.read { it.current?.title })

        // un deuxième partage arrive alors que l'appli est ouverte sur une chanson
        Phone.ctx.startActivity(shareText("Second song\nSecond line").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ui.await("les paroles partagées", hasText("Second song", substring = true))
        ui.button(R.string.done).performClick()
        onPlayScreen()
        assertEquals("Second song", app.read { it.current?.title })
        assertEquals(2, app.read { it.store.songs.size })
    }

    // ---------------------------------------------------------------- captures d'écran : la lecture d'image du téléphone

    @Test fun lire_des_captures_d_ecran() {
        val shots = listOf(Phone.asset("capture1.png"), Phone.asset("capture2.jpg"))
        val app = open()
        onLibrary()
        app.onActivity { a -> a.inputs.clear(); shots.forEach { a.inputs.add(Input.Img(it)) }; a.pasteText = ""; a.screen = Screen.ADD }
        ui.button(R.string.done)
        Thread.sleep(2500) // les vignettes
        ui.shot("30-captures-choisies")
        val t0 = System.currentTimeMillis()
        ui.button(R.string.done).performClick()
        onPlayScreen(90_000)
        val song = app.read { it.current!! }
        Phone.note("captures lues en ${(System.currentTimeMillis() - t0) / 1000} s : titre=« ${song.title} », artiste=« ${song.artist} », ${song.sections.size} couplets")
        Phone.note(song.sections.joinToString("\n\n") { it.joinToString("\n") })
        ui.shot("31-chanson-lue")
        // ce que la lecture d'image du téléphone voit en haut de chaque capture : onglets en anglais sur la première, en français sur la seconde
        val read = shots.map { runBlocking { Ocr.read(Phone.ctx, it) } }
        read.forEachIndexed { i, s -> Phone.note("capture ${i + 1} : onglets reconnus=${s.tabbed}, lu au-dessus=${s.head}") }

        val got = song.sections.flatten().map { Lyrics.norm(it) }
        val want = SONG.lines().filter { it.isNotBlank() }.map { Lyrics.norm(it) }
        // (à une lettre près : la lecture d'image du téléphone n'est pas parfaite sur ce titre en gras)
        assertTrue("le titre vient du haut de la capture : « ${song.title} »", Lyrics.same("Carry Me Home", song.title))
        assertTrue("l'artiste aussi : « ${song.artist} »", Lyrics.same("The River Band", song.artist))
        // ni l'heure, ni les onglets, ni l'en-tête dans les paroles
        for (junk in listOf("12 13", "12 14", "up next", "related", "lyrics", "a suivre", "paroles", "similaires", "river band"))
            assertFalse("« $junk » ne fait pas partie des paroles : $got", got.any { junk in it })
        assertFalse("le titre seul n'est pas une ligne de paroles : $got", "carry me home" in got)
        // les vers coupés par l'écran sont recollés, les lignes communes aux deux captures ne sont pas doublées
        val found = want.count { it in got }
        assertTrue("$found lignes sur ${want.size} retrouvées telles quelles : $got", found >= want.size - 2)
        assertTrue("${got.size} lignes au lieu de ${want.size} : $got", got.size in want.size - 1..want.size + 1)
        // la rangée d'onglets est reconnue dans les deux langues, et le titre et l'artiste sont lus juste au-dessus
        read.forEachIndexed { i, s ->
            assertTrue("capture ${i + 1} : onglets reconnus", s.tabbed)
            val top = Lyrics.titleArtist(s.head, s.tabbed)
            assertTrue("capture ${i + 1} : titre et artiste au-dessus des onglets : $top", top.size == 2 && Lyrics.same("Carry Me Home", top[0]) && Lyrics.same("The River Band", top[1]))
        }
    }

    // ---------------------------------------------------------------- l'achat

    @Test fun la_langue_des_paroles_est_reconnue() {
        // la même chanson inventée dans douze langues, sur un téléphone réglé en japonais : seules les paroles disent la langue
        val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
        val voices = (assets.list("") ?: emptyArray()).filter { it.startsWith("voix-") && it.endsWith(".txt") }
        val songs = voices.associate { it.removePrefix("voix-").removeSuffix(".txt") to assets.open(it).bufferedReader().use { r -> r.readText() } } + mapOf(
            "nl-NL" to "De zon komt op boven de rivier\nHet licht danst op het water\nIk roei langzaam tegen de stroom in\nEn het dorp wordt langzaam wakker\n\nBreng me vanavond naar huis\nDe rivier kent de weg\nBreng me vanavond naar huis\nDe sterren leiden mijn hand",
            "sv-SE" to "Morgonen kommer över floden\nLjuset dansar i vattnet\nJag ror sakta mot strömmen\nOch byn vaknar sakta i gryningen\n\nTa mig hem i kväll\nFloden vet vägen hem\nTa mig hem i kväll\nStjärnorna leder min hand i natten",
            "pl-PL" to "Poranek wstaje nad rzeką\nI światło tańczy na wodzie\nWiosłuję powoli pod prąd\nA wioska budzi się powoli\n\nZabierz mnie dziś do domu\nRzeka zna drogę do domu\nZabierz mnie dziś do domu\nI gwiazdy poprowadzą moją dłoń",
            "ro-RO" to "Dimineața vine peste râu\nLumina dansează pe apă\nVâslesc încet împotriva curentului\nȘi satul se trezește încet\n\nDu-mă acasă în seara asta\nRâul știe drumul de la munte la mare\nDu-mă acasă în seara asta\nStelele îmi vor ghida mâna",
            "tr-TR" to "Sabah nehrin üstüne geliyor\nIşık suyun üstünde dans ediyor\nAkıntıya karşı yavaşça kürek çekiyorum\nVe köy yavaş yavaş uyanıyor\n\nBu gece beni eve götür\nNehir yolu biliyor\nBu gece beni eve götür\nYıldızlar elime yol gösterecek",
            "id-ID" to "Pagi datang di atas sungai\nCahaya menari di atas air\nAku mendayung pelan melawan arus\nDan desa terbangun pelan pelan\n\nBawa aku pulang malam ini\nSungai tahu jalan pulang\nBawa aku pulang malam ini\nBintang di langit menuntun tanganku")
        val got = songs.mapValues { (_, text) -> runBlocking { Lang.listen(text, listOf("ja-JP")) } }
        assertEquals("douze langues à l'essai", 12, songs.size)
        Phone.note("langue d'écoute choisie pour douze chansons : " + got.entries.joinToString(", ") { (lang, g) -> if (g == lang) lang else "$lang pris pour $g" })
        // l'indonésien et le malais sont si proches que l'un peut passer pour l'autre
        val wrong = got.filter { (lang, g) -> g != lang && !(lang == "id-ID" && g == "ms-MY") }
        assertTrue("langue mal reconnue : $wrong", wrong.isEmpty())
        // des paroles dans une langue du téléphone : on garde celle du téléphone, avec son pays
        assertEquals("pt-PT", runBlocking { Lang.listen(songs.getValue("pt-BR"), listOf("pt-PT", "en-US")) })
        assertEquals("es-MX", runBlocking { Lang.listen(songs.getValue("es-ES"), listOf("en-US", "es-MX")) })
        // ce que le détecteur répond quand il n'a presque rien à lire : c'est ce qui règle la prudence de l'appli
        for (t in listOf("1 2 3 4\n5 6 7 8\n1 2 3 4", "La la la la\nNa na na na\nOh oh oh oh\nLa la la la", "Yeah yeah yeah\nOh oh oh", "Hello")) {
            val found = runBlocking { Lang.candidates(t) }?.sortedByDescending { it.second }?.take(4)?.joinToString(", ") { "${it.first} ${(it.second * 100).toInt()} %" }
            Phone.note("détecteur de langue sur « ${t.replace("\n", " / ")} » : $found ; langue retenue : ${runBlocking { Lang.detect(t, listOf("en-US")) }}")
        }
        // un texte sans lettres n'a pas de langue
        assertEquals(null, runBlocking { Lang.detect("1 2 3 4\n5 6 7 8\n1 2 3 4", listOf("en-US")) })
    }

    @Test fun la_langue_des_anciennes_chansons_est_reverifiee_une_fois() {
        // une chanson italienne que l'ancienne version écoutait en français, et une suite de chiffres dont personne ne
        // peut dire la langue : la première est corrigée, la seconde garde la langue qu'elle avait
        val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
        val italian = assets.open("voix-it-IT.txt").bufferedReader().use { it.readText() }
        Phone.seed(listOf(Phone.song(1, "Italiana", italian, lang = "fr-FR"), Phone.song(2, "Chiffres", "1 2 3 4\n5 6 7 8\n1 2 3 4\n5 6 7 8", lang = "es-ES")))
        val app = open()
        onLibrary()
        val prefs = Phone.ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
        try { ui.waitUntil(20_000) { prefs.getBoolean("langs", false) } } catch (e: ComposeTimeoutException) { Phone.failed("la langue des anciennes chansons n'a pas été revérifiée en 20 s") }
        val langs = app.read { a -> a.store.songs.associate { it.title to it.lang } }
        Phone.note("langue des anciennes chansons après revérification : $langs")
        assertEquals("it-IT", langs["Italiana"])
        assertEquals("es-ES", langs["Chiffres"])
        // c'est enregistré, et la bibliothèque n'a rien perdu d'autre
        val saved = JSONObject(File(Phone.ctx.filesDir, "library.json").readText()).getJSONArray("songs")
        assertEquals(2, saved.length())
        assertEquals("it-IT", saved.getJSONObject(0).getString("lang"))
        assertEquals(wordsOf(italian), app.read { a -> a.store.songs.first { it.title == "Italiana" }.sections.flatten().flatMap { wordsOf(it) } })
    }

    @Test fun apres_l_essai_gratuit_l_ecran_d_achat() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        Phone.ctx.getSharedPreferences("billing", Context.MODE_PRIVATE).edit().putBoolean("onSale", true).putLong("trial", Billing.TRIAL_MS).commit()
        open()
        ui.text(TITLE).performClick()
        ui.button(R.string.close)
        assertFalse("la chanson ne s'ouvre pas", ui.has(label(R.string.edit_lyrics)))
        ui.shot("40-achat")
        // sans Google Play ou sans réseau, toucher le prix ne fait rien de mal
        ui.text("…").performClick()
        Thread.sleep(1500)
        ui.button(R.string.close).performClick()
        onLibrary()
    }

    @Test fun pendant_l_essai_gratuit_rien_n_est_bloque() {
        Phone.seed(listOf(Phone.song(1, TITLE, SONG)))
        Phone.ctx.getSharedPreferences("billing", Context.MODE_PRIVATE).edit().putBoolean("onSale", true).putLong("trial", Billing.TRIAL_MS - 60_000).commit()
        open()
        ui.text(TITLE).performClick()
        onPlayScreen()
    }

    // ---------------------------------------------------------------- bibliothèques d'avant, fichier abîmé

    @Test fun une_bibliotheque_d_une_ancienne_version_est_reprise() {
        // version 2 : pas de couplets, des vers coupés, l'en-tête des captures au milieu des paroles
        File(Phone.ctx.filesDir, "library.json").writeText("""{"songs":[{"id":"s1","title":"Carry Me Home","artist":"The River Band","folder":null,"added":5,"lang":"en-US",
            "sections":[["Morning on the river","Light across the water","I row against the current","and I sing to keep the time","Carry Me Home","The River Band","Oh, carry me home","Carry me home tonight"]]}],
            "folders":[{"id":"f7","name":"Vieux","parent":null}]}""")
        val app = open()
        ui.text("Vieux")
        ui.text("Carry Me Home").performClick()
        onPlayScreen()
        val lines = app.read { it.current!!.sections.flatten() }
        assertEquals(listOf("Morning on the river", "Light across the water", "I row against the current and I sing to keep the time", "Oh, carry me home", "Carry me home tonight"), lines)
    }

    @Test fun un_fichier_abime_n_empeche_pas_l_appli_de_s_ouvrir() {
        File(Phone.ctx.filesDir, "library.json").writeText("{\"songs\":[{\"id\":\"s1\",\"title\":\"Coup")
        open()
        onLibrary()
        assertTrue("le fichier abîmé est mis de côté, pas écrasé", File(Phone.ctx.filesDir, "library.broken.json").exists())
        // et on peut tout de suite ajouter une chanson
        ui.button(R.string.add_song).performClick()
        ui.button(R.string.lyrics).performTextInput("One line\nTwo lines")
        ui.button(R.string.done).performClick()
        onPlayScreen()
    }

    // ---------------------------------------------------------------- très longs textes (un discours, un spectacle entier)

    @Test fun un_tres_long_texte_reste_utilisable() {
        for (n in listOf(300, 1500)) {
            Phone.reset()
            val text = (1..n).joinToString("\n") { i -> (if (i % 4 == 1 && i > 1) "\n" else "") + "Line number $i of a very long evening" }
            val app = open(shareText(text))
            var t0 = System.currentTimeMillis()
            ui.button(R.string.done).performClick()
            onPlayScreen(120_000)
            ui.waitForIdle()
            val opening = System.currentTimeMillis() - t0
            assertEquals(n, app.read { it.current!!.sections.flatten().size })
            t0 = System.currentTimeMillis()
            ui.tapLine(ui.lines().size - 3)
            ui.waitForIdle()
            val jump = System.currentTimeMillis() - t0
            Phone.note("texte de $n lignes : ouvert en $opening ms, saut à la fin en $jump ms")
            if (n == 1500) ui.shot("50-fin-d-un-tres-long-texte")
            assertTrue("ouverture en $opening ms", opening < 60_000)
            app.close()
        }
    }
}
