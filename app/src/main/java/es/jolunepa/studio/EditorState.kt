package es.jolunepa.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.setValue
import kotlin.math.max

/** Lo que necesitan los paneles de capas (firma, texto, emojis), en fotos y en vídeo. */
interface LayerHost {
    val layers: SnapshotStateList<Layer>
    var selectedId: Long?
    val selected: Layer?
    fun pushHistory()
    fun beginEdit()
    fun endEdit()
    fun updateLayer(id: Long, f: (Layer) -> Layer)
    fun updateSelected(f: (Layer) -> Layer)
    fun addLayer(l: Layer)
    fun removeLayer(id: Long)
    fun moveLayer(id: Long, up: Boolean)

    /** Foto de la que sacar los datos EXIF (null si no hay). */
    val exifUri: Uri?

    /** Duración en vídeo (null en fotos). */
    val durationMs: Long?
}

/** Estado del editor: capas, recorte, ajustes, retoques e historial. */
class EditorState(val uri: Uri) : LayerHost {
    /** Se está haciendo una miniatura de YouTube. */
    var isThumbnail = false
    override val exifUri: Uri? get() = uri
    override val durationMs: Long? get() = null
    var orig: Bitmap? by mutableStateOf(null)
    var base: Bitmap? = null
    var baseVersion by mutableIntStateOf(0)
    var lumMap: Bitmap? by mutableStateOf(null)

    override val layers: SnapshotStateList<Layer> = mutableStateListOf()
    override var selectedId by mutableStateOf<Long?>(null)
    var crop by mutableStateOf(CropState())
    var adjust by mutableStateOf(Adjust())
    val ops = mutableStateListOf<RetouchOp>()
    val patchCache = HashMap<Long, CachedPatch>()

    private data class Snap(val layers: List<Layer>, val crop: CropState, val adjust: Adjust, val ops: List<RetouchOp>)

    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    var dirty by mutableStateOf(false)
    private var editing = false

    override val selected: Layer? get() = layers.firstOrNull { it.id == selectedId }

    private fun snap() = Snap(layers.toList(), crop, adjust, ops.toList())

    override fun pushHistory() {
        undoStack.addLast(snap())
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        canUndo = true
        canRedo = false
        dirty = true
    }

    /** Para deslizadores: guarda historial solo al empezar a mover. */
    override fun beginEdit() {
        if (!editing) {
            pushHistory()
            editing = true
        }
    }

    override fun endEdit() {
        editing = false
    }

    /** Devuelve true si cambian los retoques (hay que recalcular la base). */
    private fun restore(s: Snap): Boolean {
        val opsChanged = s.ops.map { it.id } != ops.map { it.id }
        layers.clear(); layers.addAll(s.layers)
        crop = s.crop
        adjust = s.adjust
        if (opsChanged) {
            ops.clear(); ops.addAll(s.ops)
        }
        if (selectedId != null && layers.none { it.id == selectedId }) selectedId = null
        return opsChanged
    }

    fun undo(): Boolean {
        val s = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(snap())
        canUndo = undoStack.isNotEmpty()
        canRedo = true
        return restore(s)
    }

    fun redo(): Boolean {
        val s = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(snap())
        canUndo = true
        canRedo = redoStack.isNotEmpty()
        return restore(s)
    }

    override fun updateLayer(id: Long, f: (Layer) -> Layer) {
        val i = layers.indexOfFirst { it.id == id }
        if (i >= 0) layers[i] = f(layers[i])
    }

    override fun updateSelected(f: (Layer) -> Layer) {
        selectedId?.let { updateLayer(it, f) }
    }

    override fun addLayer(l: Layer) {
        pushHistory()
        layers.add(l)
        selectedId = l.id
    }

    override fun removeLayer(id: Long) {
        pushHistory()
        layers.removeAll { it.id == id }
        if (selectedId == id) selectedId = null
    }

    override fun moveLayer(id: Long, up: Boolean) {
        val i = layers.indexOfFirst { it.id == id }
        val j = if (up) i + 1 else i - 1
        if (i < 0 || j < 0 || j >= layers.size) return
        pushHistory()
        val l = layers.removeAt(i)
        layers.add(j, l)
    }

    /** Recalcula la foto base aplicando todos los retoques (usa los parches guardados). */
    fun rebuildBase(ctx: Context) {
        val o = orig ?: return
        val b = o.copy(Bitmap.Config.ARGB_8888, true)
        Retouch.applyAll(ctx, b, ops, patchCache)
        base = b
        baseVersion++
    }

    /** Mapa pequeño de la foto final para el modo Auto. */
    fun buildLumMap(): Bitmap? {
        val b = base ?: return null
        val (w, h) = Imaging.outputSize(b.width, b.height, crop)
        val mw = 200
        val mh = max(1, mw * h / max(1, w))
        val m = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        Imaging.drawBase(Canvas(m), b, mw.toFloat(), mh.toFloat(), crop, adjust)
        return m
    }
}
