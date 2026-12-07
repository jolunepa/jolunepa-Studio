package es.jolunepa.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Fuentes: las del sistema, las incluidas en la app y las importadas. */
object Fonts {
    private val cache = HashMap<String, Typeface>()

    data class FontItem(val key: String, val label: String)

    fun list(ctx: Context): List<FontItem> {
        val out = mutableListOf(
            FontItem("sans", "Clásica"),
            FontItem("sans-bold", "Negrita"),
            FontItem("serif-italic", "Elegante"),
            FontItem("cursive", "Manuscrita"),
            FontItem("mono", "Máquina"),
        )
        runCatching {
            ctx.assets.list("fonts")?.sorted()?.forEach { f ->
                out.add(FontItem("asset:$f", prettyName(f)))
            }
        }
        Store.fontsDir(ctx).listFiles()?.sortedBy { it.name }?.forEach { f ->
            out.add(FontItem("file:${f.name}", prettyName(f.name)))
        }
        return out
    }

    private fun prettyName(f: String): String =
        f.substringBeforeLast('.').substringBefore('[').replace('-', ' ').replace('_', ' ')
            .replace(Regex("([a-z])([A-Z])"), "$1 $2").replace(" Regular", "")

    fun typeface(ctx: Context, key: String): Typeface = cache.getOrPut(key) {
        runCatching {
            when {
                key == "sans" -> Typeface.SANS_SERIF
                key == "sans-bold" -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                key == "serif-italic" -> Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
                key == "cursive" -> Typeface.create("cursive", Typeface.NORMAL)
                key == "mono" -> Typeface.MONOSPACE
                key.startsWith("asset:") -> Typeface.createFromAsset(ctx.assets, "fonts/" + key.removePrefix("asset:"))
                key.startsWith("file:") -> Typeface.createFromFile(File(Store.fontsDir(ctx), key.removePrefix("file:")))
                else -> Typeface.DEFAULT
            }
        }.getOrDefault(Typeface.DEFAULT)
    }
}

/** Caché de imágenes de capas (firmas, stickers, emojis). */
object LayerBitmaps {
    private val cache = object : android.util.LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(ctx: Context, path: String): Bitmap? {
        cache.get(path)?.let { return it }
        val bmp = when {
            path.startsWith("emoji:") -> runCatching {
                ctx.assets.open("emoji/" + path.removePrefix("emoji:") + ".webp").use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull()
            path.startsWith("pip:") -> runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    val parts = path.removePrefix("pip:").split('|')
                    r.setDataSource(ctx, android.net.Uri.parse(parts[0]))
                    val t = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    r.getScaledFrameAtTime(t, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
                } finally {
                    r.release()
                }
            }.getOrNull()
            else -> Imaging.decodeFile(path, 3000)
        } ?: return null
        cache.put(path, bmp)
        return bmp
    }
}

object LayerRender {

    private fun textPaint(ctx: Context, l: Layer, w: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Fonts.typeface(ctx, l.font)
        textSize = (l.size * w).coerceAtLeast(1f)
        letterSpacing = l.spacing
        textAlign = Paint.Align.CENTER
    }

    /** Medio ancho y medio alto de la capa en píxeles del lienzo (sin girar). */
    fun halfSize(ctx: Context, l: Layer, w: Float): Pair<Float, Float> {
        return if (l.type == LayerType.TEXT) {
            val p = textPaint(ctx, l, w)
            val lines = l.text.ifEmpty { " " }.split('\n')
            val tw = lines.maxOf { p.measureText(it) }
            val lh = p.fontSpacing
            val extraCurve = abs(l.curve) * tw * 0.35f
            val ts = p.textSize
            var hw = tw / 2f + 4f
            var hh = lh * lines.size / 2f + extraCurve / 2f + 4f
            if (l.curve == 0f) when (l.bgStyle) {
                1, 4, 5 -> { hw += ts * 0.4f; hh += ts * 0.22f }
                2 -> { hw = w * 1.05f; hh += ts * 0.22f }
                3 -> { hw += ts * 0.4f; hh += ts * 0.75f }
            }
            hw to hh
        } else {
            val bmp = LayerBitmaps.get(ctx, l.path)
            val dw = l.size * w
            val dh = if (bmp != null && bmp.width > 0) dw * bmp.height / bmp.width else dw
            dw / 2f to dh / 2f
        }
    }

