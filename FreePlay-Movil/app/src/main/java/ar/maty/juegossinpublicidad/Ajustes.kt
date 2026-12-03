package ar.maty.juegossinpublicidad

import android.content.Context
import android.content.SharedPreferences

/**
 * Opciones de YouTube (las del menú ⋮ de la pantalla de YouTube): calidad, velocidad, subtítulos,
 * SponsorBlock, seguir donde quedó, Shorts y DeArrow. Se guardan en el celular.
 */
object Ajustes {
    private var p: SharedPreferences? = null

    fun init(c: Context) {
        if (p == null) p = c.applicationContext.getSharedPreferences("ajustes_youtube", Context.MODE_PRIVATE)
    }

    private fun b(k: String, def: Boolean) = p?.getBoolean(k, def) ?: def
    private fun set(k: String, v: Boolean) { p?.edit()?.putBoolean(k, v)?.apply() }

    /** Alto máximo del video (0 = automático, hasta 1080p). */
    var calidad: Int
        get() = p?.getInt("calidad", 0) ?: 0
        set(v) { p?.edit()?.putInt("calidad", v)?.apply() }
    val calidades = listOf(0 to "Automática", 1080 to "1080p (alta)", 720 to "720p", 480 to "480p (ahorra datos)", 360 to "360p (ahorra mucho)", 144 to "144p (mínima)")
    fun nombreCalidad() = calidades.firstOrNull { it.first == calidad }?.second ?: "Automática"

    var velocidad: Float
        get() = p?.getFloat("velocidad", 1f) ?: 1f
        set(v) { p?.edit()?.putFloat("velocidad", v)?.apply() }
    val velocidades = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    fun nombreVelocidad(v: Float = velocidad) = if (v == 1f) "Normal" else (if (v % 1f == 0f) "${v.toInt()}x" else "${v}x")

    /** Idioma de los subtítulos ("" = apagados). */
    var subtitulos: String
        get() = p?.getString("subtitulos", "") ?: ""
        set(v) { p?.edit()?.putString("subtitulos", v)?.apply() }

    /** Saltear las partes de publicidad que hacen los propios youtubers. */
    var sponsor: Boolean get() = b("sponsor", true); set(v) = set("sponsor", v)
    /** Volver a abrir un video donde se dejó. */
    var retomar: Boolean get() = b("retomar", true); set(v) = set("retomar", v)
    /** Mostrar los Shorts (videos cortos verticales). */
    var shorts: Boolean get() = b("shorts", false); set(v) = set("shorts", v)
    /** Títulos sin clickbait (los escribe la comunidad de DeArrow). */
    var dearrow: Boolean get() = b("dearrow", false); set(v) = set("dearrow", v)

    // ---------- dónde quedó cada video ----------

    private fun pos(c: Context) = c.applicationContext.getSharedPreferences("posiciones", Context.MODE_PRIVATE)

    fun guardarPosicion(c: Context, id: String, ms: Long, durMs: Long) {
        val sp = pos(c)
        // Al principio o casi al final no vale la pena: se borra.
        if (ms < 30_000 || (durMs > 0 && durMs - ms < 30_000)) { if (sp.contains(id)) sp.edit().remove(id).apply(); return }
        val e = sp.edit().putLong(id, ms)
        // No guardar para siempre: si hay demasiados, se borran algunos.
        if (sp.all.size > 300) sp.all.keys.take(50).forEach { e.remove(it) }
        e.apply()
    }

    fun posicion(c: Context, id: String) = pos(c).getLong(id, 0L)
}
