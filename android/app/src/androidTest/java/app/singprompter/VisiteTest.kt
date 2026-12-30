package app.singprompter

import android.Manifest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Le tour de tous les écrans, photographiés un par un. essais.sh le relance sur d'autres tailles d'écran, avec une
 * grande police et dans une langue qui s'écrit de droite à gauche : c'est ce qui permet de regarder l'appli sur des
 * téléphones qu'on n'a pas.
 */
@RunWith(AndroidJUnit4::class)
class VisiteTest {
    @get:Rule val micro: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    @get:Rule val ui = createEmptyComposeRule()

    private val french = """
        Sous le ciel d'été, j'ai laissé mon cœur à l'ombre des grands chênes
        Où es-tu, toi qui chantais déjà ?
        L'écho répète « reviens, reviens »
        Ça m'est égal, je t'attendrai

        Ô nuit, garde-moi près d'elle
        Jusqu'à ce que l'aube s'éveille
        Et si le vent emporte ma voix
        Qu'il la dépose au bord de ton toit
    """.trimIndent()

    private val world = """
        Калинка, калинка, калинка моя
        В саду ягода малинка, малинка моя

        아리랑 아리랑 아라리요
        아리랑 고개로 넘어간다

        रघुपति राघव राजा राम
        पतित पावन सीता राम

        القمر فوق النهر هذه الليلة
        أغني للبحر أغنية قديمة

        הנה מה טוב ומה נעים
        שבת אחים גם יחד

        さくら さくら 弥生の空は
        見渡すかぎり

        Üsküdar'a gider iken aldı da bir yağmur
        Kâtibimin setresi uzun, eteği çamur
    """.trimIndent()

    /** Ce qui cloche en chemin : on le note et on continue la visite, pour avoir quand même toutes les photos. */
    private val problems = mutableListOf<String>()

    private val longTitle = "Une très longue chanson dont le titre ne tient vraiment pas sur une seule ligne"

    /** Une ligne de la bibliothèque, qu'on fait venir à l'écran si la liste est plus longue que lui. */
    private fun row(t: String): SemanticsNodeInteraction {
        if (!ui.has(hasText(t))) ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(t))
        return ui.text(t)
    }

    private fun onPlayScreen() = ui.await("l'écran de chant", label(R.string.edit_lyrics), 30_000)

    @After fun upright() { Phone.device.setOrientationNatural(); Phone.device.unfreezeRotation() }

    @Test fun tous_les_ecrans() {
        Phone.reset()
        Phone.askedMode?.let { Phone.mode(it) }
        Phone.seed(
            listOf(
                Phone.song(1, TITLE, SONG, "The River Band"),
                Phone.song(2, longTitle, french, "Un artiste au nom interminable et tous ses musiciens", lang = "fr-FR"),
                Phone.song(3, "Chansons du monde", world),
                Phone.song(4, "Калинка", "Калинка, калинка, калинка моя\nВ саду ягода малинка, малинка моя", "Народная песня", folder = "f1", lang = "ru-RU"),
            ),
            listOf(Folder("f1", "Concert du samedi", null), Folder("f2", "Répétitions", null), Folder("f3", "Vieux morceaux", "f2")))
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            // la bibliothèque
            ui.await("la bibliothèque", label(R.string.add_song))
            ui.shot("01-bibliotheque")
            row(TITLE).performTouchInput { longClick() }
            ui.shot("02-appui-long")
            row(TITLE).performClick()
            ui.button(R.string.new_folder).performClick()
            ui.await("le champ du nom", NAME_FIELD).performTextInput("Tournée d'été")
            ui.shot("03-nouveau-dossier")
            val typed = ui.onNode(NAME_FIELD).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text
            ui.onNode(NAME_FIELD).performImeAction()
            ui.waitForIdle()
            var made = false
            app.onActivity { a -> made = a.store.folders.any { it.name == "Tournée d'été" } }
            if (!made) problems.add("le dossier « Tournée d'été » n'a pas été créé (texte dans le champ avant de valider : « $typed »)")
            // tant que le clavier se referme, un petit écran ne montre pas toute la liste : on va jusqu'au dossier
            else row("Tournée d'été")
            row("Concert du samedi").performClick()
            ui.text("Калинка")
            ui.shot("04-dans-un-dossier")
            Phone.back() // le bouton retour du téléphone remonte d'un dossier
            if (!ui.has(hasText("Répétitions"))) Phone.back() // (le premier appui n'a fait que fermer le clavier)
            ui.text("Répétitions")
            ui.button(R.string.search).performTextInput("chanson")
            ui.text(longTitle)
            ui.shot("05-recherche")
            ui.button(R.string.clear).performClick()

            // ajouter une chanson (sur un très petit écran le clavier ne laisse pas de place au bouton + : on le referme d'abord)
            ui.waitForIdle()
            if (!ui.has(label(R.string.add_song))) Phone.back()
            ui.button(R.string.add_song).performClick()
            ui.button(R.string.lyrics).performTextInput(SONG)
            ui.shot("06-ajout-clavier-ouvert")
            ui.button(R.string.cancel).performClick()

            // chanter
            row(TITLE).performClick()
            onPlayScreen()
            ui.shot("07-chant-debut")
            ui.tapLine(6); ui.waitForIdle()
            ui.shot("08-chant-milieu")
            Phone.device.setOrientationLeft()
            Thread.sleep(2500)
            onPlayScreen()
            ui.shot("09-chant-paysage")
            Phone.device.setOrientationNatural()
            Thread.sleep(2500)
            ui.button(R.string.edit_lyrics).performClick()
            ui.button(R.string.save)
            ui.shot("10-correction")
            ui.button(R.string.cancel).performClick()
            onPlayScreen()
            ui.button(R.string.back).performClick()

            // d'autres écritures, de longues lignes
            row("Chansons du monde").performClick()
            onPlayScreen()
            ui.shot("11-ecritures-du-monde-debut")
            ui.tapLine(ui.lines().size * 2 / 3); ui.waitForIdle()
            ui.shot("12-ecritures-du-monde-suite")
            ui.button(R.string.back).performClick()
            row(longTitle).performClick()
            onPlayScreen()
            ui.shot("13-francais-longues-lignes")
            ui.button(R.string.back).performClick()

            // ranger, acheter
            row(TITLE).performTouchInput { longClick() }
            ui.button(R.string.move).performClick()
            ui.button(R.string.cancel)
            if (ui.has(label(R.string.lyrics))) problems.add("toucher « ranger » a ouvert l'écran d'ajout : le bouton + recouvrait les actions de la chanson")
            ui.shot("14-ranger-dans-un-dossier")
            ui.button(R.string.cancel).performClick()
            ui.await("la bibliothèque", label(R.string.add_song))
            app.onActivity { it.screen = Screen.PAY }
            ui.button(R.string.close)
            ui.shot("15-achat")
        }
        problems.forEach { Phone.note("PROBLÈME : $it") }
        assertTrue(problems.joinToString(" ; "), problems.isEmpty())
    }
}
