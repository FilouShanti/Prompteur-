package app.singprompter

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowInsetsController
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
import java.util.Locale
import java.util.regex.Pattern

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

    /**
     * Remet l'appli à neuf : bibliothèque vide, réglages et essai gratuit remis à zéro.
     *
     * Quand la reconnaissance embarquée du téléphone n'a pas la langue d'une chanson, l'appli demande au téléphone de la
     * télécharger, et Android pose la question à l'écran, par-dessus l'appli, deux fois au plus par langue. Pour que
     * cette fenêtre ne vienne pas se poser au hasard sur les photos, les essais font comme si elle avait déjà été posée
     * deux fois, dans toutes les langues. Avec [ask], l'appli est vraiment neuve et la question sera posée : c'est ce que
     * regardent l'essai de la langue qui manque (ParcoursTest) et celui de la voix (VoixTest).
     */
    fun reset(ask: Boolean = false) {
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
        if (!ask) ear.edit().apply {
            for (l in Locale.getAvailableLocales()) if (l.language.isNotEmpty() && l.country.isNotEmpty()) {
                putString("asked-${l.language}-${l.country}", "${Listener.ASKS}")
                putString("asked-${l.toLanguageTag()}", "${Listener.ASKS}")
            }
        }.commit()
    }

    /** Combien de fois l'appli a demandé au téléphone de télécharger la langue [lang], d'après ce qu'elle en a retenu. */
    fun asked(lang: String): Int = ctx.getSharedPreferences("ear", Context.MODE_PRIVATE).getString("asked-$lang", null)?.toIntOrNull() ?: 0

    // Les boutons de la question qu'Android pose avant de télécharger une langue. Le texte entier doit y correspondre :
    // le titre de la fenêtre, qui contient aussi « Download », n'est donc pas pris pour un bouton.
    private val DOWNLOAD = By.text(Pattern.compile("(?i)download|t[ée]l[ée]charger"))
    private val CANCEL = By.text(Pattern.compile("(?i)cancel|annuler|no,? thanks|not now|non,? merci|plus tard"))

    /** Android demande-t-il, par-dessus l'appli, s'il peut télécharger une langue ? */
    fun asksDownload(): Boolean = try { device.findObject(DOWNLOAD) != null } catch (_: Exception) { false }

    /** Répond à cette question si elle est à l'écran : oui avec [yes], sinon non. Rend le nom du bouton touché, ou nul. */
    fun answerDownload(yes: Boolean): String? {
        val b = try { device.findObject(if (yes) DOWNLOAD else CANCEL) } catch (_: Exception) { null } ?: return null
        // le nom du bouton est lu avant de le toucher : une fois touché, la fenêtre n'existe plus
        val label = try { b.text } catch (_: Exception) { null } ?: ""
        return try { b.click(); device.waitForIdle(1500); label } catch (_: Exception) { null }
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

    /** Le téléphone est-il réglé en sombre ? C'est ce que suit le mode d'affichage « comme le téléphone ». */
    fun dark(): Boolean = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Règle le téléphone en sombre ou en clair (Android 10 et plus). */
    fun setDark(on: Boolean) { device.executeShellCommand("cmd uimode night ${if (on) "yes" else "no"}") }

    /** Choisit le mode d'affichage de l'appli avant de la lancer, comme si on l'avait choisi dans le menu la fois d'avant. */
    fun mode(m: Mode) { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putString("mode", m.name).commit() }

    /**
     * Impose à l'appli une façon d'écouter, pour une mesure (banc de chansons chantées) ; à faire avant de l'ouvrir.
     * Personne ne peut le faire depuis l'appli : elle choisit seule.
     */
    fun trial(t: Trial) { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putInt("trial", t.number).commit() }

    /** Éteint ou rallume le suivi au rythme, allumé d'office, pour une mesure ; à faire avant d'ouvrir l'appli. */
    fun pace(on: Boolean) { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("pace", on).commit() }

    /** Le mode d'affichage demandé par essais.sh pour cette visite (« -e mode BLUE »), s'il y en a un. */
    val askedMode: Mode? get() = InstrumentationRegistry.getArguments().getString("mode")?.let { Look.mode(it) }

    /** La couleur d'un point de l'écran tel qu'on le voit, en 0xRRGGBB. [x] et [y] : de 0 à 1, en proportion de l'écran. */
    fun pixel(x: Float, y: Float): Int {
        val shot = inst.uiAutomation.takeScreenshot() ?: failed("le téléphone n'a pas pu photographier l'écran")
        val b = if (shot.config == Bitmap.Config.HARDWARE) shot.copy(Bitmap.Config.ARGB_8888, false) else shot
        return b.getPixel((b.width * x).toInt().coerceIn(0, b.width - 1), (b.height * y).toInt().coerceIn(0, b.height - 1)) and 0xFFFFFF
    }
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

/** L'heure et la batterie du téléphone sont-elles dessinées en sombre ? C'est ce qu'il faut sur un fond clair. */
@Suppress("DEPRECATION")
fun MainActivity.darkStatusIcons(): Boolean {
    // Android 11 répond « non » à la question posée à la façon moderne, alors que la barre est bien dessinée en sombre (vu sur les photos) :
    // on lit donc aussi l'ancien réglage, que la bibliothèque d'Android tient à jour en même temps que le nouveau.
    val old = window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
    return if (Build.VERSION.SDK_INT >= 30) old || (window.insetsController?.systemBarsAppearance ?: 0) and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0 else old
}

/** Ce que le téléphone se réserve sur les bords (barres du système, encoche de la caméra), en pixels : gauche, haut, droite, bas. */
fun MainActivity.reserved(): List<Int> {
    val i = ViewCompat.getRootWindowInsets(window.decorView)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    return if (i == null) listOf(0, 0, 0, 0) else listOf(i.left, i.top, i.right, i.bottom)
}
