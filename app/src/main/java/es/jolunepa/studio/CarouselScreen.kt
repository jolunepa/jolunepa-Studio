package es.jolunepa.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Zona de la foto que se usa para el carrusel (normalizada 0..1). */
private fun carouselRect(imgW: Int, imgH: Int, parts: Int, slideAspect: Float, offset: Float): RectF {
    val band = parts * slideAspect
    val imgAspect = imgW.toFloat() / imgH
    return if (imgAspect >= band) {
        val wf = band / imgAspect
        val x = (1f - wf) * offset
        RectF(x, 0f, x + wf, 1f)
    } else {
        val hf = imgAspect / band
        val y = (1f - hf) * offset
        RectF(0f, y, 1f, y + hf)
    }
}

/** Carrusel panorámico: parte una foto apaisada en trozos que encajan al deslizar en Instagram. */
@Composable
fun CarouselScreen(uri: Uri, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var parts by remember { mutableStateOf(3) }
    var square by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(0.5f) }
    val firmas = remember { Store.firmas(ctx) }
    var firma by remember { mutableStateOf<File?>(null) }
    var firmaWhere by remember { mutableStateOf(1) }
    var busy by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(0) }

    BackHandler(onBack = onBack)
    LaunchedEffect(uri) { preview = withContext(Dispatchers.IO) { runCatching { Imaging.decode(ctx, uri, 1600) }.getOrNull() } }

    val slideAspect = if (square) 1f else 0.8f

    fun save() {
        scope.launch {
            busy = "Preparando el carrusel…"
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    val full = Imaging.decode(ctx, uri, 0)
                    val r = carouselRect(full.width, full.height, parts, slideAspect, offset)
                    val sw = 1080
                    val sh = (1080 / slideAspect).roundToInt()
                    val src = Rect((r.left * full.width).toInt(), (r.top * full.height).toInt(), (r.right * full.width).toInt(), (r.bottom * full.height).toInt())
                    val pieceW = src.width() / parts.toFloat()
                    var count = 0
                    for (i in 0 until parts) {
                        busy = "Guardando foto ${i + 1} de $parts…"
                        val out = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
                        val c = Canvas(out)
                        val s = Rect((src.left + pieceW * i).toInt(), src.top, (src.left + pieceW * (i + 1)).toInt(), src.bottom)
                        c.drawBitmap(full, s, Rect(0, 0, sw, sh), Paint(Paint.FILTER_BITMAP_FLAG))
                        val f = firma
                        if (f != null && (firmaWhere == 1 && i == parts - 1 || firmaWhere == 2 || firmaWhere == 0 && i == 0)) {
                            val lum = Bitmap.createScaledBitmap(out, 200, (200 / slideAspect).toInt(), true)
                            val l = Layer(type = LayerType.IMAGE, name = "Firma", path = f.absolutePath, auto = true, size = 0.42f, x = 0.7f, y = 0.92f)
                            LayerRender.drawAll(ctx, c, sw.toFloat(), sh.toFloat(), listOf(l)) { Imaging.averageLum(lum, it) }
                        }
                        Exporter.saveBitmap(ctx, out)
                        out.recycle()
                        count++
                        Thread.sleep(1100)
                    }
                    full.recycle()
                    count
                }.getOrDefault(-1)
            }
            busy = null
            done = n
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TopBar("Carrusel panorámico", onBack)
        Spacer(Modifier.height(10.dp))
        Text("La foto se parte en trozos que encajan al deslizar en Instagram. Arrastra la foto para elegir la zona.", color = C.Soft, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        val bmp = preview
        if (bmp == null) {
            Text("Abriendo foto…", color = C.Sub)
        } else {
            val ratio = bmp.width.toFloat() / bmp.height
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(ratio).pointerInput(parts, square) {
                    detectDragGestures { ch, drag ->
                        ch.consume()
                        val r = carouselRect(bmp.width, bmp.height, parts, slideAspect, offset)
                        val free = if (r.width() < 1f) (1f - r.width()) * size.width else (1f - r.height()) * size.height
                        val d = if (r.width() < 1f) drag.x else drag.y
                        if (free > 0) offset = (offset + d / free).coerceIn(0f, 1f)
                    }
                },
            ) {
                drawIntoCanvas { it.nativeCanvas.drawBitmap(bmp, null, RectF(0f, 0f, size.width, size.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
                val r = carouselRect(bmp.width, bmp.height, parts, slideAspect, offset)
                val l = r.left * size.width
                val t = r.top * size.height
                val rw = r.width() * size.width
                val rh = r.height() * size.height
                val shade = Color(0x99000000)
                drawRect(shade, Offset(0f, 0f), Size(size.width, t))
                drawRect(shade, Offset(0f, t + rh), Size(size.width, size.height - t - rh))
                drawRect(shade, Offset(0f, t), Size(l, rh))
                drawRect(shade, Offset(l + rw, t), Size(size.width - l - rw, rh))
                drawRect(Color(0xFFEF9F27), Offset(l, t), Size(rw, rh), style = Stroke(3f))
                for (i in 1 until parts) {
                    val x = l + rw * i / parts
                    drawLine(Color(0xFFFAC775), Offset(x, t), Offset(x, t + rh), 2.5f)
                }
            }
            Text("Saldrán $parts fotos de ${if (square) "1080 × 1080" else "1080 × 1350"}", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(14.dp))
        SubTitle("Número de fotos")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(2, 3, 4, 5).forEach { n -> Pill("$n", parts == n) { parts = n } }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Formato de cada foto")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("4:5 vertical (recomendado)", !square) { square = false }
            Pill("1:1 cuadrado", square) { square = true }
        }
        Spacer(Modifier.height(12.dp))
        SubTitle("Firma")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Sin firma", firma == null) { firma = null }
            firmas.forEachIndexed { i, f -> Pill("Firma ${i + 1}", firma == f) { firma = f } }
        }
        if (firma != null) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("En la primera", firmaWhere == 0) { firmaWhere = 0 }
                Pill("En la última", firmaWhere == 1) { firmaWhere = 1 }
                Pill("En todas", firmaWhere == 2) { firmaWhere = 2 }
            }
        }
        Spacer(Modifier.height(20.dp))
        AmberButton("Guardar $parts fotos", Icons.Outlined.Download, Modifier.fillMaxWidth()) { if (preview != null) save() }
        Spacer(Modifier.height(24.dp))
    }
    busy?.let { BusyDialog(it) }
    if (done != 0) {
        DialogBox(onDismiss = { done = 0 }) {
            Text(if (done > 0) "Carrusel guardado" else "No se ha podido guardar", color = C.Text, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                if (done > 0) "Se han guardado $done fotos en el álbum «jolunepa Studio», en orden. En Instagram, elígelas en ese mismo orden." else "Prueba con otra foto.",
                color = C.Soft, fontSize = 14.sp,
            )
            Spacer(Modifier.height(14.dp))
            AmberButton("Listo", modifier = Modifier.fillMaxWidth()) { val ok = done > 0; done = 0; if (ok) onBack() }
        }
    }
}

