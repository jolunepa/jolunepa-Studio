package es.jolunepa.studio

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Fondo de cuadros para ver bien las imágenes transparentes. */
@Composable
fun CheckerBox(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(Color(0xFF5F5E5A)), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFF2C2C2A)))
            Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFFD3D1C7)))
        }
        content()
    }
}

/**
 * Pide una imagen, pregunta si hay que quitarle el fondo y la guarda en la carpeta indicada.
 * Devuelve el lanzador para abrir el selector.
 */
@Composable
fun rememberPngImporter(dir: () -> File, prefix: String, onSaved: (File) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { runCatching { Imaging.decode(ctx, uri, 3000) }.getOrNull() }
                busy = false
                if (bmp == null) Toast.makeText(ctx, "No se ha podido abrir la imagen", Toast.LENGTH_SHORT).show()
                pending = bmp
            }
        }
    }
    if (busy) BusyDialog("Abriendo imagen…")
    pending?.let { bmp ->
        DialogBox(onDismiss = { pending = null }) {
            Text("¿Tiene fondo?", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            CheckerBox(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp))) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.height(12.dp))
            fun save(mode: Int) {
                busy = true
                pending = null
                scope.launch {
                    val f = withContext(Dispatchers.IO) {
                        val out = when (mode) {
                            1 -> Imaging.removeBackground(bmp, darkBackground = false)
                            2 -> Imaging.removeBackground(bmp, darkBackground = true)
                            else -> Imaging.trimTransparent(bmp.copy(Bitmap.Config.ARGB_8888, false))
                        }
                        Store.savePng(dir(), out, prefix)
                    }
                    busy = false
                    onSaved(f)
                }
            }
            SoftButton("No, ya es PNG sin fondo", modifier = Modifier.fillMaxWidth(), bg = C.Card2) { save(0) }
            Spacer(Modifier.height(8.dp))
            SoftButton("Quitar fondo blanco o claro", modifier = Modifier.fillMaxWidth(), bg = C.Card2) { save(1) }
            Spacer(Modifier.height(8.dp))
            SoftButton("Quitar fondo negro u oscuro", modifier = Modifier.fillMaxWidth(), bg = C.Card2) { save(2) }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun FirmasScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var firmas by remember { mutableStateOf(Store.firmas(ctx)) }
    var deleting by remember { mutableStateOf<File?>(null) }
    val importFirma = rememberPngImporter({ Store.firmasDir(ctx) }, "firma") {
        firmas = Store.firmas(ctx)
        Toast.makeText(ctx, "Firma guardada", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TopBar("Mis firmas", onBack)
        Spacer(Modifier.height(12.dp))
        if (firmas.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().border(1.5.dp, C.Card2, RoundedCornerShape(18.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(C.Card), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Draw, null, tint = C.AmberLight, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text("Añade tu firma", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Sube un PNG sin fondo con tu firma o tu logo. Si tiene fondo blanco o negro, la app se lo quita. Puedes tener varias, por ejemplo una blanca y una negra.",
                    color = C.Sub, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 19.sp,
                )
            }
        } else {
            firmas.forEach { f ->
                val bmp = remember(f.absolutePath) { Imaging.decodeFile(f.absolutePath, 900) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Card).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CheckerBox(Modifier.weight(1f).height(90.dp).clip(RoundedCornerShape(10.dp))) {
                        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit) }
                    }
                    Icon(
                        Icons.Outlined.Delete, "Borrar", tint = C.Soft,
                        modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { deleting = f }.padding(8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                "Consejo: en el editor activa «Auto» y la firma se pondrá blanca o negra según lo claro u oscuro que sea el fondo.",
                color = C.Sub, fontSize = 12.sp, lineHeight = 18.sp,
            )
        }
        Spacer(Modifier.height(16.dp))
        AmberButton("Importar firma", Icons.Outlined.AddPhotoAlternate, Modifier.fillMaxWidth()) { importFirma() }
    }

    deleting?.let { f ->
        ConfirmDialog("¿Borrar esta firma?", "Borrar", onDismiss = { deleting = null }) {
            f.delete(); firmas = Store.firmas(ctx); deleting = null
        }
    }
}
