package es.jolunepa.studio

import android.content.Intent

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class Screen {
    data object Welcome : Screen()
    data object Home : Screen()
    data class Editor(val uri: Uri, val template: Template?) : Screen()
    data object Firmas : Screen()
    data class Batch(val uris: List<Uri>, val template: Template) : Screen()
    data class VideoEditor(
        val uris: List<Uri>,
        val template: Template?,
        val projectId: String? = null,
        val prebuilt: Pair<VideoProject, List<Layer>>? = null,
        val music: Uri? = null,
    ) : Screen()
    data class Reel(val music: Uri? = null) : Screen()
    data class AudioLink(val url: String? = null) : Screen()
    data class Carousel(val uri: Uri) : Screen()
    data class VideoBatch(val uris: List<Uri>, val template: Template) : Screen()
    data object About : Screen()
}

/** Enlace recibido desde «Compartir» en YouTube, TikTok, etc. */
object SharedLink { val url = androidx.compose.runtime.mutableStateOf<String?>(null) }

class MainActivity : ComponentActivity() {
    private fun readShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            LinkAudio.extractUrl(i.getStringExtra(Intent.EXTRA_TEXT))?.let { SharedLink.url.value = it }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readShare(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { JlTheme { App() } }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf(if (Store.userName(ctx).isBlank()) Screen.Welcome else Screen.Home) }
    var release by remember { mutableStateOf<Updater.Release?>(null) }

    LaunchedEffect(Unit) {
        release = withContext(Dispatchers.IO) { Updater.check() }
    }
    val shared = SharedLink.url.value
    var toldShared by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shared, screen) {
        if (shared == null) return@LaunchedEffect
        when (screen) {
            Screen.Home, is Screen.AudioLink -> {
                screen = Screen.AudioLink(shared)
                SharedLink.url.value = null
            }
            // Si estás editando o guardando, no se interrumpe: el enlace se abre al volver al inicio.
            else -> if (toldShared != shared) {
                toldShared = shared
                android.widget.Toast.makeText(ctx, "Enlace recibido: se abrirá cuando vuelvas al inicio", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg).safeDrawingPadding()) {
        when (val s = screen) {
            Screen.Welcome -> WelcomeScreen { screen = Screen.Home }
            Screen.Home -> {
                var askExit by remember { mutableStateOf(false) }
                BackHandler { askExit = true }
                if (askExit) {
                    ConfirmDialog("¿Seguro que quieres salir de jolunepa Studio?", "Salir", onDismiss = { askExit = false }) {
                        askExit = false
                        // Cierra la app por completo: la quita de «recientes» y termina el proceso.
                        (ctx as? android.app.Activity)?.finishAndRemoveTask()
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            android.os.Process.killProcess(android.os.Process.myPid())
                        }, 300)
                    }
                }
                HomeScreen(
                onOpen = { uri, t -> screen = Screen.Editor(uri, t) },
                onBatch = { uris, t -> screen = Screen.Batch(uris, t) },
                onVideo = { uris, t -> screen = Screen.VideoEditor(uris, t) },
                onVideoBatch = { uris, t -> screen = Screen.VideoBatch(uris, t) },
                onFirmas = { screen = Screen.Firmas },
                onAbout = { screen = Screen.About },
                onProject = { id -> screen = Screen.VideoEditor(emptyList(), null, projectId = id) },
                onReel = { screen = Screen.Reel() },
                onAudioLink = { screen = Screen.AudioLink() },
                onCarousel = { uri -> screen = Screen.Carousel(uri) },
            )
            }
            is Screen.Editor -> EditorScreen(s.uri, s.template) { screen = Screen.Home }
            Screen.Firmas -> {
                BackHandler { screen = Screen.Home }
                FirmasScreen(onBack = { screen = Screen.Home })
            }
            is Screen.Batch -> {
                BatchScreen(s.uris, s.template) { screen = Screen.Home }
            }
            is Screen.VideoEditor -> VideoEditorScreen(
                s.uris, s.template, projectId = s.projectId, prebuilt = s.prebuilt, musicUri = s.music,
                onEditPhoto = { uri -> screen = Screen.Editor(uri, null) },
            ) { screen = Screen.Home }
            is Screen.AudioLink -> AudioLinkScreen(
                initialUrl = s.url,
                onBack = { screen = Screen.Home },
                onUseInVideo = { uris, m -> screen = Screen.VideoEditor(uris, null, music = m) },
                onReel = { m -> screen = Screen.Reel(m) },
                onEditVideo = { v -> screen = Screen.VideoEditor(listOf(v), null) },
            )
            is Screen.Reel -> ReelScreen(initialMusic = s.music, onBack = { screen = Screen.Home }) { p, layers ->
                screen = Screen.VideoEditor(emptyList(), null, prebuilt = p to layers)
            }
            is Screen.Carousel -> CarouselScreen(s.uri) { screen = Screen.Home }
            is Screen.VideoBatch -> VideoBatchScreen(s.uris, s.template) { screen = Screen.Home }
            Screen.About -> {
                BackHandler { screen = Screen.Home }
                AboutScreen(
                    onBack = { screen = Screen.Home },
                    onUpdateFound = { release = it },
                )
            }
        }
        release?.let { rel -> UpdateDialog(rel) { release = null } }
    }
}

