package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.media.session.PlaybackState as St
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Motor de Firefox (GeckoView) compartido: uBlock Origin + ayudante propio. */
object Gecko {
    private const val UBLOCK_ID = "uBlock0@raymondhill.net"
    private const val UBLOCK_URL = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    private const val HELPER_URI = "resource://android/assets/ayudante/"
    private const val HELPER_ID = "ayudante@juegossinpublicidad"

    var runtime: GeckoRuntime? = null
    var session: GeckoSession? = null
    var helper: WebExtension? = null
    var media: MediaSession? = null
    @Volatile var playing = false
    var port: WebExtension.Port? = null
    var title: String? = null
    var currentUrl: String? = null
    var currentId: String? = null
    var artist: String? = null
    var art: android.graphics.Bitmap? = null
    var durationMs = 0L
    var positionMs = 0L
    var positionAt = 0L
    /** Posición actual estimada (el motor avisa la posición solo cuando cambia algo). */
    fun currentMs(): Long {
        val extra = if (playing) ((android.os.SystemClock.elapsedRealtime() - positionAt) * rate).toLong() else 0L
        return (positionMs + extra).coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }
    var rate = 1f

    private var ready = false
    private val waiting = ArrayList<() -> Unit>()
    private var pending = 2

    fun runtime(c: Context): GeckoRuntime = runtime ?: GeckoRuntime.create(c.applicationContext).also {
        runtime = it
        setup(c.applicationContext, it)
    }

    private fun done() {
        pending--
        if (pending <= 0 && !ready) {
            ready = true
            waiting.forEach { it() }
            waiting.clear()
        }
    }

    fun whenReady(cb: () -> Unit) { if (ready) cb() else waiting.add(cb) }

    /** Botón "Actualizar bloqueador de YouTube ahora". cb recibe el mensaje para mostrar. */
    fun updateBlocker(c: Context, cb: (String) -> Unit) {
        val ctl = runtime(c).webExtensionController
        whenReady {
            ctl.list().accept({ list ->
                val ub = list?.firstOrNull { it.id == UBLOCK_ID }
                if (ub == null) {
                    ctl.install(UBLOCK_URL).accept({ e -> cb("✓ Bloqueador instalado (versión ${e?.metaData?.version}).") },
                        { cb("No se pudo instalar el bloqueador. Revisá la conexión.") })
                } else {
                    val antes = ub.metaData.version
                    ctl.update(ub).accept({ e ->
                        AppLog.i("uBlock actualizado: $antes → ${e?.metaData?.version}")
                        c.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit().putLong("ubUpd", System.currentTimeMillis()).apply()
                        cb(if (e == null || e.metaData.version == antes) "✓ El bloqueador ya está al día (versión $antes).\nLas listas de filtros se actualizan solas cada pocos días."
                           else "✓ Bloqueador actualizado: $antes → ${e.metaData.version}.")
                    }, { e -> AppLog.e("Actualizar uBlock falló", e); cb("No se pudo actualizar. Revisá la conexión.") })
                }
            }, { cb("No se pudo revisar el bloqueador.") })
        }
    }

    private fun setup(c: Context, rt: GeckoRuntime) {
        val ctl = rt.webExtensionController
        ctl.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension, permissions: Array<String>, origins: Array<String>,
                dataCollectionPermissions: Array<String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> =
                GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, false, false))
        }
        ctl.ensureBuiltIn(HELPER_URI, HELPER_ID).accept({ ext -> helper = ext; AppLog.i("Ayudante listo: ${ext?.metaData?.version}"); done() },
            { e -> AppLog.e("Ayudante no cargó", e); done() })

        val prefs = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        ctl.list().accept({ list ->
            val ub = list?.firstOrNull { it.id == UBLOCK_ID }
            if (ub == null) {
                AppLog.i("Instalando uBlock…")
                ctl.install(UBLOCK_URL).accept({ AppLog.i("uBlock instalado"); done() }, { e -> AppLog.e("uBlock no se instaló", e); done() })
            } else {
                AppLog.i("uBlock ya instalado: ${ub.metaData.version}")
                done()
                val day = 24L * 3600 * 1000   // uBlock se revisa todos los días
                if (System.currentTimeMillis() - prefs.getLong("ubUpd", 0) > day) {
                    prefs.edit().putLong("ubUpd", System.currentTimeMillis()).apply()
                    ctl.update(ub)
                }
            }
        }, { e -> AppLog.e("No se pudo listar extensiones", e); done() })
    }
}

