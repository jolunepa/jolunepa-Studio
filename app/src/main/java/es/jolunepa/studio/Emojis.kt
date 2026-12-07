package es.jolunepa.studio

import android.content.Context
import org.json.JSONArray
import java.text.Normalizer

/** Emojis Fluent 3D incluidos en la app, con nombres en español. */
object Emojis {
    data class Emoji(val hex: String, val name: String, val keywords: String, val group: String)

    val groups = listOf(
        "recientes" to "Recientes",
        "aves" to "Aves",
        "animales" to "Animales",
        "naturaleza" to "Naturaleza",
        "caras" to "Caras",
        "personas" to "Personas",
        "comida" to "Comida",
        "viajes" to "Viajes",
        "actividades" to "Actividades",
        "objetos" to "Objetos",
        "simbolos" to "Símbolos",
        "banderas" to "Banderas",
    )

    @Volatile
    private var all: List<Emoji>? = null

    fun load(ctx: Context): List<Emoji> {
        all?.let { return it }
        val list = runCatching {
            val txt = ctx.assets.open("emoji/index.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(txt)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Emoji(o.getString("h"), o.optString("n"), o.optString("k"), o.optString("g"))
            }
        }.getOrDefault(emptyList())
        all = list
        return list
    }

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun search(ctx: Context, query: String): List<Emoji> {
        val q = normalize(query.trim())
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').filter { it.isNotBlank() }
        return load(ctx).filter { e ->
            val hay = normalize(e.name + " " + e.keywords)
            words.all { hay.contains(it) }
        }.sortedBy { if (normalize(it.name).startsWith(words.first())) 0 else 1 }
    }

    fun byGroup(ctx: Context, group: String): List<Emoji> {
        val list = load(ctx)
        if (group == "recientes") {
            val map = list.associateBy { it.hex }
            return Store.recentEmojis(ctx).mapNotNull { map[it] }
        }
        return list.filter { it.group == group }
    }
}