    /** Caja aproximada de la capa, normalizada al lienzo (para el modo Auto). */
    fun normBounds(ctx: Context, l: Layer, w: Float, h: Float): RectF {
        val (hw, hh) = halfSize(ctx, l, w)
        val a = Math.toRadians(l.rotation.toDouble())
        val ex = (abs(hw * cos(a)) + abs(hh * sin(a))).toFloat()
        val ey = (abs(hw * sin(a)) + abs(hh * cos(a))).toFloat()
        val cx = l.x * w
        val cy = l.y * h
        return RectF((cx - ex) / w, (cy - ey) / h, (cx + ex) / w, (cy + ey) / h)
    }

    /** ¿El punto (en píxeles del lienzo) cae dentro de la capa? */
    fun hit(ctx: Context, l: Layer, px: Float, py: Float, w: Float, h: Float, margin: Float): Boolean {
        val (hw, hh) = halfSize(ctx, l, w)
        val dx = px - l.x * w
        val dy = py - l.y * h
        val a = Math.toRadians(-l.rotation.toDouble())
        val lx = (dx * cos(a) - dy * sin(a)).toFloat()
        val ly = (dx * sin(a) + dy * cos(a)).toFloat()
        return abs(lx) <= hw + margin && abs(ly) <= hh + margin
    }

    /**
     * Dibuja todas las capas. lumOf devuelve la luminosidad del fondo bajo una
     * caja normalizada (para elegir blanco o negro en el modo Auto).
     */
    fun drawAll(ctx: Context, c: Canvas, w: Float, h: Float, layers: List<Layer>, lumOf: ((RectF) -> Float)?) {
        val autoColors = HashMap<Long, Int>()
        layers.forEach { l ->
            if (l.auto && l.visible && lumOf != null) {
                val lum = lumOf(normBounds(ctx, l, w, h))
                autoColors[l.id] = if (lum > 0.55f) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        layers.forEach { l -> if (l.visible) draw(ctx, c, w, h, l, autoColors[l.id]) }
    }

    fun draw(ctx: Context, c: Canvas, w: Float, h: Float, l: Layer, autoColor: Int?) {
        c.save()
        c.translate(l.x * w, l.y * h)
        c.rotate(l.rotation)
        if (l.flip) c.scale(-1f, 1f)
        val alpha = (l.opacity.coerceIn(0f, 1f) * 255).toInt()
        if (l.type == LayerType.TEXT) drawText(ctx, c, w, l, alpha, autoColor) else drawImage(ctx, c, w, l, alpha, autoColor)
        c.restore()
    }

    private fun drawImage(ctx: Context, c: Canvas, w: Float, l: Layer, alpha: Int, autoColor: Int?) {
        val bmp = LayerBitmaps.get(ctx, l.path) ?: return
        val dw = l.size * w
        val dh = dw * bmp.height / max(1, bmp.width)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        p.alpha = alpha
        if (autoColor != null && l.type != LayerType.PIP) p.colorFilter = PorterDuffColorFilter(autoColor, PorterDuff.Mode.SRC_IN)
        c.drawBitmap(bmp, null, RectF(-dw / 2, -dh / 2, dw / 2, dh / 2), p)
        if (l.type == LayerType.PIP) {
            val b = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.004f).coerceAtLeast(2f)
                color = 0xCCFFFFFF.toInt()
            }
            c.drawRect(-dw / 2, -dh / 2, dw / 2, dh / 2, b)
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textSize = (dh * 0.12f).coerceAtLeast(18f) }
            c.drawText("▶", -dw / 2 + dh * 0.05f, -dh / 2 + dh * 0.16f, t)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        val a = ((color ushr 24) and 0xFF) * alpha / 255
        return (a shl 24) or (color and 0xFFFFFF)
    }

