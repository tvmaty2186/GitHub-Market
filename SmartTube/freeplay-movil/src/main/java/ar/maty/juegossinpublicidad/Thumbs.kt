package ar.maty.juegossinpublicidad

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Miniaturas de los temas (imagen oficial de YouTube del video), con caché en memoria. */
object Thumbs {
    private val cache = LruCache<String, Bitmap>(80)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    /** La imagen del video como bitmap (para la notificación y el auto). */
    fun bitmap(id: String, big: Boolean, cb: (Bitmap?) -> Unit) {
        val key = if (big) "$id/hq" else id
        cache.get(key)?.let { cb(it); return }
        pool.execute {
            val bmp = try {
                val c = URL("https://i.ytimg.com/vi/$id/" + (if (big) "hqdefault.jpg" else "mqdefault.jpg")).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.inputStream.use { BitmapFactory.decodeStream(it) }.also { c.disconnect() }
            } catch (_: Exception) { null }
            if (bmp != null) cache.put(key, bmp)
            main.post { cb(bmp) }
        }
    }

    fun load(iv: ImageView, id: String, big: Boolean = false) {
        val key = if (big) "$id/hq" else id
        iv.tag = key
        cache.get(key)?.let { iv.setImageBitmap(it); return }
        iv.setImageDrawable(null)
        pool.execute {
            val bmp = try {
                val c = URL("https://i.ytimg.com/vi/$id/" + (if (big) "hqdefault.jpg" else "mqdefault.jpg")).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.inputStream.use { BitmapFactory.decodeStream(it) }.also { c.disconnect() }
            } catch (_: Exception) { null } ?: return@execute
            cache.put(key, bmp)
            main.post { if (iv.tag == key) iv.setImageBitmap(bmp) }
        }
    }
}
