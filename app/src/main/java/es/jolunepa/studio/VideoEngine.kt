package es.jolunepa.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Volumen, fundidos y bajada automática del sonido mientras habla la voz en off. */
class GainAudioProcessor(
    private val volume: Float,
    private val fadeInUs: Long = 0,
    private val fadeOutUs: Long = 0,
    private val totalUs: Long = 0,
    private val offsetUs: Long = 0,
    private val ducks: List<LongRange> = emptyList(),
    private val duckLevel: Float = 0.25f,
) : BaseAudioProcessor() {
    private var frames = 0L
    private val rampUs = 250_000L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (volume == 1f && fadeInUs <= 0 && fadeOutUs <= 0 && ducks.isEmpty()) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    private fun duckFactor(t: Long): Float {
        var f = 1f
        for (r in ducks) {
            val d = when {
                t in r -> 0L
                t < r.first -> r.first - t
                else -> t - r.last
            }
            if (d < rampUs) f = minOf(f, duckLevel + (1f - duckLevel) * d / rampUs)
        }
        return f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val fmt = inputAudioFormat
        val bpf = fmt.bytesPerFrame
        val n = inputBuffer.remaining() / bpf
        val out = replaceOutputBuffer(n * bpf)
        for (i in 0 until n) {
            val local = frames * 1_000_000L / fmt.sampleRate
            val tUs = offsetUs + local
            var g = volume
            if (fadeInUs > 0 && tUs < fadeInUs) g *= tUs.toFloat() / fadeInUs
            if (fadeOutUs > 0 && totalUs > 0 && tUs > totalUs - fadeOutUs) {
                g *= ((totalUs - tUs).toFloat() / fadeOutUs).coerceIn(0f, 1f)
            }
            if (ducks.isNotEmpty()) g *= duckFactor(tUs)
            for (ch in 0 until fmt.channelCount) {
                if (fmt.encoding == C.ENCODING_PCM_16BIT) {
                    val s = inputBuffer.short
                    out.putShort((s * g).roundToInt().coerceIn(-32768, 32767).toShort())
                } else {
                    out.putFloat(inputBuffer.float * g)
                }
            }
            frames++
        }
        out.flip()
    }

    override fun onFlush() {
        frames = 0
    }

    override fun onReset() {
        frames = 0
    }
}

class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

/** Fundido a negro al principio, al final y en las transiciones entre clips. */
class FadeMatrix(
    private val totalUs: Long,
    private val fadeIn: Boolean,
    private val fadeOut: Boolean,
    private val boundariesUs: List<Long> = emptyList(),
) : RgbMatrix {
    private val fadeUs = 800_000L
    private val dipUs = 450_000L
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        var f = 1f
        if (fadeIn && presentationTimeUs < fadeUs) f = presentationTimeUs.toFloat() / fadeUs
        if (fadeOut && presentationTimeUs > totalUs - fadeUs) f = minOf(f, ((totalUs - presentationTimeUs).toFloat() / fadeUs))
        for (b in boundariesUs) {
            val d = abs(presentationTimeUs - b)
            if (d < dipUs) f = minOf(f, d.toFloat() / dipUs)
        }
        f = f.coerceIn(0f, 1f)
        return floatArrayOf(
            f, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, f, 0f,
            0f, 0f, 0f, 1f,
        )
    }
}

/** Desplaza la imagen para que, al recortar, quede centrado el punto elegido (el ave). */
class FocusShift(srcAspect: Float, outAspect: Float, fx: Float, fy: Float) : androidx.media3.effect.MatrixTransformation {
    private val m = android.graphics.Matrix().apply {
        if (srcAspect > outAspect) {
            val wf = outAspect / srcAspect
            val cx = fx.coerceIn(wf / 2, 1 - wf / 2)
            postTranslate((0.5f - cx) * 2f, 0f)
        } else {
            val hf = srcAspect / outAspect
            val cy = fy.coerceIn(hf / 2, 1 - hf / 2)
            postTranslate(0f, (cy - 0.5f) * 2f)
        }
    }

    override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix = m
}

/** Ventanas de tiempo de cada clip en el vídeo final. */
class ClipWindows(p: VideoProject) {
    val starts: LongArray
    val ends: LongArray
    val clips: List<Clip> = p.clips

    init {
        var t = 0L
        starts = LongArray(p.clips.size)
        ends = LongArray(p.clips.size)
        p.clips.forEachIndexed { i, c ->
            starts[i] = t
            t += c.outDurationUs
            ends[i] = t
        }
    }

    fun indexAt(t: Long): Int {
        for (i in starts.indices) if (t >= starts[i] && t < ends[i]) return i
        return starts.size - 1
    }
}

/**
 * Parte de la imagen que queda a la vista al recortar a la forma del vídeo (1 = todo).
 * Devuelve (fracción visible en ancho, en alto, desplazamiento del centro por el «encuadre en el ave» en X, en Y),
 * todo en unidades de pantalla del vídeo final.
 */
