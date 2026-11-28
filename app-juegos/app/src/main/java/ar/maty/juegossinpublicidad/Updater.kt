package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Busca versión nueva en GitHub al abrir la app y ofrece descargarla e instalarla. */
object Updater {
    private const val BASE = "https://github.com/tvmaty2186/GitHub-Market/releases/download/apk-juegos/"
    const val APK_URL = BASE + "JuegosSinPublicidad.apk"
    private const val VERSION_URL = BASE + "version.txt"

    @Volatile private var checked = false

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(5) {  // sigue redirecciones de GitHub a mano
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 10000; c.readTimeout = 30000
            val code = c.responseCode
            if (code in 300..399) { u = URL(u, c.getHeaderField("Location")); c.disconnect() } else return c
        }
        throw java.io.IOException("Demasiadas redirecciones")
    }

    private fun myVersion(a: Activity): Long {
        val pi = a.packageManager.getPackageInfo(a.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    fun check(a: Activity) {
        if (checked) return
        checked = true
        Thread {
            try {
                val c = open(VERSION_URL)
                val latest = c.inputStream.bufferedReader().readText().trim().toLong()
                c.disconnect()
                if (latest > myVersion(a)) a.runOnUiThread { offer(a) }
            } catch (_: Exception) { /* sin internet: se revisa la próxima vez */ }
        }.start()
    }

    private fun offer(a: Activity) {
        if (a.isFinishing) return
        AlertDialog.Builder(a)
            .setTitle("Hay una versión nueva")
            .setMessage("Hay una actualización de Juegos sin publicidad. ¿La descargo e instalo ahora?")
            .setPositiveButton("Actualizar") { _, _ -> download(a) }
            .setNegativeButton("Más tarde", null)
            .show()
    }

    private fun download(a: Activity) {
        val dlg = AlertDialog.Builder(a).setMessage("Descargando la actualización…").setCancelable(false).show()
        Thread {
            val f = File(a.cacheDir, "actualizacion.apk")
            val ok = try {
                val c = open(APK_URL)
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                c.disconnect()
                f.length() > 100_000
            } catch (_: Exception) { false }
            a.runOnUiThread {
                dlg.dismiss()
                if (!ok) {
                    AlertDialog.Builder(a).setMessage("No se pudo descargar. Revisá la conexión y probá de nuevo.")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
                a.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }.start()
    }

    fun share(a: Activity) {
        val text = "Te paso \"Juegos sin publicidad\": una app gratis para jugar sin anuncios. Bloquea la publicidad " +
            "de los juegos (incluida la de adultos y apuestas). WhatsApp y las llamadas siguen andando normal.\n\n" +
            "Descargala desde el celular acá:\n$APK_URL\n\n" +
            "Al instalarla, si el celular pregunta, tocá \"Permitir\" / \"Instalar de todas formas\"."
        a.startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
            "Compartir la app"))
    }
}
