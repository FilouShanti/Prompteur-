package app.singprompter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

val Bg = Color(0xFF0B0A09)
val Ink = Color(0xFFF6F1E7)
val Dim = Color(0xFF6D675E)
val LineC = Color(0xFF2A2723)
val Acc = Color(0xFFFFD23F)
val CardC = Color(0xFF1C1A17)
val Mute = Color(0xFF8B847A)
val Atkinson = FontFamily(Font(R.font.atkinson_regular, FontWeight.Normal), Font(R.font.atkinson_bold, FontWeight.Bold))

enum class Screen { LIB, ADD, PLAY, MOVE, PAY, EDIT }

sealed class Input {
    data class Img(val uri: Uri) : Input()
    data class Txt(val text: String) : Input()
}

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
    var live by mutableStateOf(false)
    var heard by mutableStateOf<List<String>>(emptyList())
    var wantListen = true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        store = Store(this)
        listener = Listener(this, { heard = it }, { live = it })
        billing = Billing(this).also { it.connect() }
        lifecycleScope.launch { Nano.warmUp() }
        lifecycleScope.launch { checkOnline() }
        handleShare(intent)
        setContent { App() }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleShare(intent) }

    override fun onStop() { super.onStop(); listener.stop() }

    override fun onStart() {
        super.onStart()
        if (screen == Screen.PLAY && wantListen && hasMic()) listener.start()
    }

    /** Chansons remises en forme hors ligne : on vérifie l'ordre et les couplets dans LRCLIB, une fois, sans rien bloquer. */
    private suspend fun checkOnline() {
        for (s in store.songs.filter { it.fmt == 3 && it.title.isNotBlank() }) {
            val lines = s.sections.flatten()
            val found = Online.find(lines, listOf((s.title + " " + s.artist).trim(), s.title))
            if (!Online.reachable) return
            val secs = if (found != null && found.score >= 0.7) Online.reorder(lines, found.plain).takeIf { r -> r.sumOf { it.size } >= lines.size * 0.6 } else null
            val now = store.songs.firstOrNull { it.id == s.id } ?: continue
            if (now.fmt != 3) continue
            store.update(now.copy(sections = secs ?: now.sections, artist = now.artist.ifBlank { found?.artist ?: "" }, fmt = 4))
            if (current?.id == s.id) current = store.songs.firstOrNull { it.id == s.id }
        }
    }

    fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun handleShare(i: Intent?) {
        if (i == null) return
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
        i.action = null
    }

    fun openSong(s: Song) {
        if (billing.locked) { current = s; screen = Screen.PAY; return }
        current = s; heard = emptyList(); listener.lang = s.lang; screen = Screen.PLAY
    }

    @Composable
    fun App() {
        val ctx = LocalContext.current
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) listener.start() else Toast.makeText(ctx, "🎤 ✕", Toast.LENGTH_SHORT).show() }
        val startListening = { wantListen = true; if (hasMic()) listener.start() else perm.launch(Manifest.permission.RECORD_AUDIO) }
        BackHandler(enabled = screen != Screen.LIB || here != null) {
            when (screen) {
                Screen.PLAY -> { listener.stop(); screen = Screen.LIB }
                Screen.EDIT -> openSong(current ?: return@BackHandler)
                Screen.LIB -> here = store.folders.firstOrNull { it.id == here }?.parent
                else -> screen = Screen.LIB
            }
        }
        Box(Modifier.fillMaxSize().background(Bg)) {
            when (screen) {
                Screen.LIB -> LibraryScreen(onPlay = { openSong(it); startListening() })
                Screen.ADD -> AddScreen(onDone = { openSong(it); startListening() })
                Screen.PLAY -> current?.let { s ->
                    PlayScreen(s, heard, live,
                        onBack = { listener.stop(); screen = Screen.LIB },
                        onEdit = { listener.stop(); screen = Screen.EDIT },
                        onToggle = { if (live) { wantListen = false; listener.stop() } else startListening() },
                        onTap = { listener.resetHeard(); if (!live) startListening() })
                }
                Screen.MOVE -> MoveScreen()
                Screen.EDIT -> current?.let { s -> EditScreen(s) }
                Screen.PAY -> PayScreen { current?.let { openSong(it); if (screen == Screen.PLAY) startListening() } }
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
        val coll = remember { Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY } }
        fun <T> order(l: List<T>, name: (T) -> String, date: (T) -> Long): List<T> {
            val s = if (sortAlpha) l.sortedWith { a, b -> coll.compare(name(a), name(b)) } else l.sortedBy(date)
            return if (asc) s else s.reversed()
        }
        val folders = if (q.isNotBlank()) emptyList() else order(store.folders.filter { it.parent == here }, { it.name }, { it.added })
        val songs = order(if (q.isNotBlank()) { val k = Lyrics.norm(q); store.songs.filter { Lyrics.norm(it.title + " " + it.artist).contains(k) } }
            else store.songs.filter { it.folder == here }, { it.title }, { it.added })
        val goUp = { here = store.folders.firstOrNull { it.id == here }?.parent; sel = null }

        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            // logo
            Row(Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(30.dp)
                Spacer(Modifier.width(6.dp))
                BasicText("Singer Prompter", style = TextStyle(color = Acc, fontSize = 19.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson, letterSpacing = 0.3.sp))
            }
            Row(Modifier.fillMaxWidth().padding(8.dp, 6.dp, 4.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(CardC).border(1.dp, LineC, RoundedCornerShape(23.dp)).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Ico(Icons.search, Dim, 19.dp)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(q, { q = it; sel = null }, Modifier.weight(1f).semantics { contentDescription = "Rechercher" }, singleLine = true,
                        textStyle = TextStyle(color = Ink, fontSize = 17.sp, fontFamily = Atkinson), cursorBrush = SolidColor(Acc),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                    if (q.isNotEmpty()) Box(Modifier.size(28.dp).clip(CircleShape).clickable { q = "" }, contentAlignment = Alignment.Center) { Ico(Icons.close, Dim, 16.dp) }
                }
                IconBtn(if (sortAlpha) Icons.az else Icons.clock, "Trier par nom ou par date", Mute, size = 44.dp) { sortAlpha = !sortAlpha; asc = sortAlpha; prefs.edit().putBoolean("alpha", sortAlpha).putBoolean("asc", asc).apply() }
                IconBtn(if (asc) Icons.up else Icons.down, "Ordre croissant ou décroissant", Dim, size = 30.dp) { asc = !asc; prefs.edit().putBoolean("asc", asc).apply() }
                IconBtn(Icons.folderPlus, "Nouveau dossier", Mute, size = 44.dp) { q = ""; editing = if (editing == "new") null else "new"; sel = null }
            }
            // dossier ouvert : le toucher (ou la flèche) remonte d'un niveau
            here?.let { id ->
                Row(Modifier.fillMaxWidth().clickable { goUp() }.padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ico(Icons.back, Mute, 22.dp); Spacer(Modifier.width(6.dp))
                    Ico(Icons.folder, Mute, 24.dp); Spacer(Modifier.width(10.dp))
                    BasicText(store.folders.firstOrNull { it.id == id }?.name ?: "", style = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                    if (editing == "new") item(key = "new") { NameRow("") { n -> if (n.isNotBlank()) store.addFolder(n.trim(), here); editing = null } }
                    items(folders, key = { "f" + it.id }) { f ->
                        if (editing == f.id) NameRow(f.name) { n -> if (n.isNotBlank()) store.renameFolder(f.id, n.trim()); editing = null }
                        else ListRow(selected = sel == f.id, onClick = { if (sel != null) sel = null else { here = f.id; q = "" } }, onLong = { sel = f.id },
                            lead = { Ico(Icons.folder, Mute, 26.dp); Spacer(Modifier.width(14.dp)) }, title = f.name, sub = null) {
                            IconBtn(Icons.pen, "Renommer", Ink, CardC) { editing = f.id; sel = null }
                            IconBtn(Icons.trash, "Supprimer", Color(0xFFFF6B5B), CardC) { store.deleteFolder(f.id); sel = null }
                        }
                    }
                    items(songs, key = { "s" + it.id }) { s ->
                        if (editing == s.id) NameRow(s.title) { n -> if (n.isNotBlank()) store.renameSong(s.id, n.trim()); editing = null }
                        else ListRow(selected = sel == s.id, onClick = { if (sel != null) sel = null else onPlay(s) }, onLong = { sel = s.id },
                            lead = {}, title = s.title.ifBlank { "…" }, sub = s.artist.ifBlank { null }) {
                            IconBtn(Icons.pen, "Renommer", Ink, CardC) { editing = s.id; sel = null }
                            IconBtn(Icons.folder, "Ranger", Ink, CardC) { moving = s.id; sel = null; screen = Screen.MOVE }
                            IconBtn(Icons.trash, "Supprimer", Color(0xFFFF6B5B), CardC) { store.deleteSong(s.id); sel = null }
                        }
                    }
                }
                if (folders.isEmpty() && songs.isEmpty() && editing == null)
                    Box(Modifier.fillMaxSize().alpha(.25f), contentAlignment = Alignment.Center) { Logo(110.dp, big = true) }
                Box(Modifier.align(Alignment.BottomEnd).padding(22.dp).size(66.dp).shadow(12.dp, CircleShape).clip(CircleShape).background(Acc)
                    .clickable { inputs.clear(); pasteText = ""; screen = Screen.ADD }.semantics { contentDescription = "Ajouter une chanson" }, contentAlignment = Alignment.Center) {
                    Ico(Icons.plus, Color(0xFF111111), 32.dp)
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
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.padding(8.dp)) { IconBtn(Icons.close, "Annuler", Ink) { moving = null; screen = Screen.LIB } }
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
                    var lines = listOf<String>()
                    val hints = mutableListOf<String>()
                    var top = listOf<String>()
                    for ((k, img) in imgs.withIndex()) {
                        val (rawOcr, clean) = Ocr.read(ctx, img.uri)
                        if (k == 0) { hints += Ocr.titleHints(rawOcr); top = Ocr.topLines(rawOcr) }
                        lines = Lyrics.mergeLines(lines, clean)
                    }
                    val raw = (texts + if (lines.isNotEmpty()) listOf(lines.joinToString("\n")) else emptyList()).joinToString("\n\n")
                    val first = Lyrics.tidy(raw.lines(), top.getOrElse(0) { "" }).filter { it.isNotBlank() && !it.startsWith("[") }
                    val found = Online.find(first, hints)
                    val tidy = Lyrics.tidy(raw.lines(), found?.title ?: top.getOrElse(0) { "" }, found?.artist ?: "")
                    val all = tidy.filter { it.isNotBlank() && !it.startsWith("[") }
                    val ai = if (found == null || found.score < 0.7) Nano.structure(all) else null
                    val secs = (if (found != null && found.score >= 0.7) Online.reorder(all, found.plain).takeIf { r -> r.sumOf { it.size } >= all.size * 0.6 } else null)
                        ?: ai?.sections ?: withContext(Dispatchers.Default) { Lyrics.sectionize(tidy) }
                    if (secs.isEmpty()) { Toast.makeText(ctx, "∅", Toast.LENGTH_SHORT).show(); busy = false; return@launch }
                    val now = System.currentTimeMillis()
                    val song = Song("s$now", found?.title?.ifBlank { null } ?: ai?.title?.ifBlank { null } ?: top.getOrNull(0) ?: secs[0][0],
                        found?.artist?.ifBlank { null } ?: ai?.artist?.ifBlank { null } ?: top.getOrNull(1) ?: "", secs, here, now, Lyrics.guessLang(raw),
                        fmt = if (found != null || Online.reachable) 4 else 3)
                    store.addSong(song)
                    inputs.clear(); pasteText = ""
                    onDone(song)
                } catch (e: Exception) {
                    busy = false
                    Toast.makeText(ctx, e.message ?: "✕", Toast.LENGTH_LONG).show()
                }
            }
        }
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.close, "Annuler", Ink) { inputs.clear(); pasteText = ""; screen = Screen.LIB }
                if (busy) Spinner() else IconBtn(Icons.ok, "Valider", Color(0xFF111111), Acc) { process() }
            }
            BasicTextField(pasteText, { pasteText = it }, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).focusRequester(fr)
                .semantics { contentDescription = "Paroles" }.alpha(if (busy) .35f else 1f),
                enabled = !busy, textStyle = TextStyle(color = Ink, fontSize = 18.sp, fontFamily = Atkinson, lineHeight = 27.sp), cursorBrush = SolidColor(Acc))
            if (inputs.isNotEmpty()) LazyRow(Modifier.padding(start = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(inputs) { i, x ->
                    Box(Modifier.size(80.dp, 104.dp)) {
                        Box(Modifier.align(Alignment.BottomStart).size(72.dp, 96.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, LineC, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            if (x is Input.Img) Thumb(x.uri) else Ico(Icons.file, Dim, 26.dp)
                        }
                        Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(LineC).clickable { if (!busy) inputs.removeAt(i) }, contentAlignment = Alignment.Center) { Ico(Icons.close, Ink, 14.dp) }
                    }
                }
            }
            Row(Modifier.padding(16.dp).alpha(if (busy) .35f else 1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBtn(Icons.image, "Ajouter des photos", Ink, CardC, 60.dp) { if (!busy) photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                IconBtn(Icons.file, "Ajouter un fichier", Ink, CardC, 60.dp) { if (!busy) files.launch(arrayOf("text/*", "image/*")) }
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
    fun PlayScreen(song: Song, heard: List<String>, live: Boolean, onBack: () -> Unit, onEdit: () -> Unit, onToggle: () -> Unit, onTap: () -> Unit) {
        val ctx = LocalContext.current
        DisposableEffect(Unit) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        val scroll = rememberScrollState()
        var touch by remember { mutableLongStateOf(0L) }
        LaunchedEffect(live) { while (live) { kotlinx.coroutines.delay(10_000); billing.addTrial(10_000) } }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val mh = maxHeight
            val mw = maxWidth
            val hPx = with(density) { maxHeight.toPx() }
            val fsDp = (maxWidth * 0.068f).coerceIn(26.dp, 56.dp)
            val fs = with(density) { fsDp.toSp() }
            // autant de lettres que la largeur en laisse passer en grand : chaque vers tient sur une ligne
            val maxChars = ((mw.value * 0.9f) / (fsDp.value * 0.56f)).toInt().coerceIn(14, 40)
            // lignes à l'écran : (texte, début de couplet, suite du même vers)
            data class L(val t: String, val sec: Boolean, val cont: Boolean)
            val lines = remember(song, maxChars) {
                song.sections.flatMapIndexed { si, sec -> sec.flatMapIndexed { li, v -> Lyrics.splitLine(v, maxChars).mapIndexed { k, part -> L(part, si > 0 && li == 0 && k == 0, k > 0) } } }
            }
            val tracker = remember(lines) { Tracker(lines.map { it.t }) }
            var cur by remember(lines) { mutableIntStateOf(0) }
            val ys = remember(lines) { IntArray(lines.size) }
            LaunchedEffect(heard, tracker) { tracker.track(heard)?.let { cur = it } }
            LaunchedEffect(cur) { scroll.animateScrollTo((ys[cur] - hPx * 0.34f).toInt().coerceAtLeast(0), androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            // défilement à la main : la voix reprend à partir de la ligne regardée
            LaunchedEffect(scroll.isScrollInProgress) {
                if (!scroll.isScrollInProgress && System.currentTimeMillis() - touch < 4000) {
                    val y = scroll.value + hPx * 0.34f
                    var best = 0; for (i in ys.indices) if (ys[i] <= y) best = i
                    tracker.jumpToLine(best); touch = 0
                }
            }
            Column(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); touch = System.currentTimeMillis() } }
                .verticalScroll(scroll).padding(horizontal = mw * 0.05f)) {
                Spacer(Modifier.height(mh * 0.36f))
                lines.forEachIndexed { i, ln ->
                    val t = ln.t
                    // blanc franc entre couplets, petit écart entre vers, presque rien dans un vers coupé en deux
                    Spacer(Modifier.height(fsDp * when { i == 0 -> 0f; ln.sec -> 1.5f; ln.cont -> 0.05f; else -> 0.38f }))
                    val a by animateFloatAsState(when { i == cur -> 1f; i == cur + 1 -> .6f; i < cur -> .2f; else -> .32f }, androidx.compose.animation.core.tween(140), label = "a")
                    BasicText(t, Modifier.fillMaxWidth().alpha(a).onGloballyPositioned { ys[i] = it.positionInParent().y.toInt() }
                        .clickable(interactionSource = null, indication = null) { cur = i; tracker.jumpToLine(i); onTap() },
                        style = TextStyle(color = if (i == cur) Color.White else Ink, fontSize = fs, lineHeight = fs * 1.15f, fontWeight = FontWeight.Bold, fontFamily = Atkinson))
                }
                Spacer(Modifier.height(mh * 0.62f))
            }
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Bg, Bg, Color.Transparent))).statusBarsPadding().padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconBtn(Icons.back, "Retour", Mute) { onBack() }
                Row {
                    IconBtn(Icons.pen, "Modifier les paroles", Color(0xFF5E5850)) { onEdit() }
                    if (listener.available) IconBtn(if (live) Icons.pause else Icons.play, "Lecture", Color(0xFF5E5850)) { onToggle() }
                }
            }
        }
    }

    // ---------------------------------------------------------------- modifier les paroles
    /** Le texte de la chanson, un couplet par paragraphe : on corrige, on coupe ou on recolle, une ligne vide = un nouveau couplet. */
    @Composable
    fun EditScreen(song: Song) {
        var v by remember(song.id) { mutableStateOf(song.sections.joinToString("\n\n") { it.joinToString("\n") }) }
        fun close() = openSong(store.songs.firstOrNull { it.id == song.id } ?: song)
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.close, "Annuler", Ink) { close() }
                IconBtn(Icons.ok, "Enregistrer", Color(0xFF111111), Acc) {
                    val secs = Lyrics.fromEdited(v)
                    if (secs.isNotEmpty()) store.update(song.copy(sections = secs, fmt = 9))
                    close()
                }
            }
            BasicTextField(v, { v = it }, Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp)
                .semantics { contentDescription = "Paroles" },
                textStyle = TextStyle(color = Ink, fontSize = 19.sp, fontFamily = Atkinson, lineHeight = 29.sp), cursorBrush = SolidColor(Acc))
        }
    }

    // ---------------------------------------------------------------- achat (après les 30 minutes d'essai)
    @Composable
    fun PayScreen(onUnlocked: () -> Unit) {
        LaunchedEffect(billing.unlocked) { if (billing.unlocked) onUnlocked() }
        Box(Modifier.fillMaxSize().systemBarsPadding()) {
            IconBtn(Icons.close, "Fermer", Ink, modifier = Modifier.padding(8.dp)) { screen = Screen.LIB }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Logo(120.dp, big = true)
                Spacer(Modifier.height(36.dp))
                Box(Modifier.clip(RoundedCornerShape(33.dp)).background(Acc).clickable { billing.buy(this@MainActivity) }.padding(horizontal = 40.dp, vertical = 18.dp)) {
                    BasicText(billing.price ?: "…", style = TextStyle(color = Color(0xFF111111), fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = Atkinson))
                }
            }
        }
    }

    // ---------------------------------------------------------------- petits éléments
    @Composable
    fun Logo(size: Dp, big: Boolean = false) = Image(rememberVectorPainter(if (big) Icons.logoBig else Icons.logo), "Singer Prompter", Modifier.size(size))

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
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "s")
        val r by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.LinearEasing)), label = "r")
        androidx.compose.foundation.Canvas(Modifier.size(48.dp).padding(6.dp)) {
            drawCircle(Color(0xFF3A352D), style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
            drawArc(Acc, r, 90f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
        }
    }
}
