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

object VideoEngine {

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
    fun frame(ctx: Context, clip: Clip, atUs: Long, maxSide: Int): Bitmap? = runCatching {
        if (clip.isImage) return@runCatching Imaging.decode(ctx, clip.uri, maxSide)
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, clip.uri)
            val w = if (clip.width >= clip.height) maxSide else maxSide * clip.width / max(1, clip.height)
            val h = if (clip.height >= clip.width) maxSide else maxSide * clip.height / max(1, clip.width)
            r.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, max(2, w), max(2, h))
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
    ): Composition {
        val total = p.totalUs
        val ducks = if (p.duck) p.voices.map { (it.startMs * 1000)..(it.endMs * 1000) } else emptyList()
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
            if (!c.isImage && c.speed != 1f) {
                val pair = Effects.createExperimentalSpeedChangingEffect(ConstantSpeed(c.speed))
                audio.add(pair.first)
                video.add(pair.second)
            }
            if (!c.isImage && !c.muted && (c.volume != 1f || ducks.isNotEmpty())) {
                audio.add(GainAudioProcessor(c.volume, offsetUs = p.clipStartUs(idx), ducks = ducks))
            }
            if (c.rotation != 0 || c.flip) {
                video.add(
                    ScaleAndRotateTransformation.Builder()
                        .setScale(if (c.flip) -1f else 1f, 1f)
                        .setRotationDegrees((360 - c.rotation).toFloat())
                        .build(),
                )
            }
            video.add(
                Presentation.createForWidthAndHeight(
                    outW, outH,
                    if (p.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
                ),
            )
            val b = EditedMediaItem.Builder(mib.build())
                .setDurationUs(c.srcDurationUs)
                .setEffects(Effects(audio, video))
            if (c.isImage) b.setFrameRate(30)
            if (!c.isImage && c.muted) b.setRemoveAudio(true)
            b.build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(items).build())
        // Música: se repite hasta cubrir todo el vídeo, sabiendo en qué momento va cada trozo.
        p.music?.let { m ->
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
                        .setEffects(Effects(listOf<AudioProcessor>(GainAudioProcessor(m.volume, offsetUs = at, ducks = ducks)), emptyList()))
                        .build(),
                )
                at += len
            }
            if (parts.isNotEmpty()) sequences.add(EditedMediaItemSequence.Builder(parts).build())
        }
        // Voz en off: cada grabación en su pista, con silencio antes y después.
        if (p.voices.isNotEmpty()) {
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
                        .setEffects(Effects(listOf<AudioProcessor>(GainAudioProcessor(v.volume)), emptyList()))
                        .build(),
                )
                val rest = total - startUs - len
                if (rest >= 20_000) parts.add(silenceItem(rest))
                sequences.add(EditedMediaItemSequence.Builder(parts).build())
            }
        }
        val compVideo = mutableListOf<Effect>()
        compVideo.addAll(filterEffects(p))
        val boundaries = p.clips.indices.filter { it < p.clips.size - 1 && p.clips[it].transitionAfter }.map { p.clipStartUs(it + 1) }
        if (p.videoFadeIn || p.videoFadeOut || boundaries.isNotEmpty()) {
            compVideo.add(FadeMatrix(total, p.videoFadeIn, p.videoFadeOut, boundaries))
        }
        if (overlays.isNotEmpty()) compVideo.add(OverlayEffect(overlays))
        if (fps30) compVideo.add(FrameDropEffect.createDefaultFrameDropEffect(30f))
        val compAudio = mutableListOf<AudioProcessor>()
        if (p.audioFadeIn || p.audioFadeOut) {
            compAudio.add(GainAudioProcessor(1f, if (p.audioFadeIn) 1_500_000L else 0, if (p.audioFadeOut) 1_500_000L else 0, total))
        }
        return Composition.Builder(sequences)
            .setEffects(Effects(compAudio, compVideo))
            .experimentalSetForceAudioTrack(true)
            .build()
    }

    /** Dibuja cada capa en su propia imagen y la coloca en su sitio. */
    fun buildOverlays(ctx: Context, layers: List<Layer>, w: Int, h: Int, lumMap: Bitmap?): List<TextureOverlay> {
        val W = w.toFloat()
        val H = h.toFloat()
        val out = mutableListOf<TextureOverlay>()
        layers.filter { it.visible }.forEach { l ->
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
            out.add(LayerOverlay(bmp, ax, ay, l.startMs * 1000, if (l.endMs < 0) -1 else l.endMs * 1000))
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
        val (w, h) = p.outputSize(opts.shortSide)
        val overlays = withContext(Dispatchers.Default) { buildOverlays(ctx, layers, w, h, lumMap) }
        val composition = buildComposition(ctx, p, w, h, overlays, opts.fps30)
        val tmp = File(ctx.cacheDir, "video_${System.currentTimeMillis()}.mp4")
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
        onProgress(1f)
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
