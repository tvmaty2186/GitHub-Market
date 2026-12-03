package ar.maty.juegossinpublicidad

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import java.util.concurrent.Executors

/** Una sección con título (por ejemplo "Tendencias" o "Novedades") y sus videos/temas. */
class Seccion(val titulo: String, val temas: List<Track>)

/**
 * YouTube sin navegador: usa el motor de SmartTube para buscar, traer el inicio, la música
 * y las listas de temas parecidos. Todo se hace en segundo plano y la respuesta vuelve al hilo principal.
 */
object Yt {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(3)
    @Volatile private var listo = false

    fun init(c: Context) {
        if (listo) return
        GlobalPreferences.instance(c.applicationContext)
        listo = true
    }

    val servicio: ServiceManager get() = YouTubeServiceManager.instance()

    /** Corre [trabajo] en segundo plano y entrega el resultado (o [falla] si algo salió mal). */
    fun <T> fondo(c: Context, que: String, falla: T, trabajo: () -> T, entrega: (T) -> Unit) {
        init(c)
        pool.execute {
            val r = try { trabajo() } catch (e: Throwable) { AppLog.e("YouTube: $que falló", e); falla }
            main.post { entrega(r) }
        }
    }

    // ---------- conversión ----------

    fun track(m: MediaItem): Track? {
        val id = m.videoId ?: return null
        if (id.isBlank()) return null
        val autor = m.author?.takeIf { it.isNotBlank() }
            ?: m.secondTitle?.toString()?.split("•", "·")?.firstOrNull()?.trim().orEmpty()
        val dur = m.durationMs
        return Track(id, m.title ?: "", autor, if (dur > 0) fmt(dur) else if (m.isLive) "EN VIVO" else "")
    }

    private fun fmt(ms: Long): String {
        val t = ms / 1000
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
    }

    private fun temas(g: MediaGroup?): List<Track> =
        g?.mediaItems?.mapNotNull { if (it.isShorts || it.isUpcoming) null else track(it) }?.distinctBy { it.id } ?: emptyList()

    private fun secciones(gs: List<MediaGroup>?): List<Seccion> =
        gs.orEmpty().mapNotNull { g -> temas(g).takeIf { it.isNotEmpty() }?.let { Seccion(g.title ?: "", it) } }

    // ---------- búsquedas ----------

    /** Busca videos (YouTube) o temas (música). Saltea canales y listas: solo lo que se puede reproducir. */
    fun buscar(c: Context, q: String, musica: Boolean, cb: (List<Track>) -> Unit) {
        AppLog.i("Buscar ${if (musica) "música" else "videos"}: $q")
        fondo(c, "buscar", emptyList(), {
            val gs = servicio.contentService.getSearch(q, SearchOptions.TYPE_VIDEO)
            gs.orEmpty().flatMap { temas(it) }.distinctBy { it.id }
        }) { l -> AppLog.i("Búsqueda: ${l.size} resultados"); cb(l) }
    }

    /** Sugerencias mientras se escribe. */
    fun sugerencias(c: Context, q: String, cb: (List<String>) -> Unit) =
        fondo(c, "sugerencias", emptyList(), { servicio.contentService.getSearchTags(q).orEmpty() }, cb)

    /** Inicio de YouTube: lo recomendado y, si viene vacío, tendencias. */
    fun inicio(c: Context, cb: (List<Seccion>) -> Unit) = fondo(c, "inicio", emptyList(), {
        var s = secciones(servicio.contentService.home)
        if (s.isEmpty()) s = secciones(servicio.contentService.trendingObserve.blockingFirst())
        s
    }, cb)

    private var musicaCache: List<Seccion> = emptyList()
    private var musicaAt = 0L

    /** Inicio de música (lo que YouTube muestra en su sección Música). Se guarda media hora. */
    fun inicioMusica(c: Context, cb: (List<Seccion>) -> Unit) {
        if (musicaCache.isNotEmpty() && SystemClock.elapsedRealtime() - musicaAt < 30 * 60_000) { cb(musicaCache); return }
        fondo(c, "inicio de música", emptyList(), { secciones(servicio.contentService.musicObserve.blockingFirst()) }) { s ->
            if (s.isNotEmpty()) { musicaCache = s; musicaAt = SystemClock.elapsedRealtime() }
            AppLog.i("Inicio de música: ${s.size} secciones")
            cb(s)
        }
    }

    /** Todos los temas del inicio de música en una sola lista (para el auto). */
    fun temasInicioMusica(): List<Track> = musicaCache.flatMap { it.temas }.distinctBy { it.id }

    /** Videos sugeridos para ver después de [id]. */
    fun relacionados(c: Context, id: String, cb: (List<Track>) -> Unit) = fondo(c, "relacionados", emptyList(), {
        val md = servicio.mediaItemService.getMetadata(id)
        val l = md?.suggestions.orEmpty().flatMap { temas(it) }.filter { it.id != id }.distinctBy { it.id }
        val sig = md?.nextVideo?.let { track(it) }
        if (sig != null && sig.id != id) listOf(sig) + l.filter { it.id != sig.id } else l
    }, cb)

    /** Radio de temas parecidos a [id] (el "mix" de YouTube). Empieza por el mismo tema. */
    fun mix(c: Context, id: String, cb: (List<Track>) -> Unit) = fondo(c, "mix", emptyList(), {
        val lista = "RDAMVM$id"
        val md = servicio.mediaItemService.getMetadata(id, lista, 0, null)
        val grupos = md?.suggestions.orEmpty()
        // el grupo de la lista es el que tiene los temas de ese mix; si no aparece, el primero
        val g = grupos.firstOrNull { gr -> gr.mediaItems.orEmpty().count { it.playlistId == lista } >= 2 } ?: grupos.firstOrNull()
        val l = temas(g).toMutableList()
        val propio = md?.let { Track(id, it.title ?: "", it.author ?: "") }
        if (l.none { it.id == id } && propio != null) l.add(0, propio)
        l.distinctBy { it.id }
    }, cb)
}
