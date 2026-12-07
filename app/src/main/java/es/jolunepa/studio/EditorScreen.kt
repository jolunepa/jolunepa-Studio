package es.jolunepa.studio

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String, val icon: ImageVector) {
    LAYERS("Capas", Icons.Outlined.Layers),
    FIRMA("Firma", Icons.Outlined.Draw),
    TEXT("Texto", Icons.Outlined.TextFields),
    EMOJI("Emojis", Icons.Outlined.EmojiEmotions),
    ADJUST("Ajustes", Icons.Outlined.Tune),
    CROP("Recorte", Icons.Outlined.Crop),
    RETOUCH("Retoque", Icons.Outlined.AutoFixHigh),
}

enum class Tool { NONE, MAGIC, CLONE, PATCH }

const val THUMB_TEMPLATE = "__miniatura__"

/** Plantillas de miniatura de YouTube (1280 × 720). */
fun thumbnailTemplate(style: Int): Template {
    val bebas = "asset:BebasNeue.ttf"
    val layers = when (style) {
        1 -> listOf(
            Layer(type = LayerType.TEXT, text = "TU TÍTULO AQUÍ", font = bebas, size = 0.09f, x = 0.5f, y = 0.86f,
                color = 0xFF173404.toInt(), bgStyle = 2, bgColor = 0xFFEF9F27.toInt(), bgOpacity = 1f),
        )
        2 -> listOf(
            Layer(type = LayerType.TEXT, text = "TU\nTÍTULO", font = bebas, size = 0.15f, x = 0.25f, y = 0.5f,
                color = 0xFFFAC775.toInt(), outline = 0.6f, outlineColor = 0xFF000000.toInt(), shadow = 0.8f),
        )
        else -> listOf(
            Layer(type = LayerType.TEXT, text = "TU TÍTULO AQUÍ", font = bebas, size = 0.12f, x = 0.5f, y = 0.8f,
                color = 0xFFFFFFFF.toInt(), outline = 0.55f, outlineColor = 0xFF000000.toInt(), shadow = 0.8f),
        )
    }
    return Template(THUMB_TEMPLATE, "Miniatura", Aspect.WIDE, layers)
}

/** Estado de la herramienta de retoque en curso. */
class RetouchUi {
    var tool by mutableStateOf(Tool.NONE)
    var brushDp by mutableStateOf(28f)
    val strokes = mutableStateListOf<List<NPoint>>()
    val current = mutableStateListOf<NPoint>()
    var cloneSource by mutableStateOf<NPoint?>(null)
    var cloneOffset by mutableStateOf<NPoint?>(null)
    var pickingSource by mutableStateOf(false)
    var patchMoving by mutableStateOf(false)
    var patchOffset by mutableStateOf(NPoint(0f, 0f))

    fun reset() {
        strokes.clear(); current.clear()
        patchMoving = false
        patchOffset = NPoint(0f, 0f)
        pickingSource = false
    }
}

