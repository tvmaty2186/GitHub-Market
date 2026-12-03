package ar.maty.juegossinpublicidad

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import android.media.session.PlaybackState as St

/**
 * Motor de YouTube que funciona con o sin pantalla (para el auto): crea la sesión del navegador,
 * escucha qué suena y permite buscar temas en una sesión aparte.
 */
object Engine {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var canGoBack = false
    var onFullScreen: ((Boolean) -> Unit)? = null
    /** Última lista reproducida (para "aleatorio"). */
    var lastTracks: List<Track>? = null

    private var ctxApp: Context? = null
    @Volatile private var activations = 0
    fun session(c: Context): GeckoSession {
        ctxApp = c.applicationContext
        Gecko.session?.let { return it }
        val app = c.applicationContext
        val s = GeckoSession()
        s.open(Gecko.runtime(app))
        Gecko.session = s
        s.permissionDelegate = autoplay
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                AppLog.i("Página cargada: ${if (success) "bien" else "con error"} ${Gecko.currentUrl?.take(80)}")
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { Engine.canGoBack = canGoBack }
            override fun onLocationChange(session: GeckoSession, url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                Gecko.currentUrl = url
                AppLog.i("Dirección: ${url?.take(120)}")
                Music.idFromUrl(url)?.let { onTrack(app, it) }
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { onFullScreen?.invoke(fullScreen) }
        }
        s.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                activations++
                Gecko.media = mediaSession; Gecko.resume = null
                // después de "siguiente/anterior" el video nuevo arranca solo
                if (SystemClock.elapsedRealtime() - skipAt < 15000) { AppLog.i("Video nuevo: play"); mediaSession.play() }
            }
            // La página cambió (por ejemplo de un video a YouTube Music sin elegir nada): lo que sonaba ya no existe.
            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                if (mediaSession != Gecko.media) return
                val act = activations
                Gecko.positionMs = Gecko.currentMs(); Gecko.positionAt = SystemClock.elapsedRealtime()
                Gecko.playing = false
                // No se borra enseguida: si en un rato aparece el video/tema nuevo, el reproductor sigue en pantalla.
                main.postDelayed({
                    // ya llegó lo siguiente (Gecko a veces reusa la misma sesión: por eso se mira si se volvió a activar o si suena)
                    if (Gecko.media !== mediaSession || Gecko.title == null || activations != act || Gecko.playing) return@postDelayed
                    Gecko.media = null
                    saveResume()
                    AppLog.i("Se cortó lo que sonaba al cambiar de página; queda para continuar: ${Gecko.resume?.title}")
                    PlayerService.clearNowPlaying(); PlayerService.stop(app); MediaHub.publish(app)
                }, if (SystemClock.elapsedRealtime() - skipAt < 3000) 12000 else 2500)
            }
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.positionMs = Gecko.currentMs(); Gecko.positionAt = SystemClock.elapsedRealtime()
                Gecko.media = mediaSession; Gecko.playing = true; Gecko.playUrl = Gecko.currentUrl; Gecko.resume = null
                AppLog.i("Video: reproduciendo")
                Foco.take(app)
                PlayerService.show(app); MediaHub.publish(app)
            }
            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.positionMs = Gecko.currentMs(); Gecko.positionAt = SystemClock.elapsedRealtime()
                Gecko.playing = false; AppLog.i("Video: pausa"); PlayerService.update(); MediaHub.publish(app)
            }
            override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
                Gecko.title = meta.title; Gecko.artist = meta.artist
                PlayerService.update(); MediaHub.publish(app)
                meta.artwork?.getBitmap(512)?.accept({ bmp -> Gecko.art = bmp; PlayerService.update(); MediaHub.publish(app) }, { })
            }
            override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) {
                Gecko.durationMs = (state.duration * 1000).toLong()
                Gecko.positionMs = (state.position * 1000).toLong()
                Gecko.positionAt = SystemClock.elapsedRealtime()
                Gecko.rate = state.playbackRate.toFloat()
                PlayerService.update(full = false); MediaHub.publish(app)
            }
            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.playing = false; PlayerService.update(); MediaHub.publish(app)
            }
        }
        Gecko.whenReady {
            main.post {
                Gecko.helper?.let { h ->
                    s.webExtensionController.setMessageDelegate(h, portDelegate(isMain = true) { msg ->
                        msg.optString("log").takeIf { it.isNotEmpty() }?.let { AppLog.i(it) }
                        (msg.optString("id")).takeIf { it.isNotEmpty() }?.let { onTrack(app, it) }
                    }.also { }, "app")
                }
            }
        }
        return s
    }

    private fun saveResume() {
        val id = Gecko.currentId ?: return
        val u = Gecko.playUrl ?: return
        val music = u.contains("music.youtube")
        val pos = (Gecko.positionMs / 1000).coerceAtLeast(0)
        Gecko.resume = Gecko.Resume(
            if (music) u else "https://m.youtube.com/watch?v=$id&t=${pos}s",
            Gecko.title ?: "", music)
    }

    /** Continúa lo que se había cortado. */
    fun resume(c: Context) {
        val r = Gecko.resume ?: return
        Gecko.resume = null
        AppLog.i("Continuar: ${r.title}")
        Music.open(c, r.url)
    }

    /** Deja reproducir sonido solo (sin tocar la pantalla): necesario para el auto. */
    private val autoplay = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>? =
            if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE)
                GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW) else null
    }

    private fun portDelegate(isMain: Boolean = false, onMsg: (JSONObject) -> Unit) = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            if (Gecko.port == null) Gecko.port = port
            if (isMain) { mainPort = port; if (mini) try { port.postMessage(JSONObject().put("mini", true)) } catch (_: Exception) {} }
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    val o = message as? JSONObject ?: return
                    main.post { onMsg(o) }
                }
            })
        }
    }

    /** Play/pausa. Con el video en miniatura, la página no deja pausar por su cuenta: la orden va directo al video. */
    fun play() { val m = Gecko.media; if (mini || m == null) post("play") else m.play() }
    fun pause() { if (mini) post("pause") else Gecko.media?.pause() }
    fun toggle() { if (Gecko.playing) pause() else play() }
    private fun post(cmd: String) {
        try { mainPort?.postMessage(JSONObject().put("cmd", cmd)) } catch (_: Exception) { if (cmd == "pause") Gecko.media?.pause() else Gecko.media?.play() }
    }

    /** Siguiente: en Music lo maneja la página; en videos de YouTube, va al primer video sugerido. */
    fun next() {
        val c = ctxApp
        if (queueActive() && c != null) { if (qPos + 1 < queue.size) playQueueAt(c, qPos + 1) else Gecko.media?.nextTrack(); return }
        if (Music.isMusic()) { Gecko.media?.nextTrack(); return }
        AppLog.i("Video siguiente"); skipAt = SystemClock.elapsedRealtime()
        try { mainPort?.postMessage(JSONObject().put("cmd", "next")) } catch (_: Exception) {}
    }

    /** Anterior: si el video ya avanzó, vuelve al principio; si no, al video anterior. */
    fun prev() {
        val c = ctxApp
        if (queueActive() && c != null) {
            if (Gecko.currentMs() > 5000 || qPos == 0) Gecko.media?.seekTo(0.0, false) else playQueueAt(c, qPos - 1)
            return
        }
        if (Music.isMusic()) { Gecko.media?.previousTrack(); return }
        if (Gecko.currentMs() > 5000 || !canGoBack) Gecko.media?.seekTo(0.0, false)
        else { AppLog.i("Video anterior"); skipAt = SystemClock.elapsedRealtime(); Gecko.session?.goBack() }
    }

    /** Cuándo se pidió el video siguiente/anterior: mientras carga, no se da por cortado. */
    private var skipAt = 0L
    private var mainPort: WebExtension.Port? = null
    private var mini = false
    /** Qué pantalla muestra el video ahora (la de YouTube o la miniatura de la galería). */
    private var holder: GeckoView? = null

    /** Pone el video en esta vista. En miniatura, la página muestra solo el reproductor. */
    fun attach(v: GeckoView, asMini: Boolean) {
        val s = Gecko.session ?: return
        if (holder !== v) {
            holder?.let { try { it.releaseSession() } catch (_: Exception) {} }
            try { v.setSession(s) } catch (e: Exception) { AppLog.e("No se pudo mostrar el video", e); return }
            holder = v
            AppLog.i("Video se muestra en: ${if (asMini) "miniatura de la galería" else "pantalla de YouTube"}")
        }
        if (mini != asMini) {
            mini = asMini
            try { mainPort?.postMessage(JSONObject().put("mini", asMini)) } catch (_: Exception) {}
        }
    }
    /** Modo "solo el reproductor" (también para la ventanita flotante, donde YouTube pausa igual que en la miniatura). */
    fun setMini(on: Boolean) {
        if (mini == on) return
        mini = on
        AppLog.i("Modo reproductor chico: $on")
        try { mainPort?.postMessage(JSONObject().put("mini", on)) } catch (_: Exception) {}
    }

    fun detach(v: GeckoView) {
        if (holder === v) { try { v.releaseSession() } catch (_: Exception) {}; holder = null }
    }

    /** Abre una dirección en el motor, haya o no pantalla de YouTube abierta. */
    fun load(c: Context, url: String) {
        if (url != queueUrl) { queue = emptyList(); queueUrl = null }   // otra cosa: se termina la fila
        val s = session(c)
        Gecko.whenReady { main.post {
            AppLog.i("Cargar: ${url.take(100)}"); Tv.prep(s, url)
            s.setActive(true)   // aunque no haya ninguna pantalla abierta (auto, fondo)
            s.loadUri(url)
            if (url.contains("watch")) kick()
        } }
    }

    /** Prende el motor de antemano (al conectar Android Auto), así responde al instante. */
    fun warm(c: Context) {
        val s = session(c)
        Gecko.whenReady { main.post { s.setActive(true); AppLog.i("Motor listo para el auto") } }
    }

    /**
     * Si se eligió algo sin tocar la pantalla del celular (desde el auto), la página puede quedar sin arrancar:
     * le da play directo al video unas veces hasta que suene (máximo 20 segundos).
     */
    private var kickUntil = 0L
    private val kicker = object : Runnable {
        override fun run() {
            if (Gecko.playing || SystemClock.elapsedRealtime() > kickUntil) return
            AppLog.i("Arrancar reproducción (sin toque en pantalla)")
            post("play")
            main.postDelayed(this, 1500)
        }
    }
    fun kick() {
        kickUntil = SystemClock.elapsedRealtime() + 20000
        main.removeCallbacks(kicker); main.postDelayed(kicker, 2000)
    }

    /** Llega el id del tema que suena: lo guarda y, si está bloqueado, pasa al siguiente. */
    fun onTrack(c: Context, id: String) {
        if (id == Gecko.currentId) return
        Gecko.currentId = id
        // Con una fila propia: si YouTube Music pasó solo a un tema que no es de la fila, sigue con el próximo de la fila.
        if (queueActive()) {
            val i = queue.indexOfFirst { it.id == id }
            if (i >= 0) qPos = i
            else if (qPos + 1 < queue.size) { playQueueAt(c, qPos + 1); return }
            else { AppLog.i("Fila terminada; sigue la radio de YouTube Music"); queue = emptyList(); queueUrl = null }
        }
        AppLog.i("Sonando: $id")
        PlayerService.update(); MediaHub.publish(c)
        if (if (Music.isMusic()) Music.isBlocked(c, id) else Music.isBlockedVideo(c, id)) {
            AppLog.i("Tema bloqueado, se saltea: $id")
            main.postDelayed({ Gecko.media?.nextTrack() }, 1500)
        }
    }

    // ---------- búsqueda (en una sesión aparte, para no cortar lo que suena) ----------

    private var searchSession: GeckoSession? = null
    private var searchCb: ((List<Track>) -> Unit)? = null
    private val searchTimeout = Runnable { finishSearch(emptyList()) }

    private class Pedido(val query: String, val videos: Boolean, val cb: (List<Track>) -> Unit)
    private val cola = ArrayDeque<Pedido>()
    private var ocupado = false

    private fun finishSearch(l: List<Track>) {
        main.removeCallbacks(searchTimeout)
        val cb = searchCb ?: return
        searchCb = null
        AppLog.i("Búsqueda: ${l.size} resultados")
        cb(l)
        ocupado = false
        cola.removeFirstOrNull()?.let { run(it) }
    }

    /** Busca temas (YouTube Music) o videos (YouTube). Las búsquedas se hacen de a una, en fila. */
    fun search(c: Context, query: String, cb: (List<Track>) -> Unit) = search(c, query, false, cb)

    fun search(c: Context, query: String, videos: Boolean, cb: (List<Track>) -> Unit) {
        appCtx = c.applicationContext
        val p = Pedido(query, videos, cb)
        if (ocupado) cola.addLast(p) else run(p)
    }

    private var appCtx: Context? = null
    const val HOME = "__inicio_music__"

    /** Canciones de la portada de YouTube Music (para el menú del auto). Se guardan un rato. */
    var homeTracks: List<Track> = emptyList(); private set
    private var homeAt = 0L
    fun loadHome(c: Context, done: (() -> Unit)? = null) {
        if (homeTracks.isNotEmpty() && SystemClock.elapsedRealtime() - homeAt < 30 * 60_000) { done?.invoke(); return }
        search(c, HOME, false) { l ->
            if (l.isNotEmpty()) { homeTracks = l; homeAt = SystemClock.elapsedRealtime() }
            AppLog.i("Inicio de YouTube Music para el auto: ${l.size} temas")
            done?.invoke()
        }
    }

    // ---------- fila propia de temas (Me gusta / listas) tocada dentro de YouTube Music ----------
    // YouTube Music no tiene una dirección para "estos temas en este orden": la app los va poniendo de a uno.
    private var queue: List<Track> = emptyList()
    private var qPos = 0
    private var queueUrl: String? = null

    /** Arma la fila y devuelve la dirección del primer tema (en YouTube Music). */
    fun startQueue(tracks: List<Track>, startIndex: Int = 0): String {
        queue = tracks; qPos = startIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
        queueUrl = Music.oneUrl(tracks[qPos].id)
        AppLog.i("Fila de ${tracks.size} temas, empieza en ${qPos + 1}")
        return queueUrl!!
    }
    private fun playQueueAt(c: Context, i: Int) {
        qPos = i; queueUrl = Music.oneUrl(queue[i].id)
        AppLog.i("Fila: tema ${i + 1} de ${queue.size}")
        load(c, queueUrl!!)
    }
    private fun queueActive() = queue.isNotEmpty() && Music.isMusic()

    private fun run(p: Pedido) {
        ocupado = true
        val app = appCtx!!
        val query = p.query
        searchCb = p.cb
        AppLog.i("Buscar ${if (p.videos) "videos" else "música"}: $query")
        Gecko.runtime(app)   // arranca el motor si todavía no estaba (en la tele nadie lo había prendido)
        main.removeCallbacks(searchTimeout)
        main.postDelayed(searchTimeout, 45000)   // en la tele las páginas tardan mucho más
        Gecko.whenReady {
            main.post {
                val s = searchSession ?: GeckoSession().also { ss ->
                    ss.open(Gecko.runtime(app))
                    searchSession = ss
                    Gecko.helper?.let { h ->
                        ss.webExtensionController.setMessageDelegate(h, portDelegate { msg ->
                            val a = msg.optJSONArray("search") ?: return@portDelegate
                            finishSearch(List(a.length()) { i ->
                                val o = a.getJSONObject(i); Track(o.getString("id"), o.optString("t"), o.optString("a"))
                            })
                        }, "app")
                    }
                }
                s.loadUri(when {
                    query == HOME -> "https://music.youtube.com/?jsphome=1"
                    p.videos || Tv.on -> "https://m.youtube.com/results?search_query=" + android.net.Uri.encode(query)
                    else -> "https://music.youtube.com/search?q=" + android.net.Uri.encode(query)
                })
            }
        }
    }
}

