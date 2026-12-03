package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Arranca el registro y el captador de cierres inesperados apenas abre la app. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.install(this)
        Yt.init(this)
        Tele.init(this)
    }
}

/** Registro de lo que hace la app + cierres inesperados + log del sistema, para mandar como reporte. */
object AppLog {
    private const val TAG = "JuegosSP"
    private val buf = java.util.ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private lateinit var crashFile: File

    fun install(app: Application) {
        crashFile = File(app.filesDir, "ultimo_error.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                crashFile.writeText("Cierre inesperado ${Date()} en hilo ${t.name}\n" + Log.getStackTraceString(e))
            } catch (_: Exception) {}
            prev?.uncaughtException(t, e)
        }
        i("App iniciada, versión " + try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        } catch (_: Exception) { "?" })
    }

    fun i(msg: String) {
        Log.i(TAG, msg)
        synchronized(buf) {
            buf.addLast(fmt.format(Date()) + "  " + msg)
            while (buf.size > 500) buf.removeFirst()
        }
    }

    fun e(msg: String, t: Throwable? = null) = i("ERROR: $msg" + (t?.let { " → " + Log.getStackTraceString(it) } ?: ""))

    private fun logcat(): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "1500", "-v", "time"))
        p.inputStream.bufferedReader().readText()
    } catch (e: Exception) { "(no se pudo leer el log del sistema: ${e.message})" }

    fun build(c: Context): String {
        val sb = StringBuilder()
        sb.append("=== REPORTE FreePlay ===\n")
        sb.append("Fecha: ${Date()}\n")
        sb.append("Versión app: ").append(try { c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (_: Exception) { "?" }).append('\n')
        sb.append("Celular: ${Build.MANUFACTURER} ${Build.MODEL} — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Protección VPN: ${if (BlockerVpnService.running) "encendida" else "apagada"}\n")
        sb.append("Juegos en galería: ${Config.games(c).size}\n\n")
        if (::crashFile.isInitialized && crashFile.exists()) sb.append("=== ÚLTIMO CIERRE INESPERADO ===\n").append(crashFile.readText()).append("\n\n")
        sb.append("=== REGISTRO DE LA APP ===\n")
        synchronized(buf) { buf.forEach { sb.append(it).append('\n') } }
        sb.append("\n=== LOG DEL SISTEMA (solo de esta app) ===\n").append(logcat())
        return sb.toString()
    }

    /** Diagnóstico en letra grande para sacarle una foto a la tele (no se envía nada). */
    fun showBig(a: Activity) {
        val lines = synchronized(buf) { buf.toList() }.takeLast(28)
        val head = "Versión " + (try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (_: Exception) { "?" }) +
            " · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n" +
            "Motor: ${Engine.detalle.ifBlank { "-" }} · Fuente: ${Fuente.ultimoTipo.ifBlank { "-" }}\n\n"
        val tv = TextView(a).apply {
            text = head + lines.joinToString("\n").ifEmpty { "(sin registros: probá buscar o reproducir algo y volvé)" }
            textSize = 15f; setTextColor(android.graphics.Color.WHITE); setPadding(40, 30, 40, 30)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        AlertDialog.Builder(a).setTitle("Diagnóstico: sacale una foto")
            .setView(ScrollView(a).apply { addView(tv) }).setPositiveButton("Cerrar", null).show()
    }

    /** Pantalla de reporte: ver, copiar o compartir como archivo. */
    fun show(a: Activity) {
        Toast.makeText(a, "Armando el reporte…", Toast.LENGTH_SHORT).show()
        Thread {
            val text = build(a)
            val f = File(a.cacheDir, "reporte_juegos_sin_publicidad.txt").apply { writeText(text) }
            a.runOnUiThread {
                val tv = TextView(a).apply {
                    this.text = text.takeLast(20000); textSize = 11f; setTextIsSelectable(true); setTextColor(android.graphics.Color.parseColor("#DDDDDD"))
                    setPadding(30, 20, 30, 20)
                }
                AlertDialog.Builder(a)
                    .setTitle("Reporte de errores")
                    .setView(ScrollView(a).apply { addView(tv) })
                    .setPositiveButton("Compartir archivo") { _, _ ->
                        val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
                        a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .putExtra(Intent.EXTRA_SUBJECT, "Reporte FreePlay")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Mandar reporte"))
                    }
                    .setNeutralButton("Copiar") { _, _ ->
                        (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("reporte", text.takeLast(60000)))
                        Toast.makeText(a, "Copiado. Pegalo en el chat.", Toast.LENGTH_LONG).show()
                    }
                    .setNegativeButton("Cerrar", null)
                    .show()
            }
        }.start()
    }
}
