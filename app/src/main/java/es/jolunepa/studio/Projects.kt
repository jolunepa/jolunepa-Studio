package es.jolunepa.studio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Proyecto de vídeo guardado para seguir editándolo otro día. */
data class SavedProject(
    val id: String,
    val name: String,
    val updated: Long,
    val project: VideoProject,
    val layers: List<Layer>,
) {
    fun thumbFile(ctx: Context) = File(Projects.dir(ctx), "$id.png")
}

object Projects {
    fun dir(ctx: Context) = File(ctx.filesDir, "proyectos").apply { mkdirs() }

    /** Pide a Android que nos deje seguir abriendo el archivo aunque se cierre la app. */
    fun persist(ctx: Context, uri: Uri) {
        if (uri.scheme != "content") return
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** ¿Se puede seguir leyendo este archivo? */
    fun readable(ctx: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") File(uri.path ?: "").exists()
        else ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    // ---------- JSON ----------

    private fun clipJson(c: Clip) = JSONObject().apply {
        put("uri", c.uri.toString()); put("img", c.isImage); put("dur", c.srcDurationUs)
        put("w", c.width); put("h", c.height); put("ts", c.trimStartUs); put("te", c.trimEndUs)
        put("speed", c.speed.toDouble()); put("vol", c.volume.toDouble()); put("muted", c.muted)
        put("rot", c.rotation); put("flip", c.flip); put("trans", c.transitionAfter); put("trn", c.transition)
        put("motion", c.motion); put("fx", c.effect); put("fx2", c.focusX.toDouble()); put("fy", c.focusY.toDouble()); put("wind", c.wind)
        if (c.frames.isNotEmpty()) put("frames", JSONArray().apply {
            c.frames.forEach { f -> put(JSONObject().apply { put("t", f.atUs); put("s", f.scale.toDouble()); put("x", f.x.toDouble()); put("y", f.y.toDouble()) }) }
        })
    }

    private fun clipFrom(o: JSONObject): Clip {
        val dur = o.getLong("dur")
        return Clip(
            uri = Uri.parse(o.getString("uri")), isImage = o.optBoolean("img"), srcDurationUs = dur,
            width = o.optInt("w"), height = o.optInt("h"),
            trimStartUs = o.optLong("ts", 0), trimEndUs = o.optLong("te", dur),
            speed = o.optDouble("speed", 1.0).toFloat(), volume = o.optDouble("vol", 1.0).toFloat(),
            muted = o.optBoolean("muted"), rotation = o.optInt("rot"), flip = o.optBoolean("flip"),
            transition = o.optInt("trn", if (o.optBoolean("trans")) 1 else 0), motion = o.optInt("motion"), effect = o.optInt("fx"),
            focusX = o.optDouble("fx2", 0.5).toFloat(), focusY = o.optDouble("fy", 0.5).toFloat(),
            wind = o.optInt("wind", 0),
            frames = o.optJSONArray("frames")?.let { a ->
                (0 until a.length()).map { i ->
                    val f = a.getJSONObject(i)
                    Framing(f.getLong("t"), f.optDouble("s", 1.0).toFloat(), f.optDouble("x", 0.0).toFloat(), f.optDouble("y", 0.0).toFloat())
                }
            } ?: emptyList(),
        )
    }

    private fun voiceJson(v: VoiceClip) = JSONObject().apply {
        put("path", v.path); put("start", v.startMs); put("dur", v.durationUs)
        put("ts", v.trimStartUs); put("te", v.trimEndUs); put("vol", v.volume.toDouble())
    }

    private fun voiceFrom(o: JSONObject): VoiceClip {
        val dur = o.getLong("dur")
        return VoiceClip(
            path = o.getString("path"), startMs = o.optLong("start"), durationUs = dur,
            trimStartUs = o.optLong("ts", 0), trimEndUs = o.optLong("te", dur), volume = o.optDouble("vol", 1.0).toFloat(),
        )
    }

    fun projectJson(p: VideoProject): JSONObject = JSONObject().apply {
        put("clips", JSONArray().apply { p.clips.forEach { put(clipJson(it)) } })
        p.music?.let { m ->
            put("music", JSONObject().apply {
                put("uri", m.uri.toString()); put("name", m.name); put("dur", m.durationUs); put("vol", m.volume.toDouble())
            })
        }
        put("voices", JSONArray().apply { p.voices.forEach { put(voiceJson(it)) } })
        put("duck", p.duck)
        put("afi", p.audioFadeIn); put("afo", p.audioFadeOut); put("vfi", p.videoFadeIn); put("vfo", p.videoFadeOut)
        put("preset", p.preset.name); put("fill", p.fill); put("filter", p.filter.name); put("blurBg", p.blurBg)
        put("b", p.adjust.brightness.toDouble()); put("c", p.adjust.contrast.toDouble()); put("s", p.adjust.saturation.toDouble())
    }

    fun projectFrom(o: JSONObject): VideoProject {
        val clips = o.optJSONArray("clips") ?: JSONArray()
        val voices = o.optJSONArray("voices") ?: JSONArray()
        val m = o.optJSONObject("music")
        return VideoProject(
            clips = (0 until clips.length()).map { clipFrom(clips.getJSONObject(it)) },
            music = m?.let { Music(Uri.parse(it.getString("uri")), it.optString("name", "Música"), it.getLong("dur"), it.optDouble("vol", 0.8).toFloat()) },
            voices = (0 until voices.length()).map { voiceFrom(voices.getJSONObject(it)) },
            duck = o.optBoolean("duck", true),
            audioFadeIn = o.optBoolean("afi"), audioFadeOut = o.optBoolean("afo"),
            videoFadeIn = o.optBoolean("vfi"), videoFadeOut = o.optBoolean("vfo"),
            preset = runCatching { VideoPreset.valueOf(o.optString("preset")) }.getOrDefault(VideoPreset.IG_REELS),
            fill = o.optBoolean("fill", true),
            filter = runCatching { FilterPreset.valueOf(o.optString("filter")) }.getOrDefault(FilterPreset.NONE),
            blurBg = o.optBoolean("blurBg", false),
            adjust = Adjust(o.optDouble("b", 0.0).toFloat(), o.optDouble("c", 0.0).toFloat(), o.optDouble("s", 0.0).toFloat()),
        )
    }

    // ---------- Guardar y leer ----------

    fun save(ctx: Context, id: String, name: String, p: VideoProject, layers: List<Layer>) {
        val o = JSONObject().apply {
            put("name", name)
            put("updated", System.currentTimeMillis())
            put("project", projectJson(p))
            put("layers", JSONArray().apply { layers.forEach { put(it.toJson()) } })
        }
        val tmp = File(dir(ctx), "$id.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(dir(ctx), "$id.json"))
    }

    fun saveThumb(ctx: Context, id: String, bmp: Bitmap) {
        runCatching {
            FileOutputStream(File(dir(ctx), "$id.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    fun load(ctx: Context, id: String): SavedProject? = runCatching {
        val o = JSONObject(File(dir(ctx), "$id.json").readText())
        val arr = o.optJSONArray("layers") ?: JSONArray()
        SavedProject(
            id, o.optString("name", "Proyecto"), o.optLong("updated"),
            projectFrom(o.getJSONObject("project")),
            (0 until arr.length()).map { Layer.fromJson(arr.getJSONObject(it)) },
        )
    }.getOrNull()

    fun list(ctx: Context): List<SavedProject> =
        dir(ctx).listFiles()?.filter { it.name.endsWith(".json") }
            ?.mapNotNull { load(ctx, it.name.removeSuffix(".json")) }
            ?.sortedByDescending { it.updated } ?: emptyList()

    fun rename(ctx: Context, sp: SavedProject, name: String) = save(ctx, sp.id, name, sp.project, sp.layers)

    fun delete(ctx: Context, sp: SavedProject) {
        File(dir(ctx), "${sp.id}.json").delete()
        File(dir(ctx), "${sp.id}.png").delete()
    }
}