@Composable
fun EditorScreen(uri: Uri, template: Template?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember(uri) { EditorState(uri) }
    val ru = remember { RetouchUi() }
    var tab by remember { mutableStateOf(if (template?.file == THUMB_TEMPLATE) Tab.TEXT else Tab.FIRMA) }
    var busy by remember { mutableStateOf<String?>(null) }
    var busyProgress by remember { mutableStateOf<Float?>(null) }
    var askExit by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        val bmp = withContext(Dispatchers.IO) { runCatching { Imaging.decode(ctx, uri, 2048) }.getOrNull() }
        if (bmp == null) {
            loadError = true
            return@LaunchedEffect
        }
        st.orig = bmp
        st.base = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        if (template != null) {
            st.layers.addAll(template.layers.map { it.copy(id = newId()) })
            st.crop = CropState(aspect = template.aspect)
            st.isThumbnail = template.file == THUMB_TEMPLATE
            if (st.isThumbnail) st.selectedId = st.layers.firstOrNull { it.type == LayerType.TEXT }?.id
        }
        st.baseVersion++
    }

    // Mapa de luminosidad para el modo Auto (se recalcula con calma).
    LaunchedEffect(st.baseVersion, st.crop, st.adjust) {
        delay(120)
        st.lumMap = withContext(Dispatchers.Default) { runCatching { st.buildLumMap() }.getOrNull() }
    }

    BackHandler {
        if (ru.tool != Tool.NONE) { ru.tool = Tool.NONE; ru.reset() } else if (st.dirty) askExit = true else onClose()
    }

    if (loadError) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("No se ha podido abrir la foto.", color = C.Text, fontSize = 16.sp)
            Spacer(Modifier.height(16.dp))
            AmberButton("Volver", modifier = Modifier.fillMaxWidth(), onClick = onClose)
        }
        return
    }

    fun afterUndoRedo(opsChanged: Boolean) {
        if (opsChanged) {
            scope.launch {
                busy = "Rehaciendo retoques…"
                withContext(Dispatchers.Default) { st.rebuildBase(ctx) }
                busy = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Barra superior
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Outlined.Close, "Cerrar") { if (st.dirty) askExit = true else onClose() }
            Spacer(Modifier.weight(1f))
            IconBtn(Icons.AutoMirrored.Outlined.Undo, "Deshacer", enabled = st.canUndo) { afterUndoRedo(st.undo()) }
            IconBtn(Icons.AutoMirrored.Outlined.Redo, "Rehacer", enabled = st.canRedo) { afterUndoRedo(st.redo()) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(C.Amber).clickable { if (st.orig != null) showSave = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text("Guardar", color = C.OnAmber, fontWeight = FontWeight.Medium, fontSize = 14.sp) }
        }

        // Vista previa
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            val o = st.orig
            if (o == null) {
                Text("Abriendo foto…", color = C.Sub)
            } else {
                PreviewCanvas(st, ru, tab, onRetouchStroke = { stroke ->
                    scope.launch { handleStroke(ctx, st, ru, stroke) }
                })
            }
        }

        // Panel de la pestaña
        Box(Modifier.fillMaxWidth().height(290.dp).background(C.Bg).padding(horizontal = 12.dp, vertical = 6.dp)) {
            when (tab) {
                Tab.LAYERS -> LayersPanel(st)
                Tab.FIRMA -> FirmaPanel(st)
                Tab.TEXT -> TextPanel(st)
                Tab.EMOJI -> EmojiPanel(st)
                Tab.ADJUST -> AdjustPanel(st)
                Tab.CROP -> CropPanel(st)
                Tab.RETOUCH -> RetouchPanel(
                    st, ru,
                    setBusy = { t, p -> busy = t; busyProgress = p },
                )
            }
        }

        // Barra de pestañas
        Row(Modifier.fillMaxWidth().background(C.Card).padding(vertical = 6.dp)) {
            Tab.entries.forEach { t ->
                val sel = t == tab
                Column(
                    Modifier.weight(1f).clickable {
                        if (tab == Tab.RETOUCH && t != Tab.RETOUCH) { ru.tool = Tool.NONE; ru.reset() }
                        tab = t
                    }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, null, tint = if (sel) C.Amber else C.Soft, modifier = Modifier.size(22.dp))
                    Text(t.label, color = if (sel) C.Amber else C.Soft, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }

    busy?.let { BusyDialog(it, busyProgress) }
    if (askExit) {
        ConfirmDialog("¿Salir sin guardar? Se perderán los cambios.", "Salir", onDismiss = { askExit = false }) { askExit = false; onClose() }
    }
    if (showSave) {
        SaveDialog(st, onDismiss = { showSave = false }, onFinished = onClose)
    }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, enabled: Boolean = true, tint: Color = C.Text, onClick: () -> Unit) {
    Icon(
        icon, desc, tint = if (enabled) tint else C.Card2,
        modifier = Modifier.size(42.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).padding(9.dp),
    )
}

/** Aplica el trazo terminado según la herramienta. */
private suspend fun handleStroke(ctx: android.content.Context, st: EditorState, ru: RetouchUi, stroke: List<NPoint>) {
    if (st.base == null) return
    when (ru.tool) {
        Tool.CLONE -> {
            val src = ru.cloneSource ?: return
            val off = ru.cloneOffset ?: NPoint(src.x - stroke.first().x, src.y - stroke.first().y).also { ru.cloneOffset = it }
            val op = RetouchOp(kind = RetouchKind.CLONE, strokes = listOf(stroke), radius = ru.radiusNorm(st), dx = off.x, dy = off.y)
            applyOp(ctx, st, op)
        }
        Tool.MAGIC, Tool.PATCH -> ru.strokes.add(stroke)
        Tool.NONE -> {}
    }
}

/** Radio del pincel normalizado al ancho de la foto. */
fun RetouchUi.radiusNorm(st: EditorState): Float {
    val o = st.orig ?: return 0.02f
    val viewW = lastViewW.takeIf { it > 0f } ?: 1000f
    val scale = Imaging.viewScale(o.width, o.height, viewW, st.crop)
    val brushPx = brushDp * lastDensity
    return (brushPx / scale) / o.width
}

var lastViewW = 0f
var lastDensity = 3f

suspend fun applyOp(ctx: android.content.Context, st: EditorState, op: RetouchOp) {
    val cur = st.base ?: return
    val next = withContext(Dispatchers.Default) {
        val b = cur.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        Retouch.applyOne(ctx, b, op, st.patchCache)
        b
    }
    st.pushHistory()
    st.ops.add(op)
    st.base = next
    st.baseVersion++
}

@Composable
private fun PreviewCanvas(st: EditorState, ru: RetouchUi, tab: Tab, onRetouchStroke: (List<NPoint>) -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val o = st.orig ?: return
    val (ow, oh) = Imaging.outputSize(o.width, o.height, st.crop)
    val ratio = ow.toFloat() / oh

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxRatio = maxWidth.value / maxHeight.value
        val (wDp, hDp) = if (ratio > boxRatio) maxWidth to (maxWidth / ratio) else (maxHeight * ratio) to maxHeight
        lastDensity = density.density

        Canvas(
            Modifier.size(wDp, hDp)
                .pointerInput(tab, ru.tool, ru.pickingSource, ru.patchMoving, wDp, hDp) {
                    val W = size.width.toFloat()
                    val H = size.height.toFloat()
                    lastViewW = W
                    when {
                        tab == Tab.CROP -> cropGestures(st, W, H)
                        tab == Tab.RETOUCH && ru.tool != Tool.NONE -> retouchGestures(st, ru, W, H, onRetouchStroke)
                        else -> layerGestures(ctx, st, W, H)
                    }
                },
        ) {
            @Suppress("UNUSED_VARIABLE") val v = st.baseVersion
            val b = st.base ?: return@Canvas
            val W = size.width
            val H = size.height
            lastViewW = W
            val lum = st.lumMap
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                Imaging.drawBase(nc, b, W, H, st.crop, st.adjust)
                LayerRender.drawAll(ctx, nc, W, H, st.layers.toList(), lum?.let { m -> { r: android.graphics.RectF -> Imaging.averageLum(m, r) } })
            }
            // Selección
            val sel = st.selected
            if (sel != null && tab != Tab.CROP && tab != Tab.RETOUCH) {
                val (hw, hh) = LayerRender.halfSize(ctx, sel, W)
                val cx = sel.x * W
                val cy = sel.y * H
                drawIntoCanvas { c ->
                    val nc = c.nativeCanvas
                    nc.save()
                    nc.translate(cx, cy)
                    nc.rotate(sel.rotation)
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 2.5f
                        color = 0xFFEF9F27.toInt()
                        pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 8f), 0f)
                    }
                    nc.drawRect(-hw, -hh, hw, hh, p)
                    nc.restore()
                }
            }
            // Retoque: trazos y origen
            if (tab == Tab.RETOUCH) {
                val rPx = ru.brushDp * density.density
                fun toView(p: NPoint): Offset {
                    val (x, y) = Imaging.imageToView(p, o.width, o.height, W, H, st.crop)
                    return Offset(x, y)
                }
                val red = Color(0x88E24B4A)
                val all = ru.strokes.toList() + listOf(ru.current.toList())
                all.forEach { s ->
                    s.forEachIndexed { i, p ->
                        val v1 = toView(p)
                        drawCircle(red, rPx, v1)
                        if (i > 0) drawLine(red, toView(s[i - 1]), v1, strokeWidth = rPx * 2)
                    }
                }
                if (ru.tool == Tool.PATCH && ru.patchMoving) {
                    val off = ru.patchOffset
                    ru.strokes.forEach { s ->
                        s.forEach { p -> drawCircle(Color(0xFF97C459), rPx, toView(NPoint(p.x + off.x, p.y + off.y)), style = Stroke(2f)) }
                    }
                }
                if (ru.tool == Tool.CLONE) {
                    ru.cloneSource?.let { s ->
                        val v1 = toView(s)
                        drawCircle(Color(0xFF97C459), rPx, v1, style = Stroke(3f))
                        drawLine(Color(0xFF97C459), v1 - Offset(rPx, 0f), v1 + Offset(rPx, 0f), 2f)
                        drawLine(Color(0xFF97C459), v1 - Offset(0f, rPx), v1 + Offset(0f, rPx), 2f)
                    }
                }
            }
            // Recorte: rejilla de tercios
            if (tab == Tab.CROP) {
                val g = Color(0x66FFFFFF)
                for (i in 1..2) {
                    drawLine(g, Offset(W * i / 3, 0f), Offset(W * i / 3, H), 1.5f)
                    drawLine(g, Offset(0f, H * i / 3), Offset(W, H * i / 3), 1.5f)
                }
            }
        }
    }
}

