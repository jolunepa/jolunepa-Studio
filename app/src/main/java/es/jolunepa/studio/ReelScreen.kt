package es.jolunepa.studio

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Reel automático: eliges fotos (y vídeos), música y estilo, y la app lo monta. */
@Composable
fun ReelScreen(initialMusic: Uri? = null, onBack: () -> Unit, onCreated: (VideoProject, List<Layer>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var media by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var preset by remember { mutableStateOf(VideoPreset.IG_REELS) }
    var music by remember { mutableStateOf<Music?>(null) }
    var onBeat by remember { mutableStateOf(true) }
    var secondsPerPhoto by remember { mutableStateOf(3f) }
    var motionStyle by remember { mutableStateOf(0) }
    var fades by remember { mutableStateOf(true) }
    var findBird by remember { mutableStateOf(true) }
    val firmas = remember { Store.firmas(ctx) }
    var firma by remember { mutableStateOf(firmas.firstOrNull()) }
    var title by remember { mutableStateOf("") }
    var targetS by remember { mutableStateOf<Int?>(30) }
    var customS by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)
    LaunchedEffect(initialMusic) {
        val u = initialMusic ?: return@LaunchedEffect
        val name = runCatching {
            ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "Música"
        music = withContext(Dispatchers.IO) { VideoEngine.probeAudio(ctx, u, name) }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { list ->
        if (list.isNotEmpty()) {
            list.forEach { Projects.persist(ctx, it) }
            media = media + list
        }
    }
    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            Projects.persist(ctx, uri)
            scope.launch {
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: "Música"
                music = withContext(Dispatchers.IO) { VideoEngine.probeAudio(ctx, uri, name) }
                if (music == null) Toast.makeText(ctx, "No se ha podido abrir ese audio", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun create() {
        if (media.size < 2) {
            Toast.makeText(ctx, "Elige al menos 2 fotos o vídeos", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            busy = "Preparando las fotos…"
            val result = withContext(Dispatchers.IO) {
                runCatching { buildReel(ctx, media, preset, music, onBeat, secondsPerPhoto, motionStyle, fades, findBird, firma, title, targetS) { busy = it } }
            }
            busy = null
            result.onSuccess { (p, layers) -> onCreated(p, layers) }
            result.onFailure { Toast.makeText(ctx, "No se ha podido crear el reel: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TopBar("Reel automático", onBack)
        Spacer(Modifier.height(10.dp))
        Text("Elige tus fotos de aves, la música y el estilo. La app monta el reel y luego puedes retocarlo en el editor.", color = C.Soft, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(14.dp))
        SubTitle("1. Fotos y vídeos (${media.size})")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            media.forEachIndexed { i, u ->
                val thumb by produceState<ImageBitmap?>(null, u) {
                    value = withContext(Dispatchers.IO) {
                        VideoEngine.probe(ctx, u)?.let { VideoEngine.frame(ctx, it, 0, 200)?.asImageBitmap() }
                    }
                }
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(C.Card).clickable { media = media.filterIndexed { j, _ -> j != i } }) {
                    thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text("✕", color = C.Text, fontSize = 12.sp, modifier = Modifier.padding(3.dp).background(C.Bg.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp))
                }
            }
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).border(1.5.dp, C.Sub, RoundedCornerShape(10.dp))
                    .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) { Text("+", color = C.Sub, fontSize = 26.sp) }
        }
        if (media.isNotEmpty()) Text("Toca una miniatura para quitarla. Saldrán en este orden.", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        Spacer(Modifier.height(16.dp))
        SubTitle("2. Formato")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(VideoPreset.IG_REELS, VideoPreset.TIKTOK, VideoPreset.YT_SHORTS, VideoPreset.IG_POST, VideoPreset.IG_SQUARE, VideoPreset.YOUTUBE).forEach { p ->
                Pill(p.label, preset == p) { preset = p }
            }
        }

        Spacer(Modifier.height(16.dp))
        SubTitle("3. Música")
        Spacer(Modifier.height(6.dp))
        val m = music
        if (m == null) {
            SoftButton("Elegir canción", Icons.Outlined.MusicNote, Modifier.fillMaxWidth()) { pickMusic.launch(arrayOf("audio/*")) }
        } else {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("♪ " + m.name, color = C.Text, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Pill("Quitar", false) { music = null }
            }
            Spacer(Modifier.height(6.dp))
            Pill(if (onBeat) "✓ Cambiar de foto al ritmo de la música" else "Cambiar de foto al ritmo de la música", onBeat) { onBeat = !onBeat }
        }
        if (targetS == null && (m == null || !onBeat)) {
            Spacer(Modifier.height(8.dp))
            LabeledSlider("Cada foto", secondsPerPhoto, 1.5f..6f, { secondsPerPhoto = it }) { String.format(java.util.Locale("es", "ES"), "%.1f s", it) }
        }

        Spacer(Modifier.height(16.dp))
        SubTitle("Duración del reel")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Automática", targetS == null) { targetS = null; customS = false }
            listOf(15, 30, 45, 60, 90).forEach { s -> Pill("$s s", targetS == s && !customS) { targetS = s; customS = false } }
            Pill("Otra", customS) { customS = true; if (targetS == null) targetS = 30 }
        }
        val t = targetS
        if (customS && t != null) {
            Spacer(Modifier.height(4.dp))
            LabeledSlider("Duración", t.toFloat(), 5f..180f, { targetS = it.roundToInt() }) { v ->
                val s = v.roundToInt()
                if (s >= 60) "%d:%02d min".format(s / 60, s % 60) else "$s s"
            }
        }
        Spacer(Modifier.height(4.dp))
        val info = when {
            t == null && m != null && onBeat -> "La duración depende del ritmo de la canción y del número de fotos."
            t == null -> {
                val total = (secondsPerPhoto * media.size).roundToInt()
                if (media.isEmpty()) "Según el número de fotos." else "Durará unos $total s (${media.size} × ${String.format(java.util.Locale("es", "ES"), "%.1f", secondsPerPhoto)} s)."
            }
            media.isEmpty() -> "El reel durará $t s."
            else -> {
                val each = t.toFloat() / media.size
                val eachTxt = String.format(java.util.Locale("es", "ES"), "%.1f", each)
                when {
                    each < 0.8f -> "Con ${media.size} fotos, cada una dura solo $eachTxt s: demasiado rápido. Quita fotos o alarga el reel."
                    each > 8f -> "Cada foto durará unos $eachTxt s. Si se hace lento, añade más fotos."
                    else -> "Cada foto durará unos $eachTxt s" + (if (m != null && onBeat) ", ajustado al ritmo." else ".")
                }
            }
        }
        Text(info, color = if (t != null && media.isNotEmpty() && t.toFloat() / media.size < 0.8f) C.Danger else C.Sub, fontSize = 12.sp)

        Spacer(Modifier.height(16.dp))
        SubTitle("4. Estilo")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Movimiento variado", motionStyle == 0) { motionStyle = 0 }
            Pill("Solo acercar", motionStyle == 1) { motionStyle = 1 }
            Pill("Sin movimiento", motionStyle == 2) { motionStyle = 2 }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(if (fades) "✓ Fundidos" else "Fundidos", fades) { fades = !fades }
            Pill(if (findBird) "✓ Encuadrar cada ave" else "Encuadrar cada ave", findBird) { findBird = !findBird }
        }

        Spacer(Modifier.height(16.dp))
        SubTitle("5. Firma y título")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Sin firma", firma == null) { firma = null }
            firmas.forEachIndexed { i, f -> Pill("Firma ${i + 1}", firma == f) { firma = f } }
        }
        if (firmas.isEmpty()) Text("Puedes añadir tu firma en Inicio › Mis firmas.", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(8.dp))
        InputField(title, "Título al principio (opcional), por ejemplo: Aves de Doñana") { title = it }

        Spacer(Modifier.height(22.dp))
        AmberButton("Crear reel", Icons.Outlined.AutoAwesome, Modifier.fillMaxWidth()) { create() }
        Spacer(Modifier.height(30.dp))
    }
    busy?.let { BusyDialog(it) }
}

/** Monta el proyecto del reel. Se llama fuera del hilo principal. */
fun buildReel(
    ctx: android.content.Context,
    media: List<Uri>,
    preset: VideoPreset,
    music: Music?,
    onBeat: Boolean,
    secondsPerPhoto: Float,
    motionStyle: Int,
    fades: Boolean,
    findBird: Boolean,
    firma: File?,
    title: String,
    targetS: Int? = null,
    progress: (String) -> Unit,
): Pair<VideoProject, List<Layer>> {
    // Duración de cada foto
    val targetUs = targetS?.let { it * 1_000_000L }
    var perUs = if (targetUs != null) max(500_000L, targetUs / media.size) else (secondsPerPhoto * 1_000_000).roundToLong()
    var firstExtra = 0L
    if (music != null && onBeat) {
        progress("Escuchando el ritmo de la música…")
        BeatDetector.analyze(ctx, music.uri)?.let { (beat, first) ->
            val wanted = if (targetUs != null) perUs.toDouble() else 2_500_000.0
            val k = max(1L, (wanted / beat).roundToLong())
            perUs = beat * k
            firstExtra = if (targetUs != null && first > perUs) 0L else first
        }
    }
    val motions = when (motionStyle) {
        0 -> listOf(1, 3, 2, 4)
        1 -> listOf(1)
        else -> listOf(0)
    }
    val clips = mutableListOf<Clip>()
    media.forEachIndexed { i, u ->
        progress("Preparando ${i + 1} de ${media.size}…")
        val c = VideoEngine.probe(ctx, u) ?: return@forEachIndexed
        val dur = if (clips.isEmpty()) perUs + firstExtra else perUs
        var clip = if (c.isImage) {
            c.copy(srcDurationUs = dur, trimEndUs = dur)
        } else {
            // De los vídeos se coge un trozo del principio, como mucho el doble que una foto.
            c.copy(trimEndUs = minOf(c.srcDurationUs, if (targetUs != null) dur else dur * 2))
        }
        clip = clip.copy(motion = motions[i % motions.size], transition = if (fades && i < media.size - 1) 1 else 0)
        if (findBird) {
            VideoEngine.frame(ctx, clip, clip.trimStartUs, 1024)?.let { f ->
                BirdFinder.find(f)?.let { box -> clip = clip.copy(focusX = box.centerX(), focusY = box.centerY()) }
            }
        }
        clips.add(clip)
    }
    if (clips.size < 2) throw IllegalStateException("No se han podido abrir las fotos")
    // Con duración elegida: se ajusta para que el total sea exacto.
    if (targetUs != null) {
        fun lenOf(c: Clip) = if (c.isImage) c.srcDurationUs else c.trimEndUs - c.trimStartUs
        var diff = targetUs - clips.sumOf { lenOf(it) }
        // Primero la última foto (o el último clip), después repartiendo hacia atrás.
        for (i in clips.indices.reversed()) {
            if (diff == 0L) break
            val c = clips[i]
            if (c.isImage) {
                val nd = (c.srcDurationUs + diff).coerceAtLeast(400_000L)
                diff -= nd - c.srcDurationUs
                clips[i] = c.copy(srcDurationUs = nd, trimEndUs = nd)
            } else {
                val ne = (c.trimEndUs + diff).coerceIn(c.trimStartUs + 400_000L, c.srcDurationUs)
                diff -= ne - c.trimEndUs
                clips[i] = c.copy(trimEndUs = ne)
            }
        }
    }
    // El movimiento se guarda como puntos de encuadre para poder retocarlo luego con los dedos.
    for (i in clips.indices) clips[i] = clips[i].motionAsFrames()
    val project = VideoProject(
        clips = clips,
        music = music,
        preset = preset,
        fill = true,
        videoFadeIn = fades,
        videoFadeOut = fades,
        audioFadeIn = music != null,
        audioFadeOut = music != null,
    )
    val layers = mutableListOf<Layer>()
    val vertical = preset.h > preset.w
    if (firma != null) {
        layers.add(
            Layer(
                type = LayerType.IMAGE, name = "Firma", path = firma.absolutePath, auto = true,
                size = if (vertical) 0.42f else 0.28f,
                x = if (vertical) 0.5f else 0.8f,
                y = if (vertical) 0.7f else 0.9f,
            ),
        )
    }
    if (title.isNotBlank()) {
        layers.add(
            SUB_STYLES.first { it.label == "Naturaleza" }.apply(
                Layer(type = LayerType.TEXT, name = "Título", text = title.trim(), size = if (vertical) 0.07f else 0.05f, y = 0.42f, startMs = 0, endMs = 3500),
            ),
        )
    }
    return project to layers
}
