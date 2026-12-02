package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.Application
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import org.mozilla.geckoview.GeckoSession

/** Versión para televisores: manejo con el control remoto y YouTube en modo TV. */
object Tv {
    val on get() = BuildConfig.TV

    private const val YT_TV = "https://www.youtube.com/tv"
    // YouTube muestra su pantalla para televisores (que se maneja con el control) solo a navegadores de tele.
    // Se presenta como la consola PS4, que usa un navegador del mismo tipo que el nuestro (Gecko).
    private const val UA_TV = "Mozilla/5.0 (PS4; Leanback Shell) Gecko/20100101 Firefox/65.0 LeanbackShell/01.00.01.75 Sony PS4/ (PS4, , no, CH)"
    const val YT_COMUN = "https://m.youtube.com"

    /** En la tele, dibuja las páginas con el procesador en vez de la placa de video: más compatible. */
    fun settings(c: android.content.Context): org.mozilla.geckoview.GeckoRuntimeSettings {
        val b = org.mozilla.geckoview.GeckoRuntimeSettings.Builder()
        // Que la música pueda arrancar aunque la app esté de fondo (por ejemplo, elegida desde Android Auto).
        var prefs = "prefs:\n  media.block-autoplay-until-in-foreground: false\n  media.autoplay.default: 0\n  media.autoplay.blocking_policy: 0\n"
        if (on) prefs += "  gfx.webrender.software: true\n  gfx.webrender.force-disabled: false\n  layers.acceleration.disabled: true\n  media.hardware-video-decoding.enabled: true\n"
        val f = java.io.File(c.filesDir, "gecko-config.yaml")
        f.writeText(prefs)
        b.configFilePath(f.absolutePath)
        return b.build()
    }

    fun isTelevision(c: android.content.Context): Boolean =
        (c.getSystemService(android.content.Context.UI_MODE_SERVICE) as android.app.UiModeManager).currentModeType ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    /** Si se instaló la versión equivocada (la de tele en el celular o al revés), avisa y no sigue. */
    fun wrongDevice(a: Activity): Boolean {
        val tele = isTelevision(a)
        if (tele == on) return false
        val msg = if (on)
            "Esta es la versión para televisores.\n\nPara el celular bajá la versión común desde:\n" +
                "https://github.com/tvmaty2186/GitHub-Market/releases/download/apk-juegos/JuegosSinPublicidad.apk\n\nDespués podés desinstalar esta."
        else
            "Esta es la versión para celulares.\n\nPara la tele abrí Downloader y escribí el código 1223674.\n\nDespués podés desinstalar esta."
        android.app.AlertDialog.Builder(a)
            .setTitle("Versión equivocada")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("Cerrar") { _, _ -> a.finish() }
            .show()
        return true
    }

    fun ytHome() = if (on) YT_TV else "https://m.youtube.com"

    /** En la tele, la pantalla de YouTube para TV necesita presentarse como tele; el resto, normal. */
    fun prep(s: GeckoSession, url: String) {
        if (!on) return
        s.settings.userAgentOverride = if (url.contains("youtube.com/tv")) UA_TV else null
    }

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) {
                val root = a.window.decorView
                if (seen.add(root)) {
                    root.viewTreeObserver.addOnGlobalLayoutListener { walk(root) }
                }
                walk(root)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private val seen = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())

    /** Todo lo que se toca también se puede elegir con las flechas, y se marca con un borde amarillo. */
    private fun walk(v: View) {
        if (v.javaClass.name.contains("GeckoView")) return
        if (v.isClickable || v.isLongClickable) {
            if (!v.isFocusable) v.isFocusable = true
            if (v.foreground == null) v.foreground = outline(v)
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }

    private fun outline(v: View): StateListDrawable {
        val d = v.resources.displayMetrics.density
        val ring = GradientDrawable().apply {
            setStroke((4 * d).toInt(), 0xFFFFC21A.toInt())
            cornerRadius = 12 * d
            setColor(0x22FFC21A)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), ring)
            addState(intArrayOf(), android.graphics.drawable.ColorDrawable(0))
        }
    }
}
