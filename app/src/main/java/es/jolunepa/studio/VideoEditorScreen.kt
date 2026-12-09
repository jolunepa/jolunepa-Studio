package es.jolunepa.studio

import kotlin.math.roundToInt

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.File
import android.net.Uri
import android.provider.OpenableColumns
import android.view.SurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Expand
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.transformer.CompositionPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VPanel(val title: String) {
    SPEED("Velocidad"),
    VOLUME("Volumen del clip"),
    DURATION("Duración de la foto"),
    SOUND("Música y sonido"),
    TEXT("Texto"),
    FIRMA("Firma e imágenes"),
    EMOJI("Emojis"),
    FILTER("Filtros"),
    FORMAT("Formato"),
    LAYERS("Capas"),
    SUBS("Subtítulos"),
    MOTION("Autozoom"),
    FX("Efectos"),
    VOICE("Volumen de la voz"),
    FRAMING("Encuadre animado"),
    ALL_PHOTOS("Duración de todas las fotos"),
    WIND("Quitar ruido del viento"),
    TRANSITION("Transición entre clips"),
    ANIM("Animación"),
}

/** Lo necesario para encuadrar con los dedos en la vista previa. */
class FramingUi(val index: Int, val clip: Clip, val localUs: Long, val bitmap: android.graphics.Bitmap?)

private data class VTool(val label: String, val icon: ImageVector, val accent: Boolean = false, val onClick: () -> Unit)

