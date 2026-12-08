package es.jolunepa.studio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/** Descarga el audio de un enlace (YouTube, TikTok, Instagram, Facebook…) con yt-dlp. */
object LinkAudio {
    private var ready = false
    private const val PREFS = "descargador"
    private const val KEY_UPDATED = "actualizado"
    const val JOB = "descarga-audio"

    data class Info(val title: String, val author: String, val durationS: Int, val thumb: Bitmap?, val site: String)

    fun extractUrl(text: String?): String? =
        text?.let { Regex("https?://\\S+").find(it)?.value?.trimEnd('.', ',', ')', '»', '"') }

    fun siteOf(url: String): String {
        val u = url.lowercase()
        return when {
            "youtu" in u -> "YouTube"
            "tiktok" in u -> "TikTok"
            "instagram" in u -> "Instagram"
            "facebook" in u || "fb.watch" in u -> "Facebook"
            "vimeo" in u -> "Vimeo"
            "x.com" in u || "twitter" in u -> "X"
            else -> "Web"
        }
    }

    /** Prepara el descargador y, si hace más de 2 días, lo pone al día (YouTube cambia a menudo). */
    suspend fun prepare(ctx: Context, status: (String) -> Unit) = withContext(Dispatchers.IO) {
        if (!ready) {
            status("Preparando el descargador…")
            YoutubeDL.getInstance().init(ctx.applicationContext)
            FFmpeg.getInstance().init(ctx.applicationContext)
            ready = true
        }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_UPDATED, 0L)
        if (System.currentTimeMillis() - last > 2L * 24 * 3600 * 1000) {
            status("Actualizando el descargador…")
            val ok = runCatching { YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel.STABLE) }.isSuccess
            if (ok) prefs.edit().putLong(KEY_UPDATED, System.currentTimeMillis()).apply()
        }
    }

    suspend fun info(url: String): Info = withContext(Dispatchers.IO) {
        val req = YoutubeDLRequest(url).apply { addOption("--no-playlist") }
        val v = YoutubeDL.getInstance().getInfo(req)
        val thumb = v.thumbnail?.let { t ->
            runCatching {
                val c = URL(t).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        Info(
            title = (v.title ?: v.fulltitle ?: "Audio").trim(),
            author = v.uploader ?: "",
            durationS = v.duration,
            thumb = thumb,
            site = siteOf(url),
        )
    }

    /** Descarga y convierte a MP3. Devuelve el archivo temporal. */
    suspend fun download(
        ctx: Context, url: String, kbps: Int, fromS: Int?, toS: Int?,
        progress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "descargas").apply { deleteRecursively(); mkdirs() }
        val req = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("-f", "bestaudio/best")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "${kbps}K")
            addOption("--add-metadata")
            addOption("-o", dir.absolutePath + "/%(title).80B.%(ext)s")
            if (fromS != null && toS != null) addOption("--download-sections", "*$fromS-$toS")
        }
        YoutubeDL.getInstance().execute(req, JOB) { p, _, _ -> if (p >= 0) progress(p / 100f) }
        dir.listFiles()?.filter { it.extension.equals("mp3", true) }?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("No se ha creado el MP3")
    }

    /** Descarga el vídeo en MP4 (con el sonido). maxHeight = null: la mejor calidad que haya. */
    suspend fun downloadVideo(
        ctx: Context, url: String, maxHeight: Int?, fromS: Int?, toS: Int?,
        progress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "descargas").apply { deleteRecursively(); mkdirs() }
        val h = maxHeight?.let { "[height<=$it]" } ?: ""
        val req = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            // Primero MP4 con sonido AAC (lo que mejor lee el móvil y la app); si no hay, lo mejor que haya.
            addOption("-f", "bv*$h[ext=mp4]+ba[ext=m4a]/b$h[ext=mp4]/bv*$h+ba/b$h/best")
            addOption("--merge-output-format", "mp4")
            addOption("--add-metadata")
            addOption("-o", dir.absolutePath + "/%(title).80B.%(ext)s")
            if (fromS != null && toS != null) {
                addOption("--download-sections", "*$fromS-$toS")
                addOption("--force-keyframes-at-cuts")
            }
        }
        YoutubeDL.getInstance().execute(req, JOB) { p, _, _ -> if (p >= 0) progress(p / 100f) }
        dir.listFiles()?.filter { it.extension.lowercase() in listOf("mp4", "mkv", "webm", "mov") && !it.name.endsWith(".part") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("No se ha creado el vídeo")
    }

    /** Copia el vídeo a Películas/jolunepa Studio (aparece en la galería). */
    suspend fun saveToMovies(ctx: Context, tmp: File, title: String): Uri = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "video" }
        val ext = tmp.extension.lowercase().ifBlank { "mp4" }
        val mime = when (ext) { "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"; else -> "video/mp4" }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$clean.$ext")
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.TITLE, title)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/jolunepa Studio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("No se ha podido guardar el vídeo")
        r.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            r.update(uri, values, null, null)
        }
        tmp.delete()
        uri
    }

    fun cancel() { runCatching { YoutubeDL.getInstance().destroyProcessById(JOB) } }

    /** Copia el MP3 a Música/jolunepa Studio. */
    suspend fun saveToMusic(ctx: Context, tmp: File, title: String): Uri = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "audio" }
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$clean.mp3")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/jolunepa Studio")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("No se ha podido guardar en Música")
        r.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            r.update(uri, values, null, null)
        }
        tmp.delete()
        uri
    }

    fun friendlyError(e: Throwable): String {
        val m = (e.message ?: "").lowercase()
        return when {
            "private" in m -> "Ese vídeo es privado y no se puede descargar."
            "sign in" in m || "login" in m || "cookies" in m -> "Esa plataforma pide iniciar sesión para ese vídeo, así que no se puede descargar."
            "unsupported url" in m -> "Ese enlace no es compatible. Copia el enlace del vídeo concreto."
            "unable to download" in m || "network" in m || "resolve" in m || "timed out" in m -> "No hay conexión o la plataforma no responde. Inténtalo de nuevo."
            "unavailable" in m -> "Ese vídeo no está disponible."
            else -> "No se ha podido descargar. Puede que la plataforma haya cambiado: inténtalo más tarde, el descargador se actualiza solo."
        }
    }
}

