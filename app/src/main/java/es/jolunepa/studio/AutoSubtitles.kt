package es.jolunepa.studio

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.sqrt

/** Subtítulos automáticos: escucha la voz en off con el reconocimiento de voz del móvil. */
object AutoSubtitles {
    private const val RATE = 16000

    data class Piece(val startMs: Long, val endMs: Long, val text: String)

    class NotSupported(msg: String) : Exception(msg)

    fun supported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isRecognitionAvailable(ctx)

    /** Busca los trozos en los que se habla (de inicio a fin, en muestras). */
    private fun speechSegments(pcm: FloatArray): List<IntRange> {
        val frame = RATE / 50 // 20 ms
        val n = pcm.size / frame
        if (n == 0) return emptyList()
        val rms = FloatArray(n)
        for (f in 0 until n) {
            var e = 0.0
            for (i in 0 until frame) { val v = pcm[f * frame + i]; e += v * v }
            rms[f] = sqrt(e / frame).toFloat()
        }
        val sorted = rms.sorted()
        val noise = sorted[(n * 0.2f).toInt().coerceIn(0, n - 1)]
        val thr = max(0.012f, noise * 3f)
        val segs = mutableListOf<IntRange>()
        var start = -1
        var lastSpeech = -1
        for (f in 0 until n) {
            if (rms[f] > thr) {
                if (start < 0) start = f
                lastSpeech = f
            } else if (start >= 0 && f - lastSpeech > 18) { // 360 ms de silencio
                segs.add(start..lastSpeech)
                start = -1
            }
        }
        if (start >= 0) segs.add(start..lastSpeech)
        // Partir los trozos largos (más de 6 s) por el punto más bajo.
        val out = mutableListOf<IntRange>()
        for (s in segs) {
            var a = s.first
            while (s.last - a > 300) {
                var cut = a + 200
                var low = Float.MAX_VALUE
                for (f in (a + 150)..minOf(a + 300, s.last)) if (rms[f] < low) { low = rms[f]; cut = f }
                out.add(a..cut)
                a = cut + 1
            }
            if (s.last - a >= 12) out.add(a..s.last) // al menos 240 ms
        }
        return out.map { r -> max(0, r.first - 6) * frame until minOf(pcm.size, (r.last + 6) * frame) }
    }

    private const val ERR = "\u0000err"
    private const val LANG = "\u0000idioma"

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    private suspend fun recognize(ctx: Context, samples: FloatArray, onDevice: Boolean): String = withContext(Dispatchers.Main) {
        val pipe = ParcelFileDescriptor.createPipe()
        val recognizer = if (onDevice && Build.VERSION.SDK_INT >= 31) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        } else SpeechRecognizer.createSpeechRecognizer(ctx)
        try {
            withTimeoutOrNull(25_000) {
                suspendCancellableCoroutine<String> { cont ->
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                        override fun onError(error: Int) {
                            if (!cont.isActive) return
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> cont.resume("")
                                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> cont.resume(LANG)
                                else -> cont.resume(ERR)
                            }
                        }
                        override fun onResults(results: Bundle?) {
                            if (!cont.isActive) return
                            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            cont.resume(list?.firstOrNull() ?: "")
                        }
                    })
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    }
                    recognizer.startListening(intent)
                    // Se envía el audio por la tubería y después un poco de silencio para que termine.
                    kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
                        runCatching {
                            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { o ->
                                val bb = ByteBuffer.allocate(samples.size * 2 + RATE).order(ByteOrder.LITTLE_ENDIAN)
                                for (v in samples) bb.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
                                for (i in 0 until RATE / 2) bb.putShort(0)
                                o.write(bb.array(), 0, bb.position())
                            }
                        }
                    }
                    cont.invokeOnCancellation { runCatching { recognizer.cancel() } }
                }
            } ?: ERR
        } finally {
            runCatching { recognizer.destroy() }
            runCatching { pipe[0].close() }
        }
    }

    /** Transcribe una grabación de voz en off y devuelve los trozos con su tiempo en el vídeo. */
    suspend fun transcribe(ctx: Context, v: VoiceClip, progress: (Int, Int) -> Unit): List<Piece> {
        if (!supported(ctx)) throw NotSupported("Tu móvil necesita Android 13 o superior y el reconocimiento de voz de Google.")
        val all = withContext(Dispatchers.IO) { AudioDecode.monoPcm(ctx, Uri.fromFile(File(v.path)), RATE, 900) }
            ?: throw IllegalStateException("No se ha podido leer la grabación")
        val from = (v.trimStartUs * RATE / 1_000_000).toInt().coerceIn(0, all.size)
        val to = (v.trimEndUs * RATE / 1_000_000).toInt().coerceIn(from, all.size)
        val pcm = all.copyOfRange(from, to)
        val segs = withContext(Dispatchers.Default) { speechSegments(pcm) }
        val out = mutableListOf<Piece>()
        var languageProblem = 0
        var errors = 0
        var onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        segs.forEachIndexed { i, r ->
            progress(i + 1, segs.size)
            val chunk = pcm.copyOfRange(r.first, r.last + 1)
            var text = recognize(ctx, chunk, onDevice)
            if ((text == ERR || text == LANG) && onDevice) {
                // Si el reconocimiento sin conexión no puede, se prueba el normal (con internet).
                onDevice = false
                text = recognize(ctx, chunk, false)
            }
            if (text == LANG) languageProblem++
            else if (text == ERR) errors++
            else if (text.isNotBlank()) {
                val s = v.startMs + r.first * 1000L / RATE
                val e = v.startMs + (r.last + 1) * 1000L / RATE
                out.add(Piece(s, e, text.trim().replaceFirstChar { it.uppercase() }))
            }
        }
        if (out.isEmpty() && languageProblem > 0) {
            throw NotSupported("Falta el idioma español sin conexión. Descárgalo en Ajustes › Google › Voz, o conéctate a internet.")
        }
        if (out.isEmpty() && errors > 0) {
            throw NotSupported("El reconocimiento de voz del móvil no ha podido escuchar la grabación. Comprueba que tienes internet o el español descargado.")
        }
        return out
    }
}