fun cropInfo(c: Clip, outAspect: Float, fill: Boolean): FloatArray {
    if (!fill || c.displayW <= 0 || c.displayH <= 0) return floatArrayOf(1f, 1f, 0f, 0f)
    val sa = c.displayW.toFloat() / c.displayH
    return if (sa > outAspect) {
        val wf = outAspect / sa
        val cx = c.focusX.coerceIn(wf / 2, 1 - wf / 2)
        floatArrayOf(wf, 1f, (0.5f - cx) * 2f / wf, 0f)
    } else {
        val hf = sa / outAspect
        val cy = c.focusY.coerceIn(hf / 2, 1 - hf / 2)
        floatArrayOf(1f, hf, 0f, (cy - 0.5f) * 2f / hf)
    }
}

/**
 * Encuadre animado de un clip. Va antes del recorte, así se puede mover por toda la imagen
 * (por ejemplo, recorrer de lado a lado un vídeo horizontal dentro de un reel vertical).
 */
class ClipFraming(private val w: ClipWindows, private val index: Int, private val wf: Float, private val hf: Float) :
    androidx.media3.effect.MatrixTransformation {
    override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
        val m = android.graphics.Matrix()
        val c = w.clips.getOrNull(index) ?: return m
        val local = (presentationTimeUs - w.starts[index]).coerceIn(0, c.outDurationUs)
        c.framingAt(local)?.let { f ->
            m.postScale(f.scale, f.scale)
            m.postTranslate(f.x * wf, f.y * hf)
        }
        return m
    }
}

/** Zoom y desplazamiento horizontal del autozoom en un momento del clip. */
fun motionAt(c: Clip, local: Long, len: Long): Pair<Float, Float> {
    val p = (local.toFloat() / len.coerceAtLeast(1)).coerceIn(0f, 1f)
    var scale = 1f
    var tx = 0f
    when (c.motion) {
        1 -> scale = 1f + 0.18f * p
        2 -> scale = 1.18f - 0.18f * p
        3 -> { scale = 1.15f; tx = 0.13f - 0.26f * p }
        4 -> { scale = 1.15f; tx = -0.13f + 0.26f * p }
    }
    return scale to tx
}

/**
 * Autozoom, efectos de movimiento de cada clip (zoom de golpe, pulso, espejo, temblor, latido, giro)
 * y las transiciones «Zoom» y «Deslizar».
 */
class ClipMotion(
    private val w: ClipWindows,
    private val aspect: Float = 1f,
    private val beatUs: Long = 500_000L,
    private val firstBeatUs: Long = 0L,
) : androidx.media3.effect.MatrixTransformation {
    private val transUs = 400_000L

    override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
        val m = android.graphics.Matrix()
        val i = w.indexAt(presentationTimeUs)
        if (i < 0) return m
        val c = w.clips[i]
        val len = (w.ends[i] - w.starts[i]).coerceAtLeast(1)
        val local = presentationTimeUs - w.starts[i]
        val p = (local.toFloat() / len).coerceIn(0f, 1f)
        var scale = 1f
        var tx = 0f
        var ty = 0f
        var rot = 0f
        when (c.motion) {
            1 -> scale = 1f + 0.18f * p
            2 -> scale = 1.18f - 0.18f * p
            3 -> { scale = 1.15f; tx = 0.13f - 0.26f * p }
            4 -> { scale = 1.15f; tx = -0.13f + 0.26f * p }
        }
        when (c.effect) {
            6 -> if (local < 500_000) scale *= 1.25f - 0.25f * (local / 500_000f)
            7 -> scale *= 1f + 0.035f * (1f - kotlin.math.cos(local / 1_000_000.0 * Math.PI * 2 / 0.7).toFloat()) / 2f * 2f
            9 -> {
                // Temblor: sacudida corta al empezar el clip que se va calmando.
                val k = (1f - local / 700_000f).coerceIn(0f, 1f)
                val s = local / 1_000_000.0
                scale *= 1.06f
                tx += (0.035f * k * kotlin.math.sin(s * 57.0).toFloat())
                ty += (0.03f * k * kotlin.math.sin(s * 43.0 + 1.3).toFloat())
            }
            10 -> {
                // Latido al ritmo de la música: golpe rápido en cada pulso que se suaviza.
                val ph = (((presentationTimeUs - firstBeatUs) % beatUs + beatUs) % beatUs).toFloat() / beatUs
                scale *= 1f + 0.05f * kotlin.math.exp(-ph * 7f)
            }
            11 -> {
                // Giro suave mientras se acerca un poco.
                rot = -3f + 6f * p
                scale *= 1.1f + 0.06f * p
            }
        }
        // Transiciones con el clip anterior (entrada) y con el siguiente (salida).
        val prevT = if (i > 0) w.clips[i - 1].transition else 0
        val nextT = if (i < w.clips.size - 1) c.transition else 0
        val toEnd = len - local
        if (nextT == 2 && toEnd < transUs) {
            val u = 1f - toEnd.toFloat() / transUs
            scale *= 1f + 0.7f * u * u
        }
        if (prevT == 2 && local < transUs) {
            val v = 1f - local.toFloat() / transUs
            scale *= 1f + 0.35f * v * v
        }
        if (nextT == 5 && toEnd < transUs) {
            val u = 1f - toEnd.toFloat() / transUs
            tx -= 2f * u * u
        }
        if (prevT == 5 && local < transUs) {
            val v = 1f - local.toFloat() / transUs
            tx += 2f * v * v
        }
        if (rot != 0f) {
            // Giro sin deformar: se pasa a proporciones reales, se gira y se vuelve.
            m.postScale(aspect, 1f)
            m.postRotate(rot)
            m.postScale(1f / aspect, 1f)
        }
        m.postScale(scale, scale)
        m.postTranslate(tx, ty)
        if (c.effect == 5) m.postScale(-1f, 1f)
        return m
    }

    companion object {
        fun needed(p: VideoProject): Boolean = p.clips.withIndex().any { (i, c) ->
            c.motion != 0 || c.effect in listOf(5, 6, 7, 9, 10, 11) || c.frames.isNotEmpty() ||
                (i < p.clips.size - 1 && c.transition in listOf(2, 5))
        }
    }
}

