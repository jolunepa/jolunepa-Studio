package es.jolunepa.studio

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList

/** Estado del editor de vídeo: proyecto, capas, selección e historial. */
class VideoState : LayerHost {
    var project by mutableStateOf(VideoProject())
    override val layers: SnapshotStateList<Layer> = mutableStateListOf()
    override var selectedId by mutableStateOf<Long?>(null)
    var selectedClipId by mutableStateOf<Long?>(null)
    var selectedVoiceId by mutableStateOf<Long?>(null)
    var positionMs by mutableLongStateOf(0L)
    var lumMap: Bitmap? by mutableStateOf(null)
    var dirty by mutableStateOf(false)
    var quality by mutableStateOf(1080)
    /** Se está moviendo una firma, texto o emoji con el dedo. */
    var draggingLayer by mutableStateOf(false)
    /** Mientras se arrastra la línea de tiempo no se lee la posición del reproductor. */
    var scrubbing = false

    override val selected: Layer? get() = layers.firstOrNull { it.id == selectedId }
    val selectedClip: Clip? get() = project.clips.firstOrNull { it.id == selectedClipId }
    val selectedVoice: VoiceClip? get() = project.voices.firstOrNull { it.id == selectedVoiceId }
    val subtitles: List<Layer> get() = layers.filter { it.isSubtitle }.sortedBy { it.startMs }

    fun updateVoice(id: Long, f: (VoiceClip) -> VoiceClip) {
        project = project.copy(voices = project.voices.map { if (it.id == id) f(it) else it })
    }

    fun removeVoice(id: Long) {
        change { p -> p.copy(voices = p.voices.filter { it.id != id }) }
        if (selectedVoiceId == id) selectedVoiceId = null
    }

    /** Añade un subtítulo en la posición actual, con la forma y el sitio del último. */
    fun addSubtitle(text: String) {
        val total = project.totalUs / 1000
        val subs = subtitles
        val prev = subs.lastOrNull { it.startMs <= positionMs } ?: subs.lastOrNull()
        val base = prev?.copy(id = newId(), text = text) ?: SUB_STYLES[0].apply(
            Layer(type = LayerType.TEXT, name = SUBTITLE, text = text, size = 0.045f, y = 0.8f),
        )
        val start = positionMs.coerceIn(0, (total - 300).coerceAtLeast(0))
        val nextStart = subs.firstOrNull { it.startMs > start }?.startMs ?: Long.MAX_VALUE
        var end = minOf(start + 3000, nextStart - 50, total)
        if (end - start < 500) end = start + 500
        addLayer(base.copy(startMs = start, endMs = if (end >= total - 100) -1 else end))
    }

    override val exifUri: Uri? get() = project.clips.firstOrNull { it.isImage }?.uri
    override val durationMs: Long? get() = project.totalUs / 1000

    private data class Snap(val project: VideoProject, val layers: List<Layer>)

    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    private var editing = false

    private fun snap() = Snap(project, layers.toList())

    override fun pushHistory() {
        undoStack.addLast(snap())
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        canUndo = true
        canRedo = false
        dirty = true
    }

    override fun beginEdit() {
        if (!editing) {
            pushHistory()
            editing = true
        }
    }

    override fun endEdit() {
        editing = false
    }

    private fun restore(s: Snap) {
        project = s.project
        layers.clear(); layers.addAll(s.layers)
        if (selectedId != null && layers.none { it.id == selectedId }) selectedId = null
        if (selectedClipId != null && project.clips.none { it.id == selectedClipId }) selectedClipId = null
        if (selectedVoiceId != null && project.voices.none { it.id == selectedVoiceId }) selectedVoiceId = null
    }

    fun undo() {
        val s = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snap())
        canUndo = undoStack.isNotEmpty()
        canRedo = true
        restore(s)
    }

    fun redo() {
        val s = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snap())
        canUndo = true
        canRedo = redoStack.isNotEmpty()
        restore(s)
    }

    /** Cambia el proyecto guardando historial. */
    fun change(f: (VideoProject) -> VideoProject) {
        pushHistory()
        project = f(project)
    }

    /** Cambio continuo (deslizadores): historial solo al empezar. */
    fun slide(f: (VideoProject) -> VideoProject) {
        beginEdit()
        project = f(project)
    }

    fun updateClip(id: Long, f: (Clip) -> Clip) {
        project = project.copy(clips = project.clips.map { if (it.id == id) f(it) else it })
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
        val total = project.totalUs / 1000
        // La firma sale todo el vídeo; textos y emojis, unos segundos desde donde estás.
        val placed = if (l.name != "Firma" && l.type != LayerType.PIP && l.startMs == 0L && l.endMs < 0 && total > 0) {
            val start = positionMs.coerceIn(0, (total - 500).coerceAtLeast(0))
            val end = start + 4000
            l.copy(startMs = start, endMs = if (end >= total - 100) -1 else end)
        } else l
        layers.add(placed)
        selectedId = placed.id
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

    /** Divide el clip que está en la posición actual. */
    fun splitAtPlayhead(): Boolean {
        val posUs = positionMs * 1000
        val clips = project.clips
        var start = 0L
        for ((i, c) in clips.withIndex()) {
            val end = start + c.outDurationUs
            if (posUs > start + 200_000 && posUs < end - 200_000) {
                val local = posUs - start
                var (a, b) = if (c.isImage) {
                    c.copy(srcDurationUs = local, trimEndUs = local) to c.copy(id = newId(), srcDurationUs = c.srcDurationUs - local, trimEndUs = c.srcDurationUs - local)
                } else {
                    val src = c.trimStartUs + (local * c.speed).toLong()
                    c.copy(trimEndUs = src) to c.copy(id = newId(), trimStartUs = src)
                }
                // El encuadre animado se reparte entre las dos partes sin que cambie lo que se ve.
                c.framingAt(local)?.let { mid ->
                    a = a.copy(frames = c.frames.filter { it.atUs < local } + mid.copy(atUs = local))
                    b = b.copy(frames = listOf(mid.copy(atUs = 0)) + c.frames.filter { it.atUs > local }.map { it.copy(atUs = it.atUs - local) })
                }
                change { p -> p.copy(clips = clips.toMutableList().apply { set(i, a); add(i + 1, b) }) }
                selectedClipId = b.id
                return true
            }
            start = end
        }
        return false
    }

    fun moveClip(id: Long, right: Boolean) {
        val list = project.clips.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = if (right) i + 1 else i - 1
        if (i < 0 || j < 0 || j >= list.size) return
        change { p -> p.copy(clips = list.apply { add(j, removeAt(i)) }) }
    }

    fun removeClip(id: Long) {
        change { p -> p.copy(clips = p.clips.filter { it.id != id }) }
        if (selectedClipId == id) selectedClipId = project.clips.firstOrNull()?.id
    }

    /** Mete un clip nuevo en una posición (por ejemplo, una imagen congelada). */
    fun insertClip(index: Int, clip: Clip) {
        change { p -> p.copy(clips = p.clips.toMutableList().apply { add(index.coerceIn(0, size), clip) }) }
        selectedClipId = clip.id
    }

    fun duplicateClip(id: Long) {
        val list = project.clips.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        change { p -> p.copy(clips = list.apply { add(i + 1, list[i].copy(id = newId())) }) }
    }
}