/** La sesión multimedia de Android (notificación, pantalla bloqueada y Android Auto). */
object MediaHub {
    private var ms: android.media.session.MediaSession? = null

    fun session(c: Context): android.media.session.MediaSession = ms ?: create(c.applicationContext).also { ms = it }

    private fun create(c: Context) = android.media.session.MediaSession(c, "JuegosSinPublicidad").apply {
        setCallback(object : android.media.session.MediaSession.Callback() {
            // Qué botón llegó y de dónde (auriculares, auto, otra app): queda en el reporte.
            override fun onMediaButtonEvent(i: android.content.Intent): Boolean {
                val k = if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(android.content.Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                        else @Suppress("DEPRECATION") i.getParcelableExtra<android.view.KeyEvent>(android.content.Intent.EXTRA_KEY_EVENT)
                if (k?.action == android.view.KeyEvent.ACTION_DOWN) AppLog.i("Botón multimedia: ${android.view.KeyEvent.keyCodeToString(k.keyCode)}")
                return super.onMediaButtonEvent(i)
            }

            override fun onPlay() {
                AppLog.i("Botón play (auto/notificación)")
                if (Gecko.playing) return
                // Si al mismo tiempo otra app empieza a grabar o usar el sonido (por ejemplo, un audio de WhatsApp),
                // ese "play" no lo pidió la persona: se ignora. Se espera un instante para saberlo.
                val t = SystemClock.elapsedRealtime()
                Handler(Looper.getMainLooper()).postDelayed({
                    if (Foco.lostAt >= t - 500 || recording(c)) AppLog.i("Play ignorado: otra app está grabando o usando el sonido")
                    else doPlay()
                }, 700)
            }

            private fun doPlay() {
                when {
                    Gecko.media != null -> Engine.play()
                    Gecko.resume != null -> Engine.resume(c)
                    Gecko.currentUrl?.contains("watch") == true -> Engine.play()   // ya hay algo cargado: que suene, no borrarlo
                    else -> {
                        // Nada elegido: lo último escuchado, si no Me gusta en aleatorio, si no el Inicio de YouTube Music.
                        val recent = Music.history(c, "hm"); val favs = Music.favorites(c)
                        when {
                            recent.isNotEmpty() -> { AppLog.i("Play sin nada: último escuchado"); Engine.load(c, Music.mixUrl(recent[0].id)) }
                            favs.isNotEmpty() -> { AppLog.i("Play sin nada: Me gusta aleatorio"); Engine.load(c, Music.allUrl(c, favs, true)) }
                            else -> Engine.loadHome(c) {
                                if (Engine.homeTracks.isNotEmpty()) { AppLog.i("Play sin nada: Inicio de YouTube Music"); Engine.load(c, Music.allUrl(c, Engine.homeTracks, false)) }
                            }
                        }
                    }
                }
            }
            override fun onPause() { Engine.pause() }
            override fun onSkipToNext() { Engine.next() }
            override fun onSkipToPrevious() { Engine.prev() }
            override fun onSeekTo(pos: Long) { Gecko.media?.seekTo(pos / 1000.0, false) }
            override fun onStop() { PlayerService.stopPlayback(c) }
            override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) { AutoCatalog.play(c, mediaId) }
            // "Ok Google, poné X": busca en YouTube Music y arranca con el primer resultado (y temas parecidos)
            override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                val q = query?.trim().orEmpty()
                AppLog.i("Auto: buscar y reproducir \"$q\"")
                if (q.isEmpty()) { onPlay(); return }
                Engine.search(c, q) { l -> l.firstOrNull()?.let { Engine.load(c, Music.mixUrl(it.id)) } }
            }
            override fun onCustomAction(action: String, extras: Bundle?) {
                when (action) {
                    "stop" -> PlayerService.stopPlayback(c)
                    "dislike" -> Music.dislikeCurrent(c)
                    "block" -> Music.blockCurrentVideo(c)
                    "like" -> Music.current()?.let { Music.toggleFavorite(c, it) }
                    "mix" -> Gecko.currentId?.let { Engine.load(c, Music.mixUrl(it)) }
                    "shuffle" -> Engine.lastTracks?.let { Engine.load(c, Music.allUrl(c, it, true)) }
                }
                PlayerService.update(); publish(c)
            }
        })
        setSessionActivity(PendingIntent.getActivity(c, 3,
            Intent(c, MusicActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE))
        isActive = true
    }

