package app.singprompter

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

val Atkinson = FontFamily(Font(R.font.atkinson_regular, FontWeight.Normal), Font(R.font.atkinson_bold, FontWeight.Bold))

enum class Screen { LIB, ADD, PLAY, MOVE, PAY, EDIT }

/** Ce qu'on touche se couvre d'un voile de la couleur [color] le temps de l'appui (voir Palette.press). */
private class Veil(val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, color)
    override fun equals(other: Any?) = other is Veil && other.color == color
    override fun hashCode() = color.hashCode()

    private class Node(val source: InteractionSource, val color: Color) : Modifier.Node(), DrawModifierNode {
        private var pressed = false
        override fun onAttach() {
            coroutineScope.launch {
                var presses = 0
                source.interactions.collect {
                    when (it) { is PressInteraction.Press -> presses++; is PressInteraction.Release, is PressInteraction.Cancel -> presses-- }
                    if (pressed != presses > 0) { pressed = presses > 0; invalidateDraw() }
                }
            }
        }
        override fun ContentDrawScope.draw() { drawContent(); if (pressed) drawRect(color) }
    }
}

sealed class Input {
    data class Img(val uri: Uri) : Input()
    data class Txt(val text: String) : Input()
}

/** Une ligne de l'écran de chant. [verse] : numéro du vers dans la chanson ; [stanza] : ouvre un couplet ; [rest] : suite d'un vers trop long pour l'écran. */
private data class Shown(val text: String, val verse: Int, val stanza: Boolean, val rest: Boolean)

private fun shown(song: Song, maxChars: Int): List<Shown> {
    var verse = 0
    return song.sections.flatMapIndexed { si, sec ->
        sec.flatMapIndexed { li, v -> val n = verse++; Lyrics.splitLine(v, maxChars).mapIndexed { k, part -> Shown(part, n, si > 0 && li == 0 && k == 0, k > 0) } }
    }
}

/** Au-delà, un texte en cours de saisie n'est pas confié à Android quand l'appli passe en arrière-plan (limite du système). */
private const val SAVED_TEXT_MAX = 50_000

/** Suivi au rythme : la ligne allumée est recalculée à cet intervalle, en millisecondes. */
private const val TICK = 100L
/** Suivi au rythme : un moteur qui ne dit plus rien du son depuis ce temps n'entend plus rien. */
private const val QUIET = 1500L

/** Garde un texte en cours de saisie si Android ferme l'appli en arrière-plan. */
private val TextSaver = Saver<MutableState<String>, String>(save = { it.value.takeIf { t -> t.length <= SAVED_TEXT_MAX } }, restore = { mutableStateOf(it) })

/**
 * Les langues du téléphone dans l'ordre choisi par son propriétaire, sous la forme attendue par la reconnaissance
 * vocale (« fr-FR »). On lit la liste entière : Locale.getDefault() seul peut rendre sa deuxième langue quand l'appli
 * n'est pas traduite dans la première.
 */
private fun phoneLangs(): List<String> = LocaleList.getDefault().let { all ->
    List(all.size()) { all[it] }.mapNotNull {
        try { Locale.Builder().setLanguage(it.language).setRegion(it.country).build().toLanguageTag() } catch (_: Exception) { null }
    }
}.ifEmpty { listOf("en-US") }

class MainActivity : ComponentActivity() {
    lateinit var store: Store
    lateinit var listener: Listener
    lateinit var billing: Billing
    var screen by mutableStateOf(Screen.LIB)
    var current by mutableStateOf<Song?>(null)
    val inputs = mutableStateListOf<Input>()
    var pasteText by mutableStateOf("")
    var here by mutableStateOf<String?>(null)
    var moving by mutableStateOf<String?>(null)
    var mic by mutableStateOf(Listener.State.OFF)
    var heard by mutableStateOf(Heard())
    /** Le chanteur veut l'écoute. Faux après un appui sur pause, jusqu'au prochain appui sur lecture. */
    var wantListen = true
    /** Le vers où en est le chanteur : on y revient après une correction des paroles ou quand l'écran change de taille. */
    var place = 0

    /** Le mode d'affichage choisi dans le menu du logo, et le réglage clair ou sombre du téléphone, que suit le mode automatique. */
    var mode by mutableStateOf(Mode.AUTO)
    private var phoneDark by mutableStateOf(false)
    /** Version d'essai : le réglage d'écoute choisi dans le menu du logo ([Trial]). AUTO : aucun, l'appli choisit. */
    var trial by mutableStateOf(Trial.AUTO)
    /** Version d'essai : le suivi au rythme du chanteur ([Pace]), sixième rond du menu. Il s'ajoute au réglage d'écoute choisi. */
    var paced by mutableStateOf(false)
    // Le son que donne le moteur d'écoute, pour le suivi au rythme : chante-t-on en ce moment ? Tant que le moteur n'a
    // rien dit du son, on le suppose.
    private var loud = Loud()
    private var voice = true
    private var voiceAt = -1L
    /** Les couleurs du mode en cours. Les écrans les relisent d'eux-mêmes quand le mode change. */
    val look get() = Look.palette(mode, phoneDark)
    private val Bg get() = Color(look.bg)
    private val Ink get() = Color(look.ink)
    private val Dim get() = Color(look.dim)
    private val Mute get() = Color(look.mute)
    private val LineC get() = Color(look.line)
    private val CardC get() = Color(look.card)
    private val Acc get() = Color(look.acc)
    private val Fill get() = Color(look.fill)
    private val OnFill get() = Color(look.onFill)
    private val Danger get() = Color(look.danger)

