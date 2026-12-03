package ar.maty.juegossinpublicidad

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.TextView

/** Íconos de línea (en vez de emojis), teñidos del color que haga falta. */
object Ui {
    fun icon(c: Context, res: Int, color: Int, sizeDp: Int = 20): Drawable {
        val px = (sizeDp * c.resources.displayMetrics.density).toInt()
        return c.getDrawable(res)!!.mutate().apply { setTint(color); setBounds(0, 0, px, px) }
    }
    fun start(tv: TextView, res: Int, color: Int, sizeDp: Int = 20) {
        tv.setCompoundDrawablesRelative(icon(tv.context, res, color, sizeDp), null, null, null)
        tv.compoundDrawablePadding = (8 * tv.resources.displayMetrics.density).toInt()
    }
}
