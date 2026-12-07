package es.jolunepa.studio

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val palette = listOf(
    0xFFFFFFFF, 0xFF111111, 0xFFEF9F27, 0xFFFAC775, 0xFF97C459, 0xFF3B6D11,
    0xFFE24B4A, 0xFF378ADD, 0xFF85B7EB, 0xFFF4C0D1, 0xFF888780, 0xFFD3D1C7,
).map { it.toInt() }

@Composable
private fun PanelColumn(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = C.Sub, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
private fun SmallAction(text: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(C.Card).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.AmberLight, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = C.Text, fontSize = 13.sp)
    }
}

// ---------------- Capas ----------------

@Composable
fun LayersPanel(st: LayerHost) {
    PanelColumn {
        if (st.layers.isEmpty()) {
            Hint("Todavía no hay capas. Añade tu firma, un texto o un emoji desde las pestañas de abajo.")
            return@PanelColumn
        }
        st.layers.reversed().forEach { l ->
            val sel = l.id == st.selectedId
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(C.Card)
                    .then(if (sel) Modifier.border(1.5.dp, C.Amber, RoundedCornerShape(10.dp)) else Modifier)
                    .clickable { st.selectedId = l.id }.padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when (l.type) { LayerType.TEXT -> Icons.Outlined.TextFields; LayerType.PIP -> Icons.Outlined.Movie; else -> Icons.Outlined.Image }, null,
                    tint = C.AmberLight, modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(l.label(), color = C.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconBtn(Icons.Outlined.KeyboardArrowUp, "Subir") { st.moveLayer(l.id, up = true) }
                IconBtn(Icons.Outlined.KeyboardArrowDown, "Bajar") { st.moveLayer(l.id, up = false) }
                IconBtn(if (l.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, "Ver") {
                    st.pushHistory(); st.updateLayer(l.id) { it.copy(visible = !it.visible) }
                }
            }
        }
        val s = st.selected ?: return@PanelColumn
        Spacer(Modifier.height(8.dp))
        LayerCommon(st, s)
    }
}

/** Controles comunes de la capa seleccionada. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayerCommon(st: LayerHost, s: Layer) {
    val dur = st.durationMs
    if (dur != null && dur > 0) {
        val start = s.startMs.toFloat().coerceIn(0f, dur.toFloat())
        val end = (if (s.endMs < 0) dur else s.endMs).toFloat().coerceIn(start, dur.toFloat())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Aparece", color = C.Soft, fontSize = 13.sp, modifier = Modifier.width(86.dp))
            RangeSlider(
                value = start..end,
                onValueChange = { r ->
                    st.beginEdit()
                    st.updateSelected {
                        it.copy(
                            startMs = r.start.toLong(),
                            endMs = if (r.endInclusive >= dur - 100) -1 else r.endInclusive.toLong(),
                        )
                    }
                },
                onValueChangeFinished = { st.endEdit() },
                valueRange = 0f..dur.toFloat(),
                modifier = Modifier.weight(1f).height(32.dp),
                colors = SliderDefaults.colors(thumbColor = C.Amber, activeTrackColor = C.Amber, inactiveTrackColor = C.Card2),
            )
        }
        Text(
            "De ${fmtMs(start.toLong())} a ${if (s.endMs < 0) "el final" else fmtMs(end.toLong())}",
            color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(start = 86.dp, bottom = 4.dp),
        )
    }
    LabeledSlider("Opacidad", s.opacity, 0f..1f, { v -> st.beginEdit(); st.updateSelected { it.copy(opacity = v) } }, { st.endEdit() })
    if (s.type != LayerType.TEXT) {
        LabeledSlider("Tamaño", s.size, 0.02f..1.2f, { v -> st.beginEdit(); st.updateSelected { it.copy(size = v) } }, { st.endEdit() })
    }
    LabeledSlider("Giro", s.rotation, -180f..180f, { v -> st.beginEdit(); st.updateSelected { it.copy(rotation = v) } }, { st.endEdit() }) { "${it.toInt()}°" }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (s.type != LayerType.PIP) Pill(if (s.auto) "✓ Auto blanco/negro" else "Auto blanco/negro", s.auto) {
            st.pushHistory(); st.updateSelected { it.copy(auto = !it.auto) }
        }
        SmallAction("Centrar", Icons.Outlined.CenterFocusStrong) { st.pushHistory(); st.updateSelected { it.copy(x = 0.5f, rotation = 0f) } }
        if (s.type != LayerType.PIP) SmallAction("Voltear", Icons.Outlined.Flip) { st.pushHistory(); st.updateSelected { it.copy(flip = !it.flip) } }
        SmallAction("Duplicar", Icons.Outlined.ContentCopy) {
            st.addLayer(s.copy(id = newId(), x = (s.x + 0.04f).coerceAtMost(1f), y = (s.y - 0.04f).coerceAtLeast(0f)))
        }
        SmallAction("Borrar", Icons.Outlined.Delete) { st.removeLayer(s.id) }
    }
}

// ---------------- Firma e imágenes ----------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumb(file: File, modifier: Modifier, deleting: Boolean = false, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val bmp by produceState<ImageBitmap?>(null, file.absolutePath) {
        value = withContext(Dispatchers.IO) { Imaging.decodeFile(file.absolutePath, 500)?.asImageBitmap() }
    }
    Box(modifier) {
        CheckerBox(
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                .then(if (deleting) Modifier.border(2.dp, C.Danger, RoundedCornerShape(10.dp)) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            bmp?.let { Image(it, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit) }
        }
        if (deleting) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp).clip(CircleShape).background(C.Danger),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Close, "Borrar", tint = Color.White, modifier = Modifier.size(15.dp)) }
        }
    }
}

@Composable
fun FirmaPanel(st: LayerHost) {
    val ctx = LocalContext.current
    var firmas by remember { mutableStateOf(Store.firmas(ctx)) }
    var stickers by remember { mutableStateOf(Store.stickers(ctx)) }
    val importFirma = rememberPngImporter({ Store.firmasDir(ctx) }, "firma") { f ->
        firmas = Store.firmas(ctx)
        st.addLayer(Layer(type = LayerType.IMAGE, name = "Firma", path = f.absolutePath, size = 0.38f, y = 0.86f))
    }
    val importSticker = rememberPngImporter({ Store.stickersDir(ctx) }, "imagen") { f ->
        stickers = Store.stickers(ctx)
        st.addLayer(Layer(type = LayerType.IMAGE, name = "Imagen", path = f.absolutePath, size = 0.25f, y = 0.5f))
    }
    var manage by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    PanelColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SubTitle(if (manage) "Toca la que quieras borrar" else "Mis firmas · toca una para ponerla", Modifier.weight(1f))
            Pill(if (manage) "Listo" else "Borrar", manage) { manage = !manage }
        }
        Spacer(Modifier.height(6.dp))
        if (firmas.isEmpty()) Hint("Aún no tienes firmas. Importa un PNG con tu firma o tu logo.")
        firmas.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                row.forEach { f ->
                    Thumb(f, Modifier.weight(1f).height(64.dp), deleting = manage, onLongClick = { toDelete = f }) {
                        if (manage) toDelete = f
                        else st.addLayer(Layer(type = LayerType.IMAGE, name = "Firma", path = f.absolutePath, size = 0.38f, y = 0.86f))
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SmallAction("Importar firma", Icons.Outlined.Draw) { importFirma() }
        Spacer(Modifier.height(14.dp))
        SubTitle("Imágenes y stickers")
        Spacer(Modifier.height(6.dp))
        if (stickers.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stickers, key = { it.absolutePath }) { f ->
                    Thumb(f, Modifier.size(64.dp), deleting = manage, onLongClick = { toDelete = f }) {
                        if (manage) toDelete = f
                        else st.addLayer(Layer(type = LayerType.IMAGE, name = "Imagen", path = f.absolutePath, size = 0.25f, y = 0.5f))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        SmallAction("Importar imagen o sticker", Icons.Outlined.AddPhotoAlternate) { importSticker() }
        Spacer(Modifier.height(8.dp))
        Hint("Para borrar firmas o imágenes guardadas, pulsa «Borrar» arriba o mantén el dedo sobre una.")
    }
    toDelete?.let { f ->
        val isFirma = f.parentFile?.name == "firmas"
        ConfirmDialog(
            if (isFirma) "¿Borrar esta firma de tu lista?" else "¿Borrar esta imagen de tu lista?\nLas fotos ya guardadas no cambian.",
            "Borrar",
            onDismiss = { toDelete = null },
        ) {
            f.delete()
            firmas = Store.firmas(ctx)
            stickers = Store.stickers(ctx)
            if (firmas.isEmpty() && stickers.isEmpty()) manage = false
            toDelete = null
        }
    }
}

// ---------------- Texto ----------------

@Composable
fun TextPanel(st: LayerHost) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var newText by remember { mutableStateOf(false) }
    var editText by remember { mutableStateOf(false) }
    var fonts by remember { mutableStateOf(Fonts.list(ctx)) }
    var colorTarget by remember { mutableStateOf(0) }
    val fontLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            val f = Store.importFont(ctx, uri, name)
            if (f == null) Toast.makeText(ctx, "Ese archivo no es una fuente válida (TTF u OTF)", Toast.LENGTH_LONG).show()
            else {
                fonts = Fonts.list(ctx)
                st.pushHistory(); st.updateSelected { it.copy(font = "file:${f.name}") }
            }
        }
    }

    PanelColumn {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallAction("Añadir texto", Icons.Outlined.TextFields) { newText = true }
            SmallAction("Datos de la toma", Icons.Outlined.Camera) {
                scope.launch {
                    val u = st.exifUri
                    val t = if (u == null) "" else withContext(Dispatchers.IO) { Exporter.exifSummary(ctx, u) }
                    if (t.isBlank()) Toast.makeText(ctx, "Esta foto no tiene datos de la cámara", Toast.LENGTH_SHORT).show()
                    else st.addLayer(Layer(type = LayerType.TEXT, name = "Datos de la toma", text = t, size = 0.022f, x = 0.82f, y = 0.92f, shadow = 0.6f))
                }
            }
            val sel = st.selected
            if (sel != null && sel.type == LayerType.TEXT) SmallAction("Editar texto", Icons.Outlined.TextFields) { editText = true }
        }
        val s = st.selected
        if (s == null || s.type != LayerType.TEXT) {
            Spacer(Modifier.height(10.dp))
            Hint("Añade un texto o toca uno en la foto para cambiar su fuente, color y efectos.")
        } else {
            Spacer(Modifier.height(10.dp))
            SubTitle("Fuente")
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(fonts, key = { it.key }) { f ->
                    val selF = f.key == s.font
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (selF) C.Amber else C.Card)
                            .clickable { st.pushHistory(); st.updateSelected { it.copy(font = f.key) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            f.label, color = if (selF) C.OnAmber else C.Text, fontSize = 15.sp,
                            fontFamily = FontFamily(Fonts.typeface(ctx, f.key)), maxLines = 1,
                        )
                    }
                }
                item {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(C.Card2)
                            .clickable { fontLauncher.launch(arrayOf("*/*")) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text("+ Importar fuente", color = C.Text, fontSize = 14.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
            SubTitle("Formas rápidas")
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SUB_STYLES.forEach { ss -> Pill(ss.label, false) { st.pushHistory(); st.updateSelected { ss.apply(it) } } }
            }
            Spacer(Modifier.height(8.dp))
            SubTitle("Fondo")
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BG_STYLES.forEachIndexed { i, label ->
                    Pill(label, s.bgStyle == i) { st.pushHistory(); st.updateSelected { it.copy(bgStyle = i) }; if (i != 0) colorTarget = 2 }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Color", colorTarget == 0) { colorTarget = 0 }
                Pill("Color del contorno", colorTarget == 1) { colorTarget = 1 }
                if (s.bgStyle != 0) Pill("Color del fondo", colorTarget == 2) { colorTarget = 2 }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                palette.forEach { col ->
                    val cur = when (colorTarget) { 0 -> s.color; 1 -> s.outlineColor; else -> s.bgColor }
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color(col))
                            .then(if (cur == col) Modifier.border(2.5.dp, C.Amber, CircleShape) else Modifier.border(1.dp, C.Card2, CircleShape))
                            .clickable {
                                st.pushHistory()
                                st.updateSelected {
                                    when (colorTarget) {
                                        0 -> it.copy(color = col, auto = false)
                                        1 -> it.copy(outlineColor = col)
                                        else -> it.copy(bgColor = col)
                                    }
                                }
                            },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            LabeledSlider("Tamaño", s.size, 0.008f..0.25f, { v -> st.beginEdit(); st.updateSelected { it.copy(size = v) } }, { st.endEdit() }) { "${(it * 400).toInt()}" }
            if (s.bgStyle != 0) {
                LabeledSlider("Fondo", s.bgOpacity, 0f..1f, { v -> st.beginEdit(); st.updateSelected { it.copy(bgOpacity = v) } }, { st.endEdit() })
            }
            LabeledSlider("Sombra", s.shadow, 0f..1f, { v -> st.beginEdit(); st.updateSelected { it.copy(shadow = v) } }, { st.endEdit() })
            LabeledSlider("Contorno", s.outline, 0f..1f, { v -> st.beginEdit(); st.updateSelected { it.copy(outline = v) } }, { st.endEdit() })
            LabeledSlider("Curva", s.curve, -1f..1f, { v -> st.beginEdit(); st.updateSelected { it.copy(curve = v) } }, { st.endEdit() })
            LabeledSlider("Espaciado", s.spacing, -0.1f..0.6f, { v -> st.beginEdit(); st.updateSelected { it.copy(spacing = v) } }, { st.endEdit() })
            LayerCommon(st, s)
        }
    }
    if (newText) {
        TextDialog("Nuevo texto", "", multiline = true, onDismiss = { newText = false }) { t ->
            newText = false
            st.addLayer(Layer(type = LayerType.TEXT, text = t, size = 0.06f, y = 0.85f, shadow = 0.5f))
        }
    }
    if (editText) {
        val s = st.selected
        if (s == null) editText = false else {
            TextDialog("Editar texto", s.text, multiline = true, onDismiss = { editText = false }) { t ->
                editText = false
                st.pushHistory(); st.updateSelected { it.copy(text = t) }
            }
        }
    }
}