    fun liked(c: Context) = Music.current()?.let { Music.isFavorite(c, it.id) } ?: false

    /** ¿Alguna app está grabando con el micrófono ahora? */
    private fun recording(c: Context) = try {
        (c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).activeRecordingConfigurations.isNotEmpty()
    } catch (_: Exception) { false }

    private var lastHist: String? = null

    fun publish(c: Context) {
        val s = session(c)
        // Nada cargado: se avisa "vacío" para que Android Auto abra en el menú (listas, Me gusta, buscar) y no en un reproductor vacío.
        if (Gecko.title == null && Gecko.media == null) {
            s.setMetadata(null)
            s.setPlaybackState(St.Builder()
                .setActions(St.ACTION_PLAY or St.ACTION_PLAY_FROM_MEDIA_ID or St.ACTION_PLAY_FROM_SEARCH)
                .setState(St.STATE_NONE, 0, 0f).build())
            return
        }
        // Lo que suena en YouTube Music queda en "Escuchado hace poco".
        val id = Gecko.currentId
        if (Music.isMusic() && id != null && id != lastHist && Gecko.title != null) {
            lastHist = id; Music.addHistory(c, "hm", Track(id, Gecko.title ?: "", Gecko.artist ?: ""))
        }
        val meta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, Gecko.title ?: "YouTube sin anuncios")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, Gecko.artist ?: "")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, Gecko.durationMs)
        Gecko.art?.let { meta.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        s.setMetadata(meta.build())
        val like = liked(c)
        val b = St.Builder()
            .setActions(St.ACTION_PLAY or St.ACTION_PAUSE or St.ACTION_PLAY_PAUSE or St.ACTION_SKIP_TO_NEXT or
                St.ACTION_SKIP_TO_PREVIOUS or St.ACTION_SEEK_TO or St.ACTION_STOP or St.ACTION_PLAY_FROM_MEDIA_ID or St.ACTION_PLAY_FROM_SEARCH)
            .setState(if (Gecko.playing) St.STATE_PLAYING else St.STATE_PAUSED, Gecko.positionMs,
                if (Gecko.playing) Gecko.rate else 0f)
        // Música: Me gusta, listas, mix... Videos de YouTube: solo detener y bloquear.
        if (Music.isMusic()) {
            // las dos primeras van en la notificación del celular; el auto muestra todas
            b.addCustomAction(St.CustomAction.Builder("like", if (like) "Quitar de Me gusta" else "Me gusta",
                if (like) R.drawable.ic_like else R.drawable.ic_like_outline).build())
             .addCustomAction(St.CustomAction.Builder("stop", "Detener", R.drawable.ic_stop).build())
             .addCustomAction(St.CustomAction.Builder("shuffle", "Aleatorio", R.drawable.ic_shuffle).build())
             .addCustomAction(St.CustomAction.Builder("mix", "Radio de temas parecidos", R.drawable.ic_mix).build())
             .addCustomAction(St.CustomAction.Builder("dislike", "No me gusta", R.drawable.ic_dislike).build())
        } else {
            b.addCustomAction(St.CustomAction.Builder("stop", "Detener", R.drawable.ic_stop).build())
        }
        s.setPlaybackState(b.build())
    }
}


