package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Reporte de errores de la tele para levantarlo con el celular: muestra un QR con una dirección
 * del WiFi de la casa (la tele sirve el reporte directo, no se sube a internet). Solo funciona
 * mientras el cartel está abierto y con una clave al azar en la dirección.
 */
object ReporteQr {
    private var server: ServerSocket? = null

    fun show(a: Activity) {
        val ip = localIp(a)
        if (ip == null) {
            AlertDialog.Builder(a).setMessage("La tele no está conectada a una red. Conectala al WiFi y probá de nuevo.")
                .setPositiveButton("Cerrar", null).show()
            return
        }
        val report = AppLog.build(a)
        val key = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val ss = try { ServerSocket(0) } catch (e: Exception) { AppLog.e("Reporte QR: no se pudo abrir", e); return }
        stop(); server = ss
        val url = "http://$ip:${ss.localPort}/$key"
        AppLog.i("Reporte QR abierto en la red de la casa")
        Thread { serve(ss, key, report) }.start()

        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (8 * d).toInt())
        }
        box.addView(ImageView(a).apply { setImageBitmap(qr(url, (300 * d).toInt())) },
            LinearLayout.LayoutParams((300 * d).toInt(), (300 * d).toInt()))
        box.addView(TextView(a).apply {
            text = "Escaneá este código con la cámara del celular (tiene que estar en el mismo WiFi que la tele).\n" +
                "Se abre el reporte: tocá \"Descargar\" y mandáselo a Claude.\n\nSi no abre, escribí en el navegador del celular:\n$url"
            textSize = 16f; gravity = Gravity.CENTER; setPadding(0, (16 * d).toInt(), 0, 0)
        })
        AlertDialog.Builder(a).setTitle("Reporte de errores").setView(box)
            .setPositiveButton("Cerrar") { _, _ -> stop() }
            .setOnDismissListener { stop() }
            .show()
    }

    fun stop() { try { server?.close() } catch (_: Exception) {}; server = null }

    private fun serve(ss: ServerSocket, key: String, report: String) {
        while (!ss.isClosed) {
            val s: Socket = try { ss.accept() } catch (_: Exception) { return }
            Thread { try { handle(s, key, report) } catch (_: Exception) {} finally { try { s.close() } catch (_: Exception) {} } }.start()
        }
    }

    private fun handle(s: Socket, key: String, report: String) {
        s.soTimeout = 10000
        val line = s.getInputStream().bufferedReader().readLine() ?: return
        val path = line.split(" ").getOrNull(1) ?: "/"
        val out = s.getOutputStream()
        fun send(code: String, type: String, body: ByteArray, extra: String = "") {
            out.write(("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n$extra" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(body); out.flush()
        }
        when (path) {
            "/$key" -> {
                val esc = report.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                val html = """<!DOCTYPE html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Reporte de la tele</title>
<style>body{font-family:sans-serif;margin:16px;background:#111;color:#eee}
a.b{display:block;text-align:center;background:#ff0033;color:#fff;font-size:20px;padding:16px;border-radius:14px;text-decoration:none;margin:12px 0}
pre{white-space:pre-wrap;font-size:11px;background:#000;padding:10px;border-radius:8px}</style></head><body>
<h2>Reporte de errores de la tele</h2>
<a class="b" href="/$key/reporte_tv.txt">Descargar reporte</a>
<p>Después mandá el archivo descargado en el chat con Claude.</p>
<pre>$esc</pre></body></html>"""
                send("200 OK", "text/html; charset=utf-8", html.toByteArray())
            }
            "/$key/reporte_tv.txt" -> send("200 OK", "text/plain; charset=utf-8", report.toByteArray(),
                "Content-Disposition: attachment; filename=\"reporte_tv.txt\"\r\n")
            else -> send("404 Not Found", "text/plain; charset=utf-8", "No encontrado".toByteArray())
        }
    }

    private fun localIp(c: Context): String? = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork)
        lp?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    } catch (_: Exception) { null }

    private fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) for (y in 0 until size) b.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        return b
    }
}
