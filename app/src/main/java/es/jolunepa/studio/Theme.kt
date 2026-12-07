package es.jolunepa.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF173404)
    val Card = Color(0xFF27500A)
    val Card2 = Color(0xFF3B6D11)
    val Amber = Color(0xFFEF9F27)
    val AmberLight = Color(0xFFFAC775)
    val OnAmber = Color(0xFF412402)
    val Text = Color(0xFFEAF3DE)
    val Sub = Color(0xFF97C459)
    val Soft = Color(0xFFC0DD97)
    val Danger = Color(0xFFF09595)
}

@Composable
fun JlTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Amber,
            onPrimary = C.OnAmber,
            secondary = C.Sub,
            background = C.Bg,
            onBackground = C.Text,
            surface = C.Card,
            onSurface = C.Text,
            surfaceVariant = C.Card2,
            onSurfaceVariant = C.Soft,
            outline = C.Card2,
        ),
        content = content,
    )
}

/** Botón principal ámbar. */
@Composable
fun AmberButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(C.Amber)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = C.OnAmber, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = C.OnAmber, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

/** Botón secundario verde. */
@Composable
fun SoftButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, bg: Color = C.Card, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = C.AmberLight, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = C.Text, fontSize = 14.sp)
    }
}

/** Pastilla seleccionable. */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) C.Amber else C.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, color = if (selected) C.OnAmber else C.Soft, fontSize = 13.sp)
    }
}

/** Baldosa con icono y texto. */
@Composable
fun Tile(text: String, icon: ImageVector, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(C.Card)
            .then(if (selected) Modifier.border(1.5.dp, C.Amber, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = C.AmberLight, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(text, color = C.Soft, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun SubTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = C.Sub, fontSize = 12.sp, modifier = modifier)
}

/** Deslizador con etiqueta. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit = {},
    display: (Float) -> String = { "${(it * 100).toInt()}" },
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.Soft, fontSize = 13.sp, modifier = Modifier.width(86.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            valueRange = range,
            modifier = Modifier.weight(1f).height(32.dp),
            colors = SliderDefaults.colors(
                thumbColor = C.Amber,
                activeTrackColor = C.Amber,
                inactiveTrackColor = C.Card2,
            ),
        )
        Text(display(value), color = C.Soft, fontSize = 12.sp, modifier = Modifier.width(40.dp).padding(start = 6.dp))
    }
}
