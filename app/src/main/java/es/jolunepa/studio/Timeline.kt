package es.jolunepa.studio

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Lo que se ha tocado en la línea de tiempo. */
sealed class TlHit {
    data class ClipBody(val id: Long) : TlHit()
    data class ClipStart(val id: Long) : TlHit()
    data class ClipEnd(val id: Long) : TlHit()
    data class Transition(val index: Int) : TlHit()
    data class LayerBody(val id: Long) : TlHit()
    data class LayerStart(val id: Long) : TlHit()
    data class LayerEnd(val id: Long) : TlHit()
    data class VoiceBody(val id: Long) : TlHit()
    data class VoiceStart(val id: Long) : TlHit()
    data class VoiceEnd(val id: Long) : TlHit()
    data object MusicBar : TlHit()
    data object AddSub : TlHit()
    data object AddVoice : TlHit()
    data object AddMusic : TlHit()
    data object Empty : TlHit()
}

/** Zoom de la línea de tiempo (píxeles por milisegundo). */
class TimelineZoom {
    var pxPerMs by mutableFloatStateOf(0.12f)
}

private const val C_AMBER = 0xFFEF9F27.toInt()
private const val C_AMBER_DARK = 0xFFBA7517.toInt()
private const val C_AMBER_LIGHT = 0xFFFAC775.toInt()
private const val C_ON_AMBER = 0xFF412402.toInt()
private const val C_GREEN_LIGHT = 0xFF97C459.toInt()
private const val C_GREEN = 0xFF3B6D11.toInt()
private const val C_CARD = 0xFF27500A.toInt()
private const val C_BG = 0xFF0F2402.toInt()
private const val C_TEXT = 0xFFEAF3DE.toInt()
private const val C_DARK = 0xFF173404.toInt()

/** Una pista de la línea de tiempo con sus capas. */
class TlRow(val label: String, val layers: List<Layer>)

/** Pistas: cada firma, todos los subtítulos juntos, cada texto y cada emoji/imagen. */
fun timelineRows(layers: List<Layer>): List<TlRow> {
    val rows = mutableListOf<TlRow>()
    layers.filter { it.name == "Firma" }.forEach { rows.add(TlRow("Firma", listOf(it))) }
    val subs = layers.filter { it.isSubtitle }
    rows.add(TlRow("Subtít.", subs))
    layers.filter { it.type == LayerType.TEXT && !it.isSubtitle }.forEach { rows.add(TlRow("Texto", listOf(it))) }
    layers.filter { it.type == LayerType.PIP }.forEach { rows.add(TlRow("Superp.", listOf(it))) }
    layers.filter { it.type == LayerType.IMAGE && it.name != "Firma" }.forEach {
        rows.add(TlRow(if (it.path.startsWith("emoji:")) "Emoji" else "Imagen", listOf(it)))
    }
    return rows
}

