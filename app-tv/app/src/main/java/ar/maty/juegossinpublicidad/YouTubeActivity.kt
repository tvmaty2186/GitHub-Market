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
    /** Dirección de lo último que sonó, y lo que se cortó al cambiar de YouTube a Music (o al revés) para poder seguirlo. */
    var playUrl: String? = null
    class Resume(val url: String, val title: String, val music: Boolean)
    var resume: Resume? = null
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

    fun runtime(c: Context): GeckoRuntime = runtime ?: GeckoRuntime.create(c.applicationContext, Tv.settings(c.applicationContext)).also {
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

    companion object { @Volatile var inPip = false }
    private lateinit var gecko: GeckoView
    private lateinit var bar: android.view.View

    /** Va a la galería sin cortar el video. */
    private fun minimize() {
        AppLog.i("Minimizar (video sigue: ${Gecko.playing})")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }
    private lateinit var loading: TextView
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
            if (Tv.on) addView(TextView(this@YouTubeActivity).apply {
                text = "YouTube común"
                setTextColor(Color.WHITE); textSize = 16f
                setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 20 * d; setColor(Color.parseColor("#2A2A2A"))
                }
                layoutParams = android.widget.LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (10 * d).toInt() }
                setOnClickListener { Engine.load(this@YouTubeActivity, Tv.YT_COMUN) }
            })
        }
        outer.addView(bar, android.widget.LinearLayout.LayoutParams(-1, (52 * d).toInt()))
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        outer.addView(root, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        gecko = GeckoView(this)
        // En muchos televisores la placa de video dibuja mal la ventana común (cuadros blancos y negros).
        if (Tv.on) {
            gecko.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
            bar.visibility = View.GONE
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            avisoView = TextView(this).apply {
                setTextColor(Color.WHITE); textSize = 26f; visibility = View.GONE
                setPadding((24 * d).toInt(), (12 * d).toInt(), (24 * d).toInt(), (12 * d).toInt())
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 16 * d; setColor(0xCC000000.toInt()) }
            }
        }
        root.addView(gecko, FrameLayout.LayoutParams(-1, -1))
        avisoView?.let { root.addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins((32 * d).toInt(), (32 * d).toInt(), (32 * d).toInt(), 0) }) }
        loading = TextView(this).apply {
            text = "Preparando YouTube sin anuncios…\n(la primera vez tarda unos segundos)"
            setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
        }
        root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        setContentView(outer)

        val firstTime = Gecko.session == null
        val s = Engine.session(this)
        Engine.attach(gecko, false)
        Engine.onFullScreen = { AppLog.i("Pantalla completa: $it"); setFull(it) }

        Gecko.whenReady {
            runOnUiThread {
                loading.visibility = View.GONE
                val url = intent?.getStringExtra("url")
                if (!url.isNullOrEmpty()) { Tv.prep(s, url); s.loadUri(url) }
                else if (firstTime) {
                    Tv.prep(s, Tv.ytHome()); s.loadUri(Tv.ytHome())
                    // Si la pantalla de TV no arranca, pasa sola a la versión común.
                    if (Tv.on) gecko.postDelayed({
                        if (Gecko.currentUrl?.contains("youtube.com/tv") != true) {
                            AppLog.i("TV: la pantalla de YouTube TV no cargó, paso a la común")
                            Engine.load(this, Tv.YT_COMUN)
                        }
                    }, 20000)
                }
            }
        }
    }

    private fun setFull(on: Boolean) {
        fullScreen = on
        bar.visibility = if (on || inPip || Tv.on) View.GONE else View.VISIBLE
        if (inPip) return   // en la ventanita no se toca nada más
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

    /** Control remoto en la tele: OK pausa, izquierda/derecha atrasan/adelantan 10 segundos. */
    /** ¿Está abierta la pantalla de YouTube para TV? Ahí las teclas del control las maneja la página. */
    private fun ytTv() = Gecko.currentUrl?.contains("youtube.com/tv") == true
    private var lastBack = 0L

    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (Tv.on && ytTv()) {
            if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                if (e.action == android.view.KeyEvent.ACTION_UP) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastBack < 1500) { Gecko.media?.pause(); finish() }
                    else {
                        lastBack = now
                        // Atrás = tecla Escape para la página (así vuelve en sus menús)
                        gecko.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ESCAPE))
                        gecko.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ESCAPE))
                        aviso("Atrás otra vez para salir")
                    }
                }
                return true
            }
            if (!gecko.hasFocus()) gecko.requestFocus()
            return super.dispatchKeyEvent(e)
        }
        if (Tv.on && e.action == android.view.KeyEvent.ACTION_DOWN) {
            val m = Gecko.media
            when (e.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_SPACE -> {
                    if (m != null) { if (Gecko.playing) m.pause() else m.play(); aviso(if (Gecko.playing) "Pausa" else "Play") }
                    return true
                }
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    m?.seekTo(((Gecko.currentMs() / 1000.0) - 10).coerceAtLeast(0.0), false); aviso("Atrás 10 s"); return true
                }
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    m?.seekTo((Gecko.currentMs() / 1000.0) + 10, false); aviso("Adelante 10 s"); return true
                }
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> { Engine.next(); return true }
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Engine.prev(); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private var avisoView: TextView? = null
    private fun aviso(s: String) {
        val v = avisoView ?: return
        v.text = s; v.visibility = View.VISIBLE
        v.removeCallbacks(ocultarAviso); v.postDelayed(ocultarAviso, 1500)
    }
    private val ocultarAviso = Runnable { avisoView?.visibility = View.GONE }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        if (Tv.on) { Gecko.media?.pause(); finish(); return }
        val s = Gecko.session
        when {
            fullScreen -> s?.exitFullScreen()
            // con un video sonando, Atrás NO navega (eso cortaba el video): vuelve a la galería
            Engine.canGoBack && !Gecko.playing -> s?.goBack()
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = intent.getStringExtra("url")
        if (!url.isNullOrEmpty()) Engine.load(this, url)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        Engine.setMini(isInPictureInPictureMode)   // ventanita: solo el video, y que YouTube no lo pause solo
        // en la ventanita no va la barra de arriba
        bar.visibility = if (isInPictureInPictureMode || fullScreen || Tv.on) View.GONE else View.VISIBLE
        AppLog.i("Ventanita: $isInPictureInPictureMode, vista=${gecko.width}x${gecko.height}")
        gecko.postDelayed({ AppLog.i("Ventanita +1s: vista=${gecko.width}x${gecko.height}, reproduciendo=${Gecko.playing}") }, 1000)
        Gecko.session?.setActive(true)
    }

    override fun onResume() {
        super.onResume()
        Engine.attach(gecko, false)   // si la galería lo tenía en miniatura, vuelve acá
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
        Engine.onFullScreen = null
        Engine.detach(gecko)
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
            if (i != null) i.close() else { Engine.pause(); Foco.release(c); clearNowPlaying() }
        }
        fun clearNowPlaying() {
            Gecko.playing = false; Gecko.title = null; Gecko.artist = null; Gecko.art = null; Gecko.media = null
            Gecko.positionMs = 0; Gecko.durationMs = 0
        }
    }

    private val ms get() = MediaHub.session(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> Engine.toggle()
            "next" -> Engine.next()
            "prev" -> Engine.prev()
            "close" -> { close(); return START_NOT_STICKY }
            "dislike" -> Music.dislikeCurrent(this)
            "like" -> toggleLike()
            "block" -> Music.blockCurrentVideo(this)
        }
        running = true
        publishState()
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, n)
        return START_NOT_STICKY
    }

    private fun liked() = MediaHub.liked(this)

    private fun toggleLike() {
        Music.current()?.let { Music.toggleFavorite(this, it) }
        publishState(); publishNotification()
    }

    fun close() {
        AppLog.i("Detener reproducción de fondo")
        Gecko.resume = null
        Engine.pause()
        Foco.release(this)
        clearNowPlaying()
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun publishState() = MediaHub.publish(this)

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
            .apply { if (Music.isMusic()) addAction(act(if (liked()) R.drawable.ic_like else R.drawable.ic_like_outline, "Me gusta", "like", 7)) }
            .addAction(act(R.drawable.ic_stop, "Detener", "close", 2))
            .setStyle(Notification.MediaStyle().setMediaSession(ms.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onDestroy() {
        running = false
        instance = null
        MediaHub.publish(this)
        super.onDestroy()
    }
}