/** Efectos de color de cada clip (sepia, blanco y negro, parpadeo). */
class ClipColor(private val w: ClipWindows) : RgbMatrix {
    private val identity = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

    /** Pasa una matriz 3x3 (por filas) a 4x4 por columnas. */
    private fun m3(r: FloatArray): FloatArray = floatArrayOf(
        r[0], r[3], r[6], 0f,
        r[1], r[4], r[7], 0f,
        r[2], r[5], r[8], 0f,
        0f, 0f, 0f, 1f,
    )

    /** Mezcla con blanco: f = 0 nada, 1 todo blanco (la 4.ª columna suma porque alfa = 1). */
    private fun flash(base: FloatArray, f: Float): FloatArray {
        if (f <= 0f) return base
        val k = 1f - f
        val out = base.copyOf()
        for (r in 0 until 3) for (col in 0 until 3) out[col * 4 + r] = base[col * 4 + r] * k
        out[12] = f; out[13] = f; out[14] = f
        return out
    }

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val i = w.indexAt(presentationTimeUs)
        if (i < 0) return identity
        val local = presentationTimeUs - w.starts[i]
        val c = w.clips[i]
        var f = 0f
        // «Destello» al empezar el clip.
        if (c.effect == 12 && local < 450_000) f = maxOf(f, 1f - local / 450_000f)
        // Transición «Destello blanco»: sube al final de un clip y baja al empezar el siguiente.
        val toEnd = w.ends[i] - presentationTimeUs
        if (i < w.clips.size - 1 && c.transition == 3 && toEnd < 250_000) f = maxOf(f, 1f - toEnd / 250_000f)
        if (i > 0 && w.clips[i - 1].transition == 3 && local < 350_000) f = maxOf(f, 1f - local / 350_000f)
        return flash(baseMatrix(c, local), f.coerceIn(0f, 1f))
    }

    private fun baseMatrix(c: Clip, local: Long): FloatArray {
        return when (c.effect) {
            3 -> m3(floatArrayOf(0.393f, 0.769f, 0.189f, 0.349f, 0.686f, 0.168f, 0.272f, 0.534f, 0.131f))
            4 -> m3(floatArrayOf(0.299f, 0.587f, 0.114f, 0.299f, 0.587f, 0.114f, 0.299f, 0.587f, 0.114f))
            8 -> {
                val f = if ((local / 120_000) % 5 == 0L) 1.6f else 1f
                m3(floatArrayOf(f, 0f, 0f, 0f, f, 0f, 0f, 0f, f))
            }
            else -> identity
        }
    }

    companion object {
        fun needed(p: VideoProject): Boolean = p.clips.withIndex().any { (i, c) ->
            c.effect in listOf(3, 4, 8, 12) || (i < p.clips.size - 1 && c.transition == 3)
        }
    }
}

/** Una capa (firma, texto, emoji) colocada encima del vídeo durante un tiempo. */
class LayerOverlay(
    private val bitmap: Bitmap,
    anchorX: Float,
    anchorY: Float,
    private val startUs: Long,
    private val endUs: Long,
) : BitmapOverlay() {
    private val on = OverlaySettings.Builder().setBackgroundFrameAnchor(anchorX, anchorY).build()
    private val off = OverlaySettings.Builder().setBackgroundFrameAnchor(anchorX, anchorY).setAlphaScale(0f).build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (presentationTimeUs >= startUs && (endUs < 0 || presentationTimeUs <= endUs)) on else off
}

/** Capa con animación de entrada y salida (fundido, deslizar, máquina de escribir, rebote, zoom). */
class AnimLayerOverlay(
    private val layer: Layer,
    private val full: Bitmap,
    /** Para «máquina de escribir»: imágenes con las primeras letras (número de letras, imagen). */
    private val partial: List<Pair<Int, Bitmap>>,
    private val anchorX: Float,
    private val anchorY: Float,
    private val totalMs: Long,
) : BitmapOverlay() {
    private val off = OverlaySettings.Builder().setBackgroundFrameAnchor(anchorX, anchorY).setAlphaScale(0f).build()

    private fun posMs(t: Long) = t / 1000

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (partial.isEmpty()) return full
        val st = LayerAnim.state(layer, posMs(presentationTimeUs), totalMs)
        val n = st.chars ?: return full
        if (n >= layer.text.length) return full
        return partial.lastOrNull { it.first <= n }?.second ?: partial.first().second
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val ms = posMs(presentationTimeUs)
        if (!layer.activeAt(ms)) return off
        val st = LayerAnim.state(layer, ms, totalMs)
        return OverlaySettings.Builder()
            .setBackgroundFrameAnchor(anchorX, anchorY - 2f * st.dy)
            .setAlphaScale(st.alpha.coerceIn(0f, 1f))
            .setScale(st.scale.coerceAtLeast(0.01f), st.scale.coerceAtLeast(0.01f))
            .build()
    }
}

