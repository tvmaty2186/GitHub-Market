package ar.maty.juegossinpublicidad

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.DefaultRenderersFactory
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.exoplayer2.PlaybackParameters
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector
import com.google.android.exoplayer2.ui.PlayerView
import android.media.session.PlaybackState as St

/**
 * Reproductor de FreePlay (reemplaza al navegador): pide el video a YouTube con el motor de SmartTube
 * y lo reproduce con su reproductor. Funciona con o sin pantalla (fondo, pantalla bloqueada, Android Auto).
 *
 * Música: suena solo el audio (ahorra datos y batería) y al terminar la fila sigue una radio de temas parecidos.
 * Videos: al terminar sigue con el primer video sugerido.
 */
object Engine {
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null

    // ---------- lo que suena ----------
    @Volatile var playing = false
    var title: String? = null
    var artist: String? = null
    var art: Bitmap? = null
    var durationMs = 0L
    var currentId: String? = null
    /** true: música (solo audio). false: video de YouTube. */
    var music = false
    /** Cargando el video (todavía no suena). */
    var loading = false
    /** Última lista elegida (para "aleatorio"). */
    var lastTracks: List<Track>? = null
    /** Videos sugeridos para el video actual (pantalla de YouTube). */
    var sugeridos: List<Track> = emptyList()
    /** Qué fuente se usó y el último error (para el reporte). */
    var detalle = ""
    /** Canal, capítulos y comentarios del video actual (llega un poco después). */
    var info: Detalle? = null
    /** Partes a saltear del video actual (SponsorBlock), en ms: [inicio, fin]. */
    private var saltos: List<LongArray> = emptyList()
    private val salteados = HashSet<Long>()

    private var queue: List<Track> = emptyList()
    private var qPos = 0
    private var carga = 0
    private var reintentos = 0
    private var fallasSeguidas = 0

    fun fila(): List<Track> = queue
    fun posicionEnFila() = qPos
    fun hayAlgo() = currentId != null

    /** Pantallas que muestran el reproductor y se redibujan cuando algo cambia. */
    val oyentes = LinkedHashSet<() -> Unit>()

    private var exo: SimpleExoPlayer? = null
    private var selector: DefaultTrackSelector? = null
    private var vista: PlayerView? = null

