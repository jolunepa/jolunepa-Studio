package es.jolunepa.studio

import android.net.Uri

/** Un trozo del vídeo: un vídeo recortado o una foto con una duración. */
/** Punto de encuadre: zoom y desplazamiento (en unidades de pantalla, -1..1) en un momento del clip. */
data class Framing(val atUs: Long, val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

data class Clip(
    val id: Long = newId(),
    val uri: Uri,
    val isImage: Boolean,
    /** Duración total del archivo (vídeo) o duración elegida (foto), en microsegundos. */
    val srcDurationUs: Long,
    val width: Int,
    val height: Int,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = srcDurationUs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val rotation: Int = 0,
    val flip: Boolean = false,
    /** Fundido a negro al pasar al clip siguiente. */
    /** Transición con el clip siguiente: índice de TRANSITIONS (0 = corte directo). */
    val transition: Int = 0,
    /** Autozoom: índice de MOTIONS. */
    val motion: Int = 0,
    /** Efecto: índice de CLIP_FX. */
    val effect: Int = 0,
    /** Punto que queda en el centro al recortar (por ejemplo, donde está el ave), 0..1. */
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    /** Encuadre animado: puntos con zoom y desplazamiento a lo largo del clip. */
    val frames: List<Framing> = emptyList(),
    /** Quitar el ruido del viento: 0 no, 1 suave, 2 medio, 3 fuerte. */
    val wind: Int = 0,
) {
    val transitionAfter: Boolean get() = transition != 0

    /** Pasa el autozoom (acercar, alejar, desplazar) a puntos de encuadre que se pueden tocar con los dedos. */
    fun motionAsFrames(): Clip {
        if (motion == 0) return this
        val end = outDurationUs
        val (a, b) = when (motion) {
            1 -> Framing(0, 1f) to Framing(end, 1.18f)
            2 -> Framing(0, 1.18f) to Framing(end, 1f)
            3 -> Framing(0, 1.15f, 0.13f) to Framing(end, 1.15f, -0.13f)
            4 -> Framing(0, 1.15f, -0.13f) to Framing(end, 1.15f, 0.13f)
            else -> return this
        }
        return copy(motion = 0, frames = listOf(a, b))
    }

    /** Cambia lo que dura el clip manteniendo los puntos de encuadre en proporción. */
    fun withFramesScaled(newOutUs: Long): List<Framing> {
        val old = outDurationUs.coerceAtLeast(1)
        return frames.map { it.copy(atUs = it.atUs * newOutUs / old) }
    }

    /** Encuadre en un momento del clip (tiempo desde el inicio del clip en el vídeo final). */
    fun framingAt(localUs: Long): Framing? {
        if (frames.isEmpty()) return null
        val f = frames.sortedBy { it.atUs }
        if (localUs <= f.first().atUs) return f.first()
        if (localUs >= f.last().atUs) return f.last()
        val i = f.indexOfLast { it.atUs <= localUs }
        val a = f[i]
        val b = f[i + 1]
        val t = ((localUs - a.atUs).toFloat() / (b.atUs - a.atUs).coerceAtLeast(1)).coerceIn(0f, 1f)
        val e = t * t * (3f - 2f * t) // suave al empezar y al terminar
        return Framing(localUs, a.scale + (b.scale - a.scale) * e, a.x + (b.x - a.x) * e, a.y + (b.y - a.y) * e)
    }

    /** Lo que dura en el vídeo final. */
    val outDurationUs: Long
        get() = if (isImage) srcDurationUs else ((trimEndUs - trimStartUs) / speed).toLong().coerceAtLeast(1)

    /** Ancho y alto tal como se ve (con el giro aplicado). */
    val displayW: Int get() = if (rotation % 180 == 0) width else height
    val displayH: Int get() = if (rotation % 180 == 0) height else width
}

/** Un trozo de voz en off grabado, colocado en un momento del vídeo. */
data class VoiceClip(
    val id: Long = newId(),
    val path: String,
    val startMs: Long,
    val durationUs: Long,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = durationUs,
    val volume: Float = 1f,
) {
    val outUs: Long get() = (trimEndUs - trimStartUs).coerceAtLeast(1)
    val endMs: Long get() = startMs + outUs / 1000
}

val MOTIONS = listOf("Ninguno", "Acercar", "Alejar", "Desplazar ←", "Desplazar →")
val CLIP_FX = listOf(
    "Ninguno", "Viñeta", "Desenfoque", "Sepia", "Blanco y negro", "Espejo", "Zoom de golpe", "Pulso", "Parpadeo",
    "Temblor de cámara", "Latido con la música", "Giro suave", "Destello", "Grano de película", "Película antigua",
)

/** Transiciones entre clips. */
val TRANSITIONS = listOf("Sin transición", "Fundido", "Zoom", "Destello blanco", "Desenfoque", "Deslizar")

/** Animaciones de entrada y salida de textos, firma y emojis. */
val TEXT_ANIMS = listOf("Ninguna", "Fundido", "Deslizar", "Máquina de escribir", "Rebote", "Zoom")

data class Music(val uri: Uri, val name: String, val durationUs: Long, val volume: Float = 0.8f)

/** Tamaños preparados para cada red social (medidas a 1080). */
enum class VideoPreset(val label: String, val sub: String, val w: Int, val h: Int, val safeZones: Boolean) {
    IG_REELS("Instagram Reels", "Historias · 9:16", 1080, 1920, true),
    IG_POST("Instagram publicación", "4:5", 1080, 1350, false),
    IG_SQUARE("Instagram cuadrado", "1:1", 1080, 1080, false),
    TIKTOK("TikTok", "9:16", 1080, 1920, true),
    YT_SHORTS("YouTube Shorts", "9:16", 1080, 1920, true),
    YOUTUBE("YouTube", "16:9 horizontal", 1920, 1080, false),
    FB_REELS("Facebook Reels", "9:16", 1080, 1920, true),
    FB_POST("Facebook publicación", "4:5", 1080, 1350, false),
    WHATSAPP("WhatsApp Estados", "9:16 · más ligero", 720, 1280, true),
    ORIGINAL("Original", "Como el vídeo", 0, 0, false),
    ;

    fun aspect(): Aspect = when {
        this == ORIGINAL -> Aspect.ORIGINAL
        w == h -> Aspect.SQUARE
        w * 16 == h * 9 -> Aspect.REELS
        w * 5 == h * 4 -> Aspect.PORTRAIT
        else -> Aspect.WIDE
    }

    companion object {
        fun fromAspect(a: Aspect): VideoPreset = when (a) {
            Aspect.ORIGINAL -> ORIGINAL
            Aspect.SQUARE -> IG_SQUARE
            Aspect.PORTRAIT -> IG_POST
            Aspect.REELS -> IG_REELS
            Aspect.WIDE -> YOUTUBE
        }
    }
}

enum class FilterPreset(val label: String) {
    NONE("Ninguno"),
    WARM("Cálido"),
    COOL("Frío"),
    BW("Blanco y negro"),
    VINTAGE("Vintage"),
    VIVID("Intenso"),
    GOLDEN("Hora dorada"),
    FOREST("Bosque"),
    MARSH("Marisma"),
    WINTER("Invierno"),
    CINEMA("Cine"),
    DRAMATIC("Dramático"),
}

/** Todo el proyecto de vídeo. */
data class VideoProject(
    val clips: List<Clip> = emptyList(),
    val music: Music? = null,
    val voices: List<VoiceClip> = emptyList(),
    /** Bajar música y sonido del vídeo mientras suena la voz en off. */
    val duck: Boolean = true,
    val audioFadeIn: Boolean = false,
    val audioFadeOut: Boolean = false,
    val videoFadeIn: Boolean = false,
    val videoFadeOut: Boolean = false,
    val preset: VideoPreset = VideoPreset.IG_REELS,
    val fill: Boolean = true,
    val adjust: Adjust = Adjust(),
    val filter: FilterPreset = FilterPreset.NONE,
    /** Al encajar sin recortar: relleno desenfocado en lugar de bandas negras. */
    val blurBg: Boolean = false,
) {
    val totalUs: Long get() = clips.sumOf { it.outDurationUs }

    /** Inicio de cada clip dentro del vídeo final. */
    fun clipStartUs(index: Int): Long = clips.take(index).sumOf { it.outDurationUs }

    /** Tamaño de salida para una resolución (lado corto). */
    fun outputSize(shortSide: Int): Pair<Int, Int> {
        val (bw, bh) = if (preset == VideoPreset.ORIGINAL) {
            val c = clips.firstOrNull()
            if (c == null || c.displayW <= 0 || c.displayH <= 0) 1080 to 1920 else c.displayW to c.displayH
        } else preset.w to preset.h
        val ss = if (preset == VideoPreset.WHATSAPP) minOf(shortSide, 720) else shortSide
        val s = ss.toFloat() / minOf(bw, bh)
        fun even(v: Float) = ((v / 2f).toInt() * 2).coerceAtLeast(2)
        return even(bw * s) to even(bh * s)
    }
}

data class VideoExportOptions(
    val shortSide: Int = 1080,
    val fps30: Boolean = false,
)
