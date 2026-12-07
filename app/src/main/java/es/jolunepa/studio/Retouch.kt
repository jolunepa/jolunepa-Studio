package es.jolunepa.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.roundToInt

/** Parche ya calculado por la IA, con su zona normalizada. */
class CachedPatch(val patch: Bitmap, val region: RectF)

object Retouch {

    /** Aplica un retoque a la foto. Si hay parche guardado, lo reutiliza. */
    fun applyOne(ctx: Context, target: Bitmap, op: RetouchOp, cache: MutableMap<Long, CachedPatch>?) {
        when (op.kind) {
            RetouchKind.CLONE -> Imaging.applyClone(target, op)
            RetouchKind.INPAINT -> {
                val w = target.width
                val h = target.height
                val cached = cache?.get(op.id)
                if (cached != null) {
                    val r = Rect(
                        (cached.region.left * w).roundToInt(), (cached.region.top * h).roundToInt(),
                        (cached.region.right * w).roundToInt(), (cached.region.bottom * h).roundToInt(),
                    )
                    Imaging.pastePatch(target, cached.patch, r, op)
                } else {
                    val (patch, region) = Inpaint.compute(ctx, target, op)
                    Imaging.pastePatch(target, patch, region, op)
                    cache?.put(
                        op.id,
                        CachedPatch(
                            patch,
                            RectF(region.left.toFloat() / w, region.top.toFloat() / h, region.right.toFloat() / w, region.bottom.toFloat() / h),
                        ),
                    )
                }
            }
        }
    }

    fun applyAll(ctx: Context, target: Bitmap, ops: List<RetouchOp>, cache: MutableMap<Long, CachedPatch>?) {
        ops.forEach { applyOne(ctx, target, it, cache) }
    }
}