// ---------------- Bienvenida ----------------

@Composable
fun WelcomeScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(24.dp).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Image(painterResource(R.drawable.logo), null, Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)))
        Spacer(Modifier.height(20.dp))
        Text("Bienvenido a\njolunepa Studio", color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        SubTitle("¿Cómo te llamas?")
        Spacer(Modifier.height(8.dp))
        InputField(name, "Tu nombre") { name = it; error = false }
        if (error) Text("Escribe tu nombre para empezar", color = C.Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(6.dp))
        Text("Solo se guarda en tu móvil", color = C.Sub, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        AmberButton("Empezar", modifier = Modifier.fillMaxWidth()) {
            if (name.isBlank()) error = true else {
                Store.setUserName(ctx, name)
                onDone()
            }
        }
    }
}

@Composable
fun InputField(value: String, placeholder: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card)
            .border(1.5.dp, C.Amber, RoundedCornerShape(12.dp)).padding(14.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, color = C.Sub, fontSize = 15.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = singleLine,
            textStyle = TextStyle(color = C.Text, fontSize = 15.sp),
            cursorBrush = SolidColor(C.Amber),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------- Inicio ----------------

@Composable
fun HomeScreen(
    onOpen: (Uri, Template?) -> Unit,
    onBatch: (List<Uri>, Template) -> Unit,
    onFirmas: () -> Unit,
    onAbout: () -> Unit,
    onVideo: (List<Uri>, Template?) -> Unit,
    onVideoBatch: (List<Uri>, Template) -> Unit,
    onProject: (String) -> Unit,
    onReel: () -> Unit,
    onCarousel: (Uri) -> Unit,
    onAudioLink: () -> Unit,
) {
    val ctxP = LocalContext.current
    var projects by remember { mutableStateOf(Projects.list(ctxP)) }
    var renamingProject by remember { mutableStateOf<SavedProject?>(null) }
    var deletingProject by remember { mutableStateOf<SavedProject?>(null) }
    var thumbStyle by remember { mutableStateOf(false) }
    var pendingThumb by remember { mutableStateOf(-1) }
    val ctx = LocalContext.current
    var templates by remember { mutableStateOf(Store.templates(ctx)) }
    var videoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var videoBatchUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var templateChoice by remember { mutableStateOf<Template?>(null) }
    var pendingVideoTemplate by remember { mutableStateOf<Template?>(null) }
    val pickVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        val t = pendingVideoTemplate
        pendingVideoTemplate = null
        when {
            uris.isEmpty() -> {}
            t != null && uris.size > 1 -> onVideoBatch(uris, t)
            t != null -> onVideo(uris, t)
            uris.size == 1 -> onVideo(uris, null)
            else -> videoUris = uris
        }
    }
    var pendingTemplate by remember { mutableStateOf<Template?>(null) }
    var batchUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var renaming by remember { mutableStateOf<Template?>(null) }
    var deleting by remember { mutableStateOf<Template?>(null) }

    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onOpen(uri, pendingTemplate)
        pendingTemplate = null
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        if (uris.isNotEmpty()) {
            if (templates.isEmpty()) {
                Toast.makeText(ctx, "Primero crea una plantilla: abre una foto, pon tu firma y guárdala como plantilla", Toast.LENGTH_LONG).show()
            } else batchUris = uris
        }
    }
    fun pickImage() = pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val pickCarousel = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onCarousel(uri)
    }
    val pickThumb = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val style = pendingThumb
        pendingThumb = -1
        if (uri != null && style >= 0) onOpen(uri, thumbnailTemplate(style))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hola, ${Store.userName(ctx)}", color = C.Sub, fontSize = 13.sp)
                Text("jolunepa Studio", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(C.Card).clickable(onClick = onAbout),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Info, "Acerca de", tint = C.AmberLight) }
        }
        Spacer(Modifier.height(16.dp))
        Image(
            painterResource(R.drawable.logo), null,
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp)).background(C.Card).padding(12.dp),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("Foto", Icons.Outlined.Photo, Modifier.weight(1f)) { pendingTemplate = null; pickImage() }
            Tile("Varias", Icons.Outlined.PhotoLibrary, Modifier.weight(1f)) {
                pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Tile("Vídeo", Icons.Outlined.Movie, Modifier.weight(1f)) {
                pendingVideoTemplate = null
                pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("Reel automático", Icons.Outlined.AutoAwesome, Modifier.weight(1f), onClick = onReel)
            Tile("Carrusel", Icons.Outlined.ViewCarousel, Modifier.weight(1f)) {
                pickCarousel.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Tile("Miniatura YouTube", Icons.Outlined.SmartDisplay, Modifier.weight(1f)) { thumbStyle = true }
            Tile("Descargar de enlace", Icons.Outlined.Download, Modifier.weight(1f), onClick = onAudioLink)
        }
        if (projects.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            SubTitle("Mis proyectos de vídeo")
            Spacer(Modifier.height(6.dp))
            projects.take(12).forEach { sp ->
                ProjectCard(sp, onClick = { onProject(sp.id) }, onRename = { renamingProject = sp }, onDelete = { deletingProject = sp })
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        SubTitle("Mis firmas")
        Spacer(Modifier.height(6.dp))
        val nFirmas = Store.firmas(ctx).size
        HomeCard(Icons.Outlined.Draw, "Mis firmas", if (nFirmas == 0) "Añade tu firma en PNG" else "$nFirmas guardada${if (nFirmas == 1) "" else "s"}", onClick = onFirmas)
        Spacer(Modifier.height(18.dp))
        SubTitle("Mis plantillas")
        Spacer(Modifier.height(6.dp))
        if (templates.isEmpty()) {
            Text(
                "Abre una foto, coloca tu firma y textos, y al guardar marca «Guardar como plantilla». Así podrás firmar cualquier foto, o muchas a la vez, con un toque.",
                color = C.Soft, fontSize = 13.sp, lineHeight = 19.sp,
            )
        }
        templates.forEach { t ->
            HomeCard(
                Icons.Outlined.Edit, t.name, "${t.layers.size} capa${if (t.layers.size == 1) "" else "s"} · ${t.aspect.label}",
                onClick = { templateChoice = t },
                trailing = {
                    Row {
                        Icon(Icons.Outlined.Edit, "Renombrar", tint = C.Soft, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { renaming = t }.padding(8.dp))
                        Icon(Icons.Outlined.Delete, "Borrar", tint = C.Soft, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { deleting = t }.padding(8.dp))
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        AmberButton("Nueva plantilla", Icons.Outlined.Add, Modifier.fillMaxWidth()) { pendingTemplate = null; pickImage() }
        Spacer(Modifier.height(24.dp))
    }

    if (thumbStyle) {
        ChooseDialog(
            title = "Estilo de la miniatura (1280 × 720)",
            options = listOf("Título grande abajo", "Título en banda ámbar", "Título grande a la izquierda"),
            onDismiss = { thumbStyle = false },
        ) { i ->
            thumbStyle = false
            pendingThumb = i
            pickThumb.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    renamingProject?.let { sp ->
        TextDialog("Nombre del proyecto", sp.name, onDismiss = { renamingProject = null }) { n ->
            Projects.rename(ctx, sp, n); projects = Projects.list(ctx); renamingProject = null
        }
    }
    deletingProject?.let { sp ->
        ConfirmDialog("¿Borrar el proyecto «${sp.name}»? Tus vídeos y fotos originales no se borran.", "Borrar", onDismiss = { deletingProject = null }) {
            Projects.delete(ctx, sp); projects = Projects.list(ctx); deletingProject = null
        }
    }
    templateChoice?.let { t ->
        ChooseDialog(
            title = "¿Dónde pongo «${t.name}»?",
            options = listOf("En una foto", "En vídeos (uno o varios)"),
            onDismiss = { templateChoice = null },
        ) { i ->
            templateChoice = null
            if (i == 0) { pendingTemplate = t; pickImage() } else {
                pendingVideoTemplate = t
                pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
        }
    }
    if (videoUris.isNotEmpty()) {
        ChooseDialog(
            title = "Has elegido ${videoUris.size} archivos",
            options = listOf("Unirlos en un solo vídeo") + if (templates.isNotEmpty()) listOf("Firmar cada uno por separado con una plantilla") else emptyList(),
            onDismiss = { videoUris = emptyList() },
        ) { i ->
            val u = videoUris
            videoUris = emptyList()
            if (i == 0) onVideo(u, null) else videoBatchUris = u
        }
    }
    if (videoBatchUris.isNotEmpty()) {
        ChooseDialog(
            title = "¿Qué plantilla pongo en los ${videoBatchUris.size} vídeos?",
            options = templates.map { it.name },
            onDismiss = { videoBatchUris = emptyList() },
        ) { i ->
            val u = videoBatchUris
            videoBatchUris = emptyList()
            onVideoBatch(u, templates[i])
        }
    }
    if (batchUris.isNotEmpty()) {
        ChooseDialog(
            title = "¿Qué plantilla pongo en las ${batchUris.size} fotos?",
            options = templates.map { it.name },
            onDismiss = { batchUris = emptyList() },
        ) { i ->
            val uris = batchUris
            batchUris = emptyList()
            onBatch(uris, templates[i])
        }
    }
    renaming?.let { t ->
        TextDialog("Nombre de la plantilla", t.name, onDismiss = { renaming = null }) { n ->
            Store.renameTemplate(ctx, t, n); templates = Store.templates(ctx); renaming = null
        }
    }
    deleting?.let { t ->
        ConfirmDialog("¿Borrar la plantilla «${t.name}»?", "Borrar", onDismiss = { deleting = null }) {
            Store.deleteTemplate(ctx, t); templates = Store.templates(ctx); deleting = null
        }
    }
}

@Composable
fun HomeCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Card).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(C.Card2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.AmberLight, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp)
            Text(sub, color = C.Sub, fontSize = 12.sp)
        }
        if (trailing != null) trailing() else Icon(Icons.Outlined.ChevronRight, null, tint = C.Soft)
    }
}

@Composable
fun ProjectCard(sp: SavedProject, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val thumb = remember(sp.id, sp.updated) {
        sp.thumbFile(ctx).takeIf { it.exists() }?.let { Imaging.decodeFile(it.absolutePath, 240)?.asImageBitmap() }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Card).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 64.dp, height = 48.dp).clip(RoundedCornerShape(8.dp)).background(C.Card2)) {
            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(sp.name, color = C.Text, fontSize = 15.sp, maxLines = 1)
            val dur = fmtSec(sp.project.totalUs)
            val ago = android.text.format.DateUtils.getRelativeTimeSpanString(sp.updated).toString()
            Text("$dur · ${sp.project.preset.label} · $ago", color = C.Sub, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Icons.Outlined.Edit, "Renombrar", tint = C.Soft, modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onRename).padding(8.dp))
        Icon(Icons.Outlined.Delete, "Borrar", tint = C.Soft, modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onDelete).padding(8.dp))
    }
}

// ---------------- Diálogos comunes ----------------

@Composable
fun DialogBox(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card).padding(18.dp),
        ) { content() }
    }
}