@Composable
fun Timeline(
    st: VideoState,
    zoom: TimelineZoom,
    onSeek: (Long) -> Unit,
    onHit: (TlHit) -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val thumbs = remember { mutableStateMapOf<String, List<Bitmap>>() }

    // Fotogramas de cada clip
    LaunchedEffect(st.project.clips.map { "${it.id}_${it.trimStartUs}_${it.trimEndUs}" }) {
        for (c in st.project.clips) {
            val key = "${c.id}_${c.trimStartUs}_${c.trimEndUs}"
            if (thumbs.containsKey(key)) continue
            val n = if (c.isImage) 1 else ((c.outDurationUs / 1_500_000L).toInt() + 1).coerceIn(1, 10)
            val list = withContext(Dispatchers.IO) {
                (0 until n).mapNotNull { k ->
                    val t = c.trimStartUs + (c.trimEndUs - c.trimStartUs) * k / max(1, n)
                    VideoEngine.frame(ctx, c, t, 120)
                }
            }
            if (list.isNotEmpty()) thumbs[key] = list
        }
    }

    val rulerH = 22 * density
    val videoH = 56 * density
    val musicH = 26 * density
    val gap = 4 * density
    val nRows = timelineRows(st.layers).size
    val rowHNow = (if (nRows > 4) 22 else 26) * density
    val voiceRow = rowHNow + gap
    val heightPx = rulerH + nRows * (rowHNow + gap) + videoH + gap * 2 + voiceRow + musicH + gap
    val heightDp = (heightPx / density).dp

    // Geometría compartida por el dibujo y los gestos
    class Geo(val w: Float) {
        val rows = timelineRows(st.layers)
        val rowH = (if (rows.size > 4) 22 else 26) * density
        val labelW = 46 * density
        val center = labelW + (w - labelW) / 2f
        val total = st.project.totalUs / 1000f
        fun x(ms: Float) = center + (ms - st.positionMs) * zoom.pxPerMs
        fun rowTop(i: Int) = rulerH + i * (rowH + gap)
        val videoTop = rulerH + rows.size * (rowH + gap) + gap
        val voiceTop = videoTop + videoH + gap * 2
        val hasVoice = true
        val musicTop = voiceTop + rowH + gap
        val handle = 14 * density
        fun layerEnd(l: Layer) = if (l.endMs < 0) total else l.endMs.toFloat()
    }

    fun hitTest(g: Geo, px: Float, py: Float): TlHit {
        if (px < g.labelW) return TlHit.Empty
        // Transiciones
        val clips = st.project.clips
        if (py >= g.videoTop && py <= g.videoTop + videoH) {
            for (i in 0 until clips.size - 1) {
                val bx = g.x(st.project.clipStartUs(i + 1) / 1000f)
                if (abs(px - bx) < 12 * density && abs(py - (g.videoTop + videoH / 2)) < 14 * density) return TlHit.Transition(i)
            }
            for ((i, c) in clips.withIndex()) {
                val x0 = g.x(st.project.clipStartUs(i) / 1000f)
                val x1 = x0 + c.outDurationUs / 1000f * zoom.pxPerMs
                if (c.id == st.selectedClipId) {
                    if (px in (x0 - g.handle)..(x0 + g.handle * 0.6f)) return TlHit.ClipStart(c.id)
                    if (px in (x1 - g.handle * 0.6f)..(x1 + g.handle)) return TlHit.ClipEnd(c.id)
                }
                if (px in x0..x1) return TlHit.ClipBody(c.id)
            }
            return TlHit.Empty
        }
        g.rows.forEachIndexed { i, row ->
            val top = g.rowTop(i)
            if (py in top..(top + g.rowH)) {
                row.layers.firstOrNull { it.id == st.selectedId }?.let { l ->
                    val x0 = g.x(l.startMs.toFloat())
                    val x1 = g.x(g.layerEnd(l))
                    if (px in (x0 - g.handle)..(x0 + g.handle * 0.6f)) return TlHit.LayerStart(l.id)
                    if (px in (x1 - g.handle * 0.6f)..(x1 + g.handle)) return TlHit.LayerEnd(l.id)
                }
                for (l in row.layers.reversed()) {
                    if (px in g.x(l.startMs.toFloat())..g.x(g.layerEnd(l))) return TlHit.LayerBody(l.id)
                }
                if (row.layers.isEmpty() && row.label == "Subtít.") return TlHit.AddSub
                return TlHit.Empty
            }
        }
        if (g.hasVoice && py >= g.voiceTop && py <= g.voiceTop + g.rowH) {
            st.selectedVoice?.let { v ->
                val x0 = g.x(v.startMs.toFloat())
                val x1 = g.x(v.endMs.toFloat())
                if (px in (x0 - g.handle)..(x0 + g.handle * 0.6f)) return TlHit.VoiceStart(v.id)
                if (px in (x1 - g.handle * 0.6f)..(x1 + g.handle)) return TlHit.VoiceEnd(v.id)
            }
            for (v in st.project.voices.reversed()) {
                if (px in g.x(v.startMs.toFloat())..g.x(v.endMs.toFloat())) return TlHit.VoiceBody(v.id)
            }
            return if (st.project.voices.isEmpty()) TlHit.AddVoice else TlHit.Empty
        }
        if (py >= g.musicTop && py <= g.musicTop + musicH) return if (st.project.music != null) TlHit.MusicBar else TlHit.AddMusic
        return TlHit.Empty
    }

    Canvas(
        Modifier.fillMaxWidth().height(heightDp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val g = Geo(size.width.toFloat())
                val hit = hitTest(g, down.position.x, down.position.y)
                var moved = 0f
                var edited = false
                var last: PointerEvent
                var accMs = 0f
                var totDx = 0f
                var totDy = 0f
                var decided = false
                var vertical = false
                do {
                    last = awaitPointerEvent()
                    val pressed = last.changes.filter { it.pressed }
                    if (pressed.size > 1) {
                        val z = last.calculateZoom()
                        if (z != 1f) zoom.pxPerMs = (zoom.pxPerMs * z).coerceIn(0.01f, 1.5f)
                        moved += 100f
                        last.changes.forEach { it.consume() }
                        continue
                    }
                    val ch = last.changes.firstOrNull() ?: break
                    val dx = ch.positionChange().x
                    totDx += dx
                    totDy += ch.positionChange().y
                    moved += abs(dx)
                    if (!decided) {
                        if (abs(totDx) < 8f && abs(totDy) < 8f) continue
                        decided = true
                        if (abs(totDy) > abs(totDx)) { vertical = true; break }
                    }
                    val dMs = dx / zoom.pxPerMs
                    when (hit) {
                        is TlHit.LayerStart, is TlHit.LayerEnd, is TlHit.LayerBody -> {
                            val id = when (hit) { is TlHit.LayerStart -> hit.id; is TlHit.LayerEnd -> hit.id; is TlHit.LayerBody -> hit.id; else -> 0L }
                            if (id == st.selectedId) {
                                if (!edited) { st.pushHistory(); edited = true }
                                val total = st.project.totalUs / 1000
                                st.updateLayer(id) { l ->
                                    val end = if (l.endMs < 0) total else l.endMs
                                    var s = l.startMs
                                    var e = end
                                    when (hit) {
                                        is TlHit.LayerStart -> s = (s + dMs.toLong()).coerceIn(0, e - 300)
                                        is TlHit.LayerEnd -> {
                                            val maxEnd = if (l.type == LayerType.PIP) minOf(total, s + (l.srcDurUs - l.trimStartUs) / 1000) else total
                                            e = (e + dMs.toLong()).coerceIn(s + 300, maxEnd.coerceAtLeast(s + 300))
                                        }
                                        else -> {
                                            val len = e - s
                                            s = (s + dMs.toLong()).coerceIn(0, (total - len).coerceAtLeast(0))
                                            e = s + len
                                        }
                                    }
                                    l.copy(startMs = s, endMs = if (e >= total - 100) -1 else e)
                                }
                            } else scrub(st, dMs, onSeek)
                        }
                        is TlHit.ClipStart, is TlHit.ClipEnd -> {
                            val id = if (hit is TlHit.ClipStart) hit.id else (hit as TlHit.ClipEnd).id
                            if (!edited) { st.pushHistory(); edited = true }
                            accMs += dMs
                            st.updateClip(id) { c ->
                                if (c.isImage) {
                                    if (hit is TlHit.ClipEnd) {
                                        val d = (c.srcDurationUs + (dMs * 1000).toLong()).coerceIn(300_000L, 60_000_000L)
                                        c.copy(srcDurationUs = d, trimEndUs = d)
                                    } else c
                                } else if (hit is TlHit.ClipStart) {
                                    c.copy(trimStartUs = (c.trimStartUs + (dMs * 1000 * c.speed).toLong()).coerceIn(0, c.trimEndUs - 300_000))
                                } else {
                                    c.copy(trimEndUs = (c.trimEndUs + (dMs * 1000 * c.speed).toLong()).coerceIn(c.trimStartUs + 300_000, c.srcDurationUs))
                                }
                            }
                        }
                        is TlHit.VoiceBody, is TlHit.VoiceStart, is TlHit.VoiceEnd -> {
                            val id = when (hit) { is TlHit.VoiceBody -> hit.id; is TlHit.VoiceStart -> hit.id; is TlHit.VoiceEnd -> hit.id; else -> 0L }
                            if (id == st.selectedVoiceId) {
                                if (!edited) { st.pushHistory(); edited = true }
                                val d = dMs.toLong()
                                st.updateVoice(id) { v ->
                                    when (hit) {
                                        is TlHit.VoiceStart -> {
                                            val nt = (v.trimStartUs + d * 1000).coerceIn(0, v.trimEndUs - 300_000)
                                            v.copy(trimStartUs = nt, startMs = (v.startMs + (nt - v.trimStartUs) / 1000).coerceAtLeast(0))
                                        }
                                        is TlHit.VoiceEnd -> v.copy(trimEndUs = (v.trimEndUs + d * 1000).coerceIn(v.trimStartUs + 300_000, v.durationUs))
                                        else -> v.copy(startMs = (v.startMs + d).coerceIn(0, (st.project.totalUs / 1000 - 300).coerceAtLeast(0)))
                                    }
                                }
                            } else scrub(st, dMs, onSeek)
                        }
                        else -> scrub(st, dMs, onSeek)
                    }
                    ch.consume()
                } while (last.changes.any { it.pressed })
                st.scrubbing = false
                if (!vertical && moved < 8f && abs(totDy) < 8f) onHit(hit)
            }
        },
    ) {
        val g = Geo(size.width)
        val W = size.width
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f * density; color = C_GREEN_LIGHT }
            c.drawColor(C_BG)
            // Franjas de cada pista
            val lane = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C_DARK }
            val laneLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C_CARD; style = Paint.Style.STROKE; strokeWidth = 1f * density }
            fun drawLane(top: Float, h: Float, fill: Int = C_DARK) {
                lane.color = fill
                val r = RectF(g.labelW + 3 * density, top, W + 20 * density, top + h)
                c.drawRoundRect(r, 8 * density, 8 * density, lane)
                c.drawRoundRect(r, 8 * density, 8 * density, laneLine)
            }
            g.rows.forEachIndexed { i, _ -> drawLane(g.rowTop(i), g.rowH) }
            drawLane(g.videoTop - 2 * density, videoH + 4 * density, 0xFF0B1C02.toInt())
            drawLane(g.voiceTop, g.rowH)
            drawLane(g.musicTop, musicH)
            // Fondo de la regla
            p.color = 0xFF0B1C02.toInt()
            c.drawRect(g.labelW, 0f, W, rulerH, p)
            p.color = C_GREEN
            c.drawRect(g.labelW, rulerH - 1 * density, W, rulerH, p)
            c.save()
            c.clipRect(g.labelW, 0f, W, size.height)
            // Regla
            val stepMs = when {
                zoom.pxPerMs > 0.4f -> 500
                zoom.pxPerMs > 0.15f -> 1000
                zoom.pxPerMs > 0.06f -> 2000
                zoom.pxPerMs > 0.025f -> 5000
                else -> 10000
            }
            var t = ((st.positionMs - (g.center - g.labelW) / zoom.pxPerMs) / stepMs).toLong().coerceAtLeast(0) * stepMs
            val rulerText = Paint(tp).apply { color = 0xFFC0DD97.toInt(); textSize = 10f * density }
            while (g.x(t.toFloat()) < W && t <= g.total + stepMs) {
                val x = g.x(t.toFloat())
                p.color = C_GREEN_LIGHT
                c.drawRect(x, rulerH - 6 * density, x + 1 * density, rulerH, p)
                c.drawText(fmtShort(t), x + 3 * density, rulerH - 7 * density, rulerText)
                val half = x + stepMs / 2f * zoom.pxPerMs
                c.drawRect(half, rulerH - 3 * density, half + 1 * density, rulerH, p)
                t += stepMs
            }
            // Capas
            val rows = g.rows
            val rowH = g.rowH
            rows.forEachIndexed { i, row -> row.layers.forEach { l ->
                val top = g.rowTop(i)
                val x0 = g.x(l.startMs.toFloat())
                val x1 = g.x(g.layerEnd(l))
                val (bg, fg) = when {
                    l.type == LayerType.PIP -> 0xFFC0DD97.toInt() to C_DARK
                    l.name == "Firma" -> C_AMBER_DARK to C_ON_AMBER
                    l.type == LayerType.TEXT -> C_GREEN_LIGHT to C_DARK
                    else -> C_AMBER_LIGHT to C_ON_AMBER
                }
                p.color = bg
                p.alpha = if (l.visible) 255 else 110
                c.drawRoundRect(RectF(x0, top + 2, x1, top + rowH - 2), 6 * density, 6 * density, p)
                p.alpha = 255
                val label = Paint(tp).apply { color = fg; textSize = 10f * density }
                c.save()
                c.clipRect(x0, top, x1, top + rowH)
                c.drawText(l.label().replace('\n', ' '), max(x0, g.labelW) + 6 * density, top + rowH / 2 + 3.5f * density, label)
                c.restore()
                if (l.id == st.selectedId) drawSelection(c, x0, x1, top + 1, top + rowH - 1, density)
            } }
            // Voz en off
            if (g.hasVoice) {
                st.project.voices.forEachIndexed { vi, v ->
                    val top = g.voiceTop
                    val x0 = g.x(v.startMs.toFloat())
                    val x1 = g.x(v.endMs.toFloat())
                    p.color = 0xFFD3D1C7.toInt()
                    c.drawRoundRect(RectF(x0, top + 2, x1, top + rowH - 2), 6 * density, 6 * density, p)
                    p.color = 0xFF888780.toInt()
                    var wx = x0 + 4 * density
                    var n = vi * 31
                    while (wx < x1 - 4 * density) {
                        val hh = (((n * 7919) % 11) / 11f * 0.6f + 0.2f) * (rowH - 6) / 2
                        c.drawRect(wx, top + rowH / 2 - hh / 2, wx + 1.6f * density, top + rowH / 2 + hh / 2, p)
                        wx += 3.5f * density
                        n++
                    }
                    val vp = Paint(tp).apply { color = C_DARK; textSize = 10f * density }
                    c.drawText("Voz ${vi + 1}", max(x0, g.labelW) + 6 * density, top + rowH / 2 + 3.5f * density, vp)
                    if (v.id == st.selectedVoiceId) drawSelection(c, x0, x1, top + 1, top + rowH - 1, density)
                }
            }
            // Vídeo
            var start = 0f
            st.project.clips.forEachIndexed { i, clip ->
                val x0 = g.x(start)
                val wMs = clip.outDurationUs / 1000f
                val x1 = x0 + wMs * zoom.pxPerMs
                val top = g.videoTop
                val r = RectF(x0 + 1, top, x1 - 1, top + videoH)
                c.save()
                val path = android.graphics.Path().apply { addRoundRect(r, 6 * density, 6 * density, android.graphics.Path.Direction.CW) }
                c.clipPath(path)
                p.color = C_GREEN
                c.drawRect(r, p)
                val frames = thumbs["${clip.id}_${clip.trimStartUs}_${clip.trimEndUs}"]
                if (!frames.isNullOrEmpty()) {
                    val tileW = videoH * 0.8f
                    var tx = x0
                    var k = 0
                    while (tx < x1) {
                        if (tx + tileW > g.labelW && tx < W) {
                            val f = frames[(k * frames.size / max(1, ((x1 - x0) / tileW).toInt() + 1)).coerceIn(0, frames.size - 1)]
                            val sc = max(tileW / f.width, videoH / f.height)
                            val sw = tileW / sc
                            val sh = videoH / sc
                            val sx = (f.width - sw) / 2
                            val sy = (f.height - sh) / 2
                            c.drawBitmap(f, android.graphics.Rect(sx.toInt(), sy.toInt(), (sx + sw).toInt(), (sy + sh).toInt()), RectF(tx, top, tx + tileW, top + videoH), p)
                        }
                        tx += tileW
                        k++
                    }
                }
                val info = (if (clip.isImage) "Foto" else fmtSpeed(clip.speed)) + " · " + fmtSec(clip.outDurationUs) + (if (clip.muted) " · sin sonido" else "")
                val ip = Paint(tp).apply { color = C_TEXT; textSize = 9f * density }
                val tw = ip.measureText(info)
                p.color = 0x99000000.toInt()
                c.drawRect(x0 + 1, top + videoH - 13 * density, x0 + tw + 8 * density, top + videoH, p)
                c.drawText(info, x0 + 4 * density, top + videoH - 3.5f * density, ip)
                c.restore()
                if (clip.id != st.selectedClipId) {
                    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * density; color = C_TEXT }
                    c.drawRoundRect(RectF(x0 + 1, top, x1 - 1, top + videoH), 6 * density, 6 * density, bp)
                }
                if (clip.id == st.selectedClipId) drawSelection(c, x0, x1, top, top + videoH, density)
                // Puntos del encuadre animado (rombos ámbar)
                if (clip.frames.isNotEmpty()) {
                    val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEF9F27.toInt() }
                    val op = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF412402.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.2f * density }
                    val rr = 4.5f * density
                    val cy = top + 7 * density
                    clip.frames.forEach { f ->
                        val fx = x0 + (f.atUs / 1000f) * zoom.pxPerMs
                        val d = android.graphics.Path().apply { moveTo(fx, cy - rr); lineTo(fx + rr, cy); lineTo(fx, cy + rr); lineTo(fx - rr, cy); close() }
                        c.drawPath(d, dp); c.drawPath(d, op)
                    }
                }
                start += wMs
                // Botón de transición
                if (i < st.project.clips.size - 1) {
                    val bx = g.x(start)
                    val cy = top + videoH / 2
                    p.color = if (clip.transitionAfter) C_AMBER else C_TEXT
                    c.drawRoundRect(RectF(bx - 8 * density, cy - 11 * density, bx + 8 * density, cy + 11 * density), 4 * density, 4 * density, p)
                    val sp = Paint(tp).apply { color = if (clip.transitionAfter) C_ON_AMBER else C_DARK; textSize = 11f * density; textAlign = Paint.Align.CENTER }
                    c.drawText("⇄", bx, cy + 4 * density, sp)
                }
            }
            // Pistas vacías con su botón
            val addP = Paint(tp).apply { color = C_GREEN_LIGHT; textSize = 11f * density }
            fun addHint(text: String, top: Float, h: Float) {
                val x = g.labelW + 12 * density
                val cy = top + h / 2
                val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.3f * density; color = C_GREEN_LIGHT }
                c.drawCircle(x + 7 * density, cy, 7 * density, cp)
                c.drawText("+", x + 4 * density, cy + 4 * density, addP)
                c.drawText(text, x + 20 * density, cy + 4 * density, addP)
            }
            g.rows.forEachIndexed { i, row -> if (row.layers.isEmpty() && row.label == "Subtít.") addHint("Añadir subtítulo", g.rowTop(i), g.rowH) }
            if (st.project.voices.isEmpty()) addHint("Grabar voz", g.voiceTop, g.rowH)
            if (st.project.music == null) addHint("Añadir música", g.musicTop, musicH)
            // Música
            st.project.music?.let { m ->
                val top = g.musicTop
                val x0 = g.x(0f)
                val x1 = g.x(g.total)
                p.color = C_GREEN
                c.drawRoundRect(RectF(x0, top, x1, top + musicH), 6 * density, 6 * density, p)
                p.color = C_GREEN_LIGHT
                var wx = max(x0, g.labelW) + 4 * density
                var n = 0
                while (wx < min(x1, W) - 2) {
                    val hh = (((n * 7919) % 13) / 13f * 0.7f + 0.2f) * musicH / 2
                    c.drawRect(wx, top + musicH / 2 - hh / 2, wx + 2 * density, top + musicH / 2 + hh / 2, p)
                    wx += 4 * density
                    n++
                }
                val mp = Paint(tp).apply { color = C_TEXT; textSize = 10f * density }
                c.drawText("♪ " + m.name, max(x0, g.labelW) + 6 * density, top + musicH / 2 + 3.5f * density, mp)
            }
            c.restore()
            // Etiquetas de la izquierda
            p.color = C_BG
            c.drawRect(0f, 0f, g.labelW, size.height, p)
            val lp = Paint(tp).apply { textSize = 9.5f * density; color = C_GREEN_LIGHT }
            g.rows.forEachIndexed { i, row ->
                c.drawText(row.label, 4 * density, g.rowTop(i) + g.rowH / 2 + 3.5f * density, lp)
            }
            c.drawText("Voz", 4 * density, g.voiceTop + g.rowH / 2 + 3.5f * density, lp)
            c.drawText("Vídeo", 4 * density, g.videoTop + videoH / 2 + 3.5f * density, lp)
            c.drawText("Música", 4 * density, g.musicTop + musicH / 2 + 3.5f * density, lp)
            // Línea de reproducción
            p.color = C_AMBER_LIGHT
            c.drawRect(g.center - 1 * density, 0f, g.center + 1 * density, size.height, p)
            val bt = Paint(tp).apply { color = C_ON_AMBER; textSize = 10f * density; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            val label = fmtMs(st.positionMs)
            val bw = bt.measureText(label) + 10 * density
            c.drawRoundRect(RectF(g.center - bw / 2, 1 * density, g.center + bw / 2, 16 * density), 5 * density, 5 * density, p)
            c.drawText(label, g.center, 12 * density, bt)
        }
    }
}

private fun scrub(st: VideoState, dMs: Float, onSeek: (Long) -> Unit) {
    st.scrubbing = true
    val total = st.project.totalUs / 1000
    val pos = (st.positionMs - dMs.toLong()).coerceIn(0, total)
    onSeek(pos)
}

private fun drawSelection(c: android.graphics.Canvas, x0: Float, x1: Float, top: Float, bottom: Float, density: Float) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = C_AMBER
    }
    c.drawRoundRect(RectF(x0, top, x1, bottom), 6 * density, 6 * density, p)
    val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C_AMBER }
    val hw = 9 * density
    c.drawRoundRect(RectF(x0 - hw, top, x0 + 1, bottom), 4 * density, 4 * density, f)
    c.drawRoundRect(RectF(x1 - 1, top, x1 + hw, bottom), 4 * density, 4 * density, f)
    val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C_ON_AMBER; strokeWidth = 1.5f * density }
    val cy = (top + bottom) / 2
    c.drawLine(x0 - hw / 2, cy - 5 * density, x0 - hw / 2, cy + 5 * density, g)
    c.drawLine(x1 + hw / 2, cy - 5 * density, x1 + hw / 2, cy + 5 * density, g)
}

fun fmtShort(ms: Long): String {
    val s = ms / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
