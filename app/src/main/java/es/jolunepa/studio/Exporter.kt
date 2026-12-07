package es.jolunepa.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class ExportOptions(
    val maxSide: Int = 0,
    val png: Boolean = false,
    val keepExif: Boolean = true,
    /** Si es mayor que 0, la foto se reduce a este ancho (para redes sociales). */
    val targetWidth: Int = 0,
)

object Exporter {

    private val exifTags = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    )

    private fun readExif(ctx: Context, uri: Uri): ExifInterface? {
        val original = runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull()
        if (original != null) {
            runCatching { ctx.contentResolver.openInputStream(original)?.use { return ExifInterface(it) } }
        }
        return runCatching { ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) } }.getOrNull()
    }

    /** Texto con los datos de la toma, por ejemplo "1/2000 s · f/6.3 · ISO 800 · 600 mm". */
    fun exifSummary(ctx: Context, uri: Uri): String {
        val e = readExif(ctx, uri) ?: return ""
        val parts = mutableListOf<String>()
        e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let {
            parts.add(if (it >= 1) "${trim(it)} s" else "1/${(1 / it).roundToInt()} s")
        }
        e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { parts.add("f/${trim(it)}") }
        e.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { parts.add("ISO $it") }
        e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { parts.add("${it.roundToInt()} mm") }
        val model = e.getAttribute(ExifInterface.TAG_MODEL)?.trim()
        val line = parts.joinToString(" · ")
        return listOfNotNull(model?.takeIf { it.isNotBlank() }, line.takeIf { it.isNotBlank() }).joinToString("\n")
    }

    private fun trim(d: Double): String {
        val s = String.format(Locale.US, "%.1f", d)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    /** Genera la foto final y la guarda en Imágenes/jolunepa Studio. */
    fun export(
        ctx: Context,
        uri: Uri,
        crop: CropState,
        adjust: Adjust,
        layers: List<Layer>,
        ops: List<RetouchOp>,
        opts: ExportOptions,
    ): Uri {
        val full = Imaging.decode(ctx, uri, 0)
        if (ops.isNotEmpty()) Retouch.applyAll(ctx, full, ops, null)
        var (ow, oh) = Imaging.outputSize(full.width, full.height, crop)
        if (opts.maxSide > 0 && max(ow, oh) > opts.maxSide) {
            val s = opts.maxSide.toFloat() / max(ow, oh)
            ow = (ow * s).roundToInt().coerceAtLeast(1)
            oh = (oh * s).roundToInt().coerceAtLeast(1)
        }
        if (opts.targetWidth in 1 until ow) {
            val s = opts.targetWidth.toFloat() / ow
            ow = opts.targetWidth
            oh = (oh * s).roundToInt().coerceAtLeast(1)
        }
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        Imaging.drawBase(canvas, full, ow.toFloat(), oh.toFloat(), crop, adjust)
        full.recycle()
        val lumMap = Bitmap.createScaledBitmap(out, 256, max(1, 256 * oh / ow), true)
        LayerRender.drawAll(ctx, canvas, ow.toFloat(), oh.toFloat(), layers) { Imaging.averageLum(lumMap, it) }
        lumMap.recycle()
        // Primero se guarda en un archivo temporal, se le ponen los datos EXIF y luego se copia a la galería.
        val tmp = java.io.File(ctx.cacheDir, "foto_${System.currentTimeMillis()}.${if (opts.png) "png" else "jpg"}")
        java.io.FileOutputStream(tmp).use {
            if (!out.compress(if (opts.png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (opts.png) 100 else 95, it)) {
                throw IllegalStateException("No se ha podido comprimir la foto")
            }
        }
        out.recycle()
        if (!opts.png && opts.keepExif) copyExif(ctx, uri, tmp)
        val result = save(ctx, tmp, opts.png)
        tmp.delete()
        return result
    }

    /** Guarda una imagen ya hecha (JPG) en Imágenes/jolunepa Studio. */
    fun saveBitmap(ctx: Context, bmp: Bitmap, png: Boolean = false): Uri {
        val tmp = java.io.File(ctx.cacheDir, "img_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}")
        java.io.FileOutputStream(tmp).use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 95, it) }
        val r = save(ctx, tmp, png)
        tmp.delete()
        return r
    }

    private fun save(ctx: Context, file: java.io.File, png: Boolean): Uri {
        if (file.length() <= 0) throw IllegalStateException("La foto ha salido vacía")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val name = "jolunepa_studio_$stamp.${if (png) "png" else "jpg"}"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/jolunepa Studio")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("No se ha podido crear el archivo en la galería")
        try {
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            val size = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            if (size <= 0) throw IllegalStateException("El archivo guardado está vacío")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    private fun copyExif(ctx: Context, src: Uri, dst: java.io.File) {
        runCatching {
            val from = readExif(ctx, src) ?: return
            val to = ExifInterface(dst.absolutePath)
            exifTags.forEach { t -> from.getAttribute(t)?.let { v -> runCatching { to.setAttribute(t, v) } } }
            to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            to.setAttribute(ExifInterface.TAG_SOFTWARE, "jolunepa Studio")
            to.saveAttributes()
        }
    }
}
