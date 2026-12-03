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
    val APK_URL = BASE + (if (BuildConfig.TV) "JuegosSinPublicidad-TV.apk" else "JuegosSinPublicidad.apk")
    private const val VERSION_URL = BASE + "version-tv.txt"

    @Volatile private var lastCheck = 0L

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(5) {  // sigue redirecciones de GitHub a mano
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.useCaches = false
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

    fun versionName(a: Activity): String = a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: ""

    /** Automático: como mucho cada 10 minutos (la app queda viva en segundo plano por la VPN).
     *  Manual (botón): siempre, y avisa si ya está al día. */
    fun check(a: Activity, manual: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheck < 10 * 60 * 1000) return
        lastCheck = now
        if (manual) android.widget.Toast.makeText(a, "Buscando actualizaciones…", android.widget.Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val c = open(VERSION_URL + "?t=" + now)   // evita respuestas guardadas en caché
                val latest = c.inputStream.bufferedReader().readText().trim().toLong()
                c.disconnect()
                a.runOnUiThread {
                    if (latest > myVersion(a)) offer(a)
                    else if (manual) AlertDialog.Builder(a).setMessage("✓ Ya tenés la última versión (${versionName(a)}).")
                        .setPositiveButton("OK", null).show()
                }
            } catch (e: Exception) {
                AppLog.e("Buscar actualización falló", e)
                if (manual) a.runOnUiThread {
                    AlertDialog.Builder(a).setMessage("No se pudo buscar actualizaciones. Revisá la conexión.")
                        .setPositiveButton("OK", null).show()
                }
            }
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
                val c = open(APK_URL + "?t=" + System.currentTimeMillis())   // evita bajar una copia vieja guardada
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                c.disconnect()
                f.length() > 100_000
            } catch (e: Exception) { AppLog.e("Descarga de actualización falló", e); false }
            a.runOnUiThread {
                dlg.dismiss()
                if (!ok) {
                    AlertDialog.Builder(a).setMessage("No se pudo descargar. Revisá la conexión y probá de nuevo.")
                        .setPositiveButton("OK", null).show()
                    return@runOnUiThread
                }
                // Si GitHub todavía entrega la versión anterior (recién publicada), no instalar lo mismo otra vez.
                @Suppress("DEPRECATION")
                val got = a.packageManager.getPackageArchiveInfo(f.path, 0)?.let {
                    if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
                } ?: 0L
                if (got in 1..myVersion(a)) {
                    AppLog.i("Actualización: el archivo bajado es la misma versión ($got)")
                    AlertDialog.Builder(a).setMessage("La versión nueva se está terminando de publicar. Probá de nuevo en unos minutos.")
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

    /** Contador anónimo: una descarga por día de un archivo fijo. No manda ningún dato del celular. */
    fun ping(a: Activity) {
        val prefs = a.getSharedPreferences("cfg", android.content.Context.MODE_PRIVATE)
        val hoy = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        if (prefs.getString("pingDia", "") == hoy) return
        Thread {
            try {
                val c = open("https://github.com/tvmaty2186/GitHub-Market/releases/download/contador/ping.txt")
                if (c.responseCode == 200) { c.inputStream.use { it.readBytes() }; prefs.edit().putString("pingDia", hoy).apply() }
                c.disconnect()
            } catch (_: Exception) { }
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