    override fun onCreate(savedInstanceState: Bundle?) {
        mode = Look.mode(getSharedPreferences("ui", MODE_PRIVATE).getString("mode", null))
        trial = Trial.of(getSharedPreferences("ui", MODE_PRIVATE).getInt("trial", 0))
        paced = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("pace", false)
        phoneDark = isDark(resources.configuration)
        dress()
        super.onCreate(savedInstanceState)
        store = Store(this)
        listener = Listener(PhoneEar(this), { heard = it }, { mic = it }, { voice = loud.add(it); voiceAt = SystemClock.elapsedRealtime() })
        billing = Billing(this).also { it.connect() }
        if (savedInstanceState != null) restore(savedInstanceState) else handleShare(intent)
        setContent { App() }
        // Android 8 donne d'office la main au premier champ de l'écran, au lancement et chaque fois qu'un champ se ferme :
        // le clavier s'ouvrait tout seul sur la recherche. On lui offre le fond de la fenêtre à la place.
        if (Build.VERSION.SDK_INT < 28) findViewById<ViewGroup>(android.R.id.content)?.apply { isFocusableInTouchMode = true; descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleShare(intent) }

    private fun isDark(c: Configuration) = c.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    // le téléphone passe en clair ou en sombre pendant que l'appli est ouverte : le mode automatique le suit sans rien interrompre
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); phoneDark = isDark(newConfig) }

    /** L'heure et la batterie du téléphone restent lisibles sur le fond du mode, et la fenêtre prend ce fond (on le voit quand le clavier s'ouvre). */
    private fun dress() {
        val p = look
        val clear = android.graphics.Color.TRANSPARENT
        val bars = if (p.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawable(ColorDrawable(p.bg.toInt()))
    }

    fun choose(m: Mode) { mode = m; getSharedPreferences("ui", MODE_PRIVATE).edit().putString("mode", m.name).apply() }

    /** Version d'essai : choisit un réglage d'écoute ; le toucher de nouveau rend la main à l'appli. */
    fun choose(t: Trial) { trial = if (t == trial) Trial.AUTO else t; getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("trial", trial.number).apply() }

    /** Version d'essai : allume ou éteint le suivi au rythme, quel que soit le réglage d'écoute choisi. */
    fun choosePace() { paced = !paced; getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("pace", paced).apply() }

    /** Entend-on chanter en ce moment ? Un moteur qui ne dit plus rien du son depuis un moment n'entend rien. */
    private fun singing(now: Long) = voiceAt < 0 || (voice && now - voiceAt < QUIET)

    // l'appli quitte l'écran : le son du téléphone revient tout de suite (voir Listener.stop)
    override fun onStop() { super.onStop(); listener.stop(now = true) }

    override fun onStart() {
        super.onStart()
        if (screen == Screen.PLAY && wantListen && hasMic()) listen()
    }

    // Android peut fermer l'appli en arrière-plan : au retour on retrouve l'écran, la chanson, le vers et le texte en cours
    // de saisie (pas les photos choisies : l'autorisation de les lire ne survit pas à la fermeture).
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", screen.name); outState.putString("song", current?.id); outState.putString("here", here)
        outState.putString("paste", pasteText.takeIf { it.length <= SAVED_TEXT_MAX }); outState.putInt("place", place); outState.putBoolean("listen", wantListen)
    }

    private fun restore(b: Bundle) {
        here = b.getString("here")?.takeIf { id -> store.folders.any { it.id == id } }
        pasteText = b.getString("paste") ?: ""
        place = b.getInt("place"); wantListen = b.getBoolean("listen", true)
        val song = b.getString("song")?.let { id -> store.songs.firstOrNull { it.id == id } }
        when (b.getString("screen")) {
            Screen.ADD.name -> screen = Screen.ADD
            Screen.EDIT.name -> if (song != null) { current = song; screen = Screen.EDIT }
            Screen.PLAY.name, Screen.PAY.name -> if (song != null) openSong(song, resume = true)
        }
    }

    private fun listen() { current?.let { loud = Loud(); voice = true; voiceAt = -1L; listener.start(it.lang, trial, it.sections.flatten()) } }

    /** La langue d'écoute des chansons enregistrées par une version d'avant le détecteur de langue : on la revérifie une fois. */
    private suspend fun recheckLanguages() {
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (prefs.getBoolean("langs", false)) return
        val mine = phoneLangs()
        val all = store.songs.toList()
        val langs = HashMap<String, String>()
        // quand le détecteur hésite, la chanson garde la langue qu'elle avait
        for (s in all) Lang.detect(s.sections.flatten().joinToString("\n"), mine)?.let { langs[s.id] = it }
        store.setLangs(langs)
        // s'il n'a répondu pour aucune chanson, c'est lui qui n'a pas marché : on réessaiera au prochain lancement
        if (all.isEmpty() || langs.isNotEmpty()) prefs.edit().putBoolean("langs", true).apply()
    }

    fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun handleShare(i: Intent?) {
        // rouverte depuis les applis récentes, l'appli reçoit de nouveau le partage qui l'avait lancée : on ne le reprend pas
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val got = mutableListOf<Input>()
        fun uri(u: Uri?) { if (u != null) got.add(Input.Img(u)) }
        when (i.action) {
            Intent.ACTION_SEND -> {
                i.getStringExtra(Intent.EXTRA_TEXT)?.let { got.add(Input.Txt(it)) }
                if (i.type?.startsWith("image/") == true) uri(if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val l: List<Uri>? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                l?.forEach { uri(it) }
            }
            else -> return
        }
        if (got.isEmpty()) return
        if (screen != Screen.ADD) { inputs.clear(); pasteText = "" }
        got.forEach { if (it is Input.Txt && pasteText.isBlank()) pasteText = it.text else inputs.add(it) }
        listener.stop()
        screen = Screen.ADD
    }

    /** Une ligne au journal de l'écoute : ce que fait l'écran de chant, avec l'heure. Jamais de paroles. */
    private fun note(what: String) { Log.i("SingerPrompter", what); Journal.note(SystemClock.elapsedRealtime(), what) }

    /**
     * Un appui long sur le logo copie le journal de l'écoute, pour le coller dans un message à qui règle l'appli : le
     * téléphone, ses services vocaux, chaque écoute et ses pannes, chaque changement de ligne avec son heure. Il ne
     * contient ni les paroles ni les mots entendus.
     */
    private fun copyJournal() {
        @Suppress("DEPRECATION")
        val version = try { packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.versionCode})" } } catch (_: Exception) { "?" }
        val head = "Singer Prompter $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), téléphone en ${LocaleList.getDefault().toLanguageTags()}" +
            (if (trial == Trial.AUTO) "" else ", essai n°${trial.number} choisi") + if (paced) ", suivi au rythme" else ""
        try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Singer Prompter", Journal.text(head))) } catch (_: Exception) {}
    }

    /** Affiche une chanson à l'écran de chant, au début ou, avec [resume], au vers où on en était. */
    fun openSong(s: Song, resume: Boolean = false) {
        current = s
        if (billing.locked) { screen = Screen.PAY; return }
        if (!resume) place = 0
        heard = Heard(); screen = Screen.PLAY
    }

    @Composable
    fun App() {
        val ctx = LocalContext.current
        // aucun son dans l'appli : pas même le clic qu'Android joue au toucher quand ce réglage du téléphone est allumé
        val view = LocalView.current
        SideEffect { view.isSoundEffectsEnabled = false }
        LaunchedEffect(Unit) { recheckLanguages() }
        val look = look
        LaunchedEffect(look) { dress() }
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) listen() else Toast.makeText(ctx, "🎤 ✕", Toast.LENGTH_SHORT).show() }
        // un téléphone sans reconnaissance vocale sert de prompteur à la main : on ne lui demande pas le micro pour rien
        val startListening: () -> Unit = { wantListen = true; if (hasMic()) listen() else if (listener.available) perm.launch(Manifest.permission.RECORD_AUDIO) }
        // ouvrir une chanson lance l'écoute ; au retour d'une correction, seulement si le chanteur ne l'avait pas mise en pause
        val play: (Song, Boolean) -> Unit = { s, resume -> openSong(s, resume); if (screen == Screen.PLAY && (wantListen || !resume)) startListening() }
        BackHandler(enabled = screen != Screen.LIB || here != null) {
            when (screen) {
                Screen.PLAY -> { listener.stop(); screen = Screen.LIB }
                Screen.EDIT -> current?.let { play(it, true) }
                Screen.LIB -> here = store.folders.firstOrNull { it.id == here }?.parent
                else -> screen = Screen.LIB
            }
        }
        CompositionLocalProvider(LocalIndication provides remember(look) { Veil(Color(look.press)) }) {
            Box(Modifier.fillMaxSize().background(Bg)) {
                when (screen) {
                    Screen.LIB -> LibraryScreen(onPlay = { play(it, false) })
                    Screen.ADD -> AddScreen(onDone = { play(it, false) })
                    Screen.PLAY -> current?.let { s ->
                        PlayScreen(s, heard, mic,
                            onBack = { listener.stop(); screen = Screen.LIB },
                            onEdit = { listener.stop(); screen = Screen.EDIT },
                            onToggle = { if (mic != Listener.State.OFF) { wantListen = false; listener.stop() } else startListening() },
                            // toucher une ligne relance l'écoute, mais ne redemande pas le micro à qui l'a refusé : le bouton lecture sert à ça
                            onTap = { listener.resetHeard(); if (mic == Listener.State.OFF && hasMic()) startListening() })
                    }
                    Screen.MOVE -> MoveScreen()
                    Screen.EDIT -> current?.let { s -> EditScreen(s) { play(it, true) } }
                    Screen.PAY -> PayScreen { current?.let { play(it, false) } }
                }
            }
        }
    }

    // ---------------------------------------------------------------- bibliothèque
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    fun LibraryScreen(onPlay: (Song) -> Unit) {
        val prefs = remember { getSharedPreferences("ui", MODE_PRIVATE) }
        var sortAlpha by remember { mutableStateOf(prefs.getBoolean("alpha", false)) }
        var asc by remember { mutableStateOf(prefs.getBoolean("asc", false)) }
        var q by remember { mutableStateOf("") }
        var sel by remember { mutableStateOf<String?>(null) }
        var editing by remember { mutableStateOf<String?>(null) }
        var menu by remember { mutableStateOf(false) }
        val coll = remember { Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY } }
        fun <T> order(l: List<T>, name: (T) -> String, date: (T) -> Long): List<T> {
            val s = if (sortAlpha) l.sortedWith { a, b -> coll.compare(name(a), name(b)) } else l.sortedBy(date)
            return if (asc) s else s.reversed()
        }
        val folders = if (q.isNotBlank()) emptyList() else order(store.folders.filter { it.parent == here }, { it.name }, { it.added })
        val songs = order(if (q.isNotBlank()) { val k = Lyrics.norm(q); store.songs.filter { Lyrics.norm(it.title + " " + it.artist).contains(k) } }
            else store.songs.filter { it.folder == here }, { it.title }, { it.added })
        val goUp = { here = store.folders.firstOrNull { it.id == here }?.parent; sel = null }
        val searchLabel = stringResource(R.string.search)
        val addLabel = stringResource(R.string.add_song)
        val clearLabel = stringResource(R.string.clear)
        val displayLabel = stringResource(R.string.display)

        BackHandler(enabled = menu) { menu = false }
        val list = rememberLazyListState()
        // le champ du nouveau dossier s'ouvre en haut de la liste : on l'y amène, même si elle était déroulée plus bas
        LaunchedEffect(editing) { if (editing == "new") list.scrollToItem(0) }
        // la liste s'arrête au-dessus du clavier (le nom qu'on est en train de taper reste visible) et à côté de l'encoche de la caméra
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            // le logo est aussi le bouton du menu des modes d'affichage : un rond discret l'entoure tant que le menu est ouvert
            Row(Modifier.padding(start = 11.dp, top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                // un appui long copie le journal de l'écoute (voir copyJournal)
                Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(onClick = { menu = !menu; sel = null }, onLongClick = { copyJournal() })
                    .semantics { contentDescription = displayLabel }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(if (menu) CardC else Color.Transparent), contentAlignment = Alignment.Center) { Logo(30.dp, label = null) }
                }
                Spacer(Modifier.width(1.dp))
                BasicText("Singer Prompter", style = TextStyle(color = Acc, fontSize = 19.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson, letterSpacing = 0.3.sp))
            }
            AnimatedVisibility(menu) { Column { ModeMenu(); TrialMenu() } }
            Row(Modifier.fillMaxWidth().padding(8.dp, 1.dp, 4.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(CardC).border(1.dp, LineC, RoundedCornerShape(23.dp)).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Ico(Icons.search, Dim, 19.dp)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(q, { q = it; sel = null }, Modifier.weight(1f).semantics { contentDescription = searchLabel }, singleLine = true,
                        textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Atkinson), cursorBrush = SolidColor(Acc),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                    if (q.isNotEmpty()) Box(Modifier.size(28.dp).clip(CircleShape).clickable { q = "" }.semantics { contentDescription = clearLabel }, contentAlignment = Alignment.Center) { Ico(Icons.close, Dim, 16.dp) }
                }
                IconBtn(if (sortAlpha) Icons.az else Icons.clock, stringResource(R.string.sort), Mute, size = 44.dp) { sortAlpha = !sortAlpha; asc = sortAlpha; prefs.edit().putBoolean("alpha", sortAlpha).putBoolean("asc", asc).apply() }
                IconBtn(if (asc) Icons.up else Icons.down, stringResource(R.string.order), Dim, size = 30.dp) { asc = !asc; prefs.edit().putBoolean("asc", asc).apply() }
                IconBtn(Icons.folderPlus, stringResource(R.string.new_folder), Mute, size = 44.dp) { q = ""; editing = if (editing == "new") null else "new"; sel = null }
            }
            // dossier ouvert : le toucher (ou la flèche) remonte d'un niveau
            here?.let { id ->
                Row(Modifier.fillMaxWidth().clickable { goUp() }.padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ico(Icons.back, Mute, 22.dp); Spacer(Modifier.width(6.dp))
                    Ico(Icons.folder, Mute, 24.dp); Spacer(Modifier.width(10.dp))
                    BasicText(store.folders.firstOrNull { it.id == id }?.name ?: "", style = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 120.dp)) {
                    if (editing == "new") item(key = "new") { NameRow("") { n -> if (n.isNotBlank()) store.addFolder(n.trim(), here); editing = null } }
                    items(folders, key = { "f" + it.id }) { f ->
                        if (editing == f.id) NameRow(f.name) { n -> if (n.isNotBlank()) store.renameFolder(f.id, n.trim()); editing = null }
                        else ListRow(selected = sel == f.id, onClick = { if (sel != null) sel = null else { here = f.id; q = "" } }, onLong = { sel = f.id },
                            lead = { Ico(Icons.folder, Mute, 26.dp); Spacer(Modifier.width(14.dp)) }, title = f.name, sub = null) {
                            IconBtn(Icons.pen, stringResource(R.string.rename), Ink, CardC) { editing = f.id; sel = null }
                            IconBtn(Icons.trash, stringResource(R.string.delete), Danger, CardC) { store.deleteFolder(f.id); sel = null }
                        }
                    }
                    items(songs, key = { "s" + it.id }) { s ->
                        if (editing == s.id) NameRow(s.title) { n -> if (n.isNotBlank()) store.renameSong(s.id, n.trim()); editing = null }
                        else ListRow(selected = sel == s.id, onClick = { if (sel != null) sel = null else onPlay(s) }, onLong = { sel = s.id },
                            lead = {}, title = s.title.ifBlank { "…" }, sub = s.artist.ifBlank { null }) {
                            IconBtn(Icons.pen, stringResource(R.string.rename), Ink, CardC) { editing = s.id; sel = null }
                            IconBtn(Icons.folder, stringResource(R.string.move), Ink, CardC) { moving = s.id; sel = null; screen = Screen.MOVE }
                            IconBtn(Icons.trash, stringResource(R.string.delete), Danger, CardC) { store.deleteSong(s.id); sel = null }
                        }
                    }
                }
                if (folders.isEmpty() && songs.isEmpty() && editing == null)
                    Box(Modifier.fillMaxSize().alpha(.25f), contentAlignment = Alignment.Center) { Logo(110.dp, big = true) }
                // le bouton + s'efface quand il gênerait : sur les actions de la ligne choisie, ou quand le clavier ne laisse presque rien
                if (sel == null && maxHeight >= 150.dp) Box(Modifier.align(Alignment.BottomEnd).padding(22.dp).size(66.dp).shadow(12.dp, CircleShape).clip(CircleShape).background(Fill)
                    .clickable { inputs.clear(); pasteText = ""; screen = Screen.ADD }.semantics { contentDescription = addLabel }, contentAlignment = Alignment.Center) {
                    Ico(Icons.plus, OnFill, 32.dp)
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    fun ListRow(selected: Boolean, onClick: () -> Unit, onLong: () -> Unit, lead: @Composable RowScope.() -> Unit, title: String, sub: String?, actions: @Composable RowScope.() -> Unit) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).combinedClickable(onClick = onClick, onLongClick = onLong).padding(start = 22.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                lead()
                Column(Modifier.weight(1f)) {
                    BasicText(title, style = TextStyle(color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sub != null) BasicText(sub, style = TextStyle(color = Dim, fontSize = 15.sp, fontFamily = Atkinson), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (selected) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(LineC))
        }
    }

    @Composable
    fun NameRow(initial: String, done: (String) -> Unit) {
        var v by remember { mutableStateOf(initial) }
        val fr = remember { FocusRequester() }
        var had by remember { mutableStateOf(false) }
        BasicTextField(v, { v = it }, Modifier.fillMaxWidth().padding(16.dp, 14.dp).clip(RoundedCornerShape(10.dp)).background(CardC)
            .border(1.dp, Acc, RoundedCornerShape(10.dp)).padding(12.dp).focusRequester(fr)
            .onFocusChanged { if (it.isFocused) had = true else if (had) { had = false; done(v) } },
            singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 20.sp, fontFamily = Atkinson), cursorBrush = SolidColor(Acc),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { had = false; done(v) }))
        LaunchedEffect(Unit) { fr.requestFocus() }
    }

    @Composable
    fun MoveScreen() {
        val rows = remember {
            val out = mutableListOf<Pair<Folder, Int>>()
            fun walk(p: String?, d: Int) { store.folders.filter { it.parent == p }.sortedBy { it.name.lowercase() }.forEach { out.add(it to d); walk(it.id, d + 1) } }
            walk(null, 0); out
        }
        fun pick(id: String?) { moving?.let { store.moveSong(it, id) }; moving = null; screen = Screen.LIB }
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.padding(8.dp)) { IconBtn(Icons.close, stringResource(R.string.cancel), Ink) { moving = null; screen = Screen.LIB } }
            LazyColumn {
                item { MoveRow(Icons.home, "", 0) { pick(null) } }
                items(rows) { (f, d) -> MoveRow(Icons.folder, f.name, d) { pick(f.id) } }
            }
        }
    }

    @Composable
    fun MoveRow(icon: ImageVector, name: String, depth: Int, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (22 + depth * 26).dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Ico(icon, Mute, 26.dp); Spacer(Modifier.width(12.dp))
            BasicText(name, style = TextStyle(color = Ink, fontSize = 19.sp, fontFamily = Atkinson))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(LineC))
    }

    // ---------------------------------------------------------------- ajout
    @Composable
    fun AddScreen(onDone: (Song) -> Unit) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        val fr = remember { FocusRequester() }
        val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { l -> l.forEach { inputs.add(Input.Img(it)) } }
        val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l ->
            scope.launch {
                for (u in l) {
                    val type = ctx.contentResolver.getType(u) ?: ""
                    if (type.startsWith("image/")) inputs.add(Input.Img(u))
                    else withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } }.getOrNull() }
                        ?.takeIf { it.isNotBlank() }?.let { inputs.add(Input.Txt(it)) }
                }
            }
        }
        fun process() {
            val texts = buildList { if (pasteText.isNotBlank()) add(pasteText); inputs.filterIsInstance<Input.Txt>().forEach { add(it.text) } }
            val imgs = inputs.filterIsInstance<Input.Img>()
            if (texts.isEmpty() && imgs.isEmpty()) { fr.requestFocus(); return }
            busy = true
            scope.launch {
                try {
                    // ce qui est tapé ou collé reste tel quel ; ce qui est lu sur des captures est nettoyé
                    val typed = texts.flatMapIndexed { i, t -> (if (i > 0) listOf("") else emptyList()) + Lyrics.typedLines(t) }
                    val shots = imgs.map { Ocr.read(ctx, it.uri) }
                    // le titre et l'artiste écrits en haut de chaque capture ; celles dont on a reconnu les onglets n'ont plus d'en-tête dans leurs lignes
                    val tops = shots.map { Lyrics.titleArtist(it.head, it.tabbed) }
                    val top = tops.firstOrNull() ?: emptyList()
                    fun lines(title: String = "", artist: String = "") = typed + (if (typed.isNotEmpty() && shots.isNotEmpty()) listOf("") else emptyList()) +
                        Lyrics.fromShots(shots.map { it.lines }, title, artist, shots.indices.map { if (shots[it].tabbed) tops[it] else null })
                    // la chanson est-elle connue ? Sa version officielle donne le titre, l'artiste et les couplets
                    val found = Online.find(lines().filter { it.isNotBlank() }, shots.firstOrNull()?.let { Lyrics.titleHints(it.head, it.tabbed) } ?: emptyList())
                    val all = lines(found?.title ?: "", found?.artist ?: "")
                    val sure = found?.takeIf { it.score >= Online.SURE }
                    val flat = all.filter { it.isNotBlank() }
                    // ni version officielle ni couplets dans le texte : sur les téléphones qui en ont une, l'IA embarquée propose où couper
                    val ai = if (sure == null && Lyrics.blocks(all).size <= 1) Nano.stanzas(flat) else null
                    val secs = withContext(Dispatchers.Default) { ai?.let { Lyrics.cut(flat, it) } ?: Lyrics.layout(all, sure?.plain, typed = shots.isEmpty()) }
                    if (secs.isEmpty()) { Toast.makeText(ctx, "∅", Toast.LENGTH_SHORT).show(); busy = false; return@launch }
                    val now = System.currentTimeMillis()
                    val song = Song("s$now", found?.title?.ifBlank { null } ?: top.getOrNull(0) ?: secs[0][0],
                        found?.artist?.ifBlank { null } ?: top.getOrNull(1) ?: "", secs, here, now, Lang.listen(flat.joinToString("\n"), phoneLangs()))
                    store.addSong(song)
                    inputs.clear(); pasteText = ""
                    onDone(song)
                } catch (e: CancellationException) {
                    throw e // l'écran a été quitté pendant le travail
                } catch (e: Exception) {
                    busy = false
                    Toast.makeText(ctx, e.message ?: "✕", Toast.LENGTH_LONG).show()
                }
            }
        }
        val lyricsLabel = stringResource(R.string.lyrics)
        val removeLabel = stringResource(R.string.remove)
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.close, stringResource(R.string.cancel), Ink) { inputs.clear(); pasteText = ""; screen = Screen.LIB }
                if (busy) Spinner() else IconBtn(Icons.ok, stringResource(R.string.done), OnFill, Fill) { process() }
            }
            BasicTextField(pasteText, { pasteText = it }, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).focusRequester(fr)
                .semantics { contentDescription = lyricsLabel }.alpha(if (busy) .35f else 1f),
                enabled = !busy, textStyle = TextStyle(color = Ink, fontSize = 18.sp, fontFamily = Atkinson, lineHeight = 27.sp, textDirection = TextDirection.Content), cursorBrush = SolidColor(Acc))
            if (inputs.isNotEmpty()) LazyRow(Modifier.padding(start = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(inputs) { i, x ->
                    Box(Modifier.size(80.dp, 104.dp)) {
                        Box(Modifier.align(Alignment.BottomStart).size(72.dp, 96.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, LineC, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            if (x is Input.Img) Thumb(x.uri) else Ico(Icons.file, Dim, 26.dp)
                        }
                        Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(LineC).clickable { if (!busy) inputs.removeAt(i) }.semantics { contentDescription = removeLabel }, contentAlignment = Alignment.Center) { Ico(Icons.close, Ink, 14.dp) }
                    }
                }
            }
            Row(Modifier.padding(16.dp).alpha(if (busy) .35f else 1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBtn(Icons.image, stringResource(R.string.add_photos), Ink, CardC, 60.dp) { if (!busy) photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                IconBtn(Icons.file, stringResource(R.string.add_file), Ink, CardC, 60.dp) { if (!busy) files.launch(arrayOf("text/*", "image/*")) }
            }
        }
        LaunchedEffect(Unit) { if (inputs.isEmpty() && pasteText.isEmpty()) fr.requestFocus() }
    }

    @Composable
    fun Thumb(uri: Uri) {
        val ctx = LocalContext.current
        val bmp by produceState<ImageBitmap?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                    var s = 1; while (o.outWidth / (s * 2) >= 160) s *= 2
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }?.asImageBitmap()
                }.getOrNull()
            }
        }
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }

    // ---------------------------------------------------------------- lecture
    @Composable
    fun PlayScreen(song: Song, heard: Heard, mic: Listener.State, onBack: () -> Unit, onEdit: () -> Unit, onToggle: () -> Unit, onTap: () -> Unit) {
        DisposableEffect(Unit) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        val scroll = rememberScrollState()
        var touch by remember { mutableLongStateOf(0L) }
        // l'essai gratuit se compte en temps d'écoute
        val live = mic != Listener.State.OFF
        LaunchedEffect(live) { while (live) { delay(10_000); billing.addTrial(10_000) } }

        // téléphone couché : ni paroles ni boutons sous les touches du téléphone ou l'encoche de la caméra
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            val density = LocalDensity.current
            val mh = maxHeight
            val mw = maxWidth
            val hPx = with(density) { maxHeight.toPx() }
            val fsDp = (maxWidth * 0.068f).coerceIn(26.dp, 56.dp)
            val fs = with(density) { fsDp.toSp() }
            // autant de lettres que la largeur en laisse passer en grand : chaque vers tient sur une ligne
            val maxChars = ((mw.value * 0.9f) / (fsDp.value * 0.56f)).toInt().coerceIn(14, 40)
            val lines = remember(song, maxChars) { shown(song, maxChars) }
            // on reprend au vers où l'on en était : retour d'une correction, écran qui change de taille
            val start = remember(lines) { lines.indexOfFirst { it.verse >= place }.let { if (it < 0) lines.lastIndex.coerceAtLeast(0) else it } }
            val tracker = remember(lines) { Tracker(lines.map { it.text }, paced).apply { jumpToLine(start) } }
            var cur by remember(lines) { mutableIntStateOf(start) }
            // Au rythme (version d'essai) : la ligne allumée avance à la vitesse du chanteur entre deux mots reconnus.
            // [base] est alors la ligne que donne le suivi, sur laquelle la ligne allumée peut avoir un peu d'avance.
            val pace = remember(lines) { Pace(lines.map { it.text }) }
            var base by remember(lines) { mutableIntStateOf(start) }
            // hauteur de chaque ligne dans la page, connue une fois la page mise en place (à refaire si l'écran change de taille)
            val ys = remember(lines, mw, mh) { IntArray(lines.size) }
            var laid by remember(lines, mw, mh) { mutableStateOf(false) }
            fun target(i: Int) = ((ys.getOrNull(i) ?: 0) - hPx * 0.34f).toInt().coerceAtLeast(0)
            // pour le journal : combien de mots les paroles comptent avant chaque ligne, à comparer aux mots entendus
            val before = remember(lines) { IntArray(lines.size + 1).also { a -> for (i in lines.indices) a[i + 1] = a[i] + Lyrics.words(lines[i].text).size } }
            LaunchedEffect(tracker) { note("paroles : ${lines.size} lignes, ${before[lines.size]} mots, on part de la ${start + 1}" + if (paced) ", suivi au rythme" else "") }
            fun rhythm() = pace.rate?.let { "${Math.round(it * 10) / 10.0} mots/s" } ?: "rythme inconnu"
            LaunchedEffect(heard, tracker) {
                val was = tracker.pos
                val line = tracker.track(heard.words, heard.tail, heard.total, if (paced) pace.expected() else null)
                val words = "après ${before[line ?: 0]} mots, ${heard.total} entendus" + if (heard.tail > 0) ", les ${heard.tail} derniers incertains" else ""
                if (!paced) {
                    if (line != null) { if (line != cur) note("ligne ${line + 1} $words"); cur = line }
                    return@LaunchedEffect
                }
                // un mot reconnu pour de bon : un repère pour le rythme, et la ligne allumée se recale sur lui
                if (tracker.pos != was) pace.mark(SystemClock.elapsedRealtime(), tracker.pos)
                if (line != null) base = line
                val lit = pace.line(base)
                if (lit != cur) {
                    note("ligne ${lit + 1} " + if (line != null && lit == line) "$words, ${rhythm()}" else "au rythme, ${rhythm()}, la ${base + 1} est sûre")
                    cur = lit
                }
            }
            LaunchedEffect(mic, tracker) {
                if (!paced) return@LaunchedEffect
                if (mic == Listener.State.OFF) {
                    // pause : le chanteur reprendra à la ligne qu'il voit allumée, et rien n'avance seul d'ici là
                    pace.reset()
                    if (cur > base) { tracker.jumpToLine(cur); base = cur }
                }
                while (mic == Listener.State.ON) {
                    delay(TICK)
                    val now = SystemClock.elapsedRealtime()
                    pace.tick(now, singing(now))
                    val lit = pace.line(base)
                    if (lit > cur) { note("ligne ${lit + 1} au rythme, ${rhythm()}, la ${base + 1} est sûre"); cur = lit }
                }
            }
            // quand on reprend en cours de chanson, on se pose directement au bon vers ; ensuite la page glisse avec la voix
            LaunchedEffect(laid) { if (laid && cur > 0) scroll.scrollTo(target(cur)) }
            LaunchedEffect(cur) {
                lines.getOrNull(cur)?.let { place = it.verse }
                if (laid) scroll.animateScrollTo(target(cur), tween(260, easing = FastOutSlowInEasing))
            }
            // défilement à la main : la voix reprend à partir de la ligne regardée
            LaunchedEffect(scroll.isScrollInProgress) {
                if (!scroll.isScrollInProgress && laid && System.currentTimeMillis() - touch < 4000) {
                    // à un pixel près : les positions sont arrondies, et sans cette marge on retombait sur la ligne d'avant
                    val y = scroll.value + hPx * 0.34f + 1f
                    var best = 0; for (i in ys.indices) if (ys[i] <= y) best = i
                    tracker.jumpToLine(best); touch = 0
                    // comme pour une ligne touchée, les mots d'avant sont oubliés : ils ramenaient le suivi à l'ancien
                    // endroit, et il fallait cinq mots reconnus au lieu de deux pour que la ligne regardée s'allume.
                    // Pas si l'on est resté sur la ligne allumée : c'est alors la page qui vient de glisser avec la voix.
                    if (best != cur) listener.resetHeard()
                    // au rythme : rien n'avance seul avant le prochain mot reconnu, et la ligne allumée ne bouge pas d'ici là
                    pace.reset(); base = cur
                    note("ligne ${best + 1} choisie en faisant défiler")
                    lines.getOrNull(best)?.let { place = it.verse }
                }
            }
            Column(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); touch = System.currentTimeMillis() } }
                .verticalScroll(scroll).padding(horizontal = mw * 0.05f)) {
                Spacer(Modifier.height(mh * 0.36f))
                lines.forEachIndexed { i, ln ->
                    // blanc franc entre couplets, petit écart entre vers, presque rien dans un vers coupé en deux
                    Spacer(Modifier.height(fsDp * when { i == 0 -> 0f; ln.stanza -> 1.5f; ln.rest -> 0.05f; else -> 0.38f }))
                    val a by animateFloatAsState(when { i == cur -> 1f; i == cur + 1 -> look.next; i < cur -> look.past; else -> look.ahead }, tween(140), label = "a")
                    BasicText(ln.text, Modifier.fillMaxWidth().alpha(a)
                        .onGloballyPositioned { ys[i] = it.positionInParent().y.toInt(); if (i == lines.lastIndex) laid = true }
                        .clickable(interactionSource = null, indication = null) { note("ligne ${i + 1} touchée"); cur = i; base = i; tracker.jumpToLine(i); pace.reset(); onTap() },
                        // l'arabe et l'hébreu s'alignent à droite ; une ligne qui déborde quand même se replie en morceaux égaux
                        style = TextStyle(color = if (i == cur) Color(look.now) else Ink, fontSize = fs, lineHeight = fs * 1.15f, fontWeight = FontWeight.Bold, fontFamily = Atkinson,
                            textDirection = TextDirection.Content, lineBreak = LineBreak.Heading))
                }
                Spacer(Modifier.height(mh * 0.62f))
            }
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Bg, Bg, Bg.copy(alpha = 0f)))).statusBarsPadding().padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconBtn(Icons.back, stringResource(R.string.back), Mute) { onBack() }
                Row {
                    IconBtn(Icons.pen, stringResource(R.string.edit_lyrics), Color(look.pen)) { onEdit() }
                    if (listener.available) MicButton(mic, onToggle)
                }
            }
        }
    }

    /**
     * Lecture / pause, en doré très pâle la nuit (en vieil or le jour) : on le voit sans qu'il attire l'œil. Un démarrage normal ne se voit pas ; si le micro tarde à écouter, l'icône se met à respirer
     * jusqu'à ce qu'il écoute vraiment : on sait alors que le défilement ne suit pas encore.
     */
    @Composable
    fun MicButton(mic: Listener.State, onToggle: () -> Unit) {
        val off = mic == Listener.State.OFF
        var slow by remember { mutableStateOf(false) }
        LaunchedEffect(mic) { slow = false; if (mic == Listener.State.STARTING) { delay(800); slow = true } }
        val alpha = if (!slow) 1f
            else rememberInfiniteTransition(label = "mic").animateFloat(1f, .3f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "pulse").value
        IconBtn(if (off) Icons.play else Icons.pause, stringResource(if (off) R.string.listen else R.string.pause), Color(look.mic), modifier = Modifier.alpha(alpha), onClick = onToggle)
    }

    // ---------------------------------------------------------------- modifier les paroles
    /** Le texte de la chanson, un couplet par paragraphe : on corrige, on coupe ou on recolle, une ligne vide = un nouveau couplet. */
    @Composable
    fun EditScreen(song: Song, onClose: (Song) -> Unit) {
        var v by rememberSaveable(song.id, saver = TextSaver) { mutableStateOf(song.sections.joinToString("\n\n") { it.joinToString("\n") }) }
        val lyricsLabel = stringResource(R.string.lyrics)
        val scope = rememberCoroutineScope()
        var saving by remember { mutableStateOf(false) } // un double appui sur « valider » n'enregistre qu'une fois
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.close, stringResource(R.string.cancel), Ink) { onClose(song) }
                IconBtn(Icons.ok, stringResource(R.string.save), OnFill, Fill) {
                    val secs = Lyrics.fromEdited(v)
                    // tout effacer ne supprime pas la chanson : on la retrouve comme elle était
                    if (secs.isEmpty()) onClose(song) else if (!saving) {
                        saving = true
                        scope.launch {
                            // des paroles réécrites peuvent avoir changé de langue ; si le détecteur hésite, on garde celle d'avant
                            val lang = Lang.detect(secs.flatten().joinToString("\n"), phoneLangs()) ?: song.lang
                            onClose(song.copy(sections = secs, fmt = Song.EDITED, lang = lang).also { store.update(it) })
                        }
                    }
                }
            }
            BasicTextField(v, { v = it }, Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp)
                .semantics { contentDescription = lyricsLabel },
                textStyle = TextStyle(color = Ink, fontSize = 19.sp, fontFamily = Atkinson, lineHeight = 29.sp, textDirection = TextDirection.Content), cursorBrush = SolidColor(Acc))
        }
    }

    // ---------------------------------------------------------------- achat (après les 30 minutes d'essai)
    @Composable
    fun PayScreen(onUnlocked: () -> Unit) {
        // le réseau manquait peut-être au lancement : on redemande le prix et les achats déjà faits
        LaunchedEffect(Unit) { billing.refresh() }
        LaunchedEffect(billing.unlocked) { if (billing.unlocked) onUnlocked() }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            IconBtn(Icons.close, stringResource(R.string.close), Ink, modifier = Modifier.padding(8.dp)) { screen = Screen.LIB }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Logo(120.dp, big = true)
                Spacer(Modifier.height(36.dp))
                Box(Modifier.clip(RoundedCornerShape(33.dp)).background(Fill).clickable { billing.buy(this@MainActivity) }.padding(horizontal = 40.dp, vertical = 18.dp)) {
                    BasicText(billing.price ?: "…", style = TextStyle(color = OnFill, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson))
                }
            }
        }
    }

    // ---------------------------------------------------------------- petits éléments
    /** Le logo, aux couleurs du mode. [label] : ce qu'en dit le lecteur d'écran (rien quand il sert de bouton : le bouton a son propre libellé). */
    @Composable
    fun Logo(size: Dp, big: Boolean = false, label: String? = "Singer Prompter") {
        val p = look
        val v = remember(p, big) { Icons.logo(Color(p.acc), Color(p.logoGrey), if (big) 1.6f else 2.6f) }
        Image(rememberVectorPainter(v), label, Modifier.size(size))
    }

    /**
     * Le menu des modes d'affichage, ouvert par le logo : comme le téléphone, jour, nuit, encre bleue. Sans un mot ;
     * le mode choisi est cerclé de la couleur du mode, et l'écran change aussitôt qu'on en touche un autre.
     */
    @Composable
    fun ModeMenu() {
        Row(Modifier.padding(start = 20.dp, top = 3.dp, bottom = 15.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (m in Mode.entries) {
                val on = m == mode
                val tint = if (on) Acc else Mute
                val label = stringResource(when (m) { Mode.AUTO -> R.string.mode_auto; Mode.DAY -> R.string.mode_day; Mode.NIGHT -> R.string.mode_night; Mode.BLUE -> R.string.mode_blue })
                Box(Modifier.size(50.dp).clip(CircleShape).background(CardC).border(1.5.dp, if (on) Acc else LineC, CircleShape)
                    .clickable { choose(m) }.semantics { contentDescription = label; selected = on }, contentAlignment = Alignment.Center) {
                    when (m) {
                        Mode.AUTO -> Ico(Icons.auto, tint, 28.dp)
                        Mode.DAY -> Ico(Icons.sun, tint, 28.dp)
                        Mode.NIGHT -> Ico(Icons.moon, tint, 28.dp)
                        // la goutte garde la couleur de l'encre bleue, quel que soit le mode en cours
                        Mode.BLUE -> Image(rememberVectorPainter(remember(tint) { Icons.drop(Color(Look.blue.ink), tint) }), null, Modifier.size(28.dp))
                    }
                }
            }
        }
    }

    /**
     * Version d'essai, provisoire : sous les modes, des ronds numérotés pour comparer sur un vrai téléphone. Les cinq
     * premiers sont les réglages d'écoute ([Trial]) : le réglage choisi est cerclé de la couleur du mode ; le toucher de
     * nouveau rend la main à l'appli, et aucun des cinq n'est alors cerclé. Le sixième est à part : il allume ou éteint
     * le suivi au rythme du chanteur ([Pace]), qui s'ajoute au réglage d'écoute choisi.
     */
    @Composable
    fun TrialMenu() {
        @Composable
        fun Round(n: Int, on: Boolean, onClick: () -> Unit) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(CardC).border(1.5.dp, if (on) Acc else LineC, CircleShape)
                .clickable(onClick = onClick).semantics { contentDescription = "essai $n"; selected = on }, contentAlignment = Alignment.Center) {
                BasicText("$n", style = TextStyle(color = if (on) Acc else Mute, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson))
            }
        }
        // six ronds tiennent sur le plus étroit des téléphones (320 points)
        Row(Modifier.padding(start = 20.dp, bottom = 15.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (t in Trial.entries.drop(1)) Round(t.number, t == trial) { choose(t) }
            Round(Trial.entries.size, paced) { choosePace() }
        }
    }

    @Composable
    fun Ico(v: ImageVector, tint: Color, size: Dp = 26.dp) = Image(rememberVectorPainter(v), null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))

    @Composable
    fun IconBtn(v: ImageVector, label: String, tint: Color, bg: Color = Color.Transparent, size: Dp = 48.dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Box(modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Ico(v, tint)
        }
    }

    @Composable
    fun Spinner() {
        val r by rememberInfiniteTransition(label = "s").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "r")
        Canvas(Modifier.size(48.dp).padding(6.dp)) {
            drawCircle(LineC, style = Stroke(4.dp.toPx()))
            drawArc(Acc, r, 90f, false, style = Stroke(4.dp.toPx()))
        }
    }
}
