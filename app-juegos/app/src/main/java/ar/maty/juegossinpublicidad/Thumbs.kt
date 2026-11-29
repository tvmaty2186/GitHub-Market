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

    fun load(iv: ImageView, id: String) {
        iv.tag = id
        cache.get(id)?.let { iv.setImageBitmap(it); return }
        iv.setImageDrawable(null)
        pool.execute {
            val bmp = try {
                val c = URL("https://i.ytimg.com/vi/$id/mqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.inputStream.use { BitmapFactory.decodeStream(it) }.also { c.disconnect() }
            } catch (_: Exception) { null } ?: return@execute
            cache.put(id, bmp)
            main.post { if (iv.tag == id) iv.setImageBitmap(bmp) }
        }
    }
}