private fun fmtS(s: Int): String = "%d:%02d".format(s / 60, s % 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioLinkScreen(
    initialUrl: String?,
    onBack: () -> Unit,
    onUseInVideo: (List<Uri>, Uri) -> Unit,
    onReel: (Uri) -> Unit,
    onEditVideo: (Uri) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf(initialUrl ?: "") }
    var info by remember { mutableStateOf<LinkAudio.Info?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var kbps by remember { mutableStateOf(192) }
    var trim by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf(0f..1f) }
    var saved by remember { mutableStateOf<Uri?>(null) }
    var savedVideo by remember { mutableStateOf<Uri?>(null) }
    val prefs = remember { ctx.getSharedPreferences("descargador", Context.MODE_PRIVATE) }
    // 0 = audio MP3, 1 = vídeo MP4 (se recuerda la última elección)
    var mode by remember { mutableStateOf(prefs.getInt("modo", 1)) }
    var maxH by remember { mutableStateOf(prefs.getInt("altura", 1080)) }
    var downloading by remember { mutableStateOf(false) }

    BackHandler {
        if (downloading) LinkAudio.cancel()
        onBack()
    }

    val pickVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        val m = saved
        if (uris.isNotEmpty() && m != null) onUseInVideo(uris, m)
    }

    fun search() {
        val u = LinkAudio.extractUrl(url)
        if (u == null) { error = "Pega un enlace que empiece por https://"; return }
        url = u
        error = null; info = null; saved = null; savedVideo = null
        scope.launch {
            try {
                LinkAudio.prepare(ctx) { status = it }
                status = "Buscando el vídeo…"
                val i = LinkAudio.info(u)
                info = i
                range = 0f..i.durationS.toFloat().coerceAtLeast(1f)
                trim = false
            } catch (e: Throwable) {
                error = LinkAudio.friendlyError(e)
            }
            status = null
        }
    }

    fun download() {
        val i = info ?: return
        scope.launch {
            downloading = true
            error = null
            try {
                status = "Descargando…"
                progress = 0f
                val from = if (trim) range.start.roundToInt() else null
                val to = if (trim) range.endInclusive.roundToInt() else null
                if (mode == 1) {
                    val f = LinkAudio.downloadVideo(ctx, url, maxH.takeIf { it > 0 }, from, to) { p -> progress = p; status = "Descargando vídeo… ${(p * 100).roundToInt()} %" }
                    status = "Guardando en la galería…"
                    progress = null
                    savedVideo = LinkAudio.saveToMovies(ctx, f, i.title)
                } else {
                    val f = LinkAudio.download(ctx, url, kbps, from, to) { p -> progress = p; status = "Descargando… ${(p * 100).roundToInt()} %" }
                    status = "Guardando en Música…"
                    progress = null
                    saved = LinkAudio.saveToMusic(ctx, f, i.title)
                }
            } catch (e: Throwable) {
                if (e !is com.yausername.youtubedl_android.YoutubeDL.CanceledException) error = LinkAudio.friendlyError(e)
            }
            status = null; progress = null; downloading = false
        }
    }

    LaunchedEffect(Unit) { if (initialUrl != null) search() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TopBar("Descargar de un enlace", onBack = { if (downloading) LinkAudio.cancel(); onBack() })
        Spacer(Modifier.height(8.dp))
        Text("Pega el enlace de un vídeo de YouTube, TikTok, Instagram o Facebook y descárgalo en vídeo MP4 o solo el audio en MP3. También puedes compartirlo desde su app y elegir «jl Studio».", color = C.Soft, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Vídeo MP4", mode == 1) { mode = 1; prefs.edit().putInt("modo", 1).apply() }
            Pill("Solo audio MP3", mode == 0) { mode = 0; prefs.edit().putInt("modo", 0).apply() }
        }
        Spacer(Modifier.height(12.dp))

        // Campo del enlace
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Link, null, tint = C.Amber, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (url.isEmpty()) Text("https://youtu.be/…", color = C.Sub, fontSize = 14.sp)
                BasicTextField(
                    value = url, onValueChange = { url = it; error = null },
                    singleLine = true,
                    textStyle = TextStyle(color = C.Text, fontSize = 14.sp),
                    cursorBrush = SolidColor(C.Amber),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            Pill("Pegar", false) {
                val t = clipboard.getText()?.text
                val u = LinkAudio.extractUrl(t)
                if (u != null) { url = u; search() } else Toast.makeText(ctx, "No hay ningún enlace copiado", Toast.LENGTH_SHORT).show()
            }
        }
        Spacer(Modifier.height(10.dp))
        if (info == null && status == null) {
            AmberButton("Buscar", Icons.Outlined.Search, Modifier.fillMaxWidth()) { search() }
        }

        error?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = C.Danger, fontSize = 14.sp)
        }

        status?.let {
            Spacer(Modifier.height(14.dp))
            Text(it, color = C.Soft, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            val p = progress
            if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = C.Amber, trackColor = C.Card)
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = C.Amber, trackColor = C.Card)
            if (downloading) {
                Spacer(Modifier.height(10.dp))
                SoftButton("Cancelar", modifier = Modifier.fillMaxWidth()) { LinkAudio.cancel() }
            }
        }

        info?.let { i ->
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 96.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)).background(C.Card2), contentAlignment = Alignment.Center) {
                    val b = i.thumb
                    if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.MusicNote, null, tint = C.Soft)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(i.title, color = C.Text, fontSize = 15.sp, maxLines = 2)
                    val parts = listOf(i.site, i.author, if (i.durationS > 0) fmtS(i.durationS) else "").filter { it.isNotBlank() }
                    Text(parts.joinToString(" · "), color = C.Sub, fontSize = 12.sp, maxLines = 1)
                }
            }

            if (saved == null && savedVideo == null && !downloading) {
                Spacer(Modifier.height(14.dp))
                if (mode == 1) {
                    SubTitle("Calidad del vídeo")
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(480 to "480p", 720 to "720p", 1080 to "1080p", 0 to "La mejor").forEach { (hh, label) ->
                            Pill(label, maxH == hh) { maxH = hh; prefs.edit().putInt("altura", hh).apply() }
                        }
                    }
                    Text("Si el vídeo no tiene esa calidad, se baja la más cercana por debajo.", color = C.Sub, fontSize = 12.sp)
                } else {
                    SubTitle("Calidad del MP3")
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(128, 192, 320).forEach { k -> Pill("$k kbps", kbps == k) { kbps = k } }
                    }
                }
                if (i.durationS > 2) {
                    Spacer(Modifier.height(12.dp))
                    SubTitle(if (mode == 1) "Parte del vídeo" else "Parte del audio")
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Entero", !trim) { trim = false }
                        Pill("Solo un trozo", trim) { trim = true }
                    }
                    if (trim) {
                        Spacer(Modifier.height(4.dp))
                        RangeSlider(
                            value = range,
                            onValueChange = { range = it },
                            valueRange = 0f..i.durationS.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = C.Amber, activeTrackColor = C.Amber, inactiveTrackColor = C.Card2),
                        )
                        Text(
                            "De ${fmtS(range.start.roundToInt())} a ${fmtS(range.endInclusive.roundToInt())} · ${fmtS((range.endInclusive - range.start).roundToInt())}",
                            color = C.Soft, fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                AmberButton(if (mode == 1) "Descargar vídeo" else "Descargar MP3", Icons.Outlined.Download, Modifier.fillMaxWidth()) { download() }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (mode == 1) "Úsalo con tus propios vídeos o con permiso de su autor. Algunos vídeos de Instagram o Facebook piden iniciar sesión y no se pueden bajar."
                    else "Úsalo con tus propios vídeos o con música libre. Las canciones con derechos pueden hacer que Instagram o YouTube silencien tu vídeo.",
                    color = C.Sub, fontSize = 12.sp,
                )
            }
        }

        savedVideo?.let { v ->
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.CheckCircle, null, tint = C.Sub, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Vídeo guardado en la galería", color = C.Text, fontSize = 15.sp)
                    Text("Carpeta Movies › jolunepa Studio", color = C.Sub, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            AmberButton("Editar en el editor de vídeo", Icons.Outlined.Movie, Modifier.fillMaxWidth()) { onEditVideo(v) }
            Spacer(Modifier.height(8.dp))
            SoftButton("Ver el vídeo", Icons.Outlined.PlayArrow, Modifier.fillMaxWidth()) {
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(v, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { Toast.makeText(ctx, "No hay ninguna app para ver vídeos", Toast.LENGTH_SHORT).show() }
            }
            Spacer(Modifier.height(8.dp))
            SoftButton("Descargar otro", Icons.Outlined.ContentPaste, Modifier.fillMaxWidth()) {
                url = ""; info = null; saved = null; savedVideo = null; error = null
            }
        }

        saved?.let { m ->
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.CheckCircle, null, tint = C.Sub, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Guardado en Música", color = C.Text, fontSize = 15.sp)
                    Text("Carpeta Música › jolunepa Studio", color = C.Sub, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            AmberButton("Usar como música en un vídeo", Icons.Outlined.Movie, Modifier.fillMaxWidth()) {
                pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }
            Spacer(Modifier.height(8.dp))
            SoftButton("Hacer un reel automático", Icons.Outlined.AutoAwesome, Modifier.fillMaxWidth()) { onReel(m) }
            Spacer(Modifier.height(8.dp))
            SoftButton("Escuchar", Icons.Outlined.PlayArrow, Modifier.fillMaxWidth()) {
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(m, "audio/mpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { Toast.makeText(ctx, "No hay ninguna app para escuchar audio", Toast.LENGTH_SHORT).show() }
            }
            Spacer(Modifier.height(8.dp))
            SoftButton("Descargar otro", Icons.Outlined.ContentPaste, Modifier.fillMaxWidth()) {
                url = ""; info = null; saved = null; error = null
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