@Composable
fun VideoEditorScreen(
    uris: List<Uri>,
    template: Template?,
    projectId: String? = null,
    prebuilt: Pair<VideoProject, List<Layer>>? = null,
    musicUri: Uri? = null,
    onEditPhoto: (Uri) -> Unit = {},
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember { VideoState() }
    val zoom = remember { TimelineZoom() }
    var panel by remember { mutableStateOf<VPanel?>(null) }
    var musicSelected by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var player by remember { mutableStateOf<CompositionPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf(false) }
    // 0 = completa; 1 sin procesar audio; 2 sin música ni voz; 3 sin efectos generales; 4 simplificada; 5 fotogramas sueltos
    var previewLevel by remember { mutableStateOf(1) } // empieza en 1: la vista previa no procesa el sonido
    var previewMsg by remember { mutableStateOf<String?>(null) }
    var stillFrame by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var stillPlaying by remember { mutableStateOf(false) }
    var framingBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var transIndex by remember { mutableStateOf(-1) }
    var askExit by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var showSafe by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    val surfaceView = remember { SurfaceView(ctx) }

    val pid = remember { projectId ?: "p_${System.currentTimeMillis()}" }
    var projectName by remember { mutableStateOf("") }

    // Carga inicial
    LaunchedEffect(Unit) {
        if (projectId != null) {
            val sp = withContext(Dispatchers.IO) { Projects.load(ctx, projectId) }
            if (sp != null) {
                val missing = withContext(Dispatchers.IO) { sp.project.clips.count { !Projects.readable(ctx, it.uri) } }
                val clips = sp.project.clips.filter { missing == 0 || Projects.readable(ctx, it.uri) }
                st.project = sp.project.copy(
                    clips = clips,
                    music = sp.project.music?.takeIf { Projects.readable(ctx, it.uri) },
                    voices = sp.project.voices.filter { java.io.File(it.path).exists() },
                )
                st.layers.addAll(sp.layers)
                projectName = sp.name
                if (missing > 0) Toast.makeText(ctx, "$missing archivo(s) ya no están en el móvil y se han quitado del proyecto", Toast.LENGTH_LONG).show()
            }
            loading = false
            return@LaunchedEffect
        }
        if (prebuilt != null) {
            st.project = prebuilt.first
            st.layers.addAll(prebuilt.second)
            st.dirty = true
            loading = false
            return@LaunchedEffect
        }
        uris.forEach { Projects.persist(ctx, it) }
        val clips = withContext(Dispatchers.IO) { uris.mapNotNull { VideoEngine.probe(ctx, it) } }
        var proj = VideoProject(clips = clips)
        if (template != null) {
            proj = proj.copy(preset = VideoPreset.fromAspect(template.aspect))
            st.layers.addAll(template.layers.map { it.copy(id = newId()) })
        } else if (clips.firstOrNull()?.let { it.displayW > it.displayH } == true) {
            proj = proj.copy(preset = VideoPreset.YOUTUBE)
        }
        if (musicUri != null) {
            val name = runCatching {
                ctx.contentResolver.query(musicUri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: "Música"
            withContext(Dispatchers.IO) { VideoEngine.probeAudio(ctx, musicUri, name) }?.let { proj = proj.copy(music = it) }
        }
        st.project = proj
        loading = false
        if (clips.isEmpty()) Toast.makeText(ctx, "No se ha podido abrir el vídeo", Toast.LENGTH_LONG).show()
    }

    // Reproductor de vista previa: se rehace cuando cambia el proyecto.
    LaunchedEffect(st.project, loading, previewLevel) {
        if (loading) return@LaunchedEffect
        delay(450)
        val proj0 = st.project
        // Fotos reducidas para la vista previa (más ligera); el vídeo guardado usa las originales.
        val proj = withContext(Dispatchers.IO) {
            proj0.copy(clips = proj0.clips.map { c -> if (c.isImage) c.copy(uri = VideoEngine.previewProxy(ctx, c.uri)) else c })
        }
        val old = player
        val wasPlaying = old?.isPlaying == true
        val pos = st.positionMs
        old?.release()
        player = null
        if (proj.clips.isEmpty()) return@LaunchedEffect
        val level = previewLevel
        if (level >= 5) { previewError = true; return@LaunchedEffect }
        try {
            val (w, h) = proj.outputSize(720)
            val comp = withContext(Dispatchers.Default) {
                VideoEngine.buildComposition(ctx, proj, w, h, emptyList(), false, simple = level == 4, cut = level.coerceIn(1, 3), preview = true, noShaders = level >= 3)
            }
            val p = CompositionPlayer.Builder(ctx).build()
            p.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    val cause = generateSequence(error as Throwable) { it.cause }.last()
                    val where = cause.stackTrace.take(3).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    previewMsg = listOfNotNull(previewMsg, "[$level] ${error.errorCodeName}: ${cause.javaClass.simpleName} ${cause.message ?: ""} @ $where".take(320)).joinToString("\n")
                    if (previewLevel == level) previewLevel = level + 1
                }
            })
            p.setComposition(comp)
            p.setVideoSurfaceView(surfaceView)
            p.prepare()
            p.seekTo(pos.coerceIn(0, proj.totalUs / 1000))
            p.playWhenReady = wasPlaying
            previewError = level > 1
            player = p
        } catch (e: Throwable) {
            previewMsg = listOfNotNull(previewMsg, "[$level] ${e.javaClass.simpleName}: ${e.message ?: ""}".take(200)).joinToString("\n")
            previewLevel = level + 1
        }
    }

    // Encuadre animado: imagen exacta del punto en el que estás, para moverla con los dedos.
    val framingKey = if (panel == VPanel.FRAMING && !isPlaying) {
        val posUs = st.positionMs * 1000
        val idx = st.project.clips.indices.lastOrNull { st.project.clipStartUs(it) <= posUs } ?: -1
        if (idx >= 0) "${st.project.clips[idx].id}|${st.project.clips[idx].trimStartUs}|${st.project.clips[idx].rotation}|${st.positionMs / 100}" else null
    } else null
    LaunchedEffect(framingKey) {
        if (framingKey == null) return@LaunchedEffect
        delay(60)
        val proj = st.project
        val posUs = st.positionMs * 1000
        val idx = proj.clips.indices.lastOrNull { proj.clipStartUs(it) <= posUs } ?: return@LaunchedEffect
        val c = proj.clips[idx]
        val at = c.trimStartUs + ((posUs - proj.clipStartUs(idx)) * (if (c.isImage) 0f else c.speed)).toLong()
        withContext(Dispatchers.IO) { VideoEngine.frame(ctx, c, at.coerceIn(c.trimStartUs, c.trimEndUs), 1080, exact = true) }?.let { framingBitmap = it }
    }

    // Modo de fotogramas sueltos: se muestra la imagen del punto en el que estás.
    val stillBucket = if (previewLevel >= 5) st.positionMs / 200 else -1L
    LaunchedEffect(stillBucket, st.project.clips) {
        if (stillBucket < 0) { stillFrame = null; return@LaunchedEffect }
        delay(40)
        val proj = st.project
        val posUs = st.positionMs * 1000
        val idx = proj.clips.indices.lastOrNull { proj.clipStartUs(it) <= posUs } ?: return@LaunchedEffect
        val c = proj.clips[idx]
        val at = c.trimStartUs + ((posUs - proj.clipStartUs(idx)) * (if (c.isImage) 0f else c.speed)).toLong()
        withContext(Dispatchers.IO) { VideoEngine.frame(ctx, c, at.coerceIn(c.trimStartUs, c.trimEndUs), 720) }?.let { stillFrame = it }
    }
    LaunchedEffect(stillPlaying) {
        if (!stillPlaying) return@LaunchedEffect
        isPlaying = true
        var last = System.currentTimeMillis()
        val total = st.project.totalUs / 1000
        if (st.positionMs >= total - 150) st.positionMs = 0
        while (isActive && stillPlaying) {
            delay(50)
            val now = System.currentTimeMillis()
            if (!st.scrubbing) st.positionMs = (st.positionMs + (now - last)).coerceAtMost(total)
            last = now
            if (st.positionMs >= total) stillPlaying = false
        }
        isPlaying = false
    }

    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (isActive) {
            if (!st.scrubbing) st.positionMs = p.currentPosition
            isPlaying = p.isPlaying
            delay(60)
        }
    }

    LaunchedEffect(st.project.clips.firstOrNull()?.id, st.project.preset, st.project.fill) {
        val proj = st.project
        st.lumMap = withContext(Dispatchers.IO) { runCatching { VideoEngine.lumMap(ctx, proj) }.getOrNull() }
    }

    DisposableEffect(Unit) {
        onDispose { player?.release() }
    }

    // Autoguardado del proyecto (para seguir otro día desde Inicio).
    fun saveProjectNow() {
        if (st.project.clips.isEmpty()) return
        val name = projectName.ifBlank {
            "Vídeo del " + java.text.SimpleDateFormat("d/M HH:mm", java.util.Locale("es", "ES")).format(java.util.Date())
        }
        projectName = name
        runCatching { Projects.save(ctx, pid, name, st.project, st.layers.toList()) }
    }
    LaunchedEffect(st.project, st.layers.toList(), loading) {
        if (loading || st.project.clips.isEmpty()) return@LaunchedEffect
        if (projectId == null && !st.dirty && prebuilt == null) return@LaunchedEffect
        delay(1500)
        withContext(Dispatchers.IO) { saveProjectNow() }
    }
    LaunchedEffect(st.project.clips.firstOrNull()?.uri, loading) {
        if (loading) return@LaunchedEffect
        val c = st.project.clips.firstOrNull() ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { VideoEngine.frame(ctx, c, c.trimStartUs, 320)?.let { Projects.saveThumb(ctx, pid, it) } }
    }

    fun clearSelection() {
        st.selectedVoiceId = null
        st.selectedClipId = null
        st.selectedId = null
        musicSelected = false
    }

    BackHandler {
        when {
            panel != null -> panel = null
            st.selectedClipId != null || st.selectedId != null || musicSelected || st.selectedVoiceId != null -> clearSelection()
            st.dirty -> askExit = true
            else -> onClose()
        }
    }

    // ---- Voz en off ----
    var recording by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(0) }
    var recElapsed by remember { mutableStateOf(0L) }
    val recorderHolder = remember { arrayOfNulls<MediaRecorder>(1) }
    var recFile by remember { mutableStateOf<File?>(null) }
    var recStart by remember { mutableStateOf(0L) }

    // Música y voz aparte cuando el móvil no puede mezclarlas en la vista previa.
    var sideAudio by remember { mutableStateOf<PreviewAudio?>(null) }
    LaunchedEffect(st.project, previewLevel, loading) {
        sideAudio?.release()
        sideAudio = null
        if (loading || previewLevel < 2) return@LaunchedEffect
        val proj = st.project
        if (proj.music == null && proj.voices.isEmpty()) return@LaunchedEffect
        delay(300)
        sideAudio = runCatching { PreviewAudio(ctx, proj) }.getOrNull()?.takeIf { !it.isEmpty }
    }
    LaunchedEffect(sideAudio) {
        val a = sideAudio ?: return@LaunchedEffect
        while (isActive) {
            runCatching { a.sync(st.positionMs, isPlaying && !st.scrubbing && countdown == 0, muted = recording) }
            delay(80)
        }
    }
    DisposableEffect(Unit) { onDispose { sideAudio?.release() } }

    // Fundidos de sonido al principio y al final, imitados con el volumen del reproductor.
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (isActive) {
            if (!recording) {
                val proj = st.project
                val t = st.positionMs * 1000
                val total = proj.totalUs
                var g = 1f
                if (proj.audioFadeIn && t < 1_500_000) g *= (t / 1_500_000f).coerceIn(0f, 1f)
                if (proj.audioFadeOut && t > total - 1_500_000) g *= ((total - t) / 1_500_000f).coerceIn(0f, 1f)
                if (kotlin.math.abs(p.volume - g) > 0.01f) runCatching { p.volume = g }
            }
            delay(80)
        }
    }

    fun stopRecording() {
        val r = recorderHolder[0] ?: return
        recorderHolder[0] = null
        runCatching { r.stop() }
        r.release()
        player?.pause()
        player?.volume = 1f
        recording = false
        val f = recFile ?: return
        scope.launch {
            val dur = withContext(Dispatchers.IO) { VideoEngine.audioDurationUs(f.absolutePath) }
            if (dur < 300_000) {
                Toast.makeText(ctx, "La grabación es demasiado corta", Toast.LENGTH_SHORT).show()
                f.delete()
                return@launch
            }
            val v = VoiceClip(path = f.absolutePath, startMs = recStart, durationUs = dur)
            st.change { it.copy(voices = it.voices + v) }
            clearSelection()
            st.selectedVoiceId = v.id
        }
    }

    fun beginRecording() {
        if (recording || countdown > 0) return
        scope.launch {
            panel = null
            clearSelection()
            player?.pause()
            for (i in 3 downTo 1) { countdown = i; delay(1000) }
            countdown = 0
            val dir = File(ctx.filesDir, "voces").apply { mkdirs() }
            val f = File(dir, "voz_${System.currentTimeMillis()}.m4a")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
            try {
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioSamplingRate(44100)
                r.setAudioChannels(1)
                r.setAudioEncodingBitRate(128000)
                r.setOutputFile(f.absolutePath)
                r.prepare()
                r.start()
            } catch (e: Exception) {
                r.release()
                Toast.makeText(ctx, "No se ha podido usar el micrófono", Toast.LENGTH_LONG).show()
                return@launch
            }
            recorderHolder[0] = r
            recFile = f
            recStart = st.positionMs
            recording = true
            player?.let { it.volume = 0f; it.play() }
            val t0 = System.currentTimeMillis()
            while (recording) {
                recElapsed = System.currentTimeMillis() - t0
                if (player != null && st.positionMs >= st.project.totalUs / 1000 - 120) {
                    stopRecording()
                    break
                }
                delay(100)
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) beginRecording() else Toast.makeText(ctx, "Sin permiso del micrófono no se puede grabar la voz", Toast.LENGTH_LONG).show()
    }

    fun startVoice() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) beginRecording()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    DisposableEffect(Unit) {
        onDispose {
            recorderHolder[0]?.let { runCatching { it.stop() }; it.release() }
            recorderHolder[0] = null
        }
    }

    // ---- Sacar una foto del vídeo ----
    var captured by remember { mutableStateOf<Uri?>(null) }
    /** Congela la imagen: mete 2 s del fotograma actual parado justo en ese punto. */
    fun freezeFrame() {
        val pos = st.positionMs * 1000
        val clips = st.project.clips
        var start = 0L
        var idx = -1
        for ((i, c) in clips.withIndex()) {
            if (pos < start + c.outDurationUs) { idx = i; break }
            start += c.outDurationUs
        }
        if (idx < 0) return
        val c = clips[idx]
        if (c.isImage) { Toast.makeText(ctx, "Congelar es para vídeos", Toast.LENGTH_SHORT).show(); return }
        val local = (pos - start).coerceAtLeast(0)
        player?.pause()
        scope.launch {
            busy = "Congelando la imagen…"
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val r = android.media.MediaMetadataRetriever()
                    val raw = try {
                        r.setDataSource(ctx, c.uri)
                        r.getFrameAtTime(c.trimStartUs + (local * c.speed).toLong(), android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                    } finally {
                        r.release()
                    } ?: error("sin fotograma")
                    val dir = java.io.File(ctx.filesDir, "congelados").apply { mkdirs() }
                    val f = java.io.File(dir, "congelado_${System.currentTimeMillis()}.jpg")
                    f.outputStream().use { raw.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it) }
                    Triple(f, raw.width, raw.height)
                }.getOrNull()
            }
            busy = null
            if (file == null) { Toast.makeText(ctx, "No se ha podido congelar la imagen", Toast.LENGTH_SHORT).show(); return@launch }
            val (f, w, h) = file
            val still = Clip(
                uri = Uri.fromFile(f), isImage = true, srcDurationUs = 2_000_000L, width = w, height = h,
                rotation = 0, flip = c.flip, focusX = c.focusX, focusY = c.focusY,
            )
            // Si la línea está dentro del clip se divide y la imagen congelada va en medio.
            val near = local < 200_000 || local > c.outDurationUs - 200_000
            if (!near && st.splitAtPlayhead()) {
                st.insertClip(idx + 1, still)
            } else {
                st.insertClip(if (local < c.outDurationUs / 2) idx else idx + 1, still)
            }
            Toast.makeText(ctx, "Imagen congelada 2 s. Cambia cuánto dura en «Duración».", Toast.LENGTH_LONG).show()
        }
    }

    fun capturePhoto() {
        val pos = st.positionMs * 1000
        var start = 0L
        var target: Clip? = null
        for (c in st.project.clips) {
            if (pos < start + c.outDurationUs) { target = c; break }
            start += c.outDurationUs
        }
        val c = target ?: st.project.clips.lastOrNull() ?: return
        if (target == null) start = st.project.totalUs - c.outDurationUs
        val local = (pos - start).coerceAtLeast(0)
        player?.pause()
        scope.launch {
            busy = "Sacando la foto…"
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = if (c.isImage) Imaging.decode(ctx, c.uri, 0) else {
                        val r = android.media.MediaMetadataRetriever()
                        try {
                            r.setDataSource(ctx, c.uri)
                            r.getFrameAtTime(c.trimStartUs + (local * c.speed).toLong(), android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                        } finally {
                            r.release()
                        }
                    } ?: error("sin fotograma")
                    val m = android.graphics.Matrix().apply {
                        if (c.flip) postScale(-1f, 1f)
                        if (c.rotation != 0) postRotate(c.rotation.toFloat())
                    }
                    val bmp = if (c.flip || c.rotation != 0) android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true) else raw
                    Exporter.saveBitmap(ctx, bmp)
                }.getOrNull()
            }
            busy = null
            if (uri == null) Toast.makeText(ctx, "No se ha podido sacar la foto de este momento", Toast.LENGTH_LONG).show()
            else captured = uri
        }
    }

    // ---- Subtítulos automáticos de la voz en off ----
    fun autoSubtitles() {
        val voices = st.project.voices
        if (voices.isEmpty()) {
            Toast.makeText(ctx, "Primero graba tu voz en off con el botón «Voz»", Toast.LENGTH_LONG).show()
            return
        }
        player?.pause()
        scope.launch {
            val pieces = mutableListOf<AutoSubtitles.Piece>()
            try {
                voices.forEachIndexed { vi, v ->
                    busy = "Escuchando la voz ${vi + 1} de ${voices.size}…"
                    pieces += AutoSubtitles.transcribe(ctx, v) { i, n -> busy = "Escuchando la voz ${vi + 1} de ${voices.size}… ($i de $n)" }
                }
            } catch (e: Exception) {
                busy = null
                Toast.makeText(ctx, e.message ?: "No se han podido crear los subtítulos", Toast.LENGTH_LONG).show()
                return@launch
            }
            busy = null
            if (pieces.isEmpty()) {
                Toast.makeText(ctx, "No he entendido ninguna frase en la voz grabada", Toast.LENGTH_LONG).show()
                return@launch
            }
            val total = st.project.totalUs / 1000
            val prev = st.subtitles.lastOrNull()
            val base = prev ?: SUB_STYLES[0].apply(Layer(type = LayerType.TEXT, name = SUBTITLE, text = "", size = 0.045f, y = 0.8f))
            st.pushHistory()
            pieces.forEach { pc ->
                val end = pc.endMs.coerceAtMost(total)
                if (pc.startMs < total - 200) {
                    st.layers.add(base.copy(id = newId(), text = pc.text, startMs = pc.startMs, endMs = if (end >= total - 100) -1 else end))
                }
            }
            Toast.makeText(ctx, "Se han añadido ${pieces.size} subtítulos. Revísalos por si hay que corregir alguna palabra.", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Mejora automática y encuadre en el ave ----
    fun autoEnhanceVideo() {
        val c = st.project.clips.firstOrNull() ?: return
        scope.launch {
            busy = "Analizando la imagen…"
            val adj = withContext(Dispatchers.IO) { VideoEngine.frame(ctx, c, c.trimStartUs, 600)?.let { AutoEnhance.compute(it) } }
            busy = null
            if (adj != null) st.change { it.copy(adjust = adj) }
        }
    }

    fun focusBird(clip: Clip) {
        scope.launch {
            busy = "Buscando el ave…"
            val box = withContext(Dispatchers.IO) {
                val pos = st.positionMs * 1000
                val idx = st.project.clips.indexOfFirst { it.id == clip.id }
                val start = st.project.clipStartUs(idx)
                val local = (pos - start).coerceIn(0, clip.outDurationUs)
                val frame = VideoEngine.frame(ctx, clip, clip.trimStartUs + (local * clip.speed).toLong(), 1024)
                frame?.let { BirdFinder.find(it) }
            }
            busy = null
            if (box == null) Toast.makeText(ctx, "No he encontrado el ave en este momento del clip", Toast.LENGTH_SHORT).show()
            else {
                st.change { p -> p }
                st.updateClip(clip.id) { it.copy(focusX = box.centerX(), focusY = box.centerY()) }
                if (!st.project.fill) Toast.makeText(ctx, "Para que se note, en Formato elige «Llenar recortando»", Toast.LENGTH_LONG).show()
                else Toast.makeText(ctx, "Encuadrado en el ave", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pickPip = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            Projects.persist(ctx, uri)
            scope.launch {
                val clip = withContext(Dispatchers.IO) { VideoEngine.probe(ctx, uri) }
                if (clip == null || clip.isImage) {
                    Toast.makeText(ctx, "Elige un vídeo para superponer (las fotos se ponen desde Firma)", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val total = st.project.totalUs / 1000
                val start = st.positionMs.coerceIn(0, (total - 500).coerceAtLeast(0))
                val end = start + clip.srcDurationUs / 1000
                st.addLayer(
                    Layer(
                        type = LayerType.PIP, name = "Vídeo superpuesto", path = "pip:$uri|0",
                        size = 0.42f, x = 0.7f, y = 0.3f, startMs = start, endMs = if (end >= total - 100) -1 else end,
                        srcDurUs = clip.srcDurationUs,
                    ),
                )
            }
        }
    }

    val addClips = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) {
            list.forEach { Projects.persist(ctx, it) }
            scope.launch {
                busy = "Añadiendo…"
                val clips = withContext(Dispatchers.IO) { list.mapNotNull { VideoEngine.probe(ctx, it) } }
                busy = null
                if (clips.isNotEmpty()) st.change { it.copy(clips = it.clips + clips) }
            }
        }
    }

    fun seek(ms: Long) {
        st.positionMs = ms
        player?.seekTo(ms)
    }

    /** Cambia el encuadre del clip en el punto donde está la línea (crea o mueve un punto). */
    fun applyFraming(idx: Int, f: (Framing) -> Framing) {
        val proj = st.project
        val c = proj.clips.getOrNull(idx) ?: return
        val local = (st.positionMs * 1000 - proj.clipStartUs(idx)).coerceIn(0, c.outDurationUs)
        val cur = (c.framingAt(local) ?: Framing(local)).copy(atUs = local)
        val nf = f(cur)
        val frames = (c.frames.filter { kotlin.math.abs(it.atUs - local) > 120_000 } + nf).sortedBy { it.atUs }
        st.beginEdit()
        st.project = proj.copy(clips = proj.clips.mapIndexed { i, x -> if (i == idx) x.copy(frames = frames) else x })
    }

    fun onFramingGesture(idx: Int, cx: Float, cy: Float, px: Float, py: Float, zoom: Float) {
        val proj = st.project
        val clip = proj.clips.getOrNull(idx) ?: return
        val (ow, oh) = proj.outputSize(1080)
        val ci = cropInfo(clip, ow.toFloat() / oh, proj.fill)
        applyFraming(idx) { cur ->
            val s1 = (cur.scale * zoom).coerceIn(1f, 8f)
            val z = s1 / cur.scale
            var x = z * cur.x + cx * (1 - z) + px
            var y = z * cur.y + cy * (1 - z) + py
            if (proj.fill) {
                // Sin dejar bordes negros: se puede llegar hasta el borde real de la foto o del vídeo.
                val lx = s1 / ci[0] - 1f
                val ly = s1 / ci[1] - 1f
                x = x.coerceIn(-lx - s1 * ci[2], lx - s1 * ci[2])
                y = y.coerceIn(-ly - s1 * ci[3], ly - s1 * ci[3])
            } else {
                x = x.coerceIn(-s1, s1); y = y.coerceIn(-s1, s1)
            }
            cur.copy(scale = s1, x = x, y = y)
        }
    }

    fun togglePlay() {
        if (previewLevel >= 5 && player == null) { stillPlaying = !stillPlaying; return }
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            if (st.positionMs >= st.project.totalUs / 1000 - 150) p.seekTo(0)
            p.play()
        }
    }

    fun jump(next: Boolean) {
        val bounds = (0..st.project.clips.size).map { st.project.clipStartUs(it) / 1000 }
        val pos = st.positionMs
        val target = if (next) bounds.firstOrNull { it > pos + 100 } ?: bounds.last() else bounds.lastOrNull { it < pos - 300 } ?: 0L
        seek(target)
    }

    fun clipAtPlayhead(): Clip? {
        val pos = st.positionMs * 1000
        var start = 0L
        for (c in st.project.clips) {
            if (pos < start + c.outDurationUs) return c
            start += c.outDurationUs
        }
        return st.project.clips.lastOrNull()
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0F2402))) {
        // Barra superior
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Outlined.Close, "Cerrar") { if (st.dirty) askExit = true else onClose() }
            Spacer(Modifier.width(4.dp))
            TopChip(st.project.preset.label) { clearSelection(); panel = VPanel.FORMAT }
            Spacer(Modifier.width(6.dp))
            TopChip(if (st.quality == 2160) "4K" else "${st.quality}p") {
                st.quality = when (st.quality) { 720 -> 1080; 1080 -> 2160; else -> 720 }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(C.Amber)
                    .clickable { if (st.project.clips.isNotEmpty()) { player?.pause(); showSave = true } }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text("Guardar", color = C.OnAmber, fontWeight = FontWeight.Medium, fontSize = 14.sp) }
        }

        // Vista previa
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            if (loading) {
                Text("Abriendo…", color = C.Sub)
            } else if (st.project.clips.isEmpty()) {
                AmberButton("Añadir vídeos o fotos", Icons.Outlined.Add) {
                    addClips.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
            } else {
                val framingUi = if (panel == VPanel.FRAMING && !isPlaying) {
                    val posUs = st.positionMs * 1000
                    val idx = st.project.clips.indices.lastOrNull { st.project.clipStartUs(it) <= posUs }
                    idx?.let { FramingUi(it, st.project.clips[it], (posUs - st.project.clipStartUs(it)).coerceIn(0, st.project.clips[it].outDurationUs), framingBitmap) }
                } else null
                VideoPreview(
                    st, surfaceView, showSafe, if (previewLevel >= 5) stillFrame else null,
                    framing = framingUi,
                    onFraming = { idx, cx, cy, px, py, z -> onFramingGesture(idx, cx, cy, px, py, z) },
                    onFramingEnd = { st.endEdit() },
                )
                if (countdown > 0) {
                    Box(Modifier.size(120.dp).clip(RoundedCornerShape(60.dp)).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                        Text("$countdown", color = C.Amber, fontSize = 60.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (recording) {
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xCC000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFE24B4A)))
                        Spacer(Modifier.width(6.dp))
                        Text("Grabando ${fmtMs(recElapsed)}", color = Color.White, fontSize = 13.sp)
                    }
                }
                if (player == null && previewLevel < 5 && st.project.clips.isNotEmpty() && panel != VPanel.FRAMING) {
                    Text(
                        "Preparando la vista previa…", color = C.Soft, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.Center).background(Color(0x99173404), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                if (previewError && previewLevel > 2) {
                    var showDetail by remember { mutableStateOf(false) }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC173404)).clickable { showDetail = !showDetail }.padding(6.dp),
                    ) {
                        Text(
                            when (previewLevel) {
                                1 -> "Vista previa sin ajustes de volumen ni fundidos de sonido."
                                2 -> "Música y voz suenan aparte en la vista previa."
                                3 -> "Vista previa sin filtros, autozoom ni fundidos."
                                4 -> "Vista previa simplificada: sin efectos."
                                else -> "Vista previa por fotogramas (el móvil no puede reproducir el montaje)."
                            } + " Al guardar, el vídeo sale completo. Toca aquí para ver el motivo.",
                            color = C.AmberLight, fontSize = 12.sp,
                        )
                        val m = previewMsg
                        if (showDetail && m != null) {
                            Text(m, color = C.Soft, fontSize = 10.sp)
                            Spacer(Modifier.height(4.dp))
                            Pill("Reintentar la vista previa completa", false) { previewMsg = null; previewLevel = 1; previewError = false }
                        }
                    }
                }
            }
        }

        // Controles de reproducción
        val totalMs = st.project.totalUs / 1000
        if (recording) {
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFE24B4A)).clickable { stopRecording() }.padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).background(Color.White))
                    Spacer(Modifier.width(10.dp))
                    Text("Parar grabación", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${fmtMs(st.positionMs)} / ${fmtMs(totalMs)}", color = C.Soft, fontSize = 12.sp, modifier = Modifier.weight(1f))
            IconBtn(Icons.Outlined.SkipPrevious, "Anterior") { jump(false) }
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(50)).clickable { togglePlay() },
                contentAlignment = Alignment.Center,
            ) { Icon(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Reproducir", tint = C.Amber, modifier = Modifier.size(34.dp)) }
            IconBtn(Icons.Outlined.SkipNext, "Siguiente") { jump(true) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                IconBtn(Icons.AutoMirrored.Outlined.Undo, "Deshacer", enabled = st.canUndo) { st.undo() }
                IconBtn(Icons.AutoMirrored.Outlined.Redo, "Rehacer", enabled = st.canRedo) { st.redo() }
            }
        }

        val p = panel
        if (p != null) {
            // Panel abierto
            Column(Modifier.fillMaxWidth().height(300.dp).background(C.Bg)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(C.Card).clickable { panel = null }.padding(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text("✓ Listo", color = C.AmberLight, fontSize = 13.sp) }
                }
                Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    when (p) {
                        VPanel.SPEED -> SpeedPanel(st)
                        VPanel.VOLUME -> VolumePanel(st)
                        VPanel.DURATION -> DurationPanel(st) { panel = VPanel.ALL_PHOTOS }
                        VPanel.ALL_PHOTOS -> AllPhotosPanel(st)
                        VPanel.WIND -> WindPanel(st)
                        VPanel.TRANSITION -> TransitionPanel(st, transIndex)
                        VPanel.ANIM -> AnimPanel(st)
                        VPanel.SOUND -> SoundPanel(st) { startVoice() }
                        VPanel.SUBS -> SubtitlesPanel(st, onAuto = { autoSubtitles() }) { ms -> seek(ms) }
                        VPanel.VOICE -> VoicePanel(st)
                        VPanel.MOTION -> ChoicePanel(st, MOTIONS, "Movimiento suave de cámara durante todo el clip. Queda muy bien en fotos.", { it.motion }) { c, i -> c.copy(motion = i) }
                        VPanel.FX -> ChoicePanel(st, CLIP_FX, "El efecto se aplica a este clip. Se ve en la vista previa y al guardar.", { it.effect }) { c, i -> c.copy(effect = i) }
                        VPanel.TEXT -> TextPanel(st)
                        VPanel.FIRMA -> FirmaPanel(st)
                        VPanel.EMOJI -> EmojiPanel(st)
                        VPanel.FILTER -> FilterPanel(st) { autoEnhanceVideo() }
                        VPanel.FORMAT -> FormatPanel(st, showSafe) { showSafe = it }
                        VPanel.LAYERS -> LayersPanel(st)
                        VPanel.FRAMING -> FramingPanel(st) { ms -> seek(ms) }
                    }
                }
            }
        } else {
            // Línea de tiempo
            Box(Modifier.fillMaxWidth().height(230.dp).verticalScroll(rememberScrollState())) {
                if (st.project.clips.isNotEmpty()) {
                    Timeline(st, zoom, onSeek = { seek(it) }) { hit ->
                        when (hit) {
                            is TlHit.ClipBody -> { clearSelection(); st.selectedClipId = hit.id }
                            is TlHit.ClipStart -> { clearSelection(); st.selectedClipId = hit.id }
                            is TlHit.ClipEnd -> { clearSelection(); st.selectedClipId = hit.id }
                            is TlHit.LayerBody -> { clearSelection(); st.selectedId = hit.id }
                            is TlHit.LayerStart -> { clearSelection(); st.selectedId = hit.id }
                            is TlHit.LayerEnd -> { clearSelection(); st.selectedId = hit.id }
                            is TlHit.Transition -> {
                                clearSelection()
                                transIndex = hit.index
                                panel = VPanel.TRANSITION
                            }
                            is TlHit.VoiceBody -> { clearSelection(); st.selectedVoiceId = hit.id }
                            is TlHit.VoiceStart -> { clearSelection(); st.selectedVoiceId = hit.id }
                            is TlHit.VoiceEnd -> { clearSelection(); st.selectedVoiceId = hit.id }
                            TlHit.MusicBar -> { clearSelection(); musicSelected = true }
                            TlHit.AddSub -> { clearSelection(); panel = VPanel.SUBS }
                            TlHit.AddVoice -> startVoice()
                            TlHit.AddMusic -> { clearSelection(); panel = VPanel.SOUND }
                            TlHit.Empty -> clearSelection()
                        }
                    }
                }
            }
            // Barra de herramientas según lo seleccionado
            val clip = st.selectedClip
            val layer = st.selected
            val voice = st.selectedVoice
            val tools: List<VTool> = when {
                clip != null -> listOfNotNull(
                    VTool("Dividir", Icons.Outlined.ContentCut, accent = true) {
                        if (!st.splitAtPlayhead()) Toast.makeText(ctx, "Coloca la línea dentro del clip para dividirlo", Toast.LENGTH_SHORT).show()
                    },
                    if (!clip.isImage) VTool("Velocidad", Icons.Outlined.Speed) { panel = VPanel.SPEED } else null,
                    if (!clip.isImage) VTool("Volumen", Icons.AutoMirrored.Outlined.VolumeUp) { panel = VPanel.VOLUME } else null,
                    if (clip.isImage) VTool("Duración", Icons.Outlined.Timer) { panel = VPanel.DURATION } else null,
                    VTool("Encuadre", Icons.Outlined.OpenWith) {
                        player?.pause(); stillPlaying = false
                        val idx = st.project.clips.indexOfFirst { it.id == clip.id }
                        val start = st.project.clipStartUs(idx) / 1000
                        val end = start + clip.outDurationUs / 1000
                        if (st.positionMs < start || st.positionMs >= end) seek(start)
                        if (clip.motion != 0) {
                            st.change { pr -> pr.copy(clips = pr.clips.map { if (it.id == clip.id) it.motionAsFrames() else it }) }
                            Toast.makeText(ctx, "El autozoom se ha pasado a 2 puntos (inicio y final) que puedes mover con los dedos", Toast.LENGTH_LONG).show()
                        }
                        panel = VPanel.FRAMING
                    },
                    VTool("Autozoom", Icons.Outlined.ZoomIn) { panel = VPanel.MOTION },
                    VTool("Viento", Icons.Outlined.Air) {
                        if (clip.isImage) Toast.makeText(ctx, "Las fotos no tienen sonido. Elige un vídeo.", Toast.LENGTH_SHORT).show()
                        else { player?.pause(); panel = VPanel.WIND }
                    },
                    VTool("Encuadrar ave", Icons.Outlined.CenterFocusStrong) { focusBird(clip) },
                    VTool("Sacar foto", Icons.Outlined.PhotoCamera) { capturePhoto() },
                    if (!clip.isImage) VTool("Congelar", Icons.Outlined.PauseCircle) { freezeFrame() } else null,
                    VTool("Efectos", Icons.Outlined.AutoAwesome) { panel = VPanel.FX },
                    VTool("Girar", Icons.Outlined.RotateRight) { st.change { pr -> pr }; st.updateClip(clip.id) { it.copy(rotation = (it.rotation + 90) % 360) } },
                    VTool("Voltear", Icons.Outlined.Flip) { st.change { pr -> pr }; st.updateClip(clip.id) { it.copy(flip = !it.flip) } },
                    VTool("Mover ←", Icons.Outlined.ChevronLeft) { st.moveClip(clip.id, right = false) },
                    VTool("Mover →", Icons.Outlined.ChevronRight) { st.moveClip(clip.id, right = true) },
                    VTool("Duplicar", Icons.Outlined.ContentCopy) { st.duplicateClip(clip.id) },
                    VTool("Borrar", Icons.Outlined.Delete) { st.removeClip(clip.id) },
                )
                layer != null -> listOfNotNull(
                    VTool(if (layer.type == LayerType.TEXT) "Editar texto" else "Ajustes", Icons.Outlined.Edit, accent = true) {
                        panel = if (layer.type == LayerType.TEXT) VPanel.TEXT else VPanel.LAYERS
                    },
                    VTool("Desde aquí", Icons.Outlined.FirstPage) {
                        st.pushHistory(); st.updateSelected { l ->
                            val end = if (l.endMs < 0) totalMs else l.endMs
                            l.copy(startMs = st.positionMs.coerceAtMost(end - 300).coerceAtLeast(0))
                        }
                    },
                    VTool("Hasta aquí", Icons.Outlined.LastPage) {
                        st.pushHistory(); st.updateSelected { l -> l.copy(endMs = st.positionMs.coerceAtLeast(l.startMs + 300)) }
                    },
                    VTool("Todo el vídeo", Icons.Outlined.Expand) { st.pushHistory(); st.updateSelected { it.copy(startMs = 0, endMs = -1) } },
                    if (layer.type != LayerType.PIP) VTool("Animación", Icons.Outlined.Animation) { panel = VPanel.ANIM } else null,
                    VTool("Duplicar", Icons.Outlined.ContentCopy) { st.addLayer(layer.copy(id = newId(), y = (layer.y - 0.05f).coerceAtLeast(0f))) },
                    VTool("Borrar", Icons.Outlined.Delete) { st.removeLayer(layer.id) },
                )
                voice != null -> listOf(
                    VTool("Volumen", Icons.AutoMirrored.Outlined.VolumeUp, accent = true) { panel = VPanel.VOICE },
                    VTool("Mover aquí", Icons.Outlined.FirstPage) {
                        st.pushHistory(); st.updateVoice(voice.id) { it.copy(startMs = st.positionMs) }
                    },
                    VTool("Grabar otra", Icons.Outlined.Mic) { startVoice() },
                    VTool("Borrar", Icons.Outlined.Delete) { st.removeVoice(voice.id) },
                )
                musicSelected -> listOf(
                    VTool("Volumen", Icons.AutoMirrored.Outlined.VolumeUp, accent = true) { panel = VPanel.SOUND },
                    VTool("Cambiar", Icons.Outlined.MusicNote) { panel = VPanel.SOUND },
                    VTool("Quitar", Icons.Outlined.Delete) { st.change { it.copy(music = null) }; musicSelected = false },
                )
                else -> listOf(
                    VTool("Editar", Icons.Outlined.ContentCut) { st.selectedClipId = clipAtPlayhead()?.id },
                    VTool("Añadir", Icons.Outlined.AddCircleOutline) {
                        addClips.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    VTool("Sacar foto", Icons.Outlined.PhotoCamera) { capturePhoto() },
                    VTool("Voz", Icons.Outlined.Mic) { startVoice() },
                    VTool("Audio", Icons.Outlined.MusicNote) { panel = VPanel.SOUND },
                    VTool("Duración fotos", Icons.Outlined.Timer) {
                        if (st.project.clips.none { it.isImage }) Toast.makeText(ctx, "Este montaje no tiene fotos", Toast.LENGTH_SHORT).show()
                        else panel = VPanel.ALL_PHOTOS
                    },
                    VTool("Subtítulos", Icons.Outlined.Subtitles) { panel = VPanel.SUBS },
                    VTool("Superponer", Icons.Outlined.PictureInPicture) {
                        pickPip.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    VTool("Texto", Icons.Outlined.TextFields) { panel = VPanel.TEXT },
                    VTool("Firma", Icons.Outlined.Draw) { panel = VPanel.FIRMA },
                    VTool("Emojis", Icons.Outlined.EmojiEmotions) { panel = VPanel.EMOJI },
                    VTool("Filtros", Icons.Outlined.Tune) { panel = VPanel.FILTER },
                    VTool("Formato", Icons.Outlined.AspectRatio) { panel = VPanel.FORMAT },
                    VTool("Capas", Icons.Outlined.Layers) { panel = VPanel.LAYERS },
                )
            }
            Row(Modifier.fillMaxWidth().background(C.Bg).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (clip != null || layer != null || musicSelected || voice != null) {
                    Column(
                        Modifier.clickable { clearSelection() }.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Outlined.ChevronLeft, "Volver", tint = C.AmberLight, modifier = Modifier.size(24.dp))
                        Text(
                            when {
                                clip != null -> "Clip ${st.project.clips.indexOfFirst { it.id == clip.id } + 1}"
                                layer != null -> if (layer.isSubtitle) "Subtítulo" else if (layer.type == LayerType.TEXT) "Texto" else if (layer.type == LayerType.PIP) "Superp." else "Capa"
                                voice != null -> "Voz"
                                else -> "Música"
                            },
                            color = C.AmberLight, fontSize = 10.sp,
                        )
                    }
                }
                LazyRow(Modifier.weight(1f)) {
                    items(tools.size) { i ->
                        val t = tools[i]
                        // El ancho se adapta al texto, así el icono queda siempre centrado sobre su nombre.
                        Column(
                            Modifier.widthIn(min = 66.dp).clickable(onClick = t.onClick).padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(t.icon, null, tint = if (t.accent) C.Amber else C.Soft, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(3.dp))
                            Text(
                                t.label, color = if (t.accent) C.Amber else C.Soft, fontSize = 10.sp,
                                maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }

    captured?.let { u ->
        DialogBox(onDismiss = { captured = null }) {
            Text("Foto guardada", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text("Está en la galería, en el álbum «jolunepa Studio», a la resolución del vídeo.", color = C.Soft, fontSize = 14.sp)
            Spacer(Modifier.height(14.dp))
            AmberButton("Editar y firmar la foto", modifier = Modifier.fillMaxWidth()) {
                captured = null
                saveProjectNow()
                onEditPhoto(u)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Ver la foto", modifier = Modifier.weight(1f), bg = C.Card2) {
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW).apply { setDataAndType(u, "image/jpeg"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) })
                    }
                }
                SoftButton("Seguir", modifier = Modifier.weight(1f), bg = C.Card2) { captured = null }
            }
        }
    }
    busy?.let { BusyDialog(it) }
    if (askExit) {
        ConfirmDialog(
            "¿Salir del editor? El proyecto se queda guardado en Inicio › Mis proyectos para seguir otro día.",
            "Salir",
            onDismiss = { askExit = false },
        ) {
            askExit = false
            saveProjectNow()
            onClose()
        }
    }
    if (showSave) VideoSaveDialog(st, onDismiss = { showSave = false }, onFinished = onClose)
}

@Composable
private fun TopChip(text: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(C.Card).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = C.Soft, fontSize = 12.sp, maxLines = 1)
        Text(" ▾", color = C.Soft, fontSize = 11.sp)
    }
}