// ---------------- Emojis ----------------

@Composable
private fun EmojiCell(hex: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, hex) {
        value = withContext(Dispatchers.IO) { LayerBitmaps.get(ctx, "emoji:$hex")?.asImageBitmap() }
    }
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

@Composable
fun EmojiPanel(st: LayerHost) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(if (Store.recentEmojis(ctx).isNotEmpty()) "recientes" else "aves") }
    val all = remember { Emojis.load(ctx) }
    if (all.isEmpty()) {
        Hint("Los emojis no están disponibles en esta versión.")
        return
    }
    val list = remember(query, group) {
        if (query.isNotBlank()) Emojis.search(ctx, query) else Emojis.byGroup(ctx, group)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Card).padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = C.Sub, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f).padding(start = 4.dp)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = C.Text, fontSize = 14.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(C.Amber),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                )
                if (query.isEmpty()) Text("Buscar: búho, sol, corazón…", color = C.Sub, fontSize = 14.sp, modifier = Modifier.padding(vertical = 9.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Emojis.groups, key = { it.first }) { (k, label) ->
                Pill(label, query.isBlank() && group == k) { query = ""; group = k }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (list.isEmpty()) {
            Hint(if (query.isNotBlank()) "No hay emojis con ese nombre." else "Aquí aparecerán los que uses.")
        } else {
            LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.weight(1f)) {
                items(list, key = { it.hex }) { e ->
                    EmojiCell(e.hex) {
                        Store.addRecentEmoji(ctx, e.hex)
                        st.addLayer(Layer(type = LayerType.IMAGE, name = e.name.replaceFirstChar { it.uppercase() }, path = "emoji:${e.hex}", size = 0.16f, y = 0.5f))
                    }
                }
            }
        }
    }
}

