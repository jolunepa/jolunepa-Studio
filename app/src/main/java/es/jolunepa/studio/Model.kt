package es.jolunepa.studio

import org.json.JSONArray
import org.json.JSONObject

private val idGen = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
fun newId(): Long = idGen.incrementAndGet()

/** Tipos de capa. */
object LayerType {
    const val TEXT = "text"
    const val IMAGE = "image"
}

/**
 * Una capa encima de la foto. Las posiciones y tamaños son relativos a la foto
 * (0..1), para que se vea igual en la vista previa y al guardar a resolución completa.
 *
 * - x, y: centro de la capa (0..1 del ancho y alto).
 * - size: en texto, tamaño de letra relativo al ancho; en imagen, ancho relativo.
 */
data class Layer(
    val id: Long = newId(),
    val type: String,
    val name: String = "",
    val text: String = "",
    val font: String = "sans",
    val color: Int = 0xFFFFFFFF.toInt(),
    val shadow: Float = 0f,
    val outline: Float = 0f,
    val outlineColor: Int = 0xFF000000.toInt(),
    val curve: Float = 0f,
    val spacing: Float = 0f,
    val path: String = "",
    val auto: Boolean = false,
    val x: Float = 0.5f,
    val y: Float = 0.85f,
    val size: Float = 0.3f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val flip: Boolean = false,
    /** Solo en vídeo: desde qué milisegundo aparece y hasta cuál (-1 = hasta el final). */
    val startMs: Long = 0,
    val endMs: Long = -1,
) {
    fun activeAt(ms: Long): Boolean = ms >= startMs && (endMs < 0 || ms <= endMs)

    fun label(): String = when {
        name.isNotBlank() -> name
        type == LayerType.TEXT -> text.ifBlank { "Texto" }
        else -> "Imagen"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type); put("name", name); put("text", text); put("font", font)
        put("color", color); put("shadow", shadow.toDouble()); put("outline", outline.toDouble())
        put("outlineColor", outlineColor); put("curve", curve.toDouble()); put("spacing", spacing.toDouble())
        put("path", path); put("auto", auto); put("x", x.toDouble()); put("y", y.toDouble())
        put("size", size.toDouble()); put("rotation", rotation.toDouble()); put("opacity", opacity.toDouble())
        put("visible", visible); put("flip", flip)
        put("startMs", startMs); put("endMs", endMs)
    }

    companion object {
        fun fromJson(o: JSONObject): Layer = Layer(
            type = o.optString("type", LayerType.TEXT),
            name = o.optString("name", ""),
            text = o.optString("text", ""),
            font = o.optString("font", "sans"),
            color = o.optInt("color", 0xFFFFFFFF.toInt()),
            shadow = o.optDouble("shadow", 0.0).toFloat(),
            outline = o.optDouble("outline", 0.0).toFloat(),
            outlineColor = o.optInt("outlineColor", 0xFF000000.toInt()),
            curve = o.optDouble("curve", 0.0).toFloat(),
            spacing = o.optDouble("spacing", 0.0).toFloat(),
            path = o.optString("path", ""),
            auto = o.optBoolean("auto", false),
            x = o.optDouble("x", 0.5).toFloat(),
            y = o.optDouble("y", 0.85).toFloat(),
            size = o.optDouble("size", 0.3).toFloat(),
            rotation = o.optDouble("rotation", 0.0).toFloat(),
            opacity = o.optDouble("opacity", 1.0).toFloat(),
            visible = o.optBoolean("visible", true),
            flip = o.optBoolean("flip", false),
            startMs = o.optLong("startMs", 0),
            endMs = o.optLong("endMs", -1),
        )
    }
}

/** Formatos de recorte. */
enum class Aspect(val label: String, val ratio: Float) {
    ORIGINAL("Original", 0f),
    SQUARE("1:1", 1f),
    PORTRAIT("4:5", 4f / 5f),
    REELS("9:16", 9f / 16f),
    WIDE("16:9", 16f / 9f),
}

/** Ajustes de color, de -1 a 1. */
data class Adjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
) {
    fun isNeutral() = brightness == 0f && contrast == 0f && saturation == 0f
}

/** Plantilla guardada: capas + formato. */
data class Template(
    val file: String,
    val name: String,
    val aspect: Aspect,
    val layers: List<Layer>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("aspect", aspect.name)
        put("layers", JSONArray().apply { layers.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(file: String, o: JSONObject): Template {
            val arr = o.optJSONArray("layers") ?: JSONArray()
            val list = (0 until arr.length()).map { Layer.fromJson(arr.getJSONObject(it)) }
            val aspect = runCatching { Aspect.valueOf(o.optString("aspect", "ORIGINAL")) }.getOrDefault(Aspect.ORIGINAL)
            return Template(file, o.optString("name", "Plantilla"), aspect, list)
        }
    }
}

/** Punto normalizado (0..1) sobre la foto original. */
data class NPoint(val x: Float, val y: Float)

/** Tipos de retoque. */
object RetouchKind {
    const val CLONE = "clone"
    const val INPAINT = "inpaint"
}

/**
 * Un retoque sobre la foto original, en coordenadas normalizadas de la foto
 * sin recortar ni girar. Se aplica igual en la vista previa y al guardar.
 *
 * - strokes: trazos del pincel (zona a cambiar).
 * - radius: radio del pincel relativo al ancho de la foto.
 * - dx, dy: desplazamiento del origen (de dónde se copia) en clonar/parche.
 */
data class RetouchOp(
    val id: Long = newId(),
    val kind: String,
    val strokes: List<List<NPoint>>,
    val radius: Float,
    val dx: Float = 0f,
    val dy: Float = 0f,
)

/** Recorte: formato, zoom y centro (normalizados), y giro para enderezar. */
data class CropState(
    val aspect: Aspect = Aspect.ORIGINAL,
    val zoom: Float = 1f,
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val angle: Float = 0f,
)
