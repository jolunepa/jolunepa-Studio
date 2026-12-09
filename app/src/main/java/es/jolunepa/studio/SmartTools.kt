package es.jolunepa.studio

import android.graphics.Bitmap
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Busca el ave (o el sujeto principal) en una foto. Funciona sin internet. */
object BirdFinder {
    private val detector by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build(),
        )
    }

    /**
     * Devuelve la caja del sujeto en coordenadas 0..1, o null si no encuentra nada.
     * Llamar fuera del hilo principal.
     */
    fun find(bmp: Bitmap): RectF? = runCatching {
        val maxSide = 1024
        val s = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
        val img = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
        val objects = Tasks.await(detector.process(InputImage.fromBitmap(img, 0)))
        val w = img.width.toFloat()
        val h = img.height.toFloat()
        val best = objects.maxByOrNull { o ->
            val b = o.boundingBox
            val area = (b.width() * b.height()) / (w * h)
            // Una caja que ocupa casi toda la foto suele ser el fondo.
            if (area > 0.85f) return@maxByOrNull -1f
            val cx = b.exactCenterX() / w
            val cy = b.exactCenterY() / h
            val centered = 1f - sqrt((cx - 0.5f) * (cx - 0.5f) + (cy - 0.5f) * (cy - 0.5f))
            val labelPenalty = if (o.labels.any { it.text == "Place" }) 0.3f else 1f
            (sqrt(area) * 0.7f + centered * 0.3f) * labelPenalty
        } ?: return@runCatching null
        val b = best.boundingBox
        if (b.width() * b.height() > 0.85f * w * h) return@runCatching null
        RectF(b.left / w, b.top / h, b.right / w, b.bottom / h)
    }.getOrNull()
}

/** Mejora automática: estira la luz y da un poco de color. */
object AutoEnhance {
    fun compute(bmp: Bitmap): Adjust {
        val step = max(1, max(bmp.width, bmp.height) / 300)
        val hist = IntArray(256)
        var satSum = 0.0
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (0.299 * r + 0.587 * g + 0.114 * b).toInt().coerceIn(0, 255)
                hist[lum]++
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                satSum += if (mx == 0) 0.0 else (mx - mn).toDouble() / mx
                n++
                x += step
            }
            y += step
        }
        if (n == 0) return Adjust()
        fun percentile(p: Float): Int {
            val target = (n * p).toInt()
            var acc = 0
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= target) return i
            }
            return 255
        }
        val lo = percentile(0.01f)
        val hi = percentile(0.99f).coerceAtLeast(lo + 20)
        val k = (235f / (hi - lo)).coerceIn(0.85f, 1.6f)
        val contrast = (k - 1f).coerceIn(-0.15f, 0.5f)
        val mid = (lo + hi) / 2f
        val newMid = k * (mid - 128f) + 128f
        val median = percentile(0.5f)
        // Que el tono medio quede hacia el centro, sin pasarse.
        val target = 128f + (median - 128f) * 0.5f
        val brightness = ((target - (k * (median - 128f) + 128f)) / 90f + (128f - newMid) / 180f).coerceIn(-0.35f, 0.35f)
        val sat = satSum / n
        val saturation = when {
            sat < 0.15 -> 0.25f
            sat < 0.3 -> 0.12f
            else -> 0.05f
        }
        return Adjust(
            brightness = (brightness * 100).toInt() / 100f,
            contrast = (contrast * 100).toInt() / 100f,
            saturation = saturation,
        )
    }
}

/** Detecta el pulso de una canción para cortar el reel al ritmo. */
/** Guarda el ritmo de cada canción ya analizada (para el efecto «Latido con la música»). */
object BeatCache {
    private val cache = HashMap<String, Pair<Long, Long>>()

    @Synchronized
    fun get(ctx: android.content.Context, uri: android.net.Uri): Pair<Long, Long> {
        val k = uri.toString()
        cache[k]?.let { return it }
        val r = BeatDetector.analyze(ctx, uri) ?: (500_000L to 0L)
        cache[k] = r
        return r
    }
}

