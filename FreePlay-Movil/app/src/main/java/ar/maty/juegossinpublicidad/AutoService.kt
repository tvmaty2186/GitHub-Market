package ar.maty.juegossinpublicidad

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat as MediaDescription
import android.support.v4.media.session.MediaSessionCompat
import androidx.media.MediaBrowserServiceCompat
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Qué se ve en la pantalla del auto: Me gusta, Mis listas (con sus temas) y la búsqueda. */
object AutoCatalog {
    private fun art(c: Context, id: String) = Uri.parse("content://${c.packageName}.art/$id")

    private fun folder(id: String, title: String, sub: String) = MediaItem(
        MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).build(), MediaItem.FLAG_BROWSABLE)

    private fun action(id: String, title: String) = MediaItem(
        MediaDescription.Builder().setMediaId(id).setTitle(title).build(), MediaItem.FLAG_PLAYABLE)

    fun track(c: Context, mediaId: String, t: Track) = MediaItem(
        MediaDescription.Builder().setMediaId(mediaId).setTitle(t.title).setSubtitle(t.artist)
            .setIconUri(art(c, t.id)).build(), MediaItem.FLAG_PLAYABLE)

    fun children(c: Context, parent: String): MutableList<MediaItem> {
        val out = mutableListOf<MediaItem>()
        when {
            parent == "root" -> {
                val f = Music.favorites(c).size; val l = Music.listNames(c).size
                out += folder("ytm_home", "Inicio de música", "Selección rápida")
                if (Music.history(c, "hm").isNotEmpty()) out += folder("recent", "Escuchado hace poco", "Tus últimos temas")
                out += folder("favs", "Me gusta", "$f ${if (f == 1) "tema" else "temas"}")
                out += folder("lists", "Mis listas", "$l ${if (l == 1) "lista" else "listas"}")
            }
            parent == "ytm_home" -> {
                val h = Yt.temasInicioMusica()
                if (h.isNotEmpty()) { out += action("home_all", "▶  Reproducir todo"); h.forEach { out += track(c, "h|${it.id}", it) } }
            }
            parent == "recent" -> Music.history(c, "hm").forEach { out += track(c, "s|${it.id}", it) }
            parent == "favs" -> {
                val favs = Music.favorites(c)
                if (favs.isNotEmpty()) { out += action("favs_all", "▶  Reproducir todo"); out += action("favs_shuf", "Aleatorio") }
                favs.take(200).forEach { out += track(c, "fav|${it.id}", it) }
            }
            parent == "lists" -> Music.listNames(c).forEach { n ->
                val s = Music.list(c, n).size
                out += folder("list|$n", n, "$s ${if (s == 1) "tema" else "temas"}")
            }
            parent.startsWith("list|") -> {
                val n = parent.removePrefix("list|")
                val l = Music.list(c, n)
                if (l.isNotEmpty()) { out += action("lall|$n", "▶  Reproducir todo"); out += action("lshuf|$n", "Aleatorio") }
                l.forEach { out += track(c, "lt|$n|${it.id}", it) }
            }
        }
        return out
    }

    /** Reproducir lo elegido en el auto (sin abrir pantallas en el celular). */
    fun play(c: Context, mediaId: String) {
        AppLog.i("Auto: reproducir $mediaId")
        val favs by lazy { Music.favorites(c) }
        val home by lazy { Yt.temasInicioMusica() }
        when {
            mediaId == "home_all" -> Engine.playTracks(c, home)
            mediaId.startsWith("h|") -> Engine.playTracks(c, home, startId = mediaId.substringAfter("|"))
            mediaId == "favs_all" -> Engine.playTracks(c, favs)
            mediaId == "favs_shuf" -> Engine.playTracks(c, favs, shuffle = true)
            mediaId.startsWith("fav|") -> Engine.playTracks(c, favs, startId = mediaId.substringAfter("|"))
            mediaId.startsWith("lall|") -> Engine.playTracks(c, Music.list(c, mediaId.substringAfter("|")))
            mediaId.startsWith("lshuf|") -> Engine.playTracks(c, Music.list(c, mediaId.substringAfter("|")), shuffle = true)
            mediaId.startsWith("lt|") -> {
                val p = mediaId.split("|")
                Engine.playTracks(c, Music.list(c, p[1]), startId = p.getOrNull(2))
            }
            // escuchado hace poco o resultado de búsqueda: suena el tema y sigue con la radio de temas parecidos
            mediaId.startsWith("s|") -> {
                val id = mediaId.substringAfter("|")
                val t = (Music.history(c, "hm") + buscados).firstOrNull { it.id == id } ?: Track(id, "", "")
                Engine.playMix(c, t)
            }
        }
    }

    /** Últimos resultados de búsqueda del auto (para saber título y artista al elegir uno). */
    var buscados: List<Track> = emptyList()
}

class AutoService : MediaBrowserServiceCompat() {
    private val allowed = setOf(
        "com.google.android.projection.gearhead", "com.google.android.carassistant",
        "com.google.android.googlequicksearchbox", "com.android.systemui", "com.google.android.autosimulator",
    )

    override fun onCreate() {
        super.onCreate()
        sessionToken = MediaSessionCompat.Token.fromToken(MediaHub.session(this).sessionToken)
        MediaHub.publish(this)
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        if (clientPackageName != packageName && clientPackageName !in allowed) return null
        AppLog.i("Auto conectado: $clientPackageName")
        Yt.init(this)
        Yt.inicioMusica(this) { notifyChildrenChanged("ytm_home") }   // va leyendo el Inicio de música
        return BrowserRoot("root", Bundle().apply {
            putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        })
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        // La portada de YouTube Music tarda unos segundos en leerse: se espera y después se muestra.
        if (parentId == "ytm_home" && Yt.temasInicioMusica().isEmpty()) {
            result.detach()
            Yt.inicioMusica(this) { result.sendResult(AutoCatalog.children(this, parentId)) }
            return
        }
        result.sendResult(AutoCatalog.children(this, parentId))
    }

    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaItem>>) {
        if (query.isBlank()) { result.sendResult(mutableListOf()); return }
        result.detach()
        Yt.buscar(this, query, true) { list ->
            AutoCatalog.buscados = list
            result.sendResult(list.map { AutoCatalog.track(this, "s|${it.id}", it) }.toMutableList())
        }
    }
}

/** Sirve las carátulas de los temas al auto (Android Auto solo acepta imágenes locales). */
class ArtProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val id = uri.lastPathSegment ?: return null
        if (!Regex("^[A-Za-z0-9_-]{6,20}$").matches(id)) return null
        val f = File(context!!.cacheDir, "art_$id.jpg")
        if (!f.exists() || f.length() == 0L) {
            try {
                val c = URL("https://i.ytimg.com/vi/$id/hqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                c.disconnect()
            } catch (_: Exception) { return null }
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
