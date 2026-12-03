package ar.maty.juegossinpublicidad

import android.content.Context
import android.graphics.Color
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Un tema o video: id de YouTube + título y artista (o canal) para mostrar. La duración no se guarda. */
data class Track(val id: String, val title: String, val artist: String, val dur: String = "") {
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
        val id = Engine.currentId ?: return null
        return Track(id, Engine.title ?: "Tema", Engine.artist ?: "")
    }

    // ---------- favoritos ----------

    /** Lo último que se vio ("hv") o escuchó ("hm") en la tele. */
    fun history(c: Context, key: String) = readList(c, key)
    fun addHistory(c: Context, key: String, t: Track) =
        writeList(c, key, (listOf(t) + readList(c, key).filter { it.id != t.id }).take(20))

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

    // ---------- videos (YouTube): solo se pueden bloquear; nada de Me gusta ni listas ----------

    /** true si lo que suena es de YouTube Music; false si es un video de YouTube. */
    fun isMusic() = Engine.music

    fun blockedVideos(c: Context) = readList(c, "bloqv")
    fun isBlockedVideo(c: Context, id: String?) = id != null && blockedVideos(c).any { it.id == id }
    fun unblockVideo(c: Context, id: String) = writeList(c, "bloqv", blockedVideos(c).filter { it.id != id })
    fun blockVideo(c: Context, t: Track) {
        val l = blockedVideos(c)
        if (l.none { it.id == t.id }) { l.add(0, t); writeList(c, "bloqv", l) }
        AppLog.i("Video bloqueado: ${t.title}")
    }
    /** Bloquea el video que se está viendo y pasa al siguiente. */
    fun blockCurrentVideo(c: Context): Boolean {
        val t = current() ?: return false
        blockVideo(c, t)
        Engine.saltear()
        return true
    }

    /** Marca el tema actual como "no me gusta" y pasa al siguiente. */
    fun dislikeCurrent(c: Context): Boolean {
        val t = current() ?: return false
        block(c, t)
        Engine.saltear()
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
    fun renameList(c: Context, old: String, new: String) {
        val n = new.trim()
        if (n.isEmpty() || n == old || n in listNames(c)) return
        val l = list(c, old); saveList(c, old, null); saveList(c, n, l)
    }
    fun addToList(c: Context, name: String, t: Track): Boolean {
        val l = list(c, name)
        if (l.any { it.id == t.id }) return false
        l.add(t); saveList(c, name, l); return true
    }
    fun removeFromList(c: Context, name: String, id: String) = saveList(c, name, list(c, name).filter { it.id != id })

    // ---------- menú ⋮ ----------

    /** Elegir una lista (o crear una nueva) para agregar el tema. */
    fun pickList(a: android.app.Activity, t: Track, done: () -> Unit = {}) {
        val names = listNames(a)
        val h = Hoja(a, "Agregar a una lista", t.title, acento = Hoja.ROJO)
        names.forEach { n ->
            h.item(R.drawable.ic_library, n, sub = "${list(a, n).size} temas") {
                toast(a, if (addToList(a, n, t)) "Agregado a $n" else "Ya estaba en $n"); done()
            }
        }
        h.item(R.drawable.ic_playlist_add, "Crear lista nueva", color = Hoja.ROJO) {
            Hoja.preguntar(a, "Nueva lista", "Ej: Para el auto", boton = "Crear y agregar", acento = Hoja.ROJO) { n ->
                createList(a, n); addToList(a, n, t); toast(a, "Agregado a $n"); done()
            }
        }
        h.show()
    }

    private fun toast(a: Context, s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show()

    /** Menú de los 3 puntitos para un tema. */
    fun menu(a: android.app.Activity, t: Track, extra: List<Pair<String, () -> Unit>> = emptyList(), done: () -> Unit = {}) {
        val fav = isFavorite(a, t.id)
        val h = Hoja(a, t.title, t.artist.ifBlank { null }, acento = Hoja.ROJO)
        h.item(R.drawable.ic_play_white, if (Tele.conectada) "Escuchar en la tele" else "Reproducir ahora") { playOne(a, t) }
        h.item(R.drawable.ic_mix, "Mix de temas parecidos") { mix(a, t) }
        h.item(if (fav) R.drawable.ic_like else R.drawable.ic_like_outline, if (fav) "Quitar de Me gusta" else "Me gusta") { toggleFavorite(a, t); done() }
        h.item(R.drawable.ic_playlist_add, "Agregar a una lista") { pickList(a, t, done) }
        if (!Tele.conectada) h.item(R.drawable.ic_tele, "Escuchar en la tele") { TeleUi.de(a)?.abrir(t) }
        h.item(R.drawable.ic_share, "Compartir") {
            a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${t.title} — ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}"), "Compartir tema"))
        }
        extra.forEach { (txt, f) -> h.item(R.drawable.ic_library, txt) { f() } }
        h.item(R.drawable.ic_dislike, "No me gusta (no volver a escuchar)", color = Color.parseColor("#FF8A8A")) {
            if (Engine.currentId == t.id) dislikeCurrent(a) else block(a, t); toast(a, "Bloqueado"); done()
        }
        h.show()
    }

    // ---------- reproducir ----------

    /** Un tema y después la radio de temas parecidos. */
    fun playOne(c: Context, t: Track) {
        if (Tele.conectada) { Tele.ver(t); toast(c, "En la tele: ${t.title}"); return }
        Engine.playMix(c, t)
    }

    /** Radio infinita de temas parecidos (mix de YouTube). */
    fun mix(c: Context, t: Track) = Engine.playMix(c, t)

    fun playAll(c: Context, tracks: List<Track>, shuffle: Boolean, startId: String? = null) {
        if (tracks.none { !isBlocked(c, it.id) }) return
        if (Tele.conectada) {
            val l = tracks.filter { !isBlocked(c, it.id) }.let { if (shuffle) it.shuffled() else it }
            Tele.ver(l[0], 0, l.drop(1)); toast(c, "En la tele: ${l[0].title}"); return
        }
        Engine.playTracks(c, tracks, shuffle, startId)
    }
}