suspend fun androidx.compose.ui.input.pointer.PointerInputScope.layerGestures(
    ctx: android.content.Context, st: LayerHost, W: Float, H: Float, isActive: (Layer) -> Boolean = { true },
    onDragging: (Boolean) -> Unit = {},
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val hit = st.layers.reversed().firstOrNull {
            it.visible && isActive(it) && LayerRender.hit(ctx, it, down.position.x, down.position.y, W, H, 30f)
        }
        if (hit != null) st.selectedId = hit.id
        val target = hit?.id ?: st.selectedId
        var pushed = false
        var moved = 0f
        var last: PointerEvent
        do {
            last = awaitPointerEvent()
            val pan = last.calculatePan()
            val zoom = last.calculateZoom()
            val rot = last.calculateRotation()
            moved += pan.getDistance()
            val multi = last.changes.count { it.pressed } > 1
            if (target != null && (hit != null || multi) && (pan != Offset.Zero || zoom != 1f || rot != 0f)) {
                if (!pushed) { st.pushHistory(); pushed = true; onDragging(true) }
                st.updateLayer(target) {
                    it.copy(
                        x = (it.x + pan.x / W).coerceIn(-0.2f, 1.2f),
                        y = (it.y + pan.y / H).coerceIn(-0.2f, 1.2f),
                        size = (it.size * zoom).coerceIn(0.005f, 4f),
                        rotation = it.rotation + rot,
                    )
                }
                last.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
            }
        } while (last.changes.any { it.pressed })
        if (pushed) onDragging(false)
        if (hit == null && moved < 12f) st.selectedId = null
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.cropGestures(st: EditorState, W: Float, H: Float) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pushed = false
        var last: PointerEvent
        do {
            last = awaitPointerEvent()
            val pan = last.calculatePan()
            val zoom = last.calculateZoom()
            if (pan != Offset.Zero || zoom != 1f) {
                if (!pushed) { st.pushHistory(); pushed = true }
                val o = st.orig ?: break
                val cr = Imaging.cropRect(o.width, o.height, st.crop)
                val c = st.crop
                val r = Imaging.cropRect(o.width, o.height, c)
                st.crop = c.copy(
                    cx = (r.centerX() - pan.x / W * cr.width()).coerceIn(0f, 1f),
                    cy = (r.centerY() - pan.y / H * cr.height()).coerceIn(0f, 1f),
                    zoom = (c.zoom * zoom).coerceIn(1f, 5f),
                )
                last.changes.forEach { it.consume() }
            }
        } while (last.changes.any { it.pressed })
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.retouchGestures(
    st: EditorState, ru: RetouchUi, W: Float, H: Float, onStroke: (List<NPoint>) -> Unit,
) {
    val o = st.orig ?: return
    fun img(p: Offset) = Imaging.viewToImage(p.x, p.y, o.width, o.height, W, H, st.crop)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (ru.tool == Tool.CLONE && (ru.pickingSource || ru.cloneSource == null)) {
            ru.cloneSource = img(down.position)
            ru.cloneOffset = null
            ru.pickingSource = false
            do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
            return@awaitEachGesture
        }
        if (ru.tool == Tool.PATCH && ru.patchMoving) {
            var lastPos = down.position
            var e: PointerEvent
            do {
                e = awaitPointerEvent()
                val ch = e.changes.firstOrNull() ?: break
                val a = img(lastPos)
                val b = img(ch.position)
                ru.patchOffset = NPoint(ru.patchOffset.x + (b.x - a.x), ru.patchOffset.y + (b.y - a.y))
                lastPos = ch.position
                ch.consume()
            } while (e.changes.any { it.pressed })
            return@awaitEachGesture
        }
        ru.current.clear()
        ru.current.add(img(down.position))
        var e: PointerEvent
        do {
            e = awaitPointerEvent()
            val ch = e.changes.firstOrNull() ?: break
            if (ch.positionChange() != Offset.Zero) {
                ru.current.add(img(ch.position))
                ch.consume()
            }
        } while (e.changes.any { it.pressed })
        val stroke = ru.current.toList()
        ru.current.clear()
        if (stroke.isNotEmpty()) onStroke(stroke)
    }
}