object VideoEngine {
    /**
     * Copia reducida de una foto para la vista previa (las fotos de cámara de 24 MP bloquean el móvil).
     * Se guarda en caché y se reutiliza. El vídeo guardado usa siempre la foto original.
     */
    fun previewProxy(ctx: Context, uri: Uri, maxSide: Int = 1600): Uri {
        return runCatching {
            val dir = File(ctx.cacheDir, "vista-previa").apply { mkdirs() }
            val key = java.security.MessageDigest.getInstance("MD5").digest(uri.toString().toByteArray()).joinToString("") { "%02x".format(it) }
            val out = File(dir, "$key-$maxSide.jpg")
            if (out.exists() && out.length() > 0) return Uri.fromFile(out)
            val r = ctx.contentResolver
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            r.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return uri
            if (maxOf(bounds.outWidth, bounds.outHeight) <= maxSide) return uri
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = r.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) } ?: return uri
            val big = maxOf(bmp.width, bmp.height)
            if (big > maxSide) {
                val k = maxSide.toFloat() / big
                bmp = android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
            }
            // Se aplica el giro de la foto (EXIF) a los píxeles, para que se vea igual que la original.
            val deg = r.openInputStream(uri)?.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } ?: 0
            if (deg != 0) {
                val m = android.graphics.Matrix().apply { postRotate(deg.toFloat()) }
                bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            val tmp = File(dir, "$key.tmp")
            tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(out)
            Uri.fromFile(out)
        }.getOrDefault(uri)
    }


    fun isImage(ctx: Context, uri: Uri): Boolean =
        (ctx.contentResolver.getType(uri) ?: "").startsWith("image")

    /** Lee duración y tamaño de un vídeo o una foto. */
    fun probe(ctx: Context, uri: Uri): Clip? = runCatching {
        if (isImage(ctx, uri)) {
            val (w, h) = Imaging.readSize(ctx, uri)
            Clip(uri = uri, isImage = true, srcDurationUs = 3_000_000L, width = w, height = h)
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot % 180 != 0) { val t = w; w = h; h = t }
                if (dur <= 0) null else Clip(uri = uri, isImage = false, srcDurationUs = dur * 1000, width = w, height = h)
            } finally {
                r.release()
            }
        }
    }.getOrNull()

    fun probeAudio(ctx: Context, uri: Uri, name: String): Music? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (dur <= 0) null else Music(uri, name, dur * 1000)
        } finally {
            r.release()
        }
    }.getOrNull()

    /** Miniatura de un clip en un momento dado. */
    fun frame(ctx: Context, clip: Clip, atUs: Long, maxSide: Int, exact: Boolean = false): Bitmap? = runCatching {
        if (clip.isImage) return@runCatching Imaging.decode(ctx, clip.uri, maxSide)
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, clip.uri)
            val w = if (clip.width >= clip.height) maxSide else maxSide * clip.width / max(1, clip.height)
            val h = if (clip.height >= clip.width) maxSide else maxSide * clip.height / max(1, clip.width)
            r.getScaledFrameAtTime(atUs, if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC, max(2, w), max(2, h))
        } finally {
            r.release()
        }
    }.getOrNull()

    fun filterEffects(p: VideoProject): List<Effect> {
        val list = mutableListOf<Effect>()
        val a = p.adjust
        if (a.brightness != 0f) list.add(Brightness((a.brightness * 0.5f).coerceIn(-1f, 1f)))
        if (a.contrast != 0f) list.add(Contrast((a.contrast * 0.8f).coerceIn(-1f, 1f)))
        if (a.saturation != 0f) list.add(HslAdjustment.Builder().adjustSaturation((a.saturation * 100f).coerceIn(-100f, 100f)).build())
        when (p.filter) {
            FilterPreset.NONE -> {}
            FilterPreset.WARM -> list.add(RgbAdjustment.Builder().setRedScale(1.1f).setGreenScale(1.02f).setBlueScale(0.86f).build())
            FilterPreset.COOL -> list.add(RgbAdjustment.Builder().setRedScale(0.9f).setGreenScale(1f).setBlueScale(1.12f).build())
            FilterPreset.BW -> list.add(RgbFilter.createGrayscaleFilter())
            FilterPreset.VINTAGE -> {
                list.add(HslAdjustment.Builder().adjustSaturation(-35f).build())
                list.add(RgbAdjustment.Builder().setRedScale(1.08f).setGreenScale(1.0f).setBlueScale(0.8f).build())
                list.add(Contrast(-0.12f))
            }
            FilterPreset.VIVID -> {
                list.add(HslAdjustment.Builder().adjustSaturation(35f).build())
                list.add(Contrast(0.15f))
            }
            FilterPreset.GOLDEN -> {
                list.add(RgbAdjustment.Builder().setRedScale(1.12f).setGreenScale(1.03f).setBlueScale(0.8f).build())
                list.add(HslAdjustment.Builder().adjustSaturation(12f).build())
                list.add(Contrast(0.06f))
            }
            FilterPreset.FOREST -> {
                list.add(RgbAdjustment.Builder().setRedScale(0.95f).setGreenScale(1.07f).setBlueScale(0.93f).build())
                list.add(HslAdjustment.Builder().adjustSaturation(15f).build())
                list.add(Contrast(0.1f))
            }
            FilterPreset.MARSH -> {
                list.add(RgbAdjustment.Builder().setRedScale(1.06f).setGreenScale(0.99f).setBlueScale(1.04f).build())
                list.add(HslAdjustment.Builder().adjustSaturation(-8f).build())
                list.add(Contrast(0.08f))
            }
            FilterPreset.WINTER -> {
                list.add(RgbAdjustment.Builder().setRedScale(0.92f).setGreenScale(0.98f).setBlueScale(1.12f).build())
                list.add(HslAdjustment.Builder().adjustSaturation(-25f).build())
                list.add(Brightness(0.04f))
            }
            FilterPreset.CINEMA -> {
                list.add(HslAdjustment.Builder().adjustSaturation(-20f).build())
                list.add(Contrast(0.18f))
                list.add(RgbAdjustment.Builder().setRedScale(1.02f).setGreenScale(1.0f).setBlueScale(0.95f).build())
            }
            FilterPreset.DRAMATIC -> {
                list.add(Contrast(0.3f))
                list.add(HslAdjustment.Builder().adjustSaturation(10f).build())
                list.add(Brightness(-0.05f))
            }
        }
        return list
    }

    /** Monta la composición (clips, música, filtros y, al guardar, las capas). */
    fun buildComposition(
        ctx: Context,
        p: VideoProject,
        outW: Int,
        outH: Int,
        overlays: List<TextureOverlay>,
        fps30: Boolean,
        pips: List<Layer> = emptyList(),
        simple: Boolean = false,
        /** Para la vista previa en móviles que no pueden con todo: 1 sin procesar audio, 2 sin música ni voz, 3 sin efectos generales. */
        cut: Int = 0,
        /** Vista previa: las pistas de música y voz se marcan como repetibles para que el reproductor no falle al redondear. */
        preview: Boolean = false,
        /** Sin los efectos con sombreador propio (si el móvil diera problemas con ellos). */
        noShaders: Boolean = false,
    ): Composition {
        val noAudioFx = cut >= 1
        val noExtraAudio = cut >= 2
        val noCompVideo = cut >= 3
        val total = p.totalUs
        val ducks = if (p.duck) p.voices.map { (it.startMs * 1000)..(it.endMs * 1000) } else emptyList()
        val clipWindows = ClipWindows(p)
        val items = p.clips.mapIndexed { idx, c ->
            val mib = MediaItem.Builder().setUri(c.uri)
            if (c.isImage) {
                mib.setImageDurationMs((c.srcDurationUs / 1000).coerceAtLeast(100))
            } else {
                mib.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.trimStartUs / 1000)
                        .setEndPositionMs(c.trimEndUs / 1000)
                        .build(),
                )
            }
            val audio = mutableListOf<AudioProcessor>()
            val video = mutableListOf<Effect>()
            if (!simple && !c.isImage && c.speed != 1f) {
                val pair = Effects.createExperimentalSpeedChangingEffect(ConstantSpeed(c.speed))
                audio.add(pair.first)
                video.add(pair.second)
            }
            if (!simple && !noAudioFx && !c.isImage && !c.muted && c.wind > 0) audio.add(WindAudioProcessor(c.wind))
            if (!simple && !noAudioFx && !c.isImage && !c.muted && (c.volume != 1f || ducks.isNotEmpty())) {
                audio.add(GainAudioProcessor(c.volume, offsetUs = p.clipStartUs(idx), ducks = ducks))
            }
            if (!simple && (c.rotation != 0 || c.flip)) {
                video.add(
                    ScaleAndRotateTransformation.Builder()
                        .setScale(if (c.flip) -1f else 1f, 1f)
                        .setRotationDegrees((360 - c.rotation).toFloat())
                        .build(),
                )
            }
            if (!simple && p.fill && (c.focusX != 0.5f || c.focusY != 0.5f) && c.displayW > 0 && c.displayH > 0) {
                video.add(FocusShift(c.displayW.toFloat() / c.displayH, outW.toFloat() / outH, c.focusX, c.focusY))
            }
            if (c.frames.isNotEmpty()) {
                val ci = cropInfo(c, outW.toFloat() / outH, p.fill)
                video.add(ClipFraming(clipWindows, idx, ci[0], ci[1]))
            }
            if (!p.fill && p.blurBg && !noShaders) {
                video.add(BlurFillEffect(outW, outH))
            } else {
                video.add(
                    Presentation.createForWidthAndHeight(
                        outW, outH,
                        if (p.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
                    ),
                )
            }
            if (!simple && c.effect == 2) video.add(androidx.media3.effect.GaussianBlur(outW / 150f))
            val b = EditedMediaItem.Builder(mib.build())
                .setDurationUs(c.srcDurationUs)
                .setEffects(Effects(audio, video))
            if (c.isImage) b.setFrameRate(30)
            if (!c.isImage && c.muted) b.setRemoveAudio(true)
            b.build()
        }
        val sequences = mutableListOf<EditedMediaItemSequence>()
        // Vídeos superpuestos: van primero porque el primero se dibuja encima.
        val pipSettings = mutableListOf<OverlaySettings>()
        for (l in pips) {
            val parts = l.path.removePrefix("pip:").split('|')
            val uri = Uri.parse(parts[0])
            val startUs = l.startMs * 1000
            val endUs = (if (l.endMs < 0) total else l.endMs * 1000).coerceAtMost(total)
            val len = minOf(endUs - startUs, l.srcDurUs - l.trimStartUs)
            if (len < 100_000) continue
            val bmpAspect = LayerBitmaps.get(ctx, l.path)?.let { it.width.toFloat() / it.height } ?: (16f / 9f)
            val pw = ((outW * l.size).toInt() / 2 * 2).coerceAtLeast(2)
            val ph = ((pw / bmpAspect).toInt() / 2 * 2).coerceAtLeast(2)
            val transparent = transparentImage(ctx)
            fun blank(durUs: Long) = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(transparent)).setImageDurationMs((durUs / 1000).coerceAtLeast(1)).build(),
            ).setDurationUs(durUs).setFrameRate(30)
                .setEffects(Effects(emptyList(), listOf<Effect>(Presentation.createForWidthAndHeight(pw, ph, Presentation.LAYOUT_STRETCH_TO_FIT))))
                .build()
            val seq = mutableListOf<EditedMediaItem>()
            if (startUs >= 20_000) seq.add(blank(startUs))
            seq.add(
                EditedMediaItem.Builder(
                    MediaItem.Builder().setUri(uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(l.trimStartUs / 1000)
                                .setEndPositionMs((l.trimStartUs + len) / 1000)
                                .build(),
                        ).build(),
                ).setDurationUs(l.srcDurUs).setRemoveAudio(true)
                    .setEffects(Effects(emptyList(), listOf<Effect>(Presentation.createForWidthAndHeight(pw, ph, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))))
                    .build(),
            )
            val rest = total - startUs - len
            if (rest >= 20_000) seq.add(blank(rest))
            sequences.add(EditedMediaItemSequence.Builder(seq).build())
            pipSettings.add(
                OverlaySettings.Builder()
                    .setBackgroundFrameAnchor(2f * l.x - 1f, 1f - 2f * l.y)
                    .setRotationDegrees(-l.rotation)
                    .setAlphaScale(l.opacity.coerceIn(0f, 1f))
                    .build(),
            )
        }
        sequences.add(EditedMediaItemSequence.Builder(items).build())
        // Música: se repite hasta cubrir todo el vídeo, sabiendo en qué momento va cada trozo.
        p.music?.takeIf { !simple && !noExtraAudio }?.let { m ->
            val parts = mutableListOf<EditedMediaItem>()
            var at = 0L
            while (at < total && m.durationUs > 0 && parts.size < 200) {
                val len = minOf(m.durationUs, total - at)
                if (len < 20_000) break
                val mi = MediaItem.Builder().setUri(m.uri)
                    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(len / 1000).build())
                    .build()
                parts.add(
                    EditedMediaItem.Builder(mi)
                        .setRemoveVideo(true)
                        .setDurationUs(m.durationUs)
                        .setEffects(if (noAudioFx) Effects.EMPTY else Effects(listOf<AudioProcessor>(GainAudioProcessor(m.volume, offsetUs = at, ducks = ducks)), emptyList()))
                        .build(),
                )
                at += len
            }
            if (parts.isNotEmpty()) sequences.add(EditedMediaItemSequence.Builder(parts).setIsLooping(preview).build())
        }
        // Voz en off: cada grabación en su pista, con silencio antes y después.
        if (!simple && !noExtraAudio && p.voices.isNotEmpty()) {
            val silence = ensureSilence(ctx, total)
            val silenceDur = silenceDurationUs(silence)
            fun silenceItem(lenUs: Long) = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(silence))
                    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(lenUs / 1000).build())
                    .build(),
            ).setDurationUs(silenceDur).build()
            for (v in p.voices) {
                val startUs = v.startMs * 1000
                if (startUs >= total - 50_000) continue
                val len = minOf(v.outUs, total - startUs)
                if (len < 50_000) continue
                val parts = mutableListOf<EditedMediaItem>()
                if (startUs >= 20_000) parts.add(silenceItem(startUs))
                parts.add(
                    EditedMediaItem.Builder(
                        MediaItem.Builder().setUri(Uri.fromFile(File(v.path)))
                            .setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionMs(v.trimStartUs / 1000)
                                    .setEndPositionMs((v.trimStartUs + len) / 1000)
                                    .build(),
                            ).build(),
                    ).setDurationUs(v.durationUs)
                        .setEffects(if (noAudioFx) Effects.EMPTY else Effects(listOf<AudioProcessor>(GainAudioProcessor(v.volume)), emptyList()))
                        .build(),
                )
                val rest = total - startUs - len
                if (rest >= 20_000) parts.add(silenceItem(rest))
                sequences.add(EditedMediaItemSequence.Builder(parts).setIsLooping(preview).build())
            }
        }
        val compVideo = mutableListOf<Effect>()
        val compAudio = mutableListOf<AudioProcessor>()
        if (simple) {
            return Composition.Builder(sequences).setEffects(Effects(compAudio, compVideo)).build()
        }
        if (noCompVideo) {
            return Composition.Builder(sequences).setEffects(Effects(compAudio, compVideo)).build()
        }
        val windows = ClipWindows(p)
        if (ClipMotion.needed(p)) {
            val beat = if (p.clips.any { it.effect == 10 }) p.music?.let { BeatCache.get(ctx, it.uri) } ?: (500_000L to 0L) else (500_000L to 0L)
            compVideo.add(ClipMotion(windows, outW.toFloat() / outH, beat.first.coerceAtLeast(150_000L), beat.second))
        }
        if (ClipColor.needed(p)) compVideo.add(ClipColor(windows))
        if (!noShaders && ClipShaderFx.needed(p)) compVideo.add(ClipShaderFx(windows, outW))
        compVideo.addAll(filterEffects(p))
        val boundaries = p.clips.indices.filter { it < p.clips.size - 1 && p.clips[it].transition == 1 }.map { p.clipStartUs(it + 1) }
        if (p.videoFadeIn || p.videoFadeOut || boundaries.isNotEmpty()) {
            compVideo.add(FadeMatrix(total, p.videoFadeIn, p.videoFadeOut, boundaries))
        }
        if (overlays.isNotEmpty()) compVideo.add(OverlayEffect(overlays))
        if (fps30) compVideo.add(FrameDropEffect.createDefaultFrameDropEffect(30f))
        if (!noAudioFx && (p.audioFadeIn || p.audioFadeOut)) {
            compAudio.add(GainAudioProcessor(1f, if (p.audioFadeIn) 1_500_000L else 0, if (p.audioFadeOut) 1_500_000L else 0, total))
        }
        val builder = Composition.Builder(sequences)
        if (pipSettings.isNotEmpty()) {
            val full = OverlaySettings.Builder().build()
            builder.setVideoCompositorSettings(object : androidx.media3.effect.VideoCompositorSettings {
                override fun getOutputSize(inputSizes: List<androidx.media3.common.util.Size>) = androidx.media3.common.util.Size(outW, outH)
                override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings =
                    if (inputId < pipSettings.size) pipSettings[inputId] else full
            })
        }
        builder.setEffects(Effects(compAudio, compVideo))
        if (!noAudioFx) builder.experimentalSetForceAudioTrack(true)
        return builder.build()
    }

    /** Dibuja cada capa en su propia imagen y la coloca en su sitio. */
    fun buildOverlays(ctx: Context, layers: List<Layer>, w: Int, h: Int, lumMap: Bitmap?, p: VideoProject? = null): List<TextureOverlay> {
        val W = w.toFloat()
        val H = h.toFloat()
        val out = mutableListOf<TextureOverlay>()
        layers.filter { it.visible && it.type != LayerType.PIP }.forEach { l ->
            val (hw, hh) = LayerRender.halfSize(ctx, l, W)
            val a = Math.toRadians(l.rotation.toDouble())
            val pad = W * 0.03f
            val ex = (abs(hw * cos(a)) + abs(hh * sin(a))).toFloat() + pad
            val ey = (abs(hw * sin(a)) + abs(hh * cos(a))).toFloat() + pad
            val bw = (ex * 2).roundToInt().coerceIn(2, w * 2)
            val bh = (ey * 2).roundToInt().coerceIn(2, h * 2)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.translate(bw / 2f - l.x * W, bh / 2f - l.y * H)
            val auto = if (l.auto && lumMap != null) {
                val lum = Imaging.averageLum(lumMap, LayerRender.normBounds(ctx, l, W, H))
                if (lum > 0.55f) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
            } else null
            LayerRender.draw(ctx, c, W, H, l, auto)
            val ax = 2f * l.x - 1f
            val ay = 1f - 2f * l.y
            if (l.anim == 0) {
                out.add(LayerOverlay(bmp, ax, ay, l.startMs * 1000, if (l.endMs < 0) -1 else l.endMs * 1000))
            } else {
                // «Máquina de escribir»: imágenes con las primeras letras (como mucho 30 pasos).
                val partial = mutableListOf<Pair<Int, Bitmap>>()
                if (l.anim == 3 && l.type == LayerType.TEXT && l.text.isNotEmpty()) {
                    val n = l.text.length
                    val steps = minOf(n, 30)
                    for (j in 0 until steps) {
                        val k = ((j.toLong() * n) / steps).toInt()
                        val pb = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                        if (k > 0) {
                            val pc = Canvas(pb)
                            pc.translate(bw / 2f - l.x * W, bh / 2f - l.y * H)
                            LayerRender.draw(ctx, pc, W, H, l.copy(text = l.text.take(k)), auto)
                        }
                        partial.add(k to pb)
                    }
                }
                out.add(AnimLayerOverlay(l, bmp, partial, ax, ay, p?.totalUs?.div(1000) ?: Long.MAX_VALUE / 4))
            }
        }
        // Viñeta: bordes oscuros en los clips que la tengan (debajo de las capas).
        if (p != null && p.clips.any { it.effect == 1 }) {
            val vw = (w / 2).coerceAtLeast(2)
            val vh = (h / 2).coerceAtLeast(2)
            val v = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
            val shader = android.graphics.RadialGradient(
                vw / 2f, vh / 2f, maxOf(vw, vh) * 0.75f,
                intArrayOf(0x00000000, 0x00000000, 0xB0000000.toInt()), floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            Canvas(v).drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), android.graphics.Paint().apply { this.shader = shader })
            val scaled = Bitmap.createScaledBitmap(v, w, h, true)
            val win = ClipWindows(p)
            val vig = mutableListOf<TextureOverlay>()
            p.clips.forEachIndexed { i, c ->
                if (c.effect == 1) vig.add(LayerOverlay(scaled, 0f, 0f, win.starts[i], win.ends[i]))
            }
            out.addAll(0, vig)
        }
        return out
    }

    /** Guarda el vídeo final en Películas/jolunepa Studio. */
    suspend fun export(
        ctx: Context,
        p: VideoProject,
        layers: List<Layer>,
        opts: VideoExportOptions,
        lumMap: Bitmap?,
        onProgress: (Float) -> Unit,
    ): Uri {
        pipFailed = false
        val (w, h) = p.outputSize(opts.shortSide)
        val overlays = withContext(Dispatchers.Default) { buildOverlays(ctx, layers, w, h, lumMap, p) }
        val pips = layers.filter { it.type == LayerType.PIP && it.visible }
        val tmp = File(ctx.cacheDir, "video_${System.currentTimeMillis()}.mp4")
        shadersFailed = false
        try {
            runTransformer(ctx, buildComposition(ctx, p, w, h, overlays, opts.fps30, pips), tmp, onProgress)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            tmp.delete()
            if (pips.isNotEmpty()) {
                // Si la superposición falla en este móvil, se guarda sin ella.
                pipFailed = true
                try {
                    runTransformer(ctx, buildComposition(ctx, p, w, h, overlays, opts.fps30), tmp, onProgress)
                } catch (e2: Exception) {
                    if (e2 is kotlinx.coroutines.CancellationException) throw e2
                    tmp.delete()
                    shadersFailed = true
                    runTransformer(ctx, buildComposition(ctx, p, w, h, overlays, opts.fps30, noShaders = true), tmp, onProgress)
                }
            } else {
                // Último intento sin los efectos de sombreador propio (desenfoque, grano, fondo desenfocado).
                shadersFailed = true
                runTransformer(ctx, buildComposition(ctx, p, w, h, overlays, opts.fps30, noShaders = true), tmp, onProgress)
            }
        }
        onProgress(1f)
        return saveToMovies(ctx, tmp)
    }

    /** Se pone a true si la última exportación tuvo que quitar el vídeo superpuesto. */
    @Volatile
    var pipFailed = false

    /** Se pone a true si hubo que guardar sin los efectos de desenfoque, grano o fondo desenfocado. */
    @Volatile
    var shadersFailed = false

    private suspend fun runTransformer(ctx: Context, composition: Composition, tmp: File, onProgress: (Float) -> Unit) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                var transformer: Transformer? = null
                val poll = object : Runnable {
                    override fun run() {
                        val t = transformer ?: return
                        val ph = ProgressHolder()
                        if (t.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(ph.progress / 100f)
                        if (cont.isActive) handler.postDelayed(this, 400)
                    }
                }
                val tr = Transformer.Builder(ctx)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                transformer = tr
                cont.invokeOnCancellation { handler.removeCallbacks(poll); tr.cancel() }
                tr.start(composition, tmp.absolutePath)
                handler.postDelayed(poll, 400)
            }
        }
    }

    private suspend fun saveToMovies(ctx: Context, tmp: File): Uri {
        return withContext(Dispatchers.IO) {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "jolunepa_studio_$stamp.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/jolunepa Studio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se ha podido crear el archivo")
            resolver.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            tmp.delete()
            uri
        }
    }

    /** Imagen PNG transparente para los huecos del vídeo superpuesto. */
    fun transparentImage(ctx: Context): File {
        val f = File(ctx.cacheDir, "transparente.png")
        if (!f.exists()) {
            val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return f
    }

    /** Archivo WAV de silencio (44,1 kHz, mono) de al menos esa duración. */
    fun ensureSilence(ctx: Context, minUs: Long): File {
        val secs = ((minUs / 1_000_000L) / 10 + 1) * 10
        val f = File(ctx.cacheDir, "silencio_$secs.wav")
        if (f.exists() && f.length() > 44) return f
        val rate = 44100
        val dataLen = (secs * rate * 2).toInt()
        val header = ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataLen); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataLen)
        }
        f.outputStream().buffered().use { o ->
            o.write(header.array())
            val zeros = ByteArray(64 * 1024)
            var left = dataLen
            while (left > 0) {
                val n = minOf(left, zeros.size)
                o.write(zeros, 0, n)
                left -= n
            }
        }
        return f
    }

    fun silenceDurationUs(f: File): Long = ((f.length() - 44) / 2) * 1_000_000L / 44100

    fun audioDurationUs(path: String): Long = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(path)
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
        } finally {
            r.release()
        }
    }.getOrDefault(0L)

    /** Mapa pequeño del primer fotograma con el formato final (para el modo Auto). */
    fun lumMap(ctx: Context, p: VideoProject): Bitmap? {
        val c = p.clips.firstOrNull() ?: return null
        val f = frame(ctx, c, c.trimStartUs, 400) ?: return null
        val (w, h) = p.outputSize(200)
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(m)
        val s = if (p.fill) max(w.toFloat() / f.width, h.toFloat() / f.height) else minOf(w.toFloat() / f.width, h.toFloat() / f.height)
        val dw = f.width * s
        val dh = f.height * s
        cv.drawBitmap(f, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), null)
        return m
    }
}