    private fun player(c: Context): SimpleExoPlayer {
        exo?.let { return it }
        app = c.applicationContext
        Yt.init(c)
        val sel = DefaultTrackSelector(AdaptiveTrackSelection.Factory())
        selector = sel
        aplicarCalidad()
        aplicarSubtitulos()
        val p = ExoPlayerFactory.newSimpleInstance(c.applicationContext, DefaultRenderersFactory(c.applicationContext), sel, DefaultLoadControl())
        p.addListener(object : Player.EventListener {
            override fun onPlayerStateChanged(playWhenReady: Boolean, state: Int) {
                val antes = playing
                playing = playWhenReady && (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
                if (state == Player.STATE_READY) {
                    loading = false; reintentos = 0; fallasSeguidas = 0
                    val d = p.duration
                    if (d != C.TIME_UNSET && d > 0) durationMs = d
                }
                if (state == Player.STATE_ENDED) {
                    AppLog.i("Terminó: sigue el próximo")
                    currentId?.let { id -> app?.let { Ajustes.guardarPosicion(it, id, 0, 0) } }   // visto entero: se borra
                    siguienteSolo(); return
                }
                if (antes != playing) { locks(playing); AppLog.i(if (playing) "Reproduciendo" else "Pausa") }
                avisar()
            }

            override fun onPlayerError(error: ExoPlaybackException) {
                AppLog.e("Error del reproductor (${Fuente.ultimoTipo})", error)
                detalle = "Error: ${error.cause?.javaClass?.simpleName ?: error.type} · ${error.cause?.message ?: error.message}"
                recuperar()
            }
        })
        exo = p
        main.post(reloj)
        return p
    }

    // ---------- opciones del menú ⋮ ----------

    /** Calidad máxima (en el celular, como mucho 1080p: menos datos y menos calor). */
    fun aplicarCalidad() {
        val sel = selector ?: return
        val alto = Ajustes.calidad.takeIf { it > 0 } ?: 1080
        sel.setParameters(sel.buildUponParameters().setMaxVideoSize(alto * 16 / 9 + 1, alto).build())
    }

    /** Velocidad: solo en videos (la música siempre normal). */
    fun aplicarVelocidad() {
        exo?.playbackParameters = PlaybackParameters(if (music) 1f else Ajustes.velocidad)
    }

    /** Subtítulos en el idioma elegido ("" = apagados). */
    fun aplicarSubtitulos() {
        val sel = selector ?: return
        val idioma = Ajustes.subtitulos
        val b = sel.buildUponParameters()
            .setPreferredTextLanguage(idioma.ifBlank { null })
            .setSelectUndeterminedTextLanguage(false)
        exo?.let { p -> for (i in 0 until p.rendererCount) if (p.getRendererType(i) == C.TRACK_TYPE_TEXT) b.setRendererDisabled(i, idioma.isBlank()) }
        sel.setParameters(b.build())
    }

    /** Subtítulos que tiene el video actual: código de idioma y nombre. */
    fun subtitulosDisponibles(): List<Pair<String, String>> {
        val p = exo ?: return emptyList()
        val info = selector?.currentMappedTrackInfo ?: return emptyList()
        val out = LinkedHashMap<String, String>()
        for (r in 0 until info.rendererCount) {
            if (p.getRendererType(r) != C.TRACK_TYPE_TEXT) continue
            val gs = info.getTrackGroups(r)
            for (g in 0 until gs.length) for (t in 0 until gs[g].length) {
                val f = gs[g].getFormat(t)
                val lang = f.language ?: continue
                val nombre = f.label?.takeIf { it.isNotBlank() } ?: java.util.Locale(lang).getDisplayLanguage(java.util.Locale("es")).replaceFirstChar { it.uppercase() }
                out.putIfAbsent(lang, nombre)
            }
        }
        return out.map { it.key to it.value }
    }

    /** Cada medio segundo: saltear publicidad de youtubers y anotar dónde va el video. */
    private var ultimoGuardado = 0L
    private val reloj: Runnable = object : Runnable {
        override fun run() {
            main.postDelayed(this, 500)
            val p = exo ?: return
            val id = currentId ?: return
            if (!playing || loading || music) return
            val pos = p.currentPosition
            if (Ajustes.sponsor) saltos.firstOrNull { pos >= it[0] && pos < it[1] - 500 && it[0] !in salteados }?.let { s ->
                salteados += s[0]
                AppLog.i("SponsorBlock: saltea ${s[0] / 1000}s → ${s[1] / 1000}s")
                p.seekTo(s[1])
                app?.let { android.widget.Toast.makeText(it, "Salteé una parte de publicidad del youtuber", android.widget.Toast.LENGTH_SHORT).show() }
            }
            val ahora = SystemClock.elapsedRealtime()
            if (Ajustes.retomar && ahora - ultimoGuardado > 5000) {
                ultimoGuardado = ahora
                app?.let { Ajustes.guardarPosicion(it, id, pos, durationMs) }
            }
        }
    }

    // ---------- pantalla del video ----------

    /** Muestra el video en esta vista (pantalla de YouTube o miniatura de la galería). */
    fun attach(v: PlayerView) {
        val p = exo ?: return
        if (vista !== v) {
            PlayerView.switchTargetView(p, vista, v)
            vista = v
        }
        videoActivo(true)
    }

    fun detach(v: PlayerView) {
        if (vista !== v) return
        v.player = null
        vista = null
        // Sin pantalla, un video sigue sonando de fondo: se deja de bajar la imagen para ahorrar datos.
        videoActivo(false)
    }

    private fun videoActivo(on: Boolean) {
        val p = exo ?: return
        val sel = selector ?: return
        val usar = on && !music
        val b = sel.buildUponParameters()
        for (i in 0 until p.rendererCount) if (p.getRendererType(i) == C.TRACK_TYPE_VIDEO) b.setRendererDisabled(i, !usar)
        sel.setParameters(b.build())
    }

    // ---------- elegir qué suena ----------

    /** Varios temas seguidos (salteando bloqueados), opcionalmente mezclados o empezando por uno. */
    fun playTracks(c: Context, tracks: List<Track>, shuffle: Boolean = false, startId: String? = null, esMusica: Boolean = true) {
        if (esMusica) lastTracks = tracks
        var l = tracks.filter { if (esMusica) !Music.isBlocked(c, it.id) else !Music.isBlockedVideo(c, it.id) }
        if (shuffle) l = l.shuffled()
        if (startId != null) l.firstOrNull { it.id == startId }?.let { s -> l = listOf(s) + l.filter { it.id != startId } }
        if (l.isEmpty()) { AppLog.i("Nada para reproducir (todo bloqueado)"); return }
        AppLog.i("Fila de ${l.size} ${if (esMusica) "temas" else "videos"}${if (shuffle) " (aleatorio)" else ""}")
        queue = l; qPos = 0; music = esMusica
        cargar(c)
    }

    /** Un tema y después la radio de temas parecidos (como YouTube Music). */
    fun playMix(c: Context, t: Track) {
        AppLog.i("Tema + radio: ${t.title}")
        playTracks(c, listOf(t), esMusica = true)
        Yt.mix(c, t.id) { l ->
            if (currentId != t.id || queue.size > 1) return@mix
            val resto = l.filter { it.id != t.id && !Music.isBlocked(c, it.id) }
            queue = listOf(queue[0]) + resto
            AppLog.i("Radio de ${t.title}: ${resto.size} temas")
            avisar()
        }
    }

    /** Un video de YouTube; al terminar sigue con los sugeridos. */
    fun playVideo(c: Context, t: Track) {
        if (Music.isBlockedVideo(c, t.id)) { AppLog.i("Video bloqueado: ${t.title}"); return }
        playTracks(c, listOf(t), esMusica = false)
    }

    /** Un video desde un momento dado (por ejemplo, al traerlo de vuelta de la tele). */
    fun playVideoDesde(c: Context, t: Track, ms: Long) {
        reintentoEn = ms.coerceAtLeast(0)
        playVideo(c, t)
    }

    /** Un tema (con su radio) desde un momento dado. */
    fun playMusicaDesde(c: Context, t: Track, ms: Long) {
        reintentoEn = ms.coerceAtLeast(0)
        playMix(c, t)
    }

    private fun cargar(c: Context) {
        val p = player(c)
        val t = queue.getOrNull(qPos) ?: return
        val mio = ++carga
        // Desde dónde arrancar: donde iba (si es un reintento) o donde lo dejó la última vez.
        var desde = reintentoEn; reintentoEn = 0L
        currentId = t.id; title = t.title; artist = t.artist; art = null
        durationMs = 0; loading = true; detalle = ""
        saltos = emptyList(); salteados.clear()
        if (!music) { sugeridos = emptyList(); info = null }
        videoActivo(vista != null)
        p.stop()
        p.playWhenReady = true
        Foco.take(c)
        PlayerService.show(c)
        Music.addHistory(c, if (music) "hm" else "hv", Track(t.id, t.title, t.artist))
        AppLog.i("Cargar ${if (music) "tema" else "video"} ${qPos + 1}/${queue.size}: ${t.title} (${t.id})")
        avisar()

        Thumbs.bitmap(t.id, true) { b -> if (carga == mio && b != null) { art = b; avisar() } }
        if (!music) Yt.verVideo(c, t.id) { l, d ->
            if (carga != mio) return@verVideo
            sugeridos = l.filter { !Music.isBlockedVideo(c, it.id) }
            info = d
            avisar()
        }
        if (!music && Ajustes.sponsor) Yt.sponsor(c, t.id) { l ->
            if (carga != mio) return@sponsor
            saltos = l
            if (l.isNotEmpty()) AppLog.i("SponsorBlock: ${l.size} partes para saltear")
        }
        // Seguir donde quedó (solo videos, y si no es un reintento)
        if (!music && Ajustes.retomar && desde == 0L) {
            val ya = Ajustes.posicion(c, t.id)
            if (ya > 0) {
                desde = ya
                android.widget.Toast.makeText(c, "Sigue donde lo dejaste (${ya / 60000}:%02d)".format((ya / 1000) % 60), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Yt.fondo(c, "pedir video", null, { Yt.servicio.mediaItemService.getFormatInfo(t.id) }) { f ->
            if (carga != mio) return@fondo
            if (f == null) { falla(c, "no se pudo pedir el video a YouTube"); return@fondo }
            if (title.isNullOrBlank()) title = f.title
            if (artist.isNullOrBlank()) artist = f.author
            val src = try { Fuente.crear(c, f) } catch (e: Throwable) { AppLog.e("Armar fuente", e); null }
            if (src == null) { falla(c, f.playabilityReason ?: "YouTube no lo deja reproducir"); return@fondo }
            AppLog.i("Fuente: ${Fuente.ultimoTipo}")
            detalle = "Fuente: ${Fuente.ultimoTipo}"
            p.prepare(src)
            p.playWhenReady = true
            aplicarVelocidad()
            aplicarSubtitulos()
            if (desde > 0) p.seekTo(desde)
            avisar()
        }
    }

    private fun falla(c: Context, porque: String) {
        AppLog.i("No se puede reproducir ${currentId}: $porque")
        detalle = "No se pudo: $porque"
        loading = false
        avisar()
        // Si fallan muchos seguidos (sin internet), no saltar para siempre.
        if (++fallasSeguidas >= 4) { AppLog.i("Muchas fallas seguidas: se detiene"); pause(); return }
        main.postDelayed({ next() }, 1500)
    }

    /** Posición a la que volver después de recargar un video que falló. */
    private var reintentoEn = 0L

    /** Si el video se corta por un error, lo vuelve a pedir (con otro "cliente" de YouTube) desde donde iba. */
    private fun recuperar() {
        val c = app ?: return
        if (reintentos >= 2) { reintentos = 0; falla(c, "error del reproductor"); return }
        reintentos++
        reintentoEn = exo?.currentPosition ?: 0
        AppLog.i("Reintento $reintentos del video, desde ${reintentoEn / 1000}s")
        Yt.fondo(c, "cambiar cliente", Unit, { Yt.servicio.invalidateFormatCache(); Yt.servicio.switchNextClient() }) {
            cargar(c)
        }
    }

    // ---------- controles ----------

    fun currentMs(): Long = exo?.currentPosition?.coerceAtLeast(0) ?: 0

    fun play() {
        val p = exo ?: return
        val c = app ?: return
        if (currentId == null) return
        if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) { cargar(c); return }
        Foco.take(c)
        p.playWhenReady = true
        PlayerService.show(c)
    }

    fun pause() { exo?.playWhenReady = false }
    fun toggle() { if (playing) pause() else play() }
    fun seekTo(ms: Long) { exo?.seekTo(ms.coerceAtLeast(0)); avisar() }

    fun next() {
        val c = app ?: return
        if (qPos + 1 < queue.size) { qPos++; cargar(c); return }
        siguienteSolo()
    }

    /** Se terminó la fila: música sigue con la radio; videos, con el primer sugerido. */
    private fun siguienteSolo() {
        val c = app ?: return
        if (qPos + 1 < queue.size) { qPos++; cargar(c); return }
        val id = currentId ?: return
        if (music) {
            Yt.mix(c, id) { l ->
                val ya = queue.map { it.id }.toSet()
                val nuevos = l.filter { it.id !in ya && !Music.isBlocked(c, it.id) }
                if (nuevos.isEmpty()) { AppLog.i("No hay más temas"); pause(); return@mix }
                AppLog.i("Fila terminada: sigue la radio (${nuevos.size} temas)")
                queue = queue + nuevos; qPos++; cargar(c)
            }
        } else {
            val ya = queue.map { it.id }.toSet()
            val sig = sugeridos.firstOrNull { it.id !in ya && !Music.isBlockedVideo(c, it.id) }
            if (sig == null) { AppLog.i("No hay video sugerido para seguir"); pause(); return }
            queue = queue + sig; qPos++; cargar(c)
        }
    }

    /** Anterior: si ya avanzó, vuelve al principio; si no, al anterior de la fila. */
    fun prev() {
        val c = app ?: return
        if (currentMs() > 5000 || qPos == 0) seekTo(0) else { qPos--; cargar(c) }
    }

    /** ■ Detener: corta todo y saca la notificación. */
    fun stop() {
        carga++
        exo?.stop()
        playing = false; loading = false
        title = null; artist = null; art = null; currentId = null; durationMs = 0
        queue = emptyList(); qPos = 0; sugeridos = emptyList(); info = null; saltos = emptyList()
        locks(false)
        avisar()
    }

    /** Saltea el actual (bloqueado) y sigue. */
    fun saltear() = next()

    private fun avisar() {
        val c = app ?: return
        PlayerService.update()
        MediaHub.publish(c)
        oyentes.toList().forEach { try { it() } catch (e: Exception) { AppLog.e("Pantalla", e) } }
    }

    // ---------- que no se corte con la pantalla apagada ----------

    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    private fun locks(on: Boolean) {
        val c = app ?: return
        try {
            if (wake == null) wake = (c.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreePlay:reproduccion").apply { setReferenceCounted(false) }
            @Suppress("DEPRECATION")
            if (wifi == null) wifi = (c.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FreePlay:reproduccion").apply { setReferenceCounted(false) }
            if (on) { wake?.acquire(4 * 60 * 60_000L); wifi?.acquire() } else { wake?.release(); wifi?.release() }
        } catch (e: Exception) { AppLog.e("Bloqueo de suspensión", e) }
    }
}

/** La sesión multimedia de Android (notificación, pantalla bloqueada y Android Auto). */
object MediaHub {
    private var ms: android.media.session.MediaSession? = null

    fun session(c: Context): android.media.session.MediaSession = ms ?: create(c.applicationContext).also { ms = it }

    private fun create(c: Context) = android.media.session.MediaSession(c, "JuegosSinPublicidad").apply {
        setCallback(object : android.media.session.MediaSession.Callback() {
            // Qué botón llegó y de dónde (auriculares, auto, otra app): queda en el reporte.
            override fun onMediaButtonEvent(i: Intent): Boolean {
                val k = if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                        else @Suppress("DEPRECATION") i.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
                if (k?.action == android.view.KeyEvent.ACTION_DOWN) AppLog.i("Botón multimedia: ${android.view.KeyEvent.keyCodeToString(k.keyCode)}")
                return super.onMediaButtonEvent(i)
            }

            override fun onPlay() {
                AppLog.i("Botón play (auto/notificación)")
                if (Engine.playing) return
                // Si al mismo tiempo otra app empieza a grabar o usar el sonido (por ejemplo, un audio de WhatsApp),
                // ese "play" no lo pidió la persona: se ignora. Se espera un instante para saberlo.
                val t = SystemClock.elapsedRealtime()
                Handler(Looper.getMainLooper()).postDelayed({
                    if (Foco.lostAt >= t - 500 || recording(c)) AppLog.i("Play ignorado: otra app está grabando o usando el sonido")
                    else doPlay()
                }, 700)
            }

            private fun doPlay() {
                if (Engine.hayAlgo()) { Engine.play(); return }
                // Nada elegido: lo último escuchado, si no Me gusta en aleatorio, si no el Inicio de música.
                val recent = Music.history(c, "hm"); val favs = Music.favorites(c)
                when {
                    recent.isNotEmpty() -> { AppLog.i("Play sin nada: último escuchado"); Engine.playMix(c, recent[0]) }
                    favs.isNotEmpty() -> { AppLog.i("Play sin nada: Me gusta aleatorio"); Engine.playTracks(c, favs, shuffle = true) }
                    else -> Yt.inicioMusica(c) {
                        val l = Yt.temasInicioMusica()
                        if (l.isNotEmpty()) { AppLog.i("Play sin nada: Inicio de música"); Engine.playTracks(c, l) }
                    }
                }
            }
            override fun onPause() { Engine.pause() }
            override fun onSkipToNext() { Engine.next() }
            override fun onSkipToPrevious() { Engine.prev() }
            override fun onSeekTo(pos: Long) { Engine.seekTo(pos) }
            override fun onStop() { PlayerService.stopPlayback(c) }
            override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) { AutoCatalog.play(c, mediaId) }
            // "Ok Google, poné X": busca y arranca con el primer resultado (y temas parecidos)
            override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                val q = query?.trim().orEmpty()
                AppLog.i("Auto: buscar y reproducir \"$q\"")
                if (q.isEmpty()) { onPlay(); return }
                Yt.buscar(c, q, true) { l -> l.firstOrNull()?.let { Engine.playMix(c, it) } }
            }
            override fun onCustomAction(action: String, extras: Bundle?) {
                when (action) {
                    "stop" -> PlayerService.stopPlayback(c)
                    "dislike" -> Music.dislikeCurrent(c)
                    "block" -> Music.blockCurrentVideo(c)
                    "like" -> Music.current()?.let { Music.toggleFavorite(c, it) }
                    "mix" -> Music.current()?.let { Engine.playMix(c, it) }
                    "shuffle" -> Engine.lastTracks?.let { Engine.playTracks(c, it, shuffle = true) }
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

    fun publish(c: Context) {
        val s = session(c)
        // Nada cargado: se avisa "vacío" para que Android Auto abra en el menú (listas, Me gusta, buscar) y no en un reproductor vacío.
        if (!Engine.hayAlgo()) {
            s.setMetadata(null)
            s.setPlaybackState(St.Builder()
                .setActions(St.ACTION_PLAY or St.ACTION_PLAY_FROM_MEDIA_ID or St.ACTION_PLAY_FROM_SEARCH)
                .setState(St.STATE_NONE, 0, 0f).build())
            return
        }
        val meta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, Engine.title ?: "FreePlay")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, Engine.artist ?: "")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, Engine.durationMs)
        Engine.art?.let { meta.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        s.setMetadata(meta.build())
        val like = liked(c)
        val estado = when {
            Engine.loading -> St.STATE_BUFFERING
            Engine.playing -> St.STATE_PLAYING
            else -> St.STATE_PAUSED
        }
        val b = St.Builder()
            .setActions(St.ACTION_PLAY or St.ACTION_PAUSE or St.ACTION_PLAY_PAUSE or St.ACTION_SKIP_TO_NEXT or
                St.ACTION_SKIP_TO_PREVIOUS or St.ACTION_SEEK_TO or St.ACTION_STOP or St.ACTION_PLAY_FROM_MEDIA_ID or St.ACTION_PLAY_FROM_SEARCH)
            .setState(estado, Engine.currentMs(), if (Engine.playing) 1f else 0f)
        // Música: Me gusta, mix... Videos de YouTube: detener y bloquear.
        if (Engine.music) {
            // las dos primeras van en la notificación del celular; el auto muestra todas
            b.addCustomAction(St.CustomAction.Builder("like", if (like) "Quitar de Me gusta" else "Me gusta",
                if (like) R.drawable.ic_like else R.drawable.ic_like_outline).build())
             .addCustomAction(St.CustomAction.Builder("stop", "Detener", R.drawable.ic_stop).build())
             .addCustomAction(St.CustomAction.Builder("shuffle", "Aleatorio", R.drawable.ic_shuffle).build())
             .addCustomAction(St.CustomAction.Builder("mix", "Radio de temas parecidos", R.drawable.ic_mix).build())
             .addCustomAction(St.CustomAction.Builder("dislike", "No me gusta", R.drawable.ic_dislike).build())
        } else {
            b.addCustomAction(St.CustomAction.Builder("stop", "Detener", R.drawable.ic_stop).build())
             .addCustomAction(St.CustomAction.Builder("block", "Bloquear video", R.drawable.ic_block).build())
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
                        AppLog.i("Foco de audio: interrupción (llamada)"); if (Engine.playing) { resumeOnGain = true; Engine.pause() }
                    }
                    android.media.AudioManager.AUDIOFOCUS_GAIN -> {
                        AppLog.i("Foco de audio: vuelve"); if (resumeOnGain) { resumeOnGain = false; Engine.play() }
                    }
                }
            }, Handler(Looper.getMainLooper()))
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
