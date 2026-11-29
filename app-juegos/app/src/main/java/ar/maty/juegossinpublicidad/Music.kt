package ar.maty.juegossinpublicidad

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Un tema: id del video de YouTube + título y artista para mostrar. */
data class Track(val id: String, val title: String, val artist: String) {
    fun toJson() = JSONObject().put("id", id).put("t", title).put("a", artist)
    companion object {
        fun from(o: JSONObject) = Track(o.getString("id"), o.optString("t"), o.optString("a"))
    }
}

/** Favoritos, listas propias y temas bloqueados, guardados en el celular. */
object Music {
    private fun p(c: Context) = c.getSharedPreferences("musica", Context.MODE_PRIVATE)

    private fun readList(c: Context, key: String): MutableList<Track> {
        val a = JSONArray(p(c).getString(key, "[]"))
        return MutableList(a.length()) { Track.from(a.getJSONObject(it)) }
    }
    private fun writeList(c: Context, key: String, l: List<Track>) =
        p(c).edit().putString(key, JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()).apply()

    // ---------- tema que está sonando ----------

    /** Saca el id del video de una dirección de YouTube o YouTube Music. */
    fun idFromUrl(url: String?): String? {
        if (url == null) return null
        return try {
            val u = Uri.parse(url)
            u.getQueryParameter("v") ?: if (u.host?.contains("youtu.be") == true) u.lastPathSegment else null
        } catch (_: Exception) { null }
    }

    fun current(): Track? {
        val id = Gecko.currentId ?: return null
        return Track(id, Gecko.title ?: "Tema", Gecko.artist ?: "")
    }

    // ---------- favoritos ----------

    fun favorites(c: Context) = readList(c, "favs")
    fun isFavorite(c: Context, id: String) = favorites(c).any { it.id == id }
    /** Devuelve true si quedó como favorito. */
    fun toggleFavorite(c: Context, t: Track): Boolean {
        val l = favorites(c)
        val was = l.removeAll { it.id == t.id }
        if (!was) l.add(0, t)
        writeList(c, "favs", l)
        AppLog.i(if (was) "Favorito quitado: ${t.title}" else "Favorito: ${t.title}")
        return !was
    }
    fun removeFavorite(c: Context, id: String) = writeList(c, "favs", favorites(c).filter { it.id != id })

    // ---------- no me gusta ----------

    fun blocked(c: Context) = readList(c, "bloq")
    fun isBlocked(c: Context, id: String?) = id != null && blocked(c).any { it.id == id }
    fun block(c: Context, t: Track) {
        val l = blocked(c)
        if (l.none { it.id == t.id }) { l.add(0, t); writeList(c, "bloq", l) }
        writeList(c, "favs", favorites(c).filter { it.id != t.id })
        AppLog.i("No me gusta: ${t.title}")
    }
    fun unblock(c: Context, id: String) = writeList(c, "bloq", blocked(c).filter { it.id != id })

    /** Marca el tema actual como "no me gusta" y pasa al siguiente. */
    fun dislikeCurrent(c: Context): Boolean {
        val t = current() ?: return false
        block(c, t)
        Gecko.media?.nextTrack()
        return true
    }

    // ---------- listas propias ----------

    fun listNames(c: Context): List<String> =
        JSONObject(p(c).getString("listas", "{}")).keys().asSequence().toList().sorted()

    fun list(c: Context, name: String): MutableList<Track> {
        val o = JSONObject(p(c).getString("listas", "{}"))
        val a = o.optJSONArray(name) ?: JSONArray()
        return MutableList(a.length()) { Track.from(a.getJSONObject(it)) }
    }

    private fun saveList(c: Context, name: String, l: List<Track>?) {
        val o = JSONObject(p(c).getString("listas", "{}"))
        if (l == null) o.remove(name) else o.put(name, JSONArray().apply { l.forEach { put(it.toJson()) } })
        p(c).edit().putString("listas", o.toString()).apply()
    }

    fun createList(c: Context, name: String) { if (name.isNotBlank() && name !in listNames(c)) saveList(c, name.trim(), emptyList()) }
    fun deleteList(c: Context, name: String) = saveList(c, name, null)
    fun addToList(c: Context, name: String, t: Track): Boolean {
        val l = list(c, name)
        if (l.any { it.id == t.id }) return false
        l.add(t); saveList(c, name, l); return true
    }
    fun removeFromList(c: Context, name: String, id: String) = saveList(c, name, list(c, name).filter { it.id != id })

    // ---------- reproducir ----------

    fun open(c: Context, url: String) {
        c.startActivity(Intent(c, YouTubeActivity::class.java).putExtra("url", url)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    const val MUSIC_HOME = "https://music.youtube.com/"

    fun playOne(c: Context, t: Track) = open(c, "https://music.youtube.com/watch?v=${t.id}")

    /** Radio infinita de temas parecidos (mix oficial de YouTube Music). */
    fun mix(c: Context, id: String) = open(c, "https://music.youtube.com/watch?v=$id&list=RDAMVM$id")

    /** Reproduce varios temas seguidos como una lista (máx. 50), salteando los bloqueados. */
    fun playAll(c: Context, tracks: List<Track>, shuffle: Boolean) {
        val ids = tracks.filter { !isBlocked(c, it.id) }.map { it.id }.let { if (shuffle) it.shuffled() else it }.take(50)
        if (ids.isEmpty()) return
        if (ids.size == 1) { open(c, "https://music.youtube.com/watch?v=${ids[0]}"); return }
        open(c, "https://www.youtube.com/watch_videos?video_ids=" + ids.joinToString(","))
    }
}