    private fun drawText(ctx: Context, c: Canvas, w: Float, l: Layer, alpha: Int, autoColor: Int?) {
        val text = l.text
        if (text.isEmpty()) return
        val fill = textPaint(ctx, l, w)
        val ts = fill.textSize
        fill.color = withAlpha(autoColor ?: l.color, alpha)
        if (l.shadow > 0f) {
            fill.setShadowLayer(ts * 0.12f * l.shadow + 1f, ts * 0.05f * l.shadow, ts * 0.05f * l.shadow, withAlpha(0xCC000000.toInt(), alpha))
        }
        val stroke = if (l.outline > 0f) Paint(fill).apply {
            clearShadowLayer()
            style = Paint.Style.STROKE
            strokeWidth = ts * 0.12f * l.outline
            strokeJoin = Paint.Join.ROUND
            color = withAlpha(l.outlineColor, alpha)
        } else null

        val fm = fill.fontMetrics
        val lines = text.split('\n')
        val lh = fill.fontSpacing
        val startY = -(lh * (lines.size - 1)) / 2f - (fm.ascent + fm.descent) / 2f

        if (l.curve != 0f && lines.size == 1) {
            val tw = fill.measureText(text)
            val path = Path()
            val bend = -l.curve * tw * 0.6f
            path.moveTo(-tw * 0.6f, -bend / 2f)
            path.quadTo(0f, bend * 1.5f - bend / 2f, tw * 0.6f, -bend / 2f)
            val len = PathMeasure(path, false).length
            val vOff = -(fm.ascent + fm.descent) / 2f
            stroke?.let { c.drawTextOnPath(text, path, len / 2f, vOff, it) }
            c.drawTextOnPath(text, path, len / 2f, vOff, fill)
            return
        }
        if (l.bgStyle != 0) drawBackground(c, l, fill, lines, startY, lh, alpha, w)
        lines.forEachIndexed { i, line ->
            val y = startY + i * lh
            stroke?.let { c.drawText(line, 0f, y, it) }
            c.drawText(line, 0f, y, fill)
        }
    }

    /** Fondo detrás del texto: caja, banda, bocadillo, etiqueta o marcador. */
    private fun drawBackground(c: Canvas, l: Layer, fill: Paint, lines: List<String>, startY: Float, lh: Float, alpha: Int, w: Float) {
        val ts = fill.textSize
        val fm = fill.fontMetrics
        val tw = lines.maxOf { fill.measureText(it) }
        val top = startY + fm.ascent
        val bottom = startY + (lines.size - 1) * lh + fm.descent
        val padX = ts * 0.4f
        val padY = ts * 0.2f
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(l.bgColor, (alpha * l.bgOpacity.coerceIn(0f, 1f)).toInt())
        }
        when (l.bgStyle) {
            1 -> c.drawRoundRect(RectF(-tw / 2 - padX, top - padY, tw / 2 + padX, bottom + padY), ts * 0.25f, ts * 0.25f, bp)
            2 -> c.drawRect(-w * 2, top - padY, w * 2, bottom + padY, bp)
            3 -> {
                val r = RectF(-tw / 2 - padX, top - padY, tw / 2 + padX, bottom + padY)
                c.drawRoundRect(r, ts * 0.5f, ts * 0.5f, bp)
                val tail = Path()
                val tx = -tw / 4
                tail.moveTo(tx, r.bottom - 1)
                tail.lineTo(tx + ts * 0.45f, r.bottom - 1)
                tail.lineTo(tx - ts * 0.15f, r.bottom + ts * 0.5f)
                tail.close()
                c.drawPath(tail, bp)
            }
            4 -> {
                val r = RectF(-tw / 2 - padX * 1.3f, top - padY, tw / 2 + padX * 1.3f, bottom + padY)
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, bp)
            }
            5 -> lines.forEachIndexed { i, line ->
                val y = startY + i * lh
                val lw = fill.measureText(line)
                c.drawRoundRect(RectF(-lw / 2 - ts * 0.12f, y - ts * 0.42f, lw / 2 + ts * 0.12f, y + ts * 0.14f), ts * 0.08f, ts * 0.08f, bp)
            }
        }
    }
}
