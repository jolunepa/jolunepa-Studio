package es.jolunepa.studio

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun qualityToMaxSide(q: Int) = when (q) { 1 -> 2048; else -> 0 }
fun qualityToWidth(q: Int) = when (q) { 2 -> 1080; 3 -> 1280; else -> 0 }

/** Firma muchas fotos a la vez con una plantilla. */
@Composable
fun BatchScreen(uris: List<Uri>, template: Template, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var done by remember { mutableIntStateOf(0) }
    var failed by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val results = remember { mutableListOf<Uri>() }

    BackHandler(enabled = finished) { onDone() }

    LaunchedEffect(Unit) {
        val opts = ExportOptions(qualityToMaxSide(Store.lastQuality(ctx)), png = false, keepExif = Store.keepExif(ctx), targetWidth = qualityToWidth(Store.lastQuality(ctx)))
        for (u in uris) {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Exporter.export(ctx, u, CropState(aspect = template.aspect), Adjust(), template.layers, emptyList(), opts)
                }.getOrNull()
            }
            if (r != null) results.add(r) else failed++
            done++
        }
        finished = true
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Spacer(Modifier.height(40.dp))
        Text(if (finished) "¡Listo!" else "Firmando fotos…", color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text("Plantilla: ${template.name}", color = C.Sub, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        LinearProgressIndicator(
            progress = { if (uris.isEmpty()) 1f else done.toFloat() / uris.size },
            color = C.Amber, trackColor = C.Card2, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text("$done de ${uris.size}", color = C.Soft, fontSize = 14.sp)
        if (finished) {
            Spacer(Modifier.height(20.dp))
            Text(
                "Se han guardado ${results.size} fotos en Imágenes › jolunepa Studio." +
                    if (failed > 0) "\nNo se han podido hacer $failed." else "",
                color = C.Text, fontSize = 15.sp, lineHeight = 22.sp,
            )
            Spacer(Modifier.weight(1f))
            if (results.isNotEmpty()) {
                SoftButton("Compartir", Icons.Outlined.Share, Modifier.fillMaxWidth()) {
                    val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "image/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(results))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(i, "Compartir fotos"))
                }
                Spacer(Modifier.height(10.dp))
            }
            AmberButton("Volver al inicio", modifier = Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}
