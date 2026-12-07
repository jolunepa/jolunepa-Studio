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
import androidx.compose.runtime.mutableFloatStateOf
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

/** Firma muchos vídeos a la vez con una plantilla. */
@Composable
fun VideoBatchScreen(uris: List<Uri>, template: Template, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var done by remember { mutableIntStateOf(0) }
    var failed by remember { mutableIntStateOf(0) }
    var current by remember { mutableFloatStateOf(0f) }
    var finished by remember { mutableStateOf(false) }
    val results = remember { mutableListOf<Uri>() }

    BackHandler(enabled = finished) { onDone() }

    LaunchedEffect(Unit) {
        for (u in uris) {
            current = 0f
            val r = runCatching {
                val clip = withContext(Dispatchers.IO) { VideoEngine.probe(ctx, u) } ?: error("No se puede abrir")
                val p = VideoProject(clips = listOf(clip), preset = VideoPreset.fromAspect(template.aspect))
                val lum = withContext(Dispatchers.IO) { VideoEngine.lumMap(ctx, p) }
                VideoEngine.export(ctx, p, template.layers, VideoExportOptions(1080, false), lum) { current = it }
            }.getOrNull()
            if (r != null) results.add(r) else failed++
            done++
        }
        finished = true
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Spacer(Modifier.height(40.dp))
        Text(if (finished) "¡Listo!" else "Firmando vídeos…", color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text("Plantilla: ${template.name}", color = C.Sub, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        val total = uris.size.coerceAtLeast(1)
        LinearProgressIndicator(
            progress = { if (finished) 1f else (done + current) / total },
            color = C.Amber, trackColor = C.Card2, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(if (finished) "$done de ${uris.size}" else "Vídeo ${done + 1} de ${uris.size} · ${(current * 100).toInt()} %", color = C.Soft, fontSize = 14.sp)
        if (!finished) {
            Spacer(Modifier.height(8.dp))
            Text("No cierres la app mientras termina.", color = C.Sub, fontSize = 13.sp)
        }
        if (finished) {
            Spacer(Modifier.height(20.dp))
            Text(
                "Se han guardado ${results.size} vídeos en Películas › jolunepa Studio." +
                    if (failed > 0) "\nNo se han podido hacer $failed." else "",
                color = C.Text, fontSize = 15.sp, lineHeight = 22.sp,
            )
            Spacer(Modifier.weight(1f))
            if (results.isNotEmpty()) {
                SoftButton("Compartir", Icons.Outlined.Share, Modifier.fillMaxWidth()) {
                    val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "video/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(results))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(i, "Compartir vídeos"))
                }
                Spacer(Modifier.height(10.dp))
            }
            AmberButton("Volver al inicio", modifier = Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}
