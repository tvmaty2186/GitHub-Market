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
                val week = 7L * 24 * 3600 * 1000
                if (System.currentTimeMillis() - prefs.getLong("ubUpd", 0) > week) {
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
    private lateinit var loading: TextView
    private var canGoBack = false
    private var fullScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        gecko = GeckoView(this)
        root.addView(gecko, FrameLayout.LayoutParams(-1, -1))
        loading = TextView(this).apply {
            text = "Preparando YouTube sin anuncios…\n(la primera vez tarda unos segundos)"
            setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
        }
        root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        val rt = Gecko.runtime(this)
        val firstTime = Gecko.session == null
        val s = Gecko.session ?: GeckoSession().also { it.open(rt); Gecko.session = it }
        gecko.setSession(s)

        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { this@YouTubeActivity.canGoBack = canGoBack }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { AppLog.i("Pantalla completa: $fullScreen"); setFull(fullScreen) }
        }
        s.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) { Gecko.media = mediaSession }
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.media = mediaSession; Gecko.playing = true; AppLog.i("Video: reproduciendo"); PlayerService.show(this@YouTubeActivity)
            }
            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                Gecko.playing = false; AppLog.i("Video: pausa"); PlayerService.refresh(this@YouTubeActivity)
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
                        override fun onConnect(port: WebExtension.Port) { Gecko.port = port; AppLog.i("Ayudante conectado a la página") }
                    }, "app")
                }
                if (firstTime) s.loadUri("https://m.youtube.com")
            }
        }
    }

    private fun setFull(on: Boolean) {
        fullScreen = on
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
            canGoBack -> s?.goBack()
            else -> { Gecko.media?.pause(); @Suppress("DEPRECATION") super.onBackPressed() }
        }
    }

    // ventanita flotante al salir con un video andando
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AppLog.i("Salida de la app. Reproduciendo=${Gecko.playing}, puerto=${Gecko.port != null}, vista=${gecko.width}x${gecko.height}")
        if (Gecko.playing && Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: Exception) { AppLog.e("No se pudo abrir la ventanita", e) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        AppLog.i("Ventanita: $isInPictureInPictureMode, vista=${gecko.width}x${gecko.height}, puerto=${Gecko.port != null}")
        gecko.postDelayed({ AppLog.i("Ventanita +1s: vista=${gecko.width}x${gecko.height}, reproduciendo=${Gecko.playing}") }, 1000)
        val s = Gecko.session
        // que el motor siga activo, con foco y redibuje al tamaño de la ventanita
        s?.setActive(true)
        s?.setFocused(true)
        try { Gecko.port?.postMessage(JSONObject().put("pip", isInPictureInPictureMode)) } catch (_: Exception) {}
        gecko.requestLayout()
        if (isInPictureInPictureMode) {
            gecko.postDelayed({ Gecko.media?.play(); gecko.requestLayout(); gecko.invalidate() }, 500)
            gecko.postDelayed({ Gecko.media?.play() }, 1500)
        }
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

/** Aviso con Pausar/Reproducir para que siga sonando con la pantalla bloqueada. */
class PlayerService : Service() {
    companion object {
        private const val CH = "player"
        private const val ID = 55
        fun show(c: Context) {
            try { c.startForegroundService(Intent(c, PlayerService::class.java)) } catch (_: Exception) {}
        }
        fun refresh(c: Context) { if (running) show(c) }
        fun stop(c: Context) { c.stopService(Intent(c, PlayerService::class.java)) }
        @Volatile var running = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() }
            "close" -> { Gecko.media?.pause(); running = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        }
        running = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Reproducción", NotificationManager.IMPORTANCE_LOW))
        fun pi(action: String, code: Int) = PendingIntent.getService(this, code,
            Intent(this, PlayerService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 3, Intent(this, YouTubeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("YouTube sin anuncios")
            .setContentText(if (Gecko.playing) "Reproduciendo" else "En pausa")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (Gecko.playing) "⏸ Pausar" else "▶ Reproducir", pi("toggle", 1)).build())
            .addAction(Notification.Action.Builder(null, "✕ Cerrar", pi("close", 2)).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, n)
        return START_NOT_STICKY
    }

    override fun onDestroy() { running = false; super.onDestroy() }
}
