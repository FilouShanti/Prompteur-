package app.singprompter

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Les essais de ce dossier font tourner la vraie appli sur un téléphone (simulé, dans GitHub Actions) et s'en servent
 * comme quelqu'un : ils touchent les boutons, tapent des paroles, tournent l'écran. Chaque étape est photographiée,
 * pour qu'on puisse regarder l'appli sur des téléphones qu'on n'a pas. Voir android/essais.sh.
 */
object Phone {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    val ctx: Context get() = inst.targetContext
    val device: UiDevice get() = UiDevice.getInstance(inst)

    /** Nom de la variante d'écran en cours (petit, tablette, grande police…), donné par essais.sh. */
    private val variant: String get() = InstrumentationRegistry.getArguments().getString("ecran") ?: "normal"
    private const val DIR = "/data/local/tmp/essais"

    /** Une remarque pour celui qui lira le résultat (retrouvée par essais.sh dans le journal du téléphone). */
    fun note(text: String) { text.lines().forEach { Log.i("ESSAI", "[$variant] $it") } }

    /** Photographie l'écran. */
    fun shot(name: String) {
        calm()
        device.waitForIdle(1000)
        Thread.sleep(400) // le temps qu'un clavier ou une rotation finisse de s'afficher
        snap(name)
    }

    private fun snap(name: String) {
        device.executeShellCommand("mkdir -p $DIR")
        device.executeShellCommand("screencap -p $DIR/$variant-$name.png")
    }

    private var failures = 0

    /** Fait échouer l'essai, après avoir photographié l'écran tel qu'il est : c'est souvent lui qui dit pourquoi. */
    fun failed(why: String): Nothing {
        try { snap("echec-${++failures}") } catch (_: Exception) {}
        throw AssertionError(why)
    }

    /**
     * Un téléphone simulé qui peine affiche « System UI isn't responding » par-dessus l'appli : cette fenêtre d'Android
     * reçoit alors le bouton retour à la place de l'appli et cache la demande du micro. Quand c'est un programme du
     * téléphone qui ne répond pas, on touche « Attendre » et on le note. Quand c'est notre appli, c'est un défaut :
     * l'essai échoue.
     */
    fun calm() {
        repeat(5) {
            val wait = device.findObject(By.res("android:id/aerr_wait")) ?: return
            val title = device.findObject(By.res("android:id/alertTitle"))?.text ?: ""
            if (title.contains(ctx.applicationInfo.loadLabel(ctx.packageManager))) failed("l'appli ne répond plus : « $title »")
            note("le téléphone simulé a affiché « $title » par-dessus l'appli : fenêtre refermée")
            wait.click()
            device.waitForIdle(2000)
            Thread.sleep(1500)
        }
    }

    /** Le bouton retour du téléphone. */
    fun back() { calm(); device.pressBack() }

    /** Remet l'appli à neuf : bibliothèque vide, réglages et essai gratuit remis à zéro. */
    fun reset() {
        calm()
        for (f in listOf("library.json", "library.tmp", "library.broken.json")) File(ctx.filesDir, f).delete()
        // un essai d'avant a pu s'arrêter en pleine écoute : on remet le son que l'appli avait coupé, avant d'effacer ce
        // qu'elle en avait noté. C'est aussi un défaut à regarder : l'appli ne doit jamais laisser le téléphone muet.
        val ear = ctx.getSharedPreferences("ear", Context.MODE_PRIVATE)
        val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        for (s in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION)) if (ear.getBoolean("muted$s", false)) {
            note("son : ATTENTION, un essai d'avant a laissé un son du téléphone coupé (réglage $s) ; remis")
            try { audio.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        }
        for (p in listOf("ui", "billing", "ear")) ctx.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Écrit une bibliothèque telle que l'appli l'enregistre, sans passer par elle. */
    fun seed(songs: List<Song>, folders: List<Folder> = emptyList()) {
        val o = JSONObject()
        o.put("songs", JSONArray().apply {
            songs.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id); put("title", s.title); put("artist", s.artist)
                    put("folder", s.folder ?: JSONObject.NULL); put("added", s.added); put("lang", s.lang); put("fmt", s.fmt)
                    put("sections", JSONArray().apply { s.sections.forEach { sec -> put(JSONArray(sec)) } })
                })
            }
        })
        o.put("folders", JSONArray().apply {
            folders.forEach { f -> put(JSONObject().apply { put("id", f.id); put("name", f.name); put("parent", f.parent ?: JSONObject.NULL) }) }
        })
        File(ctx.filesDir, "library.json").writeText(o.toString())
    }

    fun song(n: Int, title: String, text: String, artist: String = "", folder: String? = null, lang: String = "en-US") =
        Song("s${1000 + n}", title, artist, Lyrics.blocks(text.lines()), folder, 1000L + n, lang)

    /** Une image rangée avec les essais, copiée là où l'appli peut la lire. */
    fun asset(name: String): Uri {
        val f = File(ctx.cacheDir, name)
        inst.context.assets.open(name).use { src -> f.outputStream().use { src.copyTo(it) } }
        return Uri.fromFile(f)
    }

    fun str(id: Int): String = ctx.getString(id)
}

/** Une ligne de paroles à l'écran de chant : du texte qu'on peut toucher. */
val LINE: SemanticsMatcher = hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

/** Le champ où l'on tape un nom de dossier ou de chanson. */
val NAME_FIELD: SemanticsMatcher = hasSetTextAction() and isFocused()

fun label(id: Int): SemanticsMatcher = hasContentDescription(Phone.str(id))

fun ComposeTestRule.has(m: SemanticsMatcher): Boolean = onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

/** Attend qu'un élément soit à l'écran. */
fun ComposeTestRule.await(what: String, m: SemanticsMatcher, ms: Long = 15_000): SemanticsNodeInteraction {
    try { waitUntil(ms) { has(m) } } catch (e: ComposeTimeoutException) { Phone.failed("Toujours pas à l'écran au bout de ${ms / 1000} s : $what") }
    return onAllNodes(m)[0]
}

/** Attend qu'un élément ait quitté l'écran. */
fun ComposeTestRule.awaitGone(what: String, m: SemanticsMatcher, ms: Long = 15_000) {
    try { waitUntil(ms) { !has(m) } } catch (e: ComposeTimeoutException) { Phone.failed("Encore à l'écran au bout de ${ms / 1000} s : $what") }
}

fun ComposeTestRule.button(id: Int): SemanticsNodeInteraction = await(Phone.str(id), label(id))

fun ComposeTestRule.text(t: String): SemanticsNodeInteraction = await("« $t »", hasText(t))

/** Les paroles affichées à l'écran de chant, ligne par ligne. */
fun ComposeTestRule.lines(): List<String> =
    onAllNodes(LINE).fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: "" }

/** Touche une ligne de paroles, où qu'elle soit dans la page. */
fun ComposeTestRule.tapLine(i: Int) { onAllNodes(LINE)[i].performSemanticsAction(SemanticsActions.OnClick) }

fun wordsOf(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Photographie l'écran une fois que l'appli a fini de se redessiner (sans cette attente, la photo montre l'écran d'avant). */
fun ComposeTestRule.shot(name: String) { waitForIdle(); Phone.shot(name) }

/** Ce que le téléphone se réserve sur les bords (barres du système, encoche de la caméra), en pixels : gauche, haut, droite, bas. */
fun MainActivity.reserved(): List<Int> {
    val i = ViewCompat.getRootWindowInsets(window.decorView)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    return if (i == null) listOf(0, 0, 0, 0) else listOf(i.left, i.top, i.right, i.bottom)
}