@Composable
private fun VideoPreview(
    st: VideoState,
    surfaceView: SurfaceView,
    showSafe: Boolean,
    still: android.graphics.Bitmap? = null,
    framing: FramingUi? = null,
    onFraming: (Int, Float, Float, Float, Float, Float) -> Unit = { _, _, _, _, _, _ -> },
    onFramingEnd: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val (ow, oh) = st.project.outputSize(1080)
    val ratio = ow.toFloat() / oh
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxRatio = maxWidth.value / maxHeight.value
        val (wDp, hDp) = if (ratio > boxRatio) maxWidth to (maxWidth / ratio) else (maxHeight * ratio) to maxHeight
        Box(Modifier.size(wDp, hDp).background(Color.Black)) {
            if (still != null) {
                androidx.compose.foundation.Image(
                    still.asImageBitmap(), null, Modifier.fillMaxSize(),
                    contentScale = if (st.project.fill) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit,
                )
            } else {
                AndroidView(factory = { surfaceView }, modifier = Modifier.fillMaxSize())
            }
            val framingIdx = framing?.index ?: -1
            val gestures = if (framing != null) {
                Modifier.pointerInput("encuadre", framingIdx, wDp, hDp) {
                    val W = size.width.toFloat()
                    val H = size.height.toFloat()
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent()
                            val zoom = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            if (zoom != 1f || pan != Offset.Zero) {
                                val c = ev.calculateCentroid(useCurrent = false)
                                val cx = if (c == Offset.Unspecified) 0f else 2f * c.x / W - 1f
                                val cy = if (c == Offset.Unspecified) 0f else 1f - 2f * c.y / H
                                onFraming(framingIdx, cx, cy, 2f * pan.x / W, -2f * pan.y / H, zoom)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        onFramingEnd()
                    }
                }
            } else {
                Modifier.pointerInput(wDp, hDp) {
                    val W = size.width.toFloat()
                    val H = size.height.toFloat()
                    layerGestures(ctx, st, W, H, isActive = { it.activeAt(st.positionMs) }, onDragging = { st.draggingLayer = it })
                }
            }
            Canvas(Modifier.fillMaxSize().then(gestures)) {
                val W = size.width
                val H = size.height
                if (framing != null) {
                    val bmp = framing.bitmap
                    drawRect(Color.Black)
                    if (bmp != null) drawIntoCanvas { cv -> drawFramed(cv.nativeCanvas, bmp, framing.clip, framing.localUs, st.project.fill, W, H) }
                }
                val pos = st.positionMs
                val totalMsNow = st.project.totalUs / 1000
                val active = st.layers.filter { it.activeAt(pos) }.map { LayerAnim.apply(it, pos, totalMsNow) }
                val lum = st.lumMap
                drawIntoCanvas { c ->
                    LayerRender.drawAll(ctx, c.nativeCanvas, W, H, active, lum?.let { m -> { r: android.graphics.RectF -> Imaging.averageLum(m, r) } })
                }
                val sel = st.selected
                if (sel != null && sel.activeAt(pos)) {
                    val (hw, hh) = LayerRender.halfSize(ctx, sel, W)
                    drawIntoCanvas { c ->
                        val nc = c.nativeCanvas
                        nc.save()
                        nc.translate(sel.x * W, sel.y * H)
                        nc.rotate(sel.rotation)
                        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = 2.5f
                            color = 0xFFEF9F27.toInt()
                            pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 8f), 0f)
                        }
                        nc.drawRect(-hw, -hh, hw, hh, p)
                        nc.restore()
                    }
                }
                if (showSafe && st.draggingLayer && st.project.preset.safeZones) {
                    // Zonas que tapan los botones de la red (me gusta, comentarios, nombre…): más marcadas para que se vean bien.
                    val z = Color(0x73E24B4A)
                    val edge = Color(0xE6E24B4A)
                    val sw = 2.dp.toPx()
                    drawRect(z, Offset(0f, 0f), Size(W, H * 0.13f))
                    drawRect(z, Offset(0f, H * 0.78f), Size(W, H * 0.22f))
                    drawRect(z, Offset(W * 0.86f, H * 0.13f), Size(W * 0.14f, H * 0.65f))
                    drawLine(edge, Offset(0f, H * 0.13f), Offset(W, H * 0.13f), sw)
                    drawLine(edge, Offset(0f, H * 0.78f), Offset(W, H * 0.78f), sw)
                    drawLine(edge, Offset(W * 0.86f, H * 0.13f), Offset(W * 0.86f, H * 0.78f), sw)
                }
            }
        }
    }
}

