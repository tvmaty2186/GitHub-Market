package ar.maty.juegossinpublicidad

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.android.AdbMdns
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Modo técnico": la app se conecta a sí misma por Depuración inalámbrica (como una PC con ADB).
 * - Una sola vez: se vincula con el código de 6 números y se da a sí misma el permiso
 *   WRITE_SECURE_SETTINGS, que queda guardado aunque se reinicie el celular.
 * - Después: prende la Depuración inalámbrica sola, borra la caché y la vuelve a apagar.
 */
object AdbTools {

    private const val CHANNEL = "tecnico"
    private const val NOTIF_ID = 77

    // ---------- claves de "la PC" (la propia app) ----------

    private class Manager(ctx: Context) : AbsAdbConnectionManager() {
        private val key: PrivateKey
        private val cert: Certificate

        init {
            api = Build.VERSION.SDK_INT
            val kf = File(ctx.filesDir, "adb.key")
            val cf = File(ctx.filesDir, "adb.crt")
            if (kf.exists() && cf.exists()) {
                key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
                cert = cf.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            } else {
                val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val name = X500Name("CN=Juegos sin publicidad")
                val now = System.currentTimeMillis()
                val holder = JcaX509v3CertificateBuilder(
                    name, BigInteger.valueOf(now), Date(now - 86_400_000L),
                    Date(now + 30L * 365 * 86_400_000L), name, kp.public
                ).build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private))
                key = kp.private
                cert = JcaX509CertificateConverter().getCertificate(holder)
                kf.writeBytes(key.encoded)
                cf.writeBytes(cert.encoded)
            }
        }

        override fun getPrivateKey() = key
        override fun getCertificate() = cert
        override fun getDeviceName() = "JuegosSinPublicidad"
    }

    @Volatile private var mgr: Manager? = null
    private fun manager(ctx: Context) = mgr ?: synchronized(this) { mgr ?: Manager(ctx).also { mgr = it } }

    private fun shell(m: AbsAdbConnectionManager, cmd: String): String =
        m.openStream("shell:$cmd").use { s -> s.openInputStream().bufferedReader().readText() }

    // ---------- estado ----------

    fun supported() = Build.VERSION.SDK_INT >= 30

    fun ready(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun onWifi(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    // ---------- limpieza (ya configurado) ----------

    /** Devuelve un mensaje para mostrar. Bloquea: llamar desde un hilo. */
    fun clean(ctx: Context, games: Collection<String>): String {
        val cr = ctx.contentResolver
        val prev = Settings.Global.getInt(cr, "adb_wifi_enabled", 0)
        return try {
            Settings.Global.putInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            val m = manager(ctx)
            if (!m.isConnected) m.autoConnect(ctx, 25_000)
            shell(m, "pm trim-caches 999G")
            for (g in games) shell(m, "rm -rf /sdcard/Android/data/$g/cache/*")
            try { m.disconnect() } catch (_: Exception) {}
            "✓ Listo. Se borró la caché de todos los juegos."
        } catch (e: AdbPairingRequiredException) {
            "Se perdió la vinculación. Tocá \"Configurar limpieza automática\" de nuevo."
        } catch (e: Exception) {
            "No se pudo conectar (${e.message ?: e.javaClass.simpleName}). " +
                "Revisá que estés conectado a un WiFi y que, si apareció un aviso de depuración, hayas tocado \"Permitir\"."
        } finally {
            if (prev == 0) try { Settings.Global.putInt(cr, "adb_wifi_enabled", 0) } catch (_: Exception) {}
        }
    }

    // ---------- vinculación (una sola vez) ----------

    private fun findPairingPort(ctx: Context): Pair<String, Int>? {
        var found: Pair<String, Int>? = null
        val latch = CountDownLatch(1)
        val md = AdbMdns(ctx, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { host, port ->
            if (host != null && port > 0) { found = host.hostAddress!! to port; latch.countDown() }
        }
        md.start()
        latch.await(10, TimeUnit.SECONDS)
        md.stop()
        return found
    }

    fun pairAndGrant(ctx: Context, code: String): String {
        return try {
            val (host, port) = findPairingPort(ctx)
                ?: return "No encontré la pantalla de vinculación. Dejá abierto el código en Ajustes y volvé a escribirlo."
            val m = manager(ctx)
            m.pair(host, port, code)
            m.autoConnect(ctx, 20_000)
            shell(m, "pm grant ${ctx.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}")
            try { m.disconnect() } catch (_: Exception) {}
            if (ready(ctx)) "✓ Vinculado. Ya podés volver a la app y tocar \"Limpiar caché\"."
            else "Se vinculó pero no se pudo dar el permiso. Probá de nuevo."
        } catch (e: Exception) {
            "No se pudo vincular (${e.message ?: e.javaClass.simpleName}). Revisá el código y probá de nuevo."
        }
    }

    // ---------- aviso para escribir el código ----------

    fun showCodeNotification(ctx: Context, text: String? = null) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Modo técnico", NotificationManager.IMPORTANCE_HIGH))
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Juegos sin publicidad")
            .setAutoCancel(text != null)
        if (text == null) {
            val ri = RemoteInput.Builder("code").setLabel("Código de 6 números").build()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, PairReceiver::class.java), flags)
            b.setContentText("Tocá \"Escribir código\" y poné el código de 6 números que muestra Ajustes.")
                .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_launcher), "Escribir código", pi)
                    .addRemoteInput(ri).build())
        } else {
            b.setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        }
        nm.notify(NOTIF_ID, b.build())
    }
}

/** Recibe el código escrito en el aviso y hace la vinculación. */
class PairReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val code = RemoteInput.getResultsFromIntent(i)?.getCharSequence("code")?.toString()?.filter { it.isDigit() }
        if (code.isNullOrEmpty()) return
        val ctx = c.applicationContext
        AdbTools.showCodeNotification(ctx, "Vinculando…")
        val pr = goAsync()
        Thread {
            val msg = AdbTools.pairAndGrant(ctx, code)
            AdbTools.showCodeNotification(ctx, msg)
            pr.finish()
        }.start()
    }
}
