package es.jolunepa.studio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.abs

/**
 * Música y voz en off de la vista previa, sonando aparte y sincronizadas con la imagen.
 * Se usa en los móviles que no pueden mezclarlas dentro del montaje de la vista previa.
 * El vídeo guardado no usa esto: allí todo va mezclado.
 */
class PreviewAudio(ctx: Context, private val p: VideoProject) {
    private class Track(val player: ExoPlayer, val durs: List<Long>, val volume: (Long) -> Float) {
        val starts: LongArray = LongArray(durs.size).also { a -> var t = 0L; durs.forEachIndexed { i, d -> a[i] = t; t += d } }
        val total = durs.sum()

        fun positionUs(): Long {
            val i = player.currentMediaItemIndex.coerceIn(0, (durs.size - 1).coerceAtLeast(0))
            return (starts.getOrElse(i) { 0L }) + player.currentPosition * 1000
        }

        fun seekUs(t: Long) {
            if (durs.isEmpty()) return
            val tt = t.coerceIn(0, (total - 1).coerceAtLeast(0))
            var i = starts.indexOfLast { it <= tt }.coerceAtLeast(0)
            player.seekTo(i, (tt - starts[i]) / 1000)
        }
    }

    private val tracks = mutableListOf<Track>()
    private val totalUs = p.totalUs
    private var wasPlaying = false

    init {
        val ducks = if (p.duck) p.voices.map { (it.startMs * 1000)..(it.endMs * 1000) } else emptyList()
        fun duckAt(t: Long): Float {
            var f = 1f
            for (r in ducks) {
                val d = when {
                    t in r -> 0L
                    t < r.first -> r.first - t
                    else -> t - r.last
                }
                if (d < 250_000) f = minOf(f, 0.25f + 0.75f * d / 250_000f)
            }
            return f
        }
        fun fadeAt(t: Long): Float {
            var g = 1f
            if (p.audioFadeIn && t < 1_500_000) g *= t / 1_500_000f
            if (p.audioFadeOut && t > totalUs - 1_500_000) g *= ((totalUs - t) / 1_500_000f).coerceIn(0f, 1f)
            return g
        }

        // Música: se repite hasta cubrir el vídeo.
        p.music?.let { m ->
            val items = mutableListOf<MediaItem>()
            val durs = mutableListOf<Long>()
            var at = 0L
            while (at < totalUs && m.durationUs > 0 && items.size < 200) {
                val len = minOf(m.durationUs, totalUs - at)
                if (len < 20_000) break
                items.add(
                    MediaItem.Builder().setUri(m.uri)
                        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(len / 1000).build())
                        .build(),
                )
                durs.add(len)
                at += len
            }
            if (items.isNotEmpty()) {
                val pl = ExoPlayer.Builder(ctx).build()
                pl.setMediaItems(items)
                pl.prepare()
                tracks.add(Track(pl, durs) { t -> m.volume * duckAt(t) * fadeAt(t) })
            }
        }

        // Voz en off: cada grabación con silencio antes.
        if (p.voices.isNotEmpty()) {
            val silence = VideoEngine.ensureSilence(ctx, totalUs)
            for (v in p.voices) {
                val startUs = v.startMs * 1000
                if (startUs >= totalUs - 50_000) continue
                val len = minOf(v.outUs, totalUs - startUs)
                if (len < 50_000) continue
                val items = mutableListOf<MediaItem>()
                val durs = mutableListOf<Long>()
                if (startUs >= 20_000) {
                    items.add(
                        MediaItem.Builder().setUri(Uri.fromFile(silence))
                            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(startUs / 1000).build())
                            .build(),
                    )
                    durs.add(startUs)
                }
                items.add(
                    MediaItem.Builder().setUri(Uri.fromFile(File(v.path)))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(v.trimStartUs / 1000)
                                .setEndPositionMs((v.trimStartUs + len) / 1000)
                                .build(),
                        ).build(),
                )
                durs.add(len)
                val pl = ExoPlayer.Builder(ctx).build()
                pl.setMediaItems(items)
                pl.prepare()
                val vol = v.volume
                tracks.add(Track(pl, durs) { t -> vol * fadeAt(t) })
            }
        }
    }

    val isEmpty: Boolean get() = tracks.isEmpty()

    /** Se llama a menudo con la posición de la imagen y si se está reproduciendo. */
    fun sync(positionMs: Long, playing: Boolean, muted: Boolean) {
        val t = positionMs * 1000
        for (tr in tracks) {
            val inside = t < tr.total
            tr.player.volume = if (muted) 0f else tr.volume(t).coerceIn(0f, 1f)
            if (playing && inside) {
                if (!wasPlaying || !tr.player.isPlaying && !tr.player.playWhenReady || abs(tr.positionUs() - t) > 180_000) {
                    tr.seekUs(t)
                }
                tr.player.playWhenReady = true
            } else {
                tr.player.playWhenReady = false
                if (!playing && abs(tr.positionUs() - t) > 50_000) tr.seekUs(t)
            }
        }
        wasPlaying = playing
    }

    fun release() {
        tracks.forEach { runCatching { it.player.release() } }
        tracks.clear()
    }
}