// ---------------- Ajustes ----------------

@Composable
fun AdjustPanel(st: EditorState) {
    val scope = rememberCoroutineScope()
    PanelColumn {
        AmberButton("Mejora automática", Icons.Outlined.AutoFixHigh, Modifier.fillMaxWidth()) {
            val b = st.base ?: return@AmberButton
            scope.launch {
                val adj = withContext(Dispatchers.Default) { AutoEnhance.compute(b) }
                st.pushHistory()
                st.adjust = adj
            }
        }
        Spacer(Modifier.height(10.dp))
        val a = st.adjust
        LabeledSlider("Brillo", a.brightness, -1f..1f, { v -> st.beginEdit(); st.adjust = st.adjust.copy(brightness = v) }, { st.endEdit() })
        LabeledSlider("Contraste", a.contrast, -1f..1f, { v -> st.beginEdit(); st.adjust = st.adjust.copy(contrast = v) }, { st.endEdit() })
        LabeledSlider("Saturación", a.saturation, -1f..1f, { v -> st.beginEdit(); st.adjust = st.adjust.copy(saturation = v) }, { st.endEdit() })
        Spacer(Modifier.height(8.dp))
        SmallAction("Restablecer", Icons.Outlined.AutoFixHigh) { st.pushHistory(); st.adjust = Adjust() }
    }
}

