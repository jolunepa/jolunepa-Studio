package es.jolunepa.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object Imaging {

    /** Lee las medidas de la foto ya girada según EXIF. */
    fun readSize(ctx: Context, uri: Uri): Pair<Int, Int> {
        var w = 0
        var h = 0
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            w = info.size.width
            h = info.size.height
            // Solo queremos el tamaño: pedimos una versión diminuta.
            decoder.setTargetSize(1, 1)
        }.recycle()
        return w to h
    }

    /**
     * Abre la foto (respetando la orientación EXIF). Si maxSide > 0 la reduce
     * para que su lado mayor no pase de maxSide.
     */
    fun decode(ctx: Context, uri: Uri, maxSide: Int = 0): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            val w = info.size.width
            val h = info.size.height
            if (maxSide > 0 && max(w, h) > maxSide) {
                val s = maxSide.toFloat() / max(w, h)
                decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
            }
        }
    }

    fun decodeFile(path: String, maxSide: Int = 0): Bitmap? = runCatching {
        val src = ImageDecoder.createSource(java.io.File(path))
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (maxSide > 0 && max(w, h) > maxSide) {
                val s = maxSide.toFloat() / max(w, h)
                decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
            }
        }
    }.getOrNull()

    /** Rectángulo de recorte normalizado (0..1) sobre la foto original. */
    fun cropRect(imgW: Int, imgH: Int, crop: CropState): RectF {
        val imgRatio = imgW.toFloat() / imgH
        val r = if (crop.aspect == Aspect.ORIGINAL) imgRatio else crop.aspect.ratio
        var cw: Float
        var ch: Float
        if (r >= imgRatio) {
            cw = 1f
            ch = (imgW / r) / imgH
        } else {
            ch = 1f
            cw = (imgH * r) / imgW
        }
        cw = cw.coerceAtMost(1f)
        ch = ch.coerceAtMost(1f)
        val z = crop.zoom.coerceIn(1f, 5f)
        cw /= z
        ch /= z
        val cx = crop.cx.coerceIn(cw / 2, 1 - cw / 2)
        val cy = crop.cy.coerceIn(ch / 2, 1 - ch / 2)
        return RectF(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2)
    }

    /** Medidas en píxeles del resultado (antes de reducir). */
    fun outputSize(imgW: Int, imgH: Int, crop: CropState): Pair<Int, Int> {
        val r = cropRect(imgW, imgH, crop)
        return (r.width() * imgW).roundToInt().coerceAtLeast(1) to (r.height() * imgH).roundToInt().coerceAtLeast(1)
    }

    /** Escala para que la foto girada cubra todo el encuadre sin esquinas vacías. */
    private fun coverScale(w: Float, h: Float, angleDeg: Float): Float {
        if (angleDeg == 0f) return 1f
        val a = Math.toRadians(abs(angleDeg).toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val sx = (w * c + h * s) / w
        val sy = (w * s + h * c) / h
        return max(sx, sy)
    }

    /**
     * Matriz que lleva la foto (bmpW x bmpH) al lienzo de salida (outW x outH),
     * aplicando giro y recorte.
     */
    fun baseMatrix(bmpW: Int, bmpH: Int, outW: Float, outH: Float, crop: CropState): Matrix {
        val cr = cropRect(bmpW, bmpH, crop)
        val m = Matrix()
        val cxImg = bmpW / 2f
        val cyImg = bmpH / 2f
        val s = coverScale(bmpW.toFloat(), bmpH.toFloat(), crop.angle)
        m.postScale(s, s, cxImg, cyImg)
        m.postRotate(crop.angle, cxImg, cyImg)
        m.postTranslate(-cr.left * bmpW, -cr.top * bmpH)
        m.postScale(outW / (cr.width() * bmpW), outH / (cr.height() * bmpH))
        return m
    }

    fun adjustFilter(a: Adjust): ColorMatrixColorFilter? {
        if (a.isNeutral()) return null
        val cm = ColorMatrix()
        cm.setSaturation(1f + a.saturation)
        val c = 1f + a.contrast
        val t = 128f * (1f - c) + a.brightness * 90f
        val contrast = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        cm.postConcat(contrast)
        return ColorMatrixColorFilter(cm)
    }

    /** Dibuja la foto base (girada, recortada y ajustada) en el lienzo. */
    fun drawBase(canvas: Canvas, bmp: Bitmap, outW: Float, outH: Float, crop: CropState, adjust: Adjust) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        p.colorFilter = adjustFilter(adjust)
        canvas.save()
        canvas.clipRect(0f, 0f, outW, outH)
        canvas.drawBitmap(bmp, baseMatrix(bmp.width, bmp.height, outW, outH, crop), p)
        canvas.restore()
    }

    /** Pasa un punto del lienzo de salida a coordenadas normalizadas de la foto original. */
    fun viewToImage(px: Float, py: Float, bmpW: Int, bmpH: Int, outW: Float, outH: Float, crop: CropState): NPoint {
        val m = baseMatrix(bmpW, bmpH, outW, outH, crop)
        val inv = Matrix()
        m.invert(inv)
        val pts = floatArrayOf(px, py)
        inv.mapPoints(pts)
        return NPoint(pts[0] / bmpW, pts[1] / bmpH)
    }

    /** Pasa un punto normalizado de la foto original al lienzo de salida. */
    fun imageToView(p: NPoint, bmpW: Int, bmpH: Int, outW: Float, outH: Float, crop: CropState): Pair<Float, Float> {
        val m = baseMatrix(bmpW, bmpH, outW, outH, crop)
        val pts = floatArrayOf(p.x * bmpW, p.y * bmpH)
        m.mapPoints(pts)
        return pts[0] to pts[1]
    }

    /** Factor de escala del lienzo: píxeles de salida por píxel de foto. */
    fun viewScale(bmpW: Int, bmpH: Int, outW: Float, crop: CropState): Float {
        val cr = cropRect(bmpW, bmpH, crop)
        return outW / (cr.width() * bmpW) * coverScale(bmpW.toFloat(), bmpH.toFloat(), crop.angle)
    }

    // ---------- Retoque ----------

    /** Caja de los trazos en píxeles, ampliada por el radio. */
    fun strokesBounds(op: RetouchOp, w: Int, h: Int, extra: Float = 0f): Rect {
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        op.strokes.forEach { s ->
            s.forEach {
                l = min(l, it.x * w); t = min(t, it.y * h)
                r = max(r, it.x * w); b = max(b, it.y * h)
            }
        }
        val pad = op.radius * w + extra
        return Rect(
            (l - pad).toInt().coerceIn(0, w - 1),
            (t - pad).toInt().coerceIn(0, h - 1),
            (r + pad).toInt().coerceIn(1, w),
            (b + pad).toInt().coerceIn(1, h),
        )
    }

    /** Máscara (ALPHA_8) de los trazos dentro de la región, con borde suave. */
    fun strokesMask(op: RetouchOp, w: Int, h: Int, region: Rect, feather: Boolean): Bitmap {
        val mask = Bitmap.createBitmap(region.width().coerceAtLeast(1), region.height().coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        val c = Canvas(mask)
        val rad = (op.radius * w).coerceAtLeast(1f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rad * 2
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFF000000.toInt()
            if (feather) maskFilter = BlurMaskFilter(rad * 0.35f, BlurMaskFilter.Blur.NORMAL)
        }
        val fill = Paint(p).apply { style = Paint.Style.FILL }
        op.strokes.forEach { s ->
            if (s.isEmpty()) return@forEach
            if (s.size == 1) {
                c.drawCircle(s[0].x * w - region.left, s[0].y * h - region.top, rad, fill)
            } else {
                val path = Path()
                path.moveTo(s[0].x * w - region.left, s[0].y * h - region.top)
                for (i in 1 until s.size) path.lineTo(s[i].x * w - region.left, s[i].y * h - region.top)
                c.drawPath(path, p)
            }
        }
        return mask
    }

    /** Clonar / parche: copia la zona desplazada encima de los trazos. */
    fun applyClone(target: Bitmap, op: RetouchOp) {
        val w = target.width
        val h = target.height
        val region = strokesBounds(op, w, h, op.radius * w * 0.5f)
        if (region.width() < 2 || region.height() < 2) return
        val mask = strokesMask(op, w, h, region, feather = true)
        val patch = Bitmap.createBitmap(region.width(), region.height(), Bitmap.Config.ARGB_8888)
        val pc = Canvas(patch)
        val ox = (op.dx * w).roundToInt()
        val oy = (op.dy * h).roundToInt()
        val src = Rect(region.left + ox, region.top + oy, region.right + ox, region.bottom + oy)
        pc.drawBitmap(target, src, Rect(0, 0, region.width(), region.height()), Paint(Paint.FILTER_BITMAP_FLAG))
        val mp = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        pc.drawBitmap(mask, 0f, 0f, mp)
        Canvas(target).drawBitmap(patch, region.left.toFloat(), region.top.toFloat(), null)
        patch.recycle()
        mask.recycle()
    }

    /** Pega un parche ya calculado (borrado mágico) usando la máscara suave. */
    fun pastePatch(target: Bitmap, patch: Bitmap, region: Rect, op: RetouchOp) {
        val w = target.width
        val h = target.height
        val mask = strokesMask(op, w, h, region, feather = true)
        val tmp = Bitmap.createBitmap(region.width(), region.height(), Bitmap.Config.ARGB_8888)
        val tc = Canvas(tmp)
        tc.drawBitmap(patch, null, Rect(0, 0, region.width(), region.height()), Paint(Paint.FILTER_BITMAP_FLAG))
        tc.drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        Canvas(target).drawBitmap(tmp, region.left.toFloat(), region.top.toFloat(), null)
        tmp.recycle()
        mask.recycle()
    }

    /** Luminosidad media (0..1) de una zona normalizada de un mapa pequeño. */
    fun averageLum(map: Bitmap, rect: RectF): Float {
        val l = (rect.left * map.width).toInt().coerceIn(0, map.width - 1)
        val t = (rect.top * map.height).toInt().coerceIn(0, map.height - 1)
        val r = (rect.right * map.width).toInt().coerceIn(l + 1, map.width)
        val b = (rect.bottom * map.height).toInt().coerceIn(t + 1, map.height)
        var sum = 0.0
        var n = 0
        val stepX = max(1, (r - l) / 24)
        val stepY = max(1, (b - t) / 24)
        var y = t
        while (y < b) {
            var x = l
            while (x < r) {
                val c = map.getPixel(x, y)
                val rr = (c shr 16) and 0xFF
                val gg = (c shr 8) and 0xFF
                val bb = c and 0xFF
                sum += (0.299 * rr + 0.587 * gg + 0.114 * bb) / 255.0
                n++
                x += stepX
            }
            y += stepY
        }
        return if (n == 0) 0.5f else (sum / n).toFloat()
    }

    /** Quita el fondo claro u oscuro de una firma escaneada. */
    fun removeBackground(src: Bitmap, darkBackground: Boolean): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            val a0 = (c ushr 24) and 0xFF
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (0.299 * r + 0.587 * g + 0.114 * b).toFloat()
            // Cuanto más se parece al fondo, más transparente.
            val ink = if (darkBackground) lum else 255f - lum
            val a = ((ink - 25f) / 150f).coerceIn(0f, 1f)
            val alpha = (a * a0).toInt()
            px[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return trimTransparent(out)
    }

    /** Recorta los bordes transparentes. */
    fun trimTransparent(bmp: Bitmap): Bitmap {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 10) {
                if (x < l) l = x; if (x > r) r = x
                if (y < t) t = y; if (y > b) b = y
            }
        }
        if (r < l || b < t) return bmp
        val pad = 8
        l = max(0, l - pad); t = max(0, t - pad); r = min(w - 1, r + pad); b = min(h - 1, b + pad)
        return Bitmap.createBitmap(bmp, l, t, r - l + 1, b - t + 1)
    }
}
