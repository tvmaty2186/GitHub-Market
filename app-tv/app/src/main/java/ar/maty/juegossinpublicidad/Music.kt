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
    /** En la tele la música también suena por YouTube común (más liviano): se recuerda si lo que suena es "música". */
    @Volatile var tvMusic = false
    fun isMusic() = if (Tv.on) tvMusic else Gecko.currentUrl?.contains("music.youtube") == true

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
        Gecko.media?.nextTrack()
        return true
    }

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
        val opts = (names.map { "$it  ·  ${list(a, it).size}" } + "+  Crear lista nueva").toTypedArray()
        android.app.AlertDialog.Builder(a).setTitle("Agregar \"${t.title}\" a…").setItems(opts) { _, w ->
            if (w == names.size) {
                val et = android.widget.EditText(a).apply { hint = "Nombre de la lista"; setPadding(50, 40, 50, 40) }
                android.app.AlertDialog.Builder(a).setTitle("Nueva lista").setView(et)
                    .setPositiveButton("Crear y agregar") { _, _ ->
                        val n = et.text.toString().trim()
                        if (n.isNotEmpty()) { createList(a, n); addToList(a, n, t); toast(a, "Agregado a $n"); done() }
                    }.setNegativeButton("Cancelar", null).show()
            } else {
                toast(a, if (addToList(a, names[w], t)) "Agregado a ${names[w]}" else "Ya estaba en ${names[w]}"); done()
            }
        }.show()
    }

    private fun toast(a: android.app.Activity, s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show()

    /** Menú de los 3 puntitos para un tema. */
    fun menu(a: android.app.Activity, t: Track, extra: List<Pair<String, () -> Unit>> = emptyList(), done: () -> Unit = {}) {
        val fav = isFavorite(a, t.id)
        val items = mutableListOf<Pair<String, () -> Unit>>(
            "Reproducir ahora" to { playOne(a, t) },
            (if (fav) "Quitar de Me gusta" else "Me gusta") to { toggleFavorite(a, t); done() },
            "Agregar a una lista…" to { pickList(a, t, done) },
            "Mix de temas parecidos" to { mix(a, t.id) },
            "Compartir tema" to {
                a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "${t.title} — ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}"), "Compartir tema"))
            },
            "No me gusta (no volver a escuchar)" to {
                if (Gecko.currentId == t.id) dislikeCurrent(a) else block(a, t); toast(a, "Bloqueado"); done()
            },
        )
        items.addAll(extra)
        android.app.AlertDialog.Builder(a).setTitle(t.title).setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    // ---------- reproducir ----------

    fun open(c: Context, url: String) {
        if (Tv.on && url.contains("music.youtube")) {
            // En la tele la música suena de fondo y se ve la pantalla "Sonando ahora".
            Engine.load(c, url)
            c.startActivity(Intent(c, TvPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
        }
        c.startActivity(Intent(c, YouTubeActivity::class.java).putExtra("url", url)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    const val MUSIC_HOME = "https://music.youtube.com/"

    fun oneUrl(id: String) = if (Tv.on) "https://m.youtube.com/watch?v=$id" else "https://music.youtube.com/watch?v=$id"
    fun mixUrl(id: String) = if (Tv.on) "https://m.youtube.com/watch?v=$id&list=RD$id" else "https://music.youtube.com/watch?v=$id&list=RDAMVM$id"

    /** Varios temas seguidos como lista (máx. 50), salteando bloqueados; opcionalmente arrancando por uno. */
    fun allUrl(c: Context, tracks: List<Track>, shuffle: Boolean, startId: String? = null): String {
        Engine.lastTracks = tracks
        var ids = tracks.filter { !isBlocked(c, it.id) }.map { it.id }
        if (shuffle) ids = ids.shuffled()
        if (startId != null && startId in ids) ids = listOf(startId) + (ids - startId)
        if (ids.isEmpty()) return MUSIC_HOME
        if (ids.size == 1) return oneUrl(ids[0])
        // Se toca en YouTube Music (no en YouTube): la app va poniendo los temas de la lista uno por uno.
        val byId = tracks.associateBy { it.id }
        return Engine.startQueue(ids.mapNotNull { byId[it] })
    }

    fun playOne(c: Context, t: Track) = open(c, oneUrl(t.id))

    /** Radio infinita de temas parecidos (mix oficial de YouTube Music). */
    fun mix(c: Context, id: String) = open(c, mixUrl(id))

    fun playAll(c: Context, tracks: List<Track>, shuffle: Boolean) {
        if (tracks.none { !isBlocked(c, it.id) }) return
        open(c, allUrl(c, tracks, shuffle))
    }
}
