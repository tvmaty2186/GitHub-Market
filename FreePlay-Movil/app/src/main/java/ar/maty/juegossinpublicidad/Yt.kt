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

/** Datos del video que se está viendo: canal, capítulos, comentarios, vistas. */
class Detalle(
    val canalId: String?, val canal: String, val comentarios: String?,
    val capitulos: List<Pair<String, Long>>, val vistas: String, val fecha: String, val descripcion: String,
)

/** Un comentario (y la clave para ver sus respuestas). */
class Comentario(val autor: String, val texto: String, val likes: String, val fecha: String, val respuestas: String?, val nResp: String)

/**
 * YouTube sin navegador: usa el motor de SmartTube para buscar, traer el inicio, la música
 * y las listas de temas parecidos. Todo se hace en segundo plano y la respuesta vuelve al hilo principal.
 */
object Yt {
    private val main = Handler(Looper.getMainLooper())
    // Sin límite fijo: antes eran 3 y una búsqueda podía quedar esperando atrás de cargas lentas (inicio, música, canal).
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var listo = false

    fun init(c: Context) {
        if (listo) return
        GlobalPreferences.instance(c.applicationContext)
        Ajustes.init(c)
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

    private fun temas(g: MediaGroup?, conShorts: Boolean = Ajustes.shorts): List<Track> =
        g?.mediaItems?.mapNotNull { if ((it.isShorts && !conShorts) || it.isUpcoming) null else track(it) }?.distinctBy { it.id } ?: emptyList()

    /** DeArrow: cambia los títulos clickbait por los que escribió la comunidad (si está prendido). */
    private fun sinClickbait(l: List<Track>): List<Track> {
        if (!Ajustes.dearrow || l.isEmpty()) return l
        return try {
            val datos = servicio.mediaItemService.getDeArrowDataObserve(l.map { it.id })
                .timeout(8, java.util.concurrent.TimeUnit.SECONDS).toList().blockingGet()
            val titulos = datos.mapNotNull { d -> d?.title?.takeIf { it.isNotBlank() }?.let { d.videoId to it } }.toMap()
            l.map { t -> titulos[t.id]?.let { t.copy(title = it) } ?: t }
        } catch (e: Throwable) { l }
    }

    private fun seccionesSinClickbait(s: List<Seccion>) = if (!Ajustes.dearrow) s else s.map { Seccion(it.titulo, sinClickbait(it.temas)) }

    private fun secciones(gs: List<MediaGroup>?): List<Seccion> =
        gs.orEmpty().mapNotNull { g -> temas(g).takeIf { it.isNotEmpty() }?.let { Seccion(g.title ?: "", it) } }

    // ---------- búsquedas ----------

    /** Busca videos (YouTube) o temas (música). Saltea canales y listas: solo lo que se puede reproducir. */
    fun buscar(c: Context, q: String, musica: Boolean, cb: (List<Track>) -> Unit) {
        AppLog.i("Buscar ${if (musica) "música" else "videos"}: $q")
        fondo(c, "buscar", emptyList(), {
            var l = servicio.contentService.getSearch(q, SearchOptions.TYPE_VIDEO).orEmpty().flatMap { temas(it) }.distinctBy { it.id }
            // Si con el filtro de "solo videos" no vino nada, se busca sin filtro.
            if (l.isEmpty()) {
                AppLog.i("Búsqueda sin resultados con filtro, probando sin filtro")
                l = servicio.contentService.getSearch(q).orEmpty().flatMap { temas(it) }.distinctBy { it.id }
            }
            if (musica) l else sinClickbait(l)
        }) { l -> AppLog.i("Búsqueda: ${l.size} resultados"); cb(l) }
    }

    /** Sugerencias mientras se escribe. */
    fun sugerencias(c: Context, q: String, cb: (List<String>) -> Unit) =
        fondo(c, "sugerencias", emptyList(), { servicio.contentService.getSearchTags(q).orEmpty() }, cb)

    /** Junta todo lo que manda una sección (puede llegar en partes). Si falla o no manda nada, lista vacía. */
    private fun juntar(que: String, segundos: Long = 15, bastan: Int = 80, o: () -> io.reactivex.Observable<List<MediaGroup>>?): List<Seccion> {
        // Lo que va llegando se guarda: si tarda demasiado (canales grandes llegan en muchas partes)
        // se usa lo que ya llegó, en vez de tirar todo como antes.
        val llegado = java.util.Collections.synchronizedList(ArrayList<List<MediaGroup>>())
        val listo = java.util.concurrent.CountDownLatch(1)
        var cantidad = 0
        val sub = try {
            o()?.subscribe(
                { gs -> llegado.add(gs); cantidad += gs.sumOf { it.mediaItems?.size ?: 0 }; if (cantidad >= bastan) listo.countDown() },
                { e -> AppLog.i("YouTube: $que: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()); listo.countDown() },
                { listo.countDown() })
        } catch (e: Throwable) { AppLog.e("YouTube: $que", e); null } ?: return emptyList()
        val completo = listo.await(segundos, java.util.concurrent.TimeUnit.SECONDS)
        sub.dispose()
        val r = synchronized(llegado) { llegado.toList() }.flatMap { secciones(it) }
        AppLog.i("YouTube: $que: ${r.size} secciones${if (completo) "" else " (tardó, se usa lo que llegó)"}")
        return r
    }

    /** Secciones armadas con búsquedas: funcionan siempre, aunque no haya cuenta de Google. */
    private fun porBusqueda(temas: List<Pair<String, String>>): List<Seccion> = temas.mapNotNull { (titulo, q) ->
        try {
            servicio.contentService.getSearch(q, SearchOptions.TYPE_VIDEO).orEmpty()
                .flatMap { temas(it) }.distinctBy { it.id }.take(12).takeIf { it.isNotEmpty() }?.let { Seccion(titulo, it) }
        } catch (e: Throwable) { null }
    }

    /** "Porque viste/escuchaste …": parecidos a lo último del historial. */
    private fun porHistorial(c: Context, clave: String, verbo: String): Seccion? {
        val ult = Music.history(c, clave).firstOrNull() ?: return null
        return try {
            val md = servicio.mediaItemService.getMetadata(ult.id)
            val l = md?.suggestions.orEmpty().flatMap { temas(it) }.filter { it.id != ult.id }.distinctBy { it.id }.take(12)
            if (l.isEmpty()) null else Seccion("Porque $verbo ${ult.title}", l)
        } catch (e: Throwable) { null }
    }

    /**
     * Inicio de YouTube. Sin cuenta de Google, YouTube no manda "Inicio" ni "Tendencias":
     * entonces se arma con lo parecido a lo último que se vio y con búsquedas populares.
     */
    fun inicio(c: Context, cb: (List<Seccion>) -> Unit) = fondo(c, "inicio", emptyList(), {
        val s = ArrayList<Seccion>()
        porHistorial(c, "hv", "viste")?.let { s += it }
        var yt = juntar("inicio") { servicio.contentService.homeObserve }
        if (yt.isEmpty()) yt = juntar("tendencias") { servicio.contentService.trendingObserve }
        if (yt.isEmpty()) yt = juntar("juegos") { servicio.contentService.gamingObserve } +
                               juntar("noticias") { servicio.contentService.newsObserve }
        s += yt
        if (yt.isEmpty()) s += porBusqueda(listOf(
            "Populares" to "videos populares hoy",
            "Para reírse" to "videos graciosos",
            "Juegos" to "gameplay español",
            "Fútbol" to "resumen fútbol",
            "Recetas" to "recetas fáciles",
        ))
        AppLog.i("Inicio de YouTube: ${s.size} secciones")
        seccionesSinClickbait(s.distinctBy { it.titulo })
    }, cb)

    private var musicaCache: List<Seccion> = emptyList()
    private var musicaAt = 0L

    /** Inicio de música. Si YouTube no lo manda (sin cuenta), se arma con búsquedas. Se guarda media hora. */
    fun inicioMusica(c: Context, cb: (List<Seccion>) -> Unit) {
        if (musicaCache.isNotEmpty() && SystemClock.elapsedRealtime() - musicaAt < 30 * 60_000) { cb(musicaCache); return }
        fondo(c, "inicio de música", emptyList(), {
            val s = ArrayList<Seccion>()
            porHistorial(c, "hm", "escuchaste")?.let { s += it }
            val yt = juntar("música") { servicio.contentService.musicObserve }
            s += yt
            if (yt.isEmpty()) s += porBusqueda(listOf(
                "Éxitos del momento" to "éxitos música 2026",
                "Cumbia" to "cumbia enganchados",
                "Rock nacional" to "rock nacional argentino",
                "Reggaetón" to "reggaeton éxitos",
                "Para relajarse" to "música relajante",
            ))
            s.distinctBy { it.titulo }
        }) { s ->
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

    // ---------- el video que se está viendo ----------

    /** Sugeridos para después + datos del video (canal, capítulos, comentarios). */
    fun verVideo(c: Context, id: String, cb: (List<Track>, Detalle?) -> Unit) =
        fondo<Pair<List<Track>, Detalle?>>(c, "datos del video", emptyList<Track>() to null, {
            val md = servicio.mediaItemService.getMetadata(id)
            val l = md?.suggestions.orEmpty().flatMap { temas(it) }.filter { it.id != id }.distinctBy { it.id }
            val sig = md?.nextVideo?.let { track(it) }
            val sug = if (sig != null && sig.id != id) listOf(sig) + l.filter { it.id != sig.id } else l
            val d = md?.let { m ->
                Detalle(
                    m.channelId, m.author.orEmpty(), m.commentsKey,
                    m.chapters.orEmpty().map { (it.title ?: "") to it.startTimeMs },
                    m.viewCount.orEmpty(), m.publishedDate.orEmpty(), m.description.orEmpty(),
                )
            }
            sinClickbait(sug) to d
        }) { (l, d) -> cb(l, d) }

    /** Partes a saltear del video (publicidad del youtuber, intro, "suscribite"...), en milisegundos. */
    fun sponsor(c: Context, id: String, cb: (List<LongArray>) -> Unit) = fondo(c, "SponsorBlock", emptyList(), {
        val cats = setOf("sponsor", "selfpromo", "interaction", "intro", "outro", "preview")
        servicio.mediaItemService.getSponsorSegments(id, cats).orEmpty()
            .filter { it.action == null || it.action == "skip" }
            .map { longArrayOf(it.startMs, it.endMs) }.filter { it[1] > it[0] }
    }, cb)

    /** Videos de un canal. */
    fun canal(c: Context, canalId: String, nombre: String? = null, cb: (List<Track>) -> Unit) = fondo(c, "canal", emptyList(), {
        var l = juntar("canal", segundos = 12, bastan = 60) { servicio.contentService.getChannelObserve(canalId) }
            .flatMap { it.temas }.distinctBy { it.id }
        // Si el canal no mandó nada a tiempo, se buscan sus videos por el nombre.
        if (l.isEmpty()) {
            AppLog.i("Canal vacío, se intenta por búsqueda: ${nombre ?: canalId}")
            l = servicio.contentService.getSearch(nombre ?: canalId).orEmpty().flatMap { temas(it) }.distinctBy { it.id }
        }
        sinClickbait(l)
    }, cb)

    /** Comentarios (la primera vez con la clave del video; después con la de "ver más" o la de respuestas). */
    fun comentarios(c: Context, clave: String, cb: (List<Comentario>, String?) -> Unit) =
        fondo<Pair<List<Comentario>, String?>>(c, "comentarios", emptyList<Comentario>() to null, {
            val g = servicio.commentsService.getCommentsObserve(clave).timeout(20, java.util.concurrent.TimeUnit.SECONDS).blockingFirst()
            g.comments.orEmpty().filter { !it.isEmpty }.map {
                Comentario(it.authorName.orEmpty(), it.message.orEmpty(), it.likeCount.orEmpty(), it.publishedDate.orEmpty(),
                    it.nestedCommentsKey, it.replyCount.orEmpty())
            } to g.nextCommentsKey
        }) { (l, k) -> cb(l, k) }

    // ---------- cuenta de Google ----------

    fun conSesion(): Boolean = try { servicio.signInService.isSigned } catch (e: Throwable) { false }

    fun cuenta(): String? = try {
        servicio.signInService.selectedAccount?.let { a -> a.name?.takeIf { it.isNotBlank() } ?: a.email }
    } catch (e: Throwable) { null }

    /**
     * Pide un código para youtube.com/activate. [codigo] llega enseguida; [listo] cuando la persona terminó.
     * La espera sigue aunque se cierre la pantalla (Android la cierra a veces mientras se está en el navegador):
     * si no, Google aceptaba el código pero la app nunca se enteraba.
     */
    private var esperaSesion: io.reactivex.disposables.Disposable? = null

    fun iniciarSesion(c: Context, codigo: (String) -> Unit, listo: () -> Unit, error: (String) -> Unit) {
        init(c)
        val app = c.applicationContext
        esperaSesion?.dispose()
        esperaSesion = servicio.signInService.signInObserve().subscribe(
            { AppLog.i("Código para iniciar sesión pedido"); try { codigo(it) } catch (e: Throwable) {} },
            { e -> AppLog.e("Iniciar sesión", e); try { error(e.message ?: "error") } catch (x: Throwable) {} },
            {
                AppLog.i("Sesión iniciada")
                esperaSesion = null; musicaCache = emptyList()
                android.widget.Toast.makeText(app, "FreePlay: sesión iniciada${cuenta()?.let { " como $it" } ?: ""}", android.widget.Toast.LENGTH_LONG).show()
                try { listo() } catch (e: Throwable) {}
            },
        )
    }

    fun cancelarSesion() { esperaSesion?.dispose(); esperaSesion = null }

    fun cerrarSesion(c: Context, listo: () -> Unit) = fondo(c, "cerrar sesión", Unit, {
        val s = servicio.signInService
        s.selectedAccount?.let { s.removeAccount(it) }
        musicaCache = emptyList()
    }) { AppLog.i("Sesión cerrada"); listo() }

    /** Últimos videos de los canales a los que está suscripto (con sesión). */
    fun suscripciones(c: Context, cb: (List<Track>) -> Unit) = fondo(c, "suscripciones", emptyList(), {
        sinClickbait(temas(servicio.contentService.subscriptions))
    }, cb)

    /** Listas de YouTube de la cuenta (con sesión): nombre y la lista para abrirla. */
    fun misListas(c: Context, cb: (List<Pair<String, MediaItem>>) -> Unit) = fondo(c, "mis listas", emptyList(), {
        servicio.contentService.playlistsObserve.timeout(20, java.util.concurrent.TimeUnit.SECONDS).blockingFirst()
            .mediaItems.orEmpty().map { (it.title ?: "Lista") to it }
    }, cb)

    /** Videos de una lista de YouTube. */
    fun abrirLista(c: Context, item: MediaItem, cb: (List<Track>) -> Unit) = fondo(c, "abrir lista", emptyList(), {
        sinClickbait(temas(servicio.contentService.getGroup(item)))
    }, cb)

    /** Historial de YouTube de la cuenta (con sesión). */
    fun historial(c: Context, cb: (List<Track>) -> Unit) = fondo(c, "historial", emptyList(), {
        temas(servicio.contentService.history)
    }, cb)

    /** Shorts (videos cortos). Si YouTube no los manda sin cuenta, se buscan. */
    fun shorts(c: Context, cb: (List<Track>) -> Unit) = fondo(c, "shorts", emptyList(), {
        var l = try {
            temas(servicio.contentService.shortsObserve.timeout(20, java.util.concurrent.TimeUnit.SECONDS).blockingFirst(), conShorts = true)
        } catch (e: Throwable) { emptyList() }
        if (l.isEmpty()) l = servicio.contentService.getSearch("#shorts", SearchOptions.TYPE_VIDEO).orEmpty()
            .flatMap { temas(it, conShorts = true) }.distinctBy { it.id }
        sinClickbait(l)
    }, cb)
}