// ---------------- Recorte ----------------

@Composable
fun CropPanel(st: EditorState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    if (searching) BusyDialog("Buscando el ave…")
    PanelColumn {
        AmberButton("Encuadrar en el ave", Icons.Outlined.CenterFocusStrong, Modifier.fillMaxWidth()) {
            val b = st.base ?: return@AmberButton
            searching = true
            scope.launch {
                val box = withContext(Dispatchers.Default) { BirdFinder.find(b) }
                searching = false
                if (box == null) {
                    Toast.makeText(ctx, "No he encontrado el ave. Prueba a encuadrar arrastrando la foto.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                st.pushHistory()
                var crop = st.crop.copy(cx = box.centerX(), cy = box.centerY(), angle = 0f)
                // Si el ave sale pequeña, se acerca un poco.
                val cr = Imaging.cropRect(b.width, b.height, crop.copy(zoom = 1f))
                val birdFrac = maxOf(box.width() / cr.width(), box.height() / cr.height())
                if (birdFrac < 0.3f) crop = crop.copy(zoom = (0.4f / birdFrac).coerceIn(1f, 3f))
                st.crop = crop
                Toast.makeText(ctx, if (crop.aspect == Aspect.ORIGINAL && crop.zoom == 1f) "Elige un formato para recortar alrededor del ave" else "Encuadrado en el ave", Toast.LENGTH_SHORT).show()
            }
        }
        Spacer(Modifier.height(10.dp))
        SubTitle("Para redes")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Instagram publicación" to Aspect.PORTRAIT,
                "Instagram cuadrado" to Aspect.SQUARE,
                "Historias · Reels · TikTok" to Aspect.REELS,
                "YouTube · horizontal" to Aspect.WIDE,
                "Facebook" to Aspect.PORTRAIT,
            ).forEach { (label, a) ->
                Pill(label, false) { st.pushHistory(); st.crop = st.crop.copy(aspect = a) }
            }
        }
        Spacer(Modifier.height(8.dp))
        SubTitle("Formato")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Aspect.entries.forEach { a ->
                Pill(a.label, st.crop.aspect == a) { st.pushHistory(); st.crop = st.crop.copy(aspect = a) }
            }
        }
        Spacer(Modifier.height(10.dp))
        LabeledSlider("Zoom", st.crop.zoom, 1f..5f, { v -> st.beginEdit(); st.crop = st.crop.copy(zoom = v) }, { st.endEdit() }) { "×" + String.format("%.1f", it) }
        LabeledSlider("Enderezar", st.crop.angle, -15f..15f, { v -> st.beginEdit(); st.crop = st.crop.copy(angle = v) }, { st.endEdit() }) { String.format("%.1f°", it) }
        Spacer(Modifier.height(6.dp))
        Hint("Arrastra la foto para encuadrar y pellizca para acercar. Para redes, guarda con calidad «Redes · 1080 ancho».")
        Spacer(Modifier.height(8.dp))
        SmallAction("Restablecer", Icons.Outlined.AutoFixHigh) { st.pushHistory(); st.crop = CropState(aspect = st.crop.aspect) }
    }
}