/** Dibuja el fotograma con el recorte, el autozoom y el encuadre animado, igual que saldrá en el vídeo. */
private fun drawFramed(nc: android.graphics.Canvas, bmp: android.graphics.Bitmap, c: Clip, local: Long, fill: Boolean, W: Float, H: Float) {
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    val src: android.graphics.RectF
    val dst: android.graphics.RectF
    if (fill) {
        if (bw / bh > W / H) {
            val cw = bh * W / H
            val cx = (c.focusX * bw).coerceIn(cw / 2, bw - cw / 2)
            src = android.graphics.RectF(cx - cw / 2, 0f, cx + cw / 2, bh)
        } else {
            val ch = bw * H / W
            val cy = (c.focusY * bh).coerceIn(ch / 2, bh - ch / 2)
            src = android.graphics.RectF(0f, cy - ch / 2, bw, cy + ch / 2)
        }
        dst = android.graphics.RectF(0f, 0f, W, H)
    } else {
        src = android.graphics.RectF(0f, 0f, bw, bh)
        val s = minOf(W / bw, H / bh)
        dst = android.graphics.RectF((W - bw * s) / 2, (H - bh * s) / 2, (W + bw * s) / 2, (H + bh * s) / 2)
    }
    val m = android.graphics.Matrix()
    m.setRectToRect(src, dst, android.graphics.Matrix.ScaleToFit.FILL)
    if (c.flip) m.postScale(-1f, 1f, W / 2, H / 2)
    c.framingAt(local)?.let { f ->
        m.postScale(f.scale, f.scale, W / 2, H / 2)
        m.postTranslate(f.x * W / 2, -f.y * H / 2)
    }
    val (ms, mtx) = motionAt(c, local, c.outDurationUs)
    m.postScale(ms, ms, W / 2, H / 2)
    m.postTranslate(mtx * W / 2, 0f)
    if (c.effect == 5) m.postScale(-1f, 1f, W / 2, H / 2)
    nc.save()
    nc.clipRect(0f, 0f, W, H)
    nc.drawBitmap(bmp, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    nc.restore()
}

@Composable
private fun FramingPanel(st: VideoState, onSeek: (Long) -> Unit) {
    VCol {
        val posUs = st.positionMs * 1000
        val idx = st.project.clips.indices.lastOrNull { st.project.clipStartUs(it) <= posUs } ?: return@VCol
        val c = st.project.clips[idx]
        val startMs = st.project.clipStartUs(idx) / 1000
        val endMs = startMs + c.outDurationUs / 1000
        Text(
            "Para el vídeo en un momento y mueve la imagen de arriba: un dedo para desplazar, dos dedos para el zoom. " +
                "Luego ve a otro momento y vuelve a encuadrar: la app hace el movimiento suave de un punto a otro.",
            color = C.Soft, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("⏮ Ir al inicio (dónde empieza)", false) { onSeek(startMs) }
            Pill("Ir al final (dónde acaba) ⏭", false) { onSeek((endMs - 40).coerceAtLeast(startMs)) }
        }
        Spacer(Modifier.height(10.dp))
        if (c.frames.isEmpty()) {
            Text("Todavía no hay puntos en este clip.", color = C.Sub, fontSize = 12.sp)
        } else {
            Text(
                if (c.frames.size == 1) "1 punto: el encuadre es fijo en todo el clip." else "${c.frames.size} puntos: la imagen se mueve de uno a otro.",
                color = C.Sub, fontSize = 12.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                c.frames.sortedBy { it.atUs }.forEach { f ->
                    val here = kotlin.math.abs(f.atUs - (posUs - startMs * 1000)) <= 120_000
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(if (here) C.Amber else C.Card).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "◆ " + fmtMs(f.atUs / 1000) + " · " + String.format(java.util.Locale("es", "ES"), "%.1f×", f.scale),
                            color = if (here) C.OnAmber else C.Text, fontSize = 13.sp,
                            modifier = Modifier.clickable { onSeek(startMs + f.atUs / 1000) },
                        )
                        Text(
                            "✕", color = if (here) C.OnAmber else C.Soft, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                st.change { p -> p.copy(clips = p.clips.mapIndexed { i, x -> if (i == idx) x.copy(frames = x.frames - f) else x }) }
                            }.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Pill("Quitar todo el encuadre de este clip", false) {
                st.change { p -> p.copy(clips = p.clips.mapIndexed { i, x -> if (i == idx) x.copy(frames = emptyList()) else x }) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Dale a ▶ para ver el movimiento. Toca un punto para ir a él.", color = C.Sub, fontSize = 12.sp)
    }
}

fun fmtSpeed(s: Float): String = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().replace('.', ',')) + "×"
fun fmtSec(us: Long): String = String.format(java.util.Locale("es", "ES"), "%.1f s", us / 1_000_000f)

@Composable
private fun VCol(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
}

@Composable
private fun VAction(text: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(C.Card).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.AmberLight, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = C.Text, fontSize = 13.sp)
    }
}

@Composable
private fun SpeedPanel(st: VideoState) {
    VCol {
        val c = st.selectedClip ?: return@VCol
        Text("Velocidad del clip: ${fmtSpeed(c.speed)} · dura ${fmtSec(c.outDurationUs)}", color = C.Soft, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f).forEach { sp ->
                Pill(fmtSpeed(sp), c.speed == sp) { st.change { p -> p }; st.updateClip(c.id) { it.copy(speed = sp) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Menos de 1× es cámara lenta; más de 1×, cámara rápida.", color = C.Sub, fontSize = 12.sp)
    }
}

@Composable
private fun VolumePanel(st: VideoState) {
    VCol {
        val c = st.selectedClip ?: return@VCol
        LabeledSlider(
            "Volumen", c.volume, 0f..2f,
            { v -> st.beginEdit(); st.updateClip(c.id) { it.copy(volume = v, muted = false) } },
            { st.endEdit() },
        ) { "${(it * 100).toInt()} %" }
        Spacer(Modifier.height(8.dp))
        Pill(if (c.muted) "✓ Sin sonido" else "Quitar el sonido de este clip", c.muted) {
            st.change { p -> p }; st.updateClip(c.id) { it.copy(muted = !it.muted) }
        }
    }
}

@Composable
private fun DurationPanel(st: VideoState, onAll: () -> Unit) {
    VCol {
        val c = st.selectedClip ?: return@VCol
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(2, 3, 4, 5, 6, 8, 10).forEach { s ->
                val d = s * 1_000_000L
                Pill("$s s", c.srcDurationUs == d) {
                    st.change { pr -> pr }
                    st.updateClip(c.id) { it.copy(srcDurationUs = d, trimEndUs = d, frames = it.withFramesScaled(d)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LabeledSlider(
            "Duración", c.srcDurationUs / 1_000_000f, 0.5f..15f,
            { v -> st.beginEdit(); st.updateClip(c.id) { val d = (v * 1_000_000).toLong(); it.copy(srcDurationUs = d, trimEndUs = d, frames = it.withFramesScaled(d)) } },
            { st.endEdit() },
        ) { String.format(java.util.Locale("es", "ES"), "%.1f s", it) }
        Spacer(Modifier.height(8.dp))
        Text("También puedes alargarla arrastrando su borde derecho en la línea de tiempo.", color = C.Sub, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        val n = st.project.clips.count { it.isImage }
        if (n > 1) {
            SoftButton("Poner ${String.format(java.util.Locale("es", "ES"), "%.1f", c.srcDurationUs / 1_000_000f)} s a las $n fotos", Icons.Outlined.Timer, Modifier.fillMaxWidth()) {
                val d = c.srcDurationUs
                st.change { pr -> pr.copy(clips = pr.clips.map { if (it.isImage) it.copy(srcDurationUs = d, trimEndUs = d, frames = it.withFramesScaled(d)) else it }) }
            }
            Spacer(Modifier.height(6.dp))
            Pill("Más opciones para todas las fotos", false, onClick = onAll)
        }
    }
}

@Composable
private fun WindPanel(st: VideoState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sample by remember { mutableStateOf<FloatArray?>(null) }
    var loadingSample by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(-1) }
    DisposableEffect(Unit) { onDispose { WindPreview.stop() } }
    VCol {
        val c = st.selectedClip ?: return@VCol
        if (c.isImage) { Text("Las fotos no tienen sonido.", color = C.Sub, fontSize = 13.sp); return@VCol }
        val rate = 44100
        Text(
            "Quita el retumbar grave que hace el viento en el micrófono. El canto de las aves, que es más agudo, se mantiene.",
            color = C.Soft, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WIND_LEVELS.forEachIndexed { i, name ->
                Pill(name, c.wind == i) {
                    st.change { pr -> pr }
                    st.updateClip(c.id) { it.copy(wind = i) }
                    if (playing >= 0) sample?.let { WindPreview.play(it, rate, i); playing = i }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Compara antes de guardar")
        Spacer(Modifier.height(6.dp))
        fun listen(level: Int) {
            val s = sample
            if (s != null) { WindPreview.play(s, rate, level); playing = level; return }
            if (loadingSample) return
            loadingSample = true
            scope.launch {
                val pcm = withContext(Dispatchers.IO) { runCatching { AudioDecode.monoPcm(ctx, c.uri, rate, 8, c.trimStartUs) }.getOrNull() }
                loadingSample = false
                if (pcm == null || pcm.isEmpty()) {
                    Toast.makeText(ctx, "Este vídeo no tiene sonido", Toast.LENGTH_SHORT).show()
                } else {
                    sample = pcm; WindPreview.play(pcm, rate, level); playing = level
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton(if (loadingSample) "Cargando…" else "▶ Original", modifier = Modifier.weight(1f)) { listen(0) }
            AmberButton("▶ Sin viento", modifier = Modifier.weight(1f)) { listen(c.wind.coerceAtLeast(2)) }
        }
        Spacer(Modifier.height(6.dp))
        Text("Se escuchan los primeros 8 segundos del clip. En la vista previa del vídeo suena sin filtrar; el vídeo guardado sale ya limpio.", color = C.Sub, fontSize = 12.sp)
        val videos = st.project.clips.count { !it.isImage }
        if (videos > 1 && c.wind > 0) {
            Spacer(Modifier.height(10.dp))
            Pill("Aplicar «${WIND_LEVELS[c.wind]}» a los $videos vídeos", false) {
                st.change { pr -> pr.copy(clips = pr.clips.map { if (!it.isImage) it.copy(wind = c.wind) else it }) }
                Toast.makeText(ctx, "Aplicado a todos los vídeos", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun TransitionPanel(st: VideoState, index: Int) {
    VCol {
        val clips = st.project.clips
        if (index < 0 || index >= clips.size - 1) { Text("Toca el botón ⇄ que hay entre dos clips.", color = C.Sub, fontSize = 13.sp); return@VCol }
        val c = clips[index]
        Text("Entre el clip ${index + 1} y el ${index + 2}", color = C.Soft, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TRANSITIONS.forEachIndexed { i, name ->
                Pill(name, c.transition == i) { st.change { p -> p }; st.updateClip(c.id) { it.copy(transition = i) } }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when (c.transition) {
                1 -> "Funde a negro y vuelve a aparecer."
                2 -> "Se acerca rápido al final del clip y entra el siguiente."
                3 -> "Un destello blanco tapa el cambio de clip."
                4 -> "La imagen se desenfoca y aparece el siguiente clip."
                5 -> "El clip sale hacia la izquierda y el siguiente entra por la derecha."
                else -> "Corte directo, sin transición."
            },
            color = C.Sub, fontSize = 12.sp,
        )
        if (clips.size > 2) {
            Spacer(Modifier.height(10.dp))
            Pill("Poner «${TRANSITIONS[c.transition]}» en todas las uniones", false) {
                val t = c.transition
                st.change { p -> p.copy(clips = p.clips.mapIndexed { i, x -> if (i < p.clips.size - 1) x.copy(transition = t) else x }) }
            }
        }
    }
}

@Composable
private fun AnimPanel(st: VideoState) {
    VCol {
        val l = st.selected ?: return@VCol
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TEXT_ANIMS.forEachIndexed { i, name ->
                if (i == 3 && l.type != LayerType.TEXT) return@forEachIndexed
                Pill(name, l.anim == i) { st.pushHistory(); st.updateSelected { it.copy(anim = i) } }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when (l.anim) {
                1 -> "Aparece y desaparece poco a poco."
                2 -> "Entra desde abajo y sale hacia abajo."
                3 -> "Las letras aparecen una a una."
                4 -> "Aparece con un pequeño rebote."
                5 -> "Entra grande y se coloca en su tamaño."
                else -> "Aparece y desaparece de golpe."
            } + " Si dura todo el vídeo, se queda puesto al final.",
            color = C.Sub, fontSize = 12.sp,
        )
        val subs = st.layers.count { it.isSubtitle }
        if (l.isSubtitle && subs > 1) {
            Spacer(Modifier.height(10.dp))
            Pill("Aplicar a los $subs subtítulos", false) {
                st.pushHistory()
                val a = l.anim
                for (i in st.layers.indices) if (st.layers[i].isSubtitle) st.layers[i] = st.layers[i].copy(anim = a)
            }
        }
    }
}

/** Cambia de una vez lo que dura cada foto del montaje (los vídeos no se tocan). */
@Composable
private fun AllPhotosPanel(st: VideoState) {
    VCol {
        val photos = st.project.clips.filter { it.isImage }
        if (photos.isEmpty()) { Text("Este montaje no tiene fotos.", color = C.Sub, fontSize = 13.sp); return@VCol }
        val same = photos.map { it.srcDurationUs }.distinct().singleOrNull()
        var sec by remember { mutableStateOf((same ?: 3_000_000L) / 1_000_000f) }
        fun apply(s: Float) {
            val d = (s * 1_000_000).toLong()
            st.change { pr -> pr.copy(clips = pr.clips.map { if (it.isImage) it.copy(srcDurationUs = d, trimEndUs = d, frames = it.withFramesScaled(d)) else it }) }
        }
        Text(
            if (same != null) "Ahora las ${photos.size} fotos duran ${String.format(java.util.Locale("es", "ES"), "%.1f", same / 1_000_000f)} s cada una."
            else "Ahora tus ${photos.size} fotos tienen duraciones distintas.",
            color = C.Soft, fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(2, 3, 4, 5, 6, 8, 10).forEach { s ->
                Pill("$s s", same == s * 1_000_000L) { sec = s.toFloat(); apply(s.toFloat()) }
            }
        }
        Spacer(Modifier.height(6.dp))
        LabeledSlider("Cada foto", sec, 0.5f..15f, { sec = (it * 2).roundToInt() / 2f }, { apply(sec) }) {
            String.format(java.util.Locale("es", "ES"), "%.1f s", it)
        }
        Spacer(Modifier.height(6.dp))
        val total = st.project.clips.sumOf { if (it.isImage) (sec * 1_000_000).toLong() else it.outDurationUs } / 1_000_000f
        Text(
            "Con ${String.format(java.util.Locale("es", "ES"), "%.1f", sec)} s por foto, el vídeo dura unos ${total.roundToInt()} s. Los vídeos no cambian.",
            color = C.Sub, fontSize = 12.sp,
        )
    }
}

@Composable
private fun SoundPanel(st: VideoState, onRecord: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            Projects.persist(ctx, uri)
            scope.launch {
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: "Música"
                val m = withContext(Dispatchers.IO) { VideoEngine.probeAudio(ctx, uri, name) }
                if (m == null) Toast.makeText(ctx, "No se ha podido abrir ese audio", Toast.LENGTH_SHORT).show()
                else st.change { it.copy(music = m) }
            }
        }
    }
    VCol {
        val m = st.project.music
        SubTitle("Música de fondo")
        Spacer(Modifier.height(6.dp))
        if (m == null) {
            Text("Elige un MP3 o cualquier audio de tu móvil. Se repite si el vídeo es más largo.", color = C.Sub, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            VAction("Añadir música", Icons.Outlined.MusicNote) { pickAudio.launch(arrayOf("audio/*")) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, null, tint = C.AmberLight, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(m.name, color = C.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                VAction("Quitar", Icons.Outlined.Delete) { st.change { it.copy(music = null) } }
            }
            LabeledSlider(
                "Volumen", m.volume, 0f..1.5f,
                { v -> st.slide { p -> p.copy(music = p.music?.copy(volume = v)) } },
                { st.endEdit() },
            ) { "${(it * 100).toInt()} %" }
            VAction("Cambiar música", Icons.Outlined.MusicNote) { pickAudio.launch(arrayOf("audio/*")) }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Voz en off")
        Spacer(Modifier.height(6.dp))
        Text("Coloca la línea donde quieras empezar a hablar y pulsa grabar. Hay una cuenta atrás de 3 segundos.", color = C.Sub, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        VAction("Grabar voz aquí", Icons.Outlined.Mic, onRecord)
        if (st.project.voices.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Pill(if (st.project.duck) "✓ Bajar música y vídeo mientras hablo" else "Bajar música y vídeo mientras hablo", st.project.duck) {
                st.change { it.copy(duck = !it.duck) }
            }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Fundido del sonido")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(if (st.project.audioFadeIn) "✓ Al empezar" else "Al empezar", st.project.audioFadeIn) { st.change { it.copy(audioFadeIn = !it.audioFadeIn) } }
            Pill(if (st.project.audioFadeOut) "✓ Al terminar" else "Al terminar", st.project.audioFadeOut) { st.change { it.copy(audioFadeOut = !it.audioFadeOut) } }
        }
        Spacer(Modifier.height(8.dp))
        Text("El volumen de cada vídeo se cambia en la pestaña Clips.", color = C.Sub, fontSize = 12.sp)
    }
}

@Composable
private fun FilterPanel(st: VideoState, onAuto: () -> Unit) {
    VCol {
        AmberButton("Mejora automática", Icons.Outlined.AutoAwesome, Modifier.fillMaxWidth(), onClick = onAuto)
        Spacer(Modifier.height(10.dp))
        SubTitle("Filtro")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterPreset.entries.forEach { f -> Pill(f.label, st.project.filter == f) { st.change { it.copy(filter = f) } } }
        }
        Spacer(Modifier.height(8.dp))
        val a = st.project.adjust
        LabeledSlider("Brillo", a.brightness, -1f..1f, { v -> st.slide { it.copy(adjust = it.adjust.copy(brightness = v)) } }, { st.endEdit() })
        LabeledSlider("Contraste", a.contrast, -1f..1f, { v -> st.slide { it.copy(adjust = it.adjust.copy(contrast = v)) } }, { st.endEdit() })
        LabeledSlider("Saturación", a.saturation, -1f..1f, { v -> st.slide { it.copy(adjust = it.adjust.copy(saturation = v)) } }, { st.endEdit() })
        Spacer(Modifier.height(8.dp))
        SubTitle("Fundido a negro")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(if (st.project.videoFadeIn) "✓ Al empezar" else "Al empezar", st.project.videoFadeIn) { st.change { it.copy(videoFadeIn = !it.videoFadeIn) } }
            Pill(if (st.project.videoFadeOut) "✓ Al terminar" else "Al terminar", st.project.videoFadeOut) { st.change { it.copy(videoFadeOut = !it.videoFadeOut) } }
            Pill("Quitar todo", false) { st.change { it.copy(adjust = Adjust(), filter = FilterPreset.NONE, videoFadeIn = false, videoFadeOut = false) } }
        }
    }
}

@Composable
private fun FormatPanel(st: VideoState, showSafe: Boolean, onSafe: (Boolean) -> Unit) {
    VCol {
        SubTitle("¿Para dónde es?")
        Spacer(Modifier.height(6.dp))
        VideoPreset.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                row.forEach { pr ->
                    val sel = st.project.preset == pr
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (sel) C.Amber else C.Card)
                            .clickable { st.change { it.copy(preset = pr) } }.padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(pr.label, color = if (sel) C.OnAmber else C.Text, fontSize = 13.sp, maxLines = 1)
                        Text(
                            pr.sub + if (pr.w > 0) " · ${pr.w}×${pr.h}" else "",
                            color = if (sel) C.OnAmber else C.Sub, fontSize = 11.sp, maxLines = 1,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SubTitle("Si el vídeo no encaja")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Llenar recortando", st.project.fill) { st.change { it.copy(fill = true) } }
            Pill("Encajar entero", !st.project.fill) { st.change { it.copy(fill = false) } }
        }
        if (!st.project.fill) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Fondo negro", !st.project.blurBg) { st.change { it.copy(blurBg = false) } }
                Pill("Fondo desenfocado", st.project.blurBg) { st.change { it.copy(blurBg = true) } }
            }
            Text("Con fondo desenfocado, la parte que sobra se rellena con la misma imagen ampliada y borrosa, como en muchos reels.", color = C.Sub, fontSize = 12.sp)
        }
        if (st.project.preset.safeZones) {
            Spacer(Modifier.height(8.dp))
            Pill(if (showSafe) "✓ Avisar de las zonas tapadas" else "Avisar de las zonas tapadas", showSafe) { onSafe(!showSafe) }
            Text(
                "Mientras mueves la firma, un texto o un emoji con el dedo, se marcan en rojo las zonas donde suelen ir los botones, el nombre y el texto de la publicación. No salen en el vídeo guardado.",
                color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ChoicePanel(
    st: VideoState,
    options: List<String>,
    hint: String,
    current: (Clip) -> Int,
    set: (Clip, Int) -> Clip,
) {
    VCol {
        val c = st.selectedClip ?: return@VCol
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { i, label ->
                Pill(label, current(c) == i) { st.change { p -> p }; st.updateClip(c.id) { set(it, i) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(hint, color = C.Sub, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Pill("Aplicar a todos los clips", false) {
            val v = current(c)
            st.change { p -> p.copy(clips = p.clips.map { set(it, v) }) }
        }
    }
}

@Composable
private fun VoicePanel(st: VideoState) {
    VCol {
        val v = st.selectedVoice ?: return@VCol
        LabeledSlider(
            "Volumen", v.volume, 0f..2.5f,
            { x -> st.beginEdit(); st.updateVoice(v.id) { it.copy(volume = x) } },
            { st.endEdit() },
        ) { "${(it * 100).toInt()} %" }
        Spacer(Modifier.height(8.dp))
        Text("Empieza en ${fmtMs(v.startMs)} y dura ${fmtSec(v.outUs)}. Arrastra sus bordes en la línea de tiempo para recortarla.", color = C.Sub, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Pill(if (st.project.duck) "✓ Bajar música y vídeo mientras hablo" else "Bajar música y vídeo mientras hablo", st.project.duck) {
            st.change { it.copy(duck = !it.duck) }
        }
    }
}

@Composable
private fun SubtitlesPanel(st: VideoState, onAuto: () -> Unit, onSeek: (Long) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Layer?>(null) }
    VCol {
        AmberButton("Añadir subtítulo aquí", Icons.Outlined.Add, Modifier.fillMaxWidth()) { adding = true }
        Spacer(Modifier.height(8.dp))
        SoftButton("Subtítulos automáticos de mi voz", Icons.Outlined.AutoAwesome, Modifier.fillMaxWidth(), onClick = onAuto)
        Spacer(Modifier.height(6.dp))
        Text("Se pone en ${fmtMs(st.positionMs)} durante 3 segundos. Muévelo con el dedo en el vídeo y alarga su barra en la línea de tiempo.", color = C.Sub, fontSize = 12.sp)
        val subs = st.subtitles
        if (subs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SubTitle("Forma para todos")
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SUB_STYLES.forEach { ss ->
                    Pill(ss.label, false) {
                        st.pushHistory()
                        subs.forEach { sub -> st.updateLayer(sub.id) { ss.apply(it) } }
                    }
                }
            }
            val sel = st.selected
            if (sel != null && sel.isSubtitle) {
                Spacer(Modifier.height(6.dp))
                Pill("Poner todos en el sitio y tamaño de este", false) {
                    st.pushHistory()
                    subs.forEach { sub -> st.updateLayer(sub.id) { it.copy(x = sel.x, y = sel.y, size = sel.size, rotation = sel.rotation) } }
                }
            }
            Spacer(Modifier.height(10.dp))
            SubTitle("Tus subtítulos")
            Spacer(Modifier.height(4.dp))
            subs.forEach { sub ->
                val selected = sub.id == st.selectedId
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(C.Card)
                        .then(if (selected) Modifier.border(1.5.dp, C.Amber, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { st.selectedId = sub.id; onSeek(sub.startMs) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(fmtMs(sub.startMs), color = C.AmberLight, fontSize = 12.sp, modifier = Modifier.width(56.dp))
                    Text(sub.text.replace('\n', ' '), color = C.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.Edit, "Editar", tint = C.Soft, modifier = Modifier.size(20.dp).clickable { editing = sub })
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Outlined.Delete, "Borrar", tint = C.Soft, modifier = Modifier.size(20.dp).clickable { st.removeLayer(sub.id) })
                }
            }
        }
    }
    if (adding) {
        TextDialog("Subtítulo en ${fmtMs(st.positionMs)}", "", multiline = true, onDismiss = { adding = false }) { t ->
            adding = false
            st.addSubtitle(t)
        }
    }
    editing?.let { sub ->
        TextDialog("Editar subtítulo", sub.text, multiline = true, onDismiss = { editing = null }) { t ->
            editing = null
            st.pushHistory()
            st.updateLayer(sub.id) { it.copy(text = t) }
        }
    }
}

@Composable
fun VideoSaveDialog(st: VideoState, onDismiss: () -> Unit, onFinished: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var res by remember { mutableStateOf(st.quality) }
    var fps30 by remember { mutableStateOf(false) }
    var asTemplate by remember { mutableStateOf(false) }
    var tName by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var result by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    progress?.let {
        BusyDialog("Guardando vídeo… ${(it * 100).toInt()} %\nNo cierres la app.", it)
        return
    }

    DialogBox(onDismiss = { if (result == null) onDismiss() }) {
        val r = result
        if (r != null) {
            Text("Vídeo guardado", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text("Está en Películas › jolunepa Studio.", color = C.Soft, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            SoftButton("Compartir", modifier = Modifier.fillMaxWidth(), bg = C.Card2) {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, r)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(i, "Compartir vídeo"))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Seguir editando", modifier = Modifier.weight(1f), bg = C.Card2) { result = null; onDismiss() }
                AmberButton("Inicio", modifier = Modifier.weight(1f), onClick = onFinished)
            }
            return@DialogBox
        }
        Text("Guardar vídeo", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text(st.project.preset.label + " · dura " + fmtSec(st.project.totalUs), color = C.Sub, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        SubTitle("Calidad")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("720p", res == 720) { res = 720 }
            Pill("1080p", res == 1080) { res = 1080 }
            Pill("4K", res == 2160) { res = 2160 }
        }
        if (res == 2160) Text("El 4K tarda más y pesa mucho; algunos móviles no lo admiten.", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(12.dp))
        SubTitle("Fluidez")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Como el vídeo (hasta 60 fps)", !fps30) { fps30 = false }
            Pill("30 fps", fps30) { fps30 = true }
        }
        Spacer(Modifier.height(12.dp))
        Pill(if (asTemplate) "✓ Guardar como plantilla" else "Guardar también como plantilla", asTemplate) { asTemplate = !asTemplate }
        if (asTemplate) {
            Spacer(Modifier.height(8.dp))
            InputField(tName, "Nombre de la plantilla") { tName = it }
        }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = C.Danger, fontSize = 13.sp) }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Cancelar", modifier = Modifier.weight(1f), bg = C.Card2, onClick = onDismiss)
            AmberButton("Guardar", modifier = Modifier.weight(1f)) {
                if (asTemplate) {
                    Store.saveTemplate(
                        ctx, tName.ifBlank { "Mi plantilla" }, st.project.preset.aspect(),
                        st.layers.filter { it.type != LayerType.PIP && !it.isSubtitle }.map { it.copy(startMs = 0, endMs = -1) },
                    )
                }
                progress = 0f
                error = null
                scope.launch {
                    val out = runCatching {
                        VideoEngine.export(ctx, st.project, st.layers.toList(), VideoExportOptions(res, fps30), st.lumMap) { p -> progress = p }
                    }
                    progress = null
                    out.onSuccess {
                        result = it
                        st.dirty = false
                        if (VideoEngine.pipFailed) Toast.makeText(ctx, "Este móvil no ha podido hacer la superposición: el vídeo se ha guardado sin ella.", Toast.LENGTH_LONG).show()
                        if (VideoEngine.shadersFailed) Toast.makeText(ctx, "Este móvil no ha podido hacer el desenfoque, el grano o el fondo desenfocado: el vídeo se ha guardado sin ellos.", Toast.LENGTH_LONG).show()
                    }
                    out.onFailure { error = "No se ha podido guardar el vídeo. Prueba con menos calidad. (${it.message})" }
                }
            }
        }
    }
}
