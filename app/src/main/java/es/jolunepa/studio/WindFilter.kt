package es.jolunepa.studio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Niveles para quitar el ruido del viento. */
val WIND_LEVELS = listOf("No", "Suave", "Medio", "Fuerte")

/**
 * Quita el retumbar grave del viento con un filtro paso alto (deja pasar los agudos).
 * El canto de las aves (casi siempre por encima de 1.000 Hz) no se toca.
 */
class WindDsp(level: Int, sampleRate: Int, private val channels: Int) {
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    private val stages: List<Biquad>
    private val z1: Array<DoubleArray>
    private val z2: Array<DoubleArray>

    init {
        // Frecuencia de corte y número de etapas (más etapas = corte más limpio).
        val (fc, qs) = when (level) {
            1 -> 90.0 to listOf(0.5412, 1.3066)
            2 -> 160.0 to listOf(0.5412, 1.3066)
            else -> 240.0 to listOf(0.5176, 0.7071, 1.9319)
        }
        stages = qs.map { q ->
            val w0 = 2 * PI * fc / sampleRate
            val alpha = sin(w0) / (2 * q)
            val c = cos(w0)
            val a0 = 1 + alpha
            Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }
        z1 = Array(stages.size) { DoubleArray(channels) }
        z2 = Array(stages.size) { DoubleArray(channels) }
    }

    fun process(x: Float, ch: Int): Float {
        var v = x.toDouble()
        for (i in stages.indices) {
            val s = stages[i]
            val y = s.b0 * v + z1[i][ch]
            z1[i][ch] = s.b1 * v - s.a1 * y + z2[i][ch]
            z2[i][ch] = s.b2 * v - s.a2 * y
            v = y
        }
        return v.toFloat()
    }

    fun reset() {
        z1.forEach { it.fill(0.0) }
        z2.forEach { it.fill(0.0) }
    }
}

class WindAudioProcessor(private val level: Int) : BaseAudioProcessor() {
    private var dsp: WindDsp? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (level <= 0) return AudioProcessor.AudioFormat.NOT_SET
        dsp = WindDsp(level, inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val fmt = inputAudioFormat
        val d = dsp ?: WindDsp(level, fmt.sampleRate, fmt.channelCount).also { dsp = it }
        val n = inputBuffer.remaining() / fmt.bytesPerFrame
        val out = replaceOutputBuffer(n * fmt.bytesPerFrame)
        for (i in 0 until n) {
            for (ch in 0 until fmt.channelCount) {
                if (fmt.encoding == C.ENCODING_PCM_16BIT) {
                    val y = d.process(inputBuffer.short / 32768f, ch)
                    out.putShort((y * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                } else {
                    out.putFloat(d.process(inputBuffer.float, ch))
                }
            }
        }
        out.flip()
    }

    override fun onFlush() { dsp?.reset() }
    override fun onReset() { dsp = null }
}

/** Para comparar en el panel: unos segundos del clip, original y sin viento. */
object WindPreview {
    private var track: android.media.AudioTrack? = null

    fun stop() {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
    }

    fun play(pcm: FloatArray, rate: Int, level: Int) {
        stop()
        val data = if (level > 0) {
            val d = WindDsp(level, rate, 1)
            FloatArray(pcm.size) { d.process(pcm[it], 0) }
        } else pcm
        val shorts = ShortArray(data.size) { (data[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        val t = android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                android.media.AudioFormat.Builder().setSampleRate(rate)
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(shorts.size * 2)
            .build()
        t.write(shorts, 0, shorts.size)
        t.play()
        track = t
    }
}