/**
 * Foco de audio: avisa a Android (y a Android Auto) "ahora suena esta app".
 * Sin esto el auto no abre el canal de sonido ni le manda los botones.
 * Si entra una llamada pausa y después sigue; con el GPS baja el volumen solo.
 */
object Foco {
    private var req: android.media.AudioFocusRequest? = null
    private var resumeOnGain = false
    /** Cuándo otra app tomó el sonido por última vez. */
    @Volatile var lostAt = 0L

    fun take(c: Context) {
        if (req != null) return
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val r = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ ch ->
                when (ch) {
                    android.media.AudioManager.AUDIOFOCUS_LOSS, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                        lostAt = SystemClock.elapsedRealtime()
                }
                when (ch) {
                    android.media.AudioManager.AUDIOFOCUS_LOSS -> {
                        AppLog.i("Foco de audio: lo tomó otra app, pausa"); resumeOnGain = false; Engine.pause(); release(c)
                    }
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        AppLog.i("Foco de audio: interrupción (llamada)"); if (Gecko.playing) { resumeOnGain = true; Engine.pause() }
                    }
                    android.media.AudioManager.AUDIOFOCUS_GAIN -> {
                        AppLog.i("Foco de audio: vuelve"); if (resumeOnGain) { resumeOnGain = false; Engine.play() }
                    }
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
            .build()
        val ok = am.requestAudioFocus(r) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        AppLog.i("Foco de audio pedido: ${if (ok) "concedido" else "negado"}")
        if (ok) req = r
    }

    fun release(c: Context) {
        val r = req ?: return
        req = null
        (c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).abandonAudioFocusRequest(r)
    }
}