object BeatDetector {
    /**
     * Devuelve la duración de un pulso en microsegundos (entre 70 y 160 pulsos por minuto)
     * y el momento del primer golpe fuerte, o null si no se puede analizar.
     */
    fun analyze(ctx: android.content.Context, uri: android.net.Uri, maxSeconds: Int = 45): Pair<Long, Long>? = runCatching {
        val pcm = AudioDecode.monoPcm(ctx, uri, 11025, maxSeconds) ?: return@runCatching null
        val rate = 11025
        val hop = 256
        val frames = pcm.size / hop
        if (frames < 200) return@runCatching null
        val env = FloatArray(frames)
        for (f in 0 until frames) {
            var e = 0.0
            for (i in 0 until hop) {
                val v = pcm[f * hop + i]
                e += v * v
            }
            env[f] = sqrt(e / hop).toFloat()
        }
        // Fuerza de los golpes: subidas de energía.
        val onset = FloatArray(frames)
        for (f in 1 until frames) onset[f] = max(0f, env[f] - env[f - 1])
        val mean = onset.average().toFloat()
        for (f in onset.indices) onset[f] = max(0f, onset[f] - mean)
        val fps = rate.toFloat() / hop
        val minLag = (fps * 60f / 160f).toInt()
        val maxLag = (fps * 60f / 70f).toInt()
        var bestLag = minLag
        var bestVal = -1f
        for (lag in minLag..maxLag) {
            var acc = 0f
            for (f in lag until frames) acc += onset[f] * onset[f - lag]
            // Ligera preferencia por tempos medios (unos 110 pulsos por minuto).
            val bpm = 60f * fps / lag
            val weight = 1f - abs(bpm - 110f) / 200f
            if (acc * weight > bestVal) { bestVal = acc * weight; bestLag = lag }
        }
        val beatUs = (bestLag / fps * 1_000_000).toLong()
        // Fase: el desplazamiento que mejor coincide con los golpes.
        var bestPhase = 0
        var bestSum = -1f
        for (ph in 0 until bestLag) {
            var sum = 0f
            var f = ph
            while (f < frames) { sum += onset[f]; f += bestLag }
            if (sum > bestSum) { bestSum = sum; bestPhase = ph }
        }
        val firstUs = (bestPhase / fps * 1_000_000).toLong()
        beatUs to firstUs
    }.getOrNull()
}

/** Decodifica audio a muestras mono (de -1 a 1) a una frecuencia dada. */
object AudioDecode {
    fun monoPcm(ctx: android.content.Context, uri: android.net.Uri, outRate: Int, maxSeconds: Int, startUs: Long = 0): FloatArray? {
        val ex = android.media.MediaExtractor()
        try {
            if (uri.scheme == "file") ex.setDataSource(uri.path!!) else ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
            }
            if (track < 0) return null
            ex.selectTrack(track)
            if (startUs > 0) ex.seekTo(startUs, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val fmt = ex.getTrackFormat(track)
            val codec = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            var inRate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            val out = FloatList()
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val limitSamples = maxSeconds.toLong() * outRate
            var pos = 0.0
            while (!outputDone && out.size < limitSamples) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    inRate = of.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                    channels = of.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = of.containsKey(android.media.MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(android.media.MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val buf = codec.getOutputBuffer(oi)!!.order(java.nio.ByteOrder.nativeOrder())
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val step = inRate.toDouble() / outRate
                    if (isFloat) {
                        val fb = buf.asFloatBuffer()
                        val frames = fb.remaining() / channels
                        val tmp = FloatArray(frames)
                        for (f in 0 until frames) {
                            var s = 0f
                            for (c in 0 until channels) s += fb.get(f * channels + c)
                            tmp[f] = s / channels
                        }
                        while (pos < frames) { out.add(tmp[pos.toInt()]); pos += step }
                        pos -= frames
                    } else {
                        val sb = buf.asShortBuffer()
                        val frames = sb.remaining() / channels
                        val tmp = FloatArray(frames)
                        for (f in 0 until frames) {
                            var s = 0f
                            for (c in 0 until channels) s += sb.get(f * channels + c) / 32768f
                            tmp[f] = s / channels
                        }
                        while (pos < frames) { out.add(tmp[pos.toInt()]); pos += step }
                        pos -= frames
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            codec.stop()
            codec.release()
            return out.toArray()
        } catch (e: Exception) {
            return null
        } finally {
            ex.release()
        }
    }
}

/** Lista de números sin cajas, para muchas muestras de audio. */
class FloatList {
    private var data = FloatArray(1 shl 16)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
