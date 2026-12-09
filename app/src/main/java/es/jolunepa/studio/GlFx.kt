package es.jolunepa.studio

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.abs

/**
 * Efectos dibujados con la tarjeta gráfica (sombreadores propios):
 * desenfoque en las transiciones, grano de película, película antigua y fondo desenfocado.
 */
private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() {
  gl_Position = aFramePosition;
  vUv = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""

/** Programa genérico: un sombreador de fragmentos y sus valores en cada fotograma. */
@UnstableApi
private class FxProgram(
    fragment: String,
    private val outSize: ((Int, Int) -> Size)?,
    private val uniforms: (GlProgram, Long, Int, Int) -> Unit,
) : BaseGlShaderProgram(false, 1) {
    private val program: GlProgram
    private var inW = 1
    private var inH = 1

    init {
        try {
            program = GlProgram(VERTEX, fragment)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
        program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inW = inputWidth
        inH = inputHeight
        return outSize?.invoke(inputWidth, inputHeight) ?: Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            uniforms(program, presentationTimeUs, inW, inH)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }
}

/** Desenfoque por muestras en espiral (24 muestras): suave y sin coste excesivo. */
private const val BLUR_FN = """
vec4 blurAt(vec2 uv, vec2 texel, float radius) {
  vec4 acc = texture2D(uTexSampler, uv);
  for (int i = 0; i < 24; i++) {
    float fi = float(i) + 0.5;
    float r = sqrt(fi / 24.0) * radius;
    float a = fi * 2.39996;
    acc += texture2D(uTexSampler, uv + vec2(cos(a), sin(a)) * r * texel);
  }
  return acc / 25.0;
}
"""

private const val FX_FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform float uBlur;
uniform float uGrain;
uniform float uOld;
uniform float uTime;
varying vec2 vUv;
$BLUR_FN
float rnd(vec2 p) {
  return fract(sin(dot(p, vec2(12.9898, 78.233)) + uTime * 43.17) * 43758.5453);
}
void main() {
  vec4 c = texture2D(uTexSampler, vUv);
  if (uBlur > 0.5) {
    c = blurAt(vUv, uTexel, uBlur);
  }
  if (uOld > 0.0) {
    float g = dot(c.rgb, vec3(0.299, 0.587, 0.114));
    vec3 sep = vec3(g * 1.07, g * 0.92, g * 0.72);
    c.rgb = mix(c.rgb, sep, uOld * 0.85);
    vec2 d = vUv - 0.5;
    float vig = 1.0 - dot(d, d) * 1.6 * uOld;
    float flick = 1.0 - uOld * 0.08 * rnd(vec2(uTime, 1.7));
    c.rgb *= vig * flick;
    float scratch = step(0.995, rnd(vec2(floor(vUv.x * 300.0), floor(uTime * 12.0))));
    c.rgb += scratch * uOld * 0.25;
  }
  if (uGrain > 0.0) {
    float n = rnd(vUv * 731.0) - 0.5;
    c.rgb += n * uGrain * 0.18;
  }
  gl_FragColor = vec4(clamp(c.rgb, 0.0, 1.0), c.a);
}
"""

/** Efectos de toda la composición que necesitan sombreador: transición «Desenfoque», grano y película antigua. */
@UnstableApi
class ClipShaderFx(private val w: ClipWindows, private val outW: Int) : GlEffect {
    private val blurUs = 450_000L

    /** Clips que terminan con la transición «Desenfoque»: momentos de corte. */
    private val blurCuts: List<Long> = w.clips.indices
        .filter { it < w.clips.size - 1 && w.clips[it].transition == 4 }
        .map { w.ends[it] }

    private fun values(t: Long): FloatArray {
        var blur = 0f
        for (b in blurCuts) {
            val d = abs(t - b)
            if (d < blurUs) blur = maxOf(blur, 1f - d.toFloat() / blurUs)
        }
        val i = w.indexAt(t)
        val fx = w.clips.getOrNull(i)?.effect ?: 0
        val grain = when (fx) { 13 -> 1f; 14 -> 0.6f; else -> 0f }
        val old = if (fx == 14) 1f else 0f
        return floatArrayOf(blur * outW / 28f, grain, old)
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        FxProgram(FX_FRAGMENT, null) { p, t, inW, inH ->
            val v = values(t)
            p.setFloatsUniform("uTexel", floatArrayOf(1f / inW, 1f / inH))
            p.setFloatUniform("uBlur", v[0] * inW / outW.coerceAtLeast(1))
            p.setFloatUniform("uGrain", v[1])
            p.setFloatUniform("uOld", v[2])
            p.setFloatUniform("uTime", (t % 100_000_000L) / 1_000_000f)
        }

    companion object {
        fun needed(p: VideoProject): Boolean =
            p.clips.withIndex().any { (i, c) -> c.effect in listOf(13, 14) || (c.transition == 4 && i < p.clips.size - 1) }
    }
}

private const val FILL_FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uIn;
uniform vec2 uOut;
uniform vec2 uTexel;
uniform float uRadius;
varying vec2 vUv;
$BLUR_FN
void main() {
  vec2 px = vUv * uOut;
  float sFit = min(uOut.x / uIn.x, uOut.y / uIn.y);
  vec2 fitSize = uIn * sFit;
  vec2 q = (px - (uOut - fitSize) * 0.5) / fitSize;
  if (q.x >= 0.0 && q.x <= 1.0 && q.y >= 0.0 && q.y <= 1.0) {
    gl_FragColor = texture2D(uTexSampler, q);
  } else {
    float sCover = max(uOut.x / uIn.x, uOut.y / uIn.y);
    vec2 coverSize = uIn * sCover;
    vec2 qc = (px - (uOut - coverSize) * 0.5) / coverSize;
    vec4 b = blurAt(qc, uTexel, uRadius);
    gl_FragColor = vec4(b.rgb * 0.72, 1.0);
  }
}
"""

/**
 * Encaja la imagen entera y rellena el resto con la misma imagen ampliada y desenfocada
 * (en lugar de bandas negras). Sustituye a la presentación «encajar».
 */
@UnstableApi
class BlurFillEffect(private val outW: Int, private val outH: Int) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        FxProgram(FILL_FRAGMENT, { _, _ -> Size(outW, outH) }) { p, _, inW, inH ->
            val sCover = maxOf(outW.toFloat() / inW, outH.toFloat() / inH)
            p.setFloatsUniform("uIn", floatArrayOf(inW.toFloat(), inH.toFloat()))
            p.setFloatsUniform("uOut", floatArrayOf(outW.toFloat(), outH.toFloat()))
            p.setFloatsUniform("uTexel", floatArrayOf(1f / inW, 1f / inH))
            // Radio del desenfoque en píxeles de la imagen original (unos 1/22 del ancho final).
            p.setFloatUniform("uRadius", (outW / 22f) / sCover)
        }
}
