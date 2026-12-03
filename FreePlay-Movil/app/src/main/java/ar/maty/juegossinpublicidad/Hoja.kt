package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Menú que sube desde abajo, oscuro y con íconos, igual en toda la app (como los menús de YouTube).
 *
 *   Hoja(this, "Título").item(R.drawable.ic_share, "Compartir") { ... }.show()
 */
class Hoja(private val a: Activity, titulo: String? = null, sub: String? = null, val acento: Int = TURQUESA) {

    companion object {
        /** Pedir un texto (nombre de lista, etc.). */
        fun preguntar(a: Activity, titulo: String, hint: String, inicial: String = "", boton: String = "Guardar",
                      acento: Int = TURQUESA, f: (String) -> Unit) {
            val h = Hoja(a, titulo, acento = acento)
            val et = h.campo(hint, inicial)
            h.boton("Cancelar")
            h.boton(boton, principal = true) { val t = et.text.toString().trim(); if (t.isNotEmpty()) f(t) }
            h.show()
            et.requestFocus()
            h.dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        /** ¿Sí o no? */
        fun confirmar(a: Activity, pregunta: String, si: String, acento: Int = TURQUESA, f: () -> Unit) {
            val h = Hoja(a, pregunta, acento = acento)
            h.boton("No"); h.boton(si, principal = true, f = f)
            h.show()
        }

        val TURQUESA = Color.parseColor("#2EC4B6")
        val ROJO = Color.parseColor("#FF0033")
        val FONDO = Color.parseColor("#212121")
        val GRIS = Color.parseColor("#AAAAAA")
        val LINEA = Color.parseColor("#333333")
    }

    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private fun redondo(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
    private fun tocable(v: View) {
        v.isClickable = true
        v.foreground = android.util.TypedValue().let { t ->
            a.theme.resolveAttribute(android.R.attr.selectableItemBackground, t, true); a.getDrawable(t.resourceId)
        }
    }

    val dlg = Dialog(a)
    /** Donde van los ítems (se puede agregar cualquier vista). */
    val cuerpo = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(6)) }
    private val pie = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(dp(12), 0, dp(12), dp(10)); visibility = View.GONE }
    private val tituloTv: TextView?
    var alCerrar: (() -> Unit)? = null

    init {
        val raiz = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(FONDO)
                val r = dp(22).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        // la rayita de arriba
        raiz.addView(View(a).apply { background = redondo(Color.parseColor("#5A5A5A"), 3) },
            LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10); bottomMargin = dp(6) })
        tituloTv = if (titulo != null) TextView(a).apply {
            text = titulo; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(20), dp(8), dp(20), if (sub == null) dp(8) else 0)
        }.also { raiz.addView(it) } else null
        if (sub != null) raiz.addView(TextView(a).apply {
            text = sub; textSize = 13f; setTextColor(GRIS); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(20), dp(2), dp(20), dp(8))
        })
        if (titulo != null) raiz.addView(View(a).apply { setBackgroundColor(LINEA) }, LinearLayout.LayoutParams(-1, 1).apply { bottomMargin = dp(4) })
        val alto = (a.resources.displayMetrics.heightPixels * 0.78).toInt()
        val scroll = object : ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(alto, View.MeasureSpec.AT_MOST))
        }.apply { addView(cuerpo); isVerticalScrollBarEnabled = false }
        raiz.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        raiz.addView(pie, LinearLayout.LayoutParams(-1, -2))

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.setContentView(raiz)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            attributes = attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
            navigationBarColor = FONDO
        }
        dlg.setOnDismissListener { alCerrar?.invoke() }
    }

    fun titulo(t: String) { tituloTv?.text = t }

    /** Un título chiquito para separar grupos. */
    fun seccion(t: String) = apply {
        cuerpo.addView(TextView(a).apply {
            text = t.uppercase(); textSize = 12f; setTextColor(GRIS); setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.06f; setPadding(dp(20), dp(14), dp(20), dp(4))
        })
    }

    /** Una opción con ícono. [valor] se muestra a la derecha (ej: "720p"). */
    fun item(icon: Int?, texto: String, valor: String? = null, sub: String? = null, color: Int = Color.WHITE,
             cerrar: Boolean = true, f: () -> Unit) = apply {
        val r = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(13), dp(18), dp(13)); tocable(this)
            setOnClickListener { if (cerrar) dlg.dismiss(); f() }
        }
        if (icon != null) r.addView(ImageView(a).apply { setImageResource(icon); setColorFilter(if (color == Color.WHITE) Color.parseColor("#E6E6E6") else color) },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(18) })
        val tx = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(TextView(a).apply { text = texto; textSize = 16f; setTextColor(color); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (sub != null) tx.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(GRIS); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        if (valor != null) r.addView(TextView(a).apply {
            text = "$valor  ›"; textSize = 14f; setTextColor(GRIS); maxLines = 1
        })
        cuerpo.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    /** Opción de prender/apagar (no cierra el menú). */
    fun interruptor(icon: Int?, texto: String, sub: String?, encendido: Boolean, f: (Boolean) -> Unit) = apply {
        val sw = android.widget.Switch(a).apply {
            isChecked = encendido; isClickable = false
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(acento, Color.parseColor("#CCCCCC")))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(acento and 0x00FFFFFF or 0x88000000.toInt(), Color.parseColor("#555555")))
        }
        val r = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(11), dp(16), dp(11)); tocable(this)
            setOnClickListener { sw.isChecked = !sw.isChecked; f(sw.isChecked) }
        }
        if (icon != null) r.addView(ImageView(a).apply { setImageResource(icon); setColorFilter(Color.parseColor("#E6E6E6")) },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(18) })
        val tx = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(TextView(a).apply { text = texto; textSize = 16f; setTextColor(Color.WHITE) })
        if (sub != null) tx.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(GRIS) })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(sw)
        cuerpo.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    /** Opción de una lista para elegir una sola (con tilde en la elegida). */
    fun opcion(texto: String, elegida: Boolean, sub: String? = null, f: () -> Unit) = apply {
        val r = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14)); tocable(this)
            setOnClickListener { dlg.dismiss(); f() }
        }
        val tx = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(TextView(a).apply {
            text = texto; textSize = 16f; setTextColor(if (elegida) acento else Color.WHITE)
            if (elegida) setTypeface(typeface, Typeface.BOLD)
        })
        if (sub != null) tx.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(GRIS) })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        if (elegida) r.addView(TextView(a).apply { text = "✓"; textSize = 20f; setTextColor(acento); setTypeface(typeface, Typeface.BOLD) })
        cuerpo.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    /** Texto suelto (explicaciones). */
    fun texto(t: String, color: Int = Color.parseColor("#DDDDDD"), size: Float = 15f) = apply {
        cuerpo.addView(TextView(a).apply { text = t; textSize = size; setTextColor(color); setPadding(dp(20), dp(8), dp(20), dp(8)); setLineSpacing(0f, 1.15f) })
    }

    /** Cualquier vista propia (con márgenes a los costados). */
    fun vista(v: View, margen: Int = 20) = apply {
        cuerpo.addView(v, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(margen); marginEnd = dp(margen) })
    }

    /** Botón abajo a la derecha. [principal]: relleno con el color de la pantalla. Devuelve el botón. */
    fun boton(texto: String, principal: Boolean = false, cerrar: Boolean = true, f: () -> Unit = {}): TextView {
        pie.visibility = View.VISIBLE
        val b = TextView(a).apply {
            text = texto; textSize = 15f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(if (principal) Color.BLACK else Color.WHITE)
            background = if (principal) redondo(acento, 20) else redondo(Color.parseColor("#333333"), 20)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener { if (cerrar) dlg.dismiss(); f() }
        }
        pie.addView(b, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8); topMargin = dp(8) })
        return b
    }

    /** Un campo para escribir, con el mismo estilo. */
    fun campo(hint: String, inicial: String = "", numeros: Boolean = false) = android.widget.EditText(a).apply {
        this.hint = hint; setText(inicial); setSelection(inicial.length)
        setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#777777")); textSize = 18f; isSingleLine = true
        if (numeros) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        background = redondo(Color.parseColor("#2E2E2E"), 14); setPadding(dp(16), dp(12), dp(16), dp(12))
    }.also { vista(it); (it.layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(6); bottomMargin = dp(6) } }

    fun show() = apply { if (!a.isFinishing && !a.isDestroyed) dlg.show() }
    fun cerrar() { if (dlg.isShowing) dlg.dismiss() }
    val abierta get() = dlg.isShowing
}