// ---------------- Retoque ----------------

@Composable
fun RetouchPanel(st: EditorState, ru: RetouchUi, setBusy: (String?, Float?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var askDownload by remember { mutableStateOf(false) }

    fun runMagic() {
        val op = RetouchOp(kind = RetouchKind.INPAINT, strokes = ru.strokes.toList(), radius = ru.radiusNorm(st))
        setBusy("Borrando con IA…", null)
        scope.launch {
            try {
                applyOp(ctx, st, op)
                ru.strokes.clear()
            } catch (e: Throwable) {
                Toast.makeText(ctx, "No se ha podido borrar: ${e.message}", Toast.LENGTH_LONG).show()
            }
            setBusy(null, null)
        }
    }

    fun download() {
        setBusy("Descargando el modelo de IA…", 0f)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Inpaint.download(ctx) { p -> setBusy("Descargando el modelo de IA…", p) } }
                setBusy(null, null)
                if (ru.strokes.isNotEmpty()) runMagic()
            } catch (e: Throwable) {
                setBusy(null, null)
                Toast.makeText(ctx, "No se ha podido descargar. Comprueba la conexión.", Toast.LENGTH_LONG).show()
            }
        }
    }

    PanelColumn {
        if (ru.tool == Tool.NONE) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Borrado mágico", Icons.Outlined.AutoFixHigh, Modifier.weight(1f)) { ru.reset(); ru.tool = Tool.MAGIC }
                Tile("Clonar", Icons.Outlined.ContentCopy, Modifier.weight(1f)) { ru.reset(); ru.cloneSource = null; ru.cloneOffset = null; ru.tool = Tool.CLONE }
                Tile("Parche", Icons.Outlined.Healing, Modifier.weight(1f)) { ru.reset(); ru.tool = Tool.PATCH }
            }
            Spacer(Modifier.height(10.dp))
            Hint("Borrado mágico: pinta lo que sobra y la IA rellena el hueco.\nClonar: elige de dónde copiar y pinta encima.\nParche: pinta la zona y arrastra a una parte limpia.")
            return@PanelColumn
        }
        LabeledSlider("Pincel", ru.brushDp, 6f..80f, { ru.brushDp = it }) { "${it.toInt()}" }
        Spacer(Modifier.height(4.dp))
        when (ru.tool) {
            Tool.MAGIC -> {
                Hint("Pinta encima de lo que quieras borrar. Puedes hacer varios trazos.")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AmberButton("Borrar lo marcado", Icons.Outlined.AutoFixHigh, Modifier.weight(1f)) {
                        if (ru.strokes.isEmpty()) Toast.makeText(ctx, "Primero pinta lo que quieres borrar", Toast.LENGTH_SHORT).show()
                        else if (!Inpaint.isReady(ctx)) askDownload = true
                        else runMagic()
                    }
                }
            }
            Tool.CLONE -> {
                Hint(
                    if (ru.cloneSource == null || ru.pickingSource) "Toca la foto para elegir de dónde copiar (círculo verde)."
                    else "Ahora pinta encima de lo que quieras tapar.",
                )
                Spacer(Modifier.height(8.dp))
                SmallAction("Cambiar origen", Icons.Outlined.CenterFocusStrong) { ru.pickingSource = true; ru.cloneOffset = null }
            }
            Tool.PATCH -> {
                if (!ru.patchMoving) {
                    Hint("1. Pinta la zona que quieres arreglar.")
                    Spacer(Modifier.height(8.dp))
                    AmberButton("Siguiente: elegir de dónde copiar", modifier = Modifier.fillMaxWidth()) {
                        if (ru.strokes.isEmpty()) Toast.makeText(ctx, "Primero pinta la zona", Toast.LENGTH_SHORT).show()
                        else { ru.patchOffset = NPoint(0.06f, 0f); ru.patchMoving = true }
                    }
                } else {
                    Hint("2. Arrastra el contorno verde hasta una zona limpia.")
                    Spacer(Modifier.height(8.dp))
                    AmberButton("Aplicar parche", Icons.Outlined.Healing, Modifier.fillMaxWidth()) {
                        val op = RetouchOp(
                            kind = RetouchKind.CLONE, strokes = ru.strokes.toList(), radius = ru.radiusNorm(st),
                            dx = ru.patchOffset.x, dy = ru.patchOffset.y,
                        )
                        scope.launch { applyOp(ctx, st, op); ru.reset() }
                    }
                }
            }
            Tool.NONE -> {}
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ru.strokes.isNotEmpty()) SmallAction("Quitar trazos", Icons.Outlined.Delete) { ru.reset() }
            SmallAction("Terminar", Icons.Outlined.KeyboardArrowDown) { ru.reset(); ru.tool = Tool.NONE }
        }
    }

    if (askDownload) {
        ConfirmDialog(
            "El borrado mágico usa un modelo de IA de unos 200 MB que se descarga una sola vez. Mejor con wifi. ¿Descargarlo ahora?",
            "Descargar",
            onDismiss = { askDownload = false },
        ) { askDownload = false; download() }
    }
}

/** Tiempo en formato 0:07,5. */
fun fmtMs(ms: Long): String {
    val tenths = (ms / 100) % 10
    val sec = (ms / 1000) % 60
    val min = ms / 60000
    return "$min:${sec.toString().padStart(2, '0')},$tenths"
}
