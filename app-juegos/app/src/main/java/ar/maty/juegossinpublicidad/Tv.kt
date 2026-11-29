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
    private const val UA_TV = "Mozilla/5.0 (Linux; Android 9; SMART-TV) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0 Safari/537.36 Cobalt/25.lts.30.1034943-gold (unlike Gecko) v8/8.8.278.17-jit gles Starboard/15"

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
