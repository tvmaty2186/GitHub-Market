package ar.maty.juegossinpublicidad

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Notificación de reproductor (carátula, título, barra de tiempo, anterior/play/siguiente),
 *  igual a la de las apps de música. Mantiene sonando con la pantalla bloqueada. */
class PlayerService : Service() {
    companion object {
        private const val CH = "player"
        private const val ID = 55
        @Volatile var running = false
        private var instance: PlayerService? = null
        fun show(c: Context) {
            if (instance != null) { update(); return }
            try { c.startForegroundService(Intent(c, PlayerService::class.java)) } catch (e: Exception) { AppLog.e("Notificación", e) }
        }
        fun update(full: Boolean = true) { instance?.let { it.publishState(); if (full) it.publishNotification() } }
        fun stop(c: Context) { c.stopService(Intent(c, PlayerService::class.java)) }
        /** Botón ■ Detener: corta la reproducción de fondo y saca la notificación. */
        fun stopPlayback(c: Context) {
            val i = instance
            if (i != null) i.close() else { Engine.stop(); Foco.release(c) }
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
        Engine.stop()
        Foco.release(this)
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
        // Tocar la notificación abre la pantalla de lo que suena (música o video).
        val abrir = PendingIntent.getActivity(this, 9,
            Intent(this, if (Engine.music) MusicActivity::class.java else YouTubeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(Engine.title ?: "FreePlay")
            .setContentText(Engine.artist ?: "")
            .setLargeIcon(Engine.art)
            .setContentIntent(abrir)
            .setDeleteIntent(pi("close", 4))
            .setOngoing(Engine.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(act(android.R.drawable.ic_media_previous, "Anterior", "prev", 5))
            .addAction(if (Engine.playing) act(android.R.drawable.ic_media_pause, "Pausar", "toggle", 1)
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