/** YouTube sin anuncios, dentro de la app. */
class YouTubeActivity : Activity() {

    private lateinit var gecko: GeckoView
    private lateinit var bar: android.view.View

    /** Va a la galería sin cortar el video. */
    private fun minimize() {
        AppLog.i("Minimizar (video sigue: ${Gecko.playing})")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }
    private lateinit var loading: TextView
    private var canGoBack = false
    private var fullScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        val d = resources.displayMetrics.density
        val outer = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
        }
        // barra de arriba: minimizar el video y volver a la galería (sigue sonando de fondo)
        bar = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#141414"))
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            addView(TextView(this@YouTubeActivity).apply {
                text = "⌄  Minimizar · Mis juegos"
                setTextColor(Color.WHITE); textSize = 16f
                setPadding((10 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 20 * d; setColor(Color.parseColor("#2A2A2A"))
                }
                setOnClickListener { minimize() }
            })
        }
        outer.addView(bar, android.widget.LinearLayout.LayoutParams(-1, (52 * d).toInt()))
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        outer.addView(root, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        gecko = GeckoView(this)
        root.addView(gecko, FrameLayout.LayoutParams(-1, -1))
        loading = TextView(this).apply {
            text = "Preparando YouTube sin anuncios…\n(la primera vez tarda unos segundos)"
            setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
        }
        root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        setContentView(outer)

        val rt = Gecko.runtime(this)
        val firstTime = Gecko.session == null
        val s = Gecko.session ?: GeckoSession().also { it.open(rt); Gecko.session = it }
        gecko.setSession(s)

        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { this@YouTubeActivity.canGoBack = canGoBack }
            override fun onLocationChange(session: GeckoSession, url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                Gecko.currentUrl = url
                AppLog.i("Dirección: ${url?.take(120)}")
                Music.idFromUrl(url)?.let { onTrack(it) }
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { AppLog.i("Pantalla completa: $fullScreen"); setFull(fullScreen) }
        }
        s.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) { Gecko.media = mediaSession }
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.positionMs = Gecko.currentMs(); Gecko.positionAt = android.os.SystemClock.elapsedRealtime()
                Gecko.media = mediaSession; Gecko.playing = true; AppLog.i("Video: reproduciendo"); PlayerService.show(this@YouTubeActivity)
            }
            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.positionMs = Gecko.currentMs(); Gecko.positionAt = android.os.SystemClock.elapsedRealtime()
                Gecko.playing = false; AppLog.i("Video: pausa"); PlayerService.refresh(this@YouTubeActivity)
            }
            override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
                Gecko.title = meta.title; Gecko.artist = meta.artist
                PlayerService.update()
                meta.artwork?.getBitmap(512)?.accept({ bmp -> Gecko.art = bmp; PlayerService.update() }, { })
            }
            override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) {
                Gecko.durationMs = (state.duration * 1000).toLong()
                Gecko.positionMs = (state.position * 1000).toLong()
                Gecko.positionAt = android.os.SystemClock.elapsedRealtime()
                Gecko.rate = state.playbackRate.toFloat()
                PlayerService.update(full = false)
            }
            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.playing = false; PlayerService.refresh(this@YouTubeActivity)
            }
        }

        Gecko.whenReady {
            runOnUiThread {
                loading.visibility = View.GONE
                Gecko.helper?.let { h ->
                    s.webExtensionController.setMessageDelegate(h, object : WebExtension.MessageDelegate {
                        override fun onConnect(port: WebExtension.Port) {
                            Gecko.port = port; AppLog.i("Ayudante conectado a la página")
                            port.setDelegate(object : WebExtension.PortDelegate {
                                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                                    AppLog.i("Mensaje de la página: ${message.javaClass.simpleName} $message")
                                    val id = (message as? JSONObject)?.optString("id")
                                        ?: (message as? Map<*, *>)?.get("id")?.toString()
                                    if (!id.isNullOrEmpty()) runOnUiThread { onTrack(id) }
                                }
                            })
                        }
                    }, "app")
                }
                val url = intent?.getStringExtra("url")
                if (!url.isNullOrEmpty()) s.loadUri(url)
                else if (firstTime) s.loadUri("https://m.youtube.com")
            }
        }
    }

    private fun setFull(on: Boolean) {
        fullScreen = on
        bar.visibility = if (on) View.GONE else View.VISIBLE
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                if (on) {
                    it.hide(WindowInsets.Type.systemBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else it.show(WindowInsets.Type.systemBars())
            }
        }
        requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                               else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        val s = Gecko.session
        when {
            fullScreen -> s?.exitFullScreen()
            // con un video sonando, Atrás NO navega (eso cortaba el video): vuelve a la galería
            canGoBack && !Gecko.playing -> s?.goBack()
            // volver a la galería SIN cortar el video: sigue sonando de fondo mientras se elige un juego
            else -> minimize()
        }
    }

    // ventanita flotante al salir con un video andando
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AppLog.i("Salida de la app. Reproduciendo=${Gecko.playing}, pantallaCompleta=$fullScreen")
        // Igual que Firefox: la ventanita solo desde pantalla completa (así se ve solo el video y no se traba).
        if (Gecko.playing && fullScreen && Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: Exception) { AppLog.e("No se pudo abrir la ventanita", e) }
        } else if (Gecko.playing && !getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("pipTip", false)) {
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("pipTip", true).apply()
            android.widget.Toast.makeText(this, "Sigue sonando de fondo. Para verlo en ventanita, poné el video en pantalla completa antes de salir.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Llega el id del tema que suena: lo guarda y, si está bloqueado, pasa al siguiente. */
    private fun onTrack(id: String) {
        if (id == Gecko.currentId) return
        Gecko.currentId = id
        AppLog.i("Sonando: $id")
        PlayerService.update()
        if (Music.isBlocked(this, id)) {
            AppLog.i("Tema bloqueado, se saltea: $id")
            gecko.postDelayed({ Gecko.media?.nextTrack() }, 1500)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = intent.getStringExtra("url")
        if (!url.isNullOrEmpty()) Gecko.whenReady { runOnUiThread { Gecko.session?.loadUri(url) } }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        AppLog.i("Ventanita: $isInPictureInPictureMode, vista=${gecko.width}x${gecko.height}")
        gecko.postDelayed({ AppLog.i("Ventanita +1s: vista=${gecko.width}x${gecko.height}, reproduciendo=${Gecko.playing}") }, 1000)
        Gecko.session?.setActive(true)
    }

    override fun onPause() {
        super.onPause()
        Gecko.session?.setActive(true)
    }

    override fun onStop() {
        super.onStop()
        Gecko.session?.setActive(true)   // que no se pause al bloquear la pantalla
    }

    override fun onDestroy() {
        gecko.releaseSession()
        if (!Gecko.playing) PlayerService.stop(this)
        super.onDestroy()
    }
}

/** Notificación de reproductor (carátula, título, barra de tiempo, anterior/play/siguiente),
 *  igual a la de las apps de música. Mantiene sonando el video con la pantalla bloqueada. */
class PlayerService : Service() {
    companion object {
        private const val CH = "player"
        private const val ID = 55
        @Volatile var running = false
        private var instance: PlayerService? = null
        fun show(c: Context) {
            if (instance != null) { update(); return }
            try { c.startForegroundService(Intent(c, PlayerService::class.java)) } catch (_: Exception) {}
        }
        fun refresh(c: Context) { update() }
        fun update(full: Boolean = true) { instance?.let { it.publishState(); if (full) it.publishNotification() } }
        fun stop(c: Context) { c.stopService(Intent(c, PlayerService::class.java)) }
        /** Botón ■ Detener: corta la reproducción de fondo y saca la notificación. */
        fun stopPlayback(c: Context) {
            val i = instance
            if (i != null) i.close() else { Gecko.media?.pause(); clearNowPlaying() }
        }
        fun clearNowPlaying() {
            Gecko.playing = false; Gecko.title = null; Gecko.artist = null; Gecko.art = null; Gecko.media = null
            Gecko.positionMs = 0; Gecko.durationMs = 0
        }
    }

    private lateinit var ms: android.media.session.MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ms = android.media.session.MediaSession(this, "JuegosSinPublicidad").apply {
            setCallback(object : android.media.session.MediaSession.Callback() {
                override fun onPlay() { Gecko.media?.play() }
                override fun onPause() { Gecko.media?.pause() }
                override fun onSkipToNext() { Gecko.media?.nextTrack() }
                override fun onSkipToPrevious() { Gecko.media?.previousTrack() }
                override fun onSeekTo(pos: Long) { Gecko.media?.seekTo(pos / 1000.0, false) }
                override fun onStop() { close() }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    if (action == "stop") close()
                    if (action == "dislike") Music.dislikeCurrent(this@PlayerService)
                    if (action == "like") toggleLike()
                }
            })
            setSessionActivity(PendingIntent.getActivity(this@PlayerService, 3,
                Intent(this@PlayerService, MusicActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE))
            isActive = true
        }
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() }
            "next" -> Gecko.media?.nextTrack()
            "prev" -> Gecko.media?.previousTrack()
            "close" -> { close(); return START_NOT_STICKY }
            "dislike" -> Music.dislikeCurrent(this)
            "like" -> toggleLike()
        }
        running = true
        publishState()
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, n)
        return START_NOT_STICKY
    }

    private fun liked() = Music.current()?.let { Music.isFavorite(this, it.id) } ?: false

    private fun toggleLike() {
        Music.current()?.let { Music.toggleFavorite(this, it) }
        publishState(); publishNotification()
    }

    fun close() {
        AppLog.i("Detener reproducción de fondo")
        Gecko.media?.pause()
        clearNowPlaying()
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun publishState() {
        val meta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, Gecko.title ?: "YouTube sin anuncios")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, Gecko.artist ?: "")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, Gecko.durationMs)
        Gecko.art?.let { meta.putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        ms.setMetadata(meta.build())
        ms.setPlaybackState(St.Builder()
            .setActions(St.ACTION_PLAY or St.ACTION_PAUSE or St.ACTION_PLAY_PAUSE or St.ACTION_SKIP_TO_NEXT or
                St.ACTION_SKIP_TO_PREVIOUS or St.ACTION_SEEK_TO or St.ACTION_STOP)
            .setState(if (Gecko.playing) St.STATE_PLAYING else St.STATE_PAUSED, Gecko.positionMs,
                if (Gecko.playing) Gecko.rate else 0f)
            .addCustomAction(St.CustomAction.Builder("like", if (liked()) "Quitar de Me gusta" else "Me gusta",
                if (liked()) R.drawable.ic_like else R.drawable.ic_like_outline).build())
            .addCustomAction(St.CustomAction.Builder("stop", "Detener", R.drawable.ic_stop).build())
            .build())
    }

    // Junta varios cambios seguidos (título, imagen, play) en una sola actualización: Android limita a ~5 por segundo.
    private val notifHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var notifPending = false
    fun publishNotification() {
        if (!running || notifPending) return
        notifPending = true
        notifHandler.postDelayed({
            notifPending = false
            if (running) getSystemService(NotificationManager::class.java).notify(ID, buildNotification())
        }, 400)
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Reproducción", NotificationManager.IMPORTANCE_LOW))
        fun pi(action: String, code: Int) = PendingIntent.getService(this, code,
            Intent(this, PlayerService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        fun act(icon: Int, label: String, action: String, code: Int) =
            Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, pi(action, code)).build()
        return Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(Gecko.title ?: "YouTube sin anuncios")
            .setContentText(Gecko.artist ?: "")
            .setLargeIcon(Gecko.art)
            .setContentIntent(ms.controller.sessionActivity)
            .setDeleteIntent(pi("close", 4))
            .setOngoing(Gecko.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(act(android.R.drawable.ic_media_previous, "Anterior", "prev", 5))
            .addAction(if (Gecko.playing) act(android.R.drawable.ic_media_pause, "Pausar", "toggle", 1)
                       else act(android.R.drawable.ic_media_play, "Reproducir", "toggle", 1))
            .addAction(act(android.R.drawable.ic_media_next, "Siguiente", "next", 6))
            .addAction(act(if (liked()) R.drawable.ic_like else R.drawable.ic_like_outline, "Me gusta", "like", 7))
            .addAction(act(R.drawable.ic_stop, "Detener", "close", 2))
            .setStyle(Notification.MediaStyle().setMediaSession(ms.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onDestroy() {
        running = false
        instance = null
        try { ms.isActive = false; ms.release() } catch (_: Exception) {}
        super.onDestroy()
    }
}
