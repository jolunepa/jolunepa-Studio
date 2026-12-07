package es.jolunepa.studio

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Todo lo que se guarda en el móvil: nombre, firmas, stickers, fuentes y plantillas. */
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("jlstudio", Context.MODE_PRIVATE)

    fun userName(ctx: Context): String = prefs(ctx).getString("name", "") ?: ""
    fun setUserName(ctx: Context, name: String) = prefs(ctx).edit().putString("name", name.trim()).apply()

    fun lastQuality(ctx: Context): Int = prefs(ctx).getInt("quality", 0)
    fun setLastQuality(ctx: Context, q: Int) = prefs(ctx).edit().putInt("quality", q).apply()
    fun keepExif(ctx: Context): Boolean = prefs(ctx).getBoolean("exif", true)
    fun setKeepExif(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("exif", v).apply()
    fun recentEmojis(ctx: Context): List<String> =
        (prefs(ctx).getString("recent_emojis", "") ?: "").split(',').filter { it.isNotBlank() }

    fun addRecentEmoji(ctx: Context, hex: String) {
        val list = (listOf(hex) + recentEmojis(ctx).filter { it != hex }).take(24)
        prefs(ctx).edit().putString("recent_emojis", list.joinToString(",")).apply()
    }

    private fun dir(ctx: Context, name: String) = File(ctx.filesDir, name).apply { mkdirs() }
    fun firmasDir(ctx: Context) = dir(ctx, "firmas")
    fun stickersDir(ctx: Context) = dir(ctx, "stickers")
    fun fontsDir(ctx: Context) = dir(ctx, "fuentes")
    fun templatesDir(ctx: Context) = dir(ctx, "plantillas")

    fun firmas(ctx: Context): List<File> =
        firmasDir(ctx).listFiles()?.filter { it.extension == "png" }?.sortedBy { it.lastModified() } ?: emptyList()

    fun stickers(ctx: Context): List<File> =
        stickersDir(ctx).listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun savePng(dir: File, bmp: Bitmap, prefix: String): File {
        val f = File(dir, "${prefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    fun importFont(ctx: Context, uri: Uri, displayName: String?): File? = runCatching {
        val name = (displayName ?: "fuente_${System.currentTimeMillis()}.ttf")
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val ext = name.substringAfterLast('.', "ttf").lowercase()
        val finalName = if (ext == "ttf" || ext == "otf") name else "$name.ttf"
        val f = File(fontsDir(ctx), finalName)
        ctx.contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(f).use { input.copyTo(it) } }
        // Comprobamos que es una fuente válida.
        android.graphics.Typeface.createFromFile(f)
        f
    }.getOrNull()

    fun templates(ctx: Context): List<Template> =
        templatesDir(ctx).listFiles()?.filter { it.extension == "json" }?.sortedBy { it.lastModified() }?.mapNotNull { f ->
            runCatching { Template.fromJson(f.name, JSONObject(f.readText())) }.getOrNull()
        } ?: emptyList()

    fun saveTemplate(ctx: Context, name: String, aspect: Aspect, layers: List<Layer>): Template {
        val file = "plantilla_${System.currentTimeMillis()}.json"
        val t = Template(file, name.ifBlank { "Plantilla" }, aspect, layers)
        File(templatesDir(ctx), file).writeText(t.toJson().toString())
        return t
    }

    fun deleteTemplate(ctx: Context, t: Template) {
        File(templatesDir(ctx), t.file).delete()
    }

    fun renameTemplate(ctx: Context, t: Template, newName: String) {
        val nt = t.copy(name = newName)
        File(templatesDir(ctx), t.file).writeText(nt.toJson().toString())
    }
}
