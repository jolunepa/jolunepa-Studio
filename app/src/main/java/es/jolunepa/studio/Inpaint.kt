package es.jolunepa.studio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** Borrado mágico con IA (modelo LaMa, se descarga una sola vez). */
object Inpaint {
    const val MODEL_URL = "https://github.com/jolunepa/jolunepa-Studio/releases/download/modelo-ia/lama_fp32.onnx"
    private const val SIZE = 512

    private var session: OrtSession? = null

    fun modelFile(ctx: Context) = File(ctx.filesDir, "lama_fp32.onnx")
    fun isReady(ctx: Context) = modelFile(ctx).let { it.exists() && it.length() > 50_000_000 }

    /** Descarga el modelo. onProgress recibe de 0 a 1. */
    fun download(ctx: Context, onProgress: (Float) -> Unit) {
        val tmp = File(ctx.filesDir, "lama_fp32.onnx.part")
        var url = URL(MODEL_URL)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) {
            conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            val code = conn.responseCode
            if (code in 300..399 && redirects < 6) {
                url = URL(url, conn.getHeaderField("Location"))
                conn.disconnect()
                redirects++
                continue
            }
            if (code != 200) throw IllegalStateException("Error $code al descargar el modelo")
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: 208_000_000L
        conn.inputStream.use { input ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(256 * 1024)
                var done = 0L
                var last = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (done - last > 1_000_000) {
                        last = done
                        onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        conn.disconnect()
        if (tmp.length() < 50_000_000) {
            tmp.delete()
            throw IllegalStateException("La descarga del modelo no se ha completado")
        }
        tmp.renameTo(modelFile(ctx))
        onProgress(1f)
    }

    @Synchronized
    private fun session(ctx: Context): OrtSession {
        session?.let { return it }
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val s = env.createSession(modelFile(ctx).absolutePath, opts)
        session = s
        return s
    }

    /** Zona cuadrada alrededor de los trazos, con margen para dar contexto a la IA. */
    fun region(op: RetouchOp, w: Int, h: Int): Rect {
        val b = Imaging.strokesBounds(op, w, h)
        val side = (max(b.width(), b.height()) * 2.2f + 48).roundToInt().coerceAtMost(max(w, h))
        val cx = b.centerX()
        val cy = b.centerY()
        var l = cx - side / 2
        var t = cy - side / 2
        l = l.coerceIn(0, (w - side).coerceAtLeast(0))
        t = t.coerceIn(0, (h - side).coerceAtLeast(0))
        return Rect(l, t, (l + side).coerceAtMost(w), (t + side).coerceAtMost(h))
    }

    /**
     * Calcula el relleno de la zona marcada. Devuelve el parche (512x512) y la
     * región de la foto que cubre; luego se pega con Imaging.pastePatch.
     */
    fun compute(ctx: Context, target: Bitmap, op: RetouchOp): Pair<Bitmap, Rect> {
        val w = target.width
        val h = target.height
        val region = region(op, w, h)
        val crop = Bitmap.createBitmap(region.width(), region.height(), Bitmap.Config.ARGB_8888)
        Canvas(crop).drawBitmap(target, region, Rect(0, 0, region.width(), region.height()), Paint(Paint.FILTER_BITMAP_FLAG))
        val img = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true)
        crop.recycle()

        val maskSmall = Imaging.strokesMask(op, w, h, region, feather = false)
        val mask = Bitmap.createScaledBitmap(maskSmall, SIZE, SIZE, true)
        maskSmall.recycle()

        val n = SIZE * SIZE
        val px = IntArray(n)
        img.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val imgBuf = FloatBuffer.allocate(3 * n)
        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n)
        for (i in 0 until n) {
            val c = px[i]
            r[i] = ((c shr 16) and 0xFF) / 255f
            g[i] = ((c shr 8) and 0xFF) / 255f
            b[i] = (c and 0xFF) / 255f
        }
        imgBuf.put(r); imgBuf.put(g); imgBuf.put(b); imgBuf.rewind()

        val maskBuf = FloatBuffer.allocate(n)
        val alpha = ByteArray(n)
        val mb = java.nio.ByteBuffer.wrap(alpha)
        mask.copyPixelsToBuffer(mb)
        mask.recycle()
        for (i in 0 until n) maskBuf.put(if ((alpha[i].toInt() and 0xFF) > 8) 1f else 0f)
        maskBuf.rewind()

        val env = OrtEnvironment.getEnvironment()
        val s = session(ctx)
        val names = s.inputNames.toList()
        val maskName = names.firstOrNull { it.contains("mask", true) } ?: names[1]
        val imgName = names.first { it != maskName }
        val outPx = IntArray(n)
        OnnxTensor.createTensor(env, imgBuf, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { ti ->
            OnnxTensor.createTensor(env, maskBuf, longArrayOf(1, 1, SIZE.toLong(), SIZE.toLong())).use { tm ->
                s.run(mapOf(imgName to ti, maskName to tm)).use { res ->
                    val out = (res.get(0) as OnnxTensor).floatBuffer
                    val arr = FloatArray(out.remaining())
                    out.get(arr)
                    var maxV = 0f
                    for (v in arr) if (v > maxV) maxV = v
                    val scale = if (maxV <= 1.5f) 255f else 1f
                    for (i in 0 until n) {
                        val rr = (arr[i] * scale).roundToInt().coerceIn(0, 255)
                        val gg = (arr[n + i] * scale).roundToInt().coerceIn(0, 255)
                        val bb = (arr[2 * n + i] * scale).roundToInt().coerceIn(0, 255)
                        outPx[i] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                    }
                }
            }
        }
        img.recycle()
        val patch = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        patch.setPixels(outPx, 0, SIZE, 0, 0, SIZE, SIZE)
        return patch to region
    }

    /** Calcula y pega el relleno directamente. */
    fun apply(ctx: Context, target: Bitmap, op: RetouchOp): Bitmap {
        val (patch, region) = compute(ctx, target, op)
        Imaging.pastePatch(target, patch, region, op)
        return patch
    }
}