// ---------------- Guardar ----------------

@Composable
fun SaveDialog(st: EditorState, onDismiss: () -> Unit, onFinished: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(if (st.isThumbnail) 3 else Store.lastQuality(ctx).coerceAtMost(2)) }
    var png by remember { mutableStateOf(false) }
    var exif by remember { mutableStateOf(Store.keepExif(ctx)) }
    var asTemplate by remember { mutableStateOf(false) }
    var tName by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    if (saving) {
        BusyDialog(if (st.ops.any { it.kind == RetouchKind.INPAINT }) "Guardando a resolución completa…\nEl borrado mágico tarda un poco." else "Guardando…")
        return
    }

    DialogBox(onDismiss = { if (result == null) onDismiss() }) {
        val res = result
        if (res != null) {
            Text("Foto guardada", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Está en la galería, en el álbum «jolunepa Studio». Si conservas los datos EXIF, la galería la coloca en la fecha en que hiciste la foto, no en la de hoy.",
                color = C.Soft, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Spacer(Modifier.height(16.dp))
            AmberButton("Ver la foto", modifier = Modifier.fillMaxWidth()) {
                val i = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(res, if (png) "image/png" else "image/jpeg")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { ctx.startActivity(i) }
            }
            Spacer(Modifier.height(8.dp))
            SoftButton("Compartir", modifier = Modifier.fillMaxWidth(), bg = C.Card2) {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = if (png) "image/png" else "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, res)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(i, "Compartir foto"))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Seguir editando", modifier = Modifier.weight(1f), bg = C.Card2) { result = null; onDismiss() }
                AmberButton("Inicio", modifier = Modifier.weight(1f), onClick = onFinished)
            }
            return@DialogBox
        }
        Text("Guardar", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        SubTitle("Calidad")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Completa", quality == 0) { quality = 0 }
            Pill("2048 px", quality == 1) { quality = 1 }
            Pill("Redes · 1080 ancho", quality == 2) { quality = 2 }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Miniatura YouTube · 1280×720", quality == 3) { quality = 3 }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Formato")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("JPG", !png) { png = false }
            Pill("PNG", png) { png = true }
        }
        if (!png) {
            Spacer(Modifier.height(12.dp))
            SubTitle("Conservar datos EXIF")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Sí", exif) { exif = true }
                Pill("No", !exif) { exif = false }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(if (asTemplate) "✓ Guardar como plantilla" else "Guardar también como plantilla", asTemplate) { asTemplate = !asTemplate }
        }
        if (asTemplate) {
            Spacer(Modifier.height(8.dp))
            InputField(tName, "Nombre de la plantilla") { tName = it }
        }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = C.Danger, fontSize = 13.sp) }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Cancelar", modifier = Modifier.weight(1f), bg = C.Card2, onClick = onDismiss)
            AmberButton("Guardar", modifier = Modifier.weight(1f)) {
                if (quality != 3) Store.setLastQuality(ctx, quality)
                Store.setKeepExif(ctx, exif)
                if (asTemplate) Store.saveTemplate(ctx, tName.ifBlank { "Mi plantilla" }, st.crop.aspect, st.layers.toList())
                saving = true
                error = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            Exporter.export(
                                ctx, st.uri, st.crop, st.adjust, st.layers.toList(), st.ops.toList(),
                                ExportOptions(qualityToMaxSide(quality), png, exif, qualityToWidth(quality)),
                            )
                        }
                    }
                    saving = false
                    r.onSuccess { result = it; st.dirty = false }
                    r.onFailure {
                        error = if (it is OutOfMemoryError) "La foto es demasiado grande para la memoria del móvil. Prueba con calidad 2048 px." else "No se ha podido guardar: ${it.message}"
                    }
                }
            }
        }
    }
}
