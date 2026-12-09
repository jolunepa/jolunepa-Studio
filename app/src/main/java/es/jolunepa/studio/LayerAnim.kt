package es.jolunepa.studio

import kotlin.math.ceil

/**
 * Animaciones de entrada y salida de textos, firma y emojis en el vídeo
 * (fundido, deslizar, máquina de escribir, rebote y zoom).
 */
object LayerAnim {
    const val IN_MS = 500L
    const val OUT_MS = 350L

    /** Estado de la capa en un momento: opacidad, escala, desplazamiento vertical (fracción del alto) y letras visibles. */
    data class State(val alpha: Float, val scale: Float, val dy: Float, val chars: Int?)

    private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val x = t - 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }

    /** Lo que dura la escritura letra a letra. */
    fun typeMs(l: Layer): Long = (l.text.length * 60L).coerceIn(400L, 2500L)

    fun state(l: Layer, posMs: Long, totalMs: Long): State {
        if (l.anim == 0) return State(1f, 1f, 0f, null)
        val end = if (l.endMs < 0) totalMs else l.endMs
        val tin = ((posMs - l.startMs).toFloat() / IN_MS).coerceIn(0f, 1f)
        val tout = ((end - posMs).toFloat() / OUT_MS).coerceIn(0f, 1f)
        // Si la capa dura todo el vídeo, no se va al final (se queda puesta).
        val out = if (l.endMs < 0) 1f else tout
        return when (l.anim) {
            1 -> State(minOf(tin, out), 1f, 0f, null)
            2 -> State(minOf(tin, out), 1f, 0.06f * (1f - easeOut(tin)) + 0.04f * (1f - out), null)
            3 -> {
                val n = l.text.length
                val typed = if (n == 0) 0 else ceil(n * ((posMs - l.startMs).toFloat() / typeMs(l)).coerceIn(0f, 1f)).toInt()
                State(out, 1f, 0f, if (l.type == LayerType.TEXT) typed else null)
            }
            4 -> State(minOf(1f, tin * 2f) * out, (if (tin < 1f) easeOutBack(tin) else 1f) * (0.6f + 0.4f * out), 0f, null)
            5 -> State(minOf(tin, out), 1.5f - 0.5f * easeOut(tin), 0f, null)
            else -> State(1f, 1f, 0f, null)
        }
    }

    /** La capa tal y como se ve en ese momento (para la vista previa). */
    fun apply(l: Layer, posMs: Long, totalMs: Long): Layer {
        if (l.anim == 0) return l
        val s = state(l, posMs, totalMs)
        var r = l.copy(opacity = l.opacity * s.alpha, size = l.size * s.scale.coerceAtLeast(0.01f), y = l.y + s.dy)
        if (s.chars != null && s.chars < l.text.length) r = r.copy(text = l.text.take(s.chars))
        return r
    }
}