@Composable
fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    DialogBox(onDismiss) {
        Text(text, color = C.Text, fontSize = 16.sp)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Cancelar", modifier = Modifier.weight(1f), bg = C.Card2, onClick = onDismiss)
            AmberButton(confirm, modifier = Modifier.weight(1f), onClick = onConfirm)
        }
    }
}

@Composable
fun TextDialog(title: String, initial: String, multiline: Boolean = false, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    DialogBox(onDismiss) {
        Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        InputField(v, "Escribe aquí", singleLine = !multiline) { v = it }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Cancelar", modifier = Modifier.weight(1f), bg = C.Card2, onClick = onDismiss)
            AmberButton("Aceptar", modifier = Modifier.weight(1f)) { if (v.isNotBlank()) onOk(v) }
        }
    }
}

@Composable
fun ChooseDialog(title: String, options: List<String>, onDismiss: () -> Unit, onChoose: (Int) -> Unit) {
    DialogBox(onDismiss) {
        Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            options.forEachIndexed { i, o ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card2).clickable { onChoose(i) }.padding(14.dp),
                ) { Text(o, color = C.Text, fontSize = 15.sp) }
                Spacer(Modifier.height(8.dp))
            }
        }
        SoftButton("Cancelar", modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

@Composable
fun BusyDialog(text: String, progress: Float? = null) {
    Dialog(onDismissRequest = {}) {
        Column(
            Modifier.clip(RoundedCornerShape(20.dp)).background(C.Card).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (progress == null) CircularProgressIndicator(color = C.Amber)
            else LinearProgressIndicator(progress = { progress }, color = C.Amber, trackColor = C.Card2, modifier = Modifier.width(220.dp))
            Spacer(Modifier.height(14.dp))
            Text(text, color = C.Text, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
    }
}

// ---------------- Actualizaciones ----------------

@Composable
fun UpdateDialog(rel: Updater.Release, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var needPermission by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun start() {
        if (!Updater.canInstall(ctx)) { needPermission = true; return }
        progress = 0f
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { Updater.download(ctx, rel) { p -> progress = p } }
                Updater.install(ctx, apk)
                onClose()
            } catch (e: Exception) {
                progress = null
                error = "No se ha podido descargar. Comprueba la conexión e inténtalo de nuevo."
            }
        }
    }

    Dialog(onDismissRequest = { if (progress == null) onClose() }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(C.Amber), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.SystemUpdate, null, tint = C.OnAmber)
            }
            Spacer(Modifier.height(10.dp))
            Text("Nueva versión disponible", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            val mb = if (rel.size > 0) " · ${rel.size / 1_000_000} MB" else ""
            Text("v${rel.version} · tienes la v${BuildConfig.VERSION_NAME}$mb", color = C.Sub, fontSize = 12.sp)
            if (rel.notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)).background(C.Bg)
                        .verticalScroll(rememberScrollState()).padding(12.dp),
                ) {
                    Text("Novedades", color = C.AmberLight, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(rel.notes, color = C.Soft, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            when {
                progress != null -> {
                    LinearProgressIndicator(progress = { progress ?: 0f }, color = C.Amber, trackColor = C.Card2, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("Descargando… ${((progress ?: 0f) * 100).toInt()} %", color = C.Soft, fontSize = 13.sp)
                }
                needPermission -> {
                    Text(
                        "Para actualizar, Android necesita que permitas a jl Studio instalar apps. Actívalo en la pantalla que se abre y vuelve aquí.",
                        color = C.Soft, fontSize = 13.sp, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SoftButton("Abrir ajustes", modifier = Modifier.weight(1f), bg = C.Card2) { Updater.openInstallPermission(ctx) }
                        AmberButton("Ya está", modifier = Modifier.weight(1f)) { needPermission = false; start() }
                    }
                }
                else -> {
                    error?.let { Text(it, color = C.Danger, fontSize = 13.sp, textAlign = TextAlign.Center); Spacer(Modifier.height(8.dp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SoftButton("Cancelar", modifier = Modifier.weight(1f), bg = C.Card2, onClick = onClose)
                        AmberButton("Actualizar", modifier = Modifier.weight(1f)) { start() }
                    }
                }
            }
        }
    }
}

// ---------------- Acerca de ----------------

@Composable
fun AboutScreen(onBack: () -> Unit, onUpdateFound: (Updater.Release) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(Store.userName(ctx)) }
    var checking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TopBar("Acerca de", onBack)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
            Spacer(Modifier.width(14.dp))
            Column {
                Text("jolunepa Studio", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Text("Versión ${BuildConfig.VERSION_NAME}", color = C.Sub, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        HomeCard(Icons.Outlined.Edit, "Tu nombre", name, onClick = { renaming = true })
        Spacer(Modifier.height(8.dp))
        HomeCard(Icons.Outlined.SystemUpdate, "Buscar actualizaciones", if (checking) "Buscando…" else "Comprobar si hay versión nueva", onClick = {
            if (!checking) {
                checking = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { Updater.check() }
                    checking = false
                    if (r != null) onUpdateFound(r) else Toast.makeText(ctx, "Ya tienes la última versión", Toast.LENGTH_SHORT).show()
                }
            }
        })
        Spacer(Modifier.height(20.dp))
        SubTitle("Créditos")
        Spacer(Modifier.height(6.dp))
        Text(
            "Creada por jolunepa · www.jolunepa.es\n\n" +
                "Emojis: Fluent Emoji de Microsoft (licencia MIT).\n" +
                "Nombres de emojis en español: Emojibase (licencia MIT).\n" +
                "Borrado mágico: modelo LaMa (Samsung Research, licencia Apache 2.0) con ONNX Runtime (licencia MIT).\n" +
                "Fuentes incluidas: Google Fonts (licencia SIL Open Font).",
            color = C.Soft, fontSize = 13.sp, lineHeight = 19.sp,
        )
    }
    if (renaming) {
        TextDialog("Tu nombre", name, onDismiss = { renaming = false }) {
            Store.setUserName(ctx, it); name = it; renaming = false
        }
    }
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.AutoMirrored.Outlined.ArrowBack, "Atrás", tint = C.Text,
            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack).padding(8.dp),
        )
        Text(title, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 6.dp))
        actions()
    }
}
