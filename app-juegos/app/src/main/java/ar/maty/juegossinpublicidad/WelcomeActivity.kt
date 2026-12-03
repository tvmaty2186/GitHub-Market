package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Bienvenida de 3 pasos la primera vez: elegir juegos, permitir el bloqueo y activar el permiso. */
class WelcomeActivity : Activity() {

    companion object {
        private fun p(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        fun done(c: Context) = p(c).getBoolean("welcomeDone", false)
        fun setDone(c: Context) = p(c).edit().putBoolean("welcomeDone", true).apply()
        fun allOk(c: Context) = Config.games(c).isNotEmpty() && VpnService.prepare(c) == null   // el permiso de uso es opcional
    }

    private lateinit var col: LinearLayout
    private val GREEN = Color.parseColor("#2F9E6B")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 18) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Config.BLUE
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(28), dp(20), dp(32)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(Config.BLUE); isFillViewport = true; addView(col) })
    }

    override fun onResume() { super.onResume(); render() }

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(t: String, filled: Boolean, onClick: () -> Unit) = tv(t, 16f, if (filled) Config.BLUE else Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = if (filled) round(Config.SUN, 24) else GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setStroke(dp(2), Color.WHITE) }
        setPadding(dp(16), dp(13), dp(16), dp(13))
        setOnClickListener { onClick() }
    }

    private fun render() {
        col.removeAllViews()
        col.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(dp(76), dp(76)))
        col.addView(tv("¡Bienvenido!", 32f, bold = true).apply { setPadding(0, dp(14), 0, dp(4)) })
        col.addView(tv("En pocos pasos dejás todo listo para jugar y escuchar música sin publicidad.", 17f, Config.SOFT).apply { setPadding(0, 0, 0, dp(22)) })

        val games = Config.games(this).isNotEmpty()
        val vpn = VpnService.prepare(this) == null
        val perm = Config.usageGranted(this)

        step(1, "Elegí tus juegos", "Tildá los juegos que querés ver en la galería, sin anuncios.", games) {
            addButton(button(if (games) "Cambiar juegos" else "Elegir juegos", !games) {
                startActivity(Intent(this, ParentActivity::class.java))
            })
        }
        step(2, "Permitir el bloqueo", "Va a aparecer un aviso de \"conexión VPN\". Tocá Aceptar: es lo que frena los anuncios. WhatsApp y las llamadas no se tocan.", vpn) {
            if (!vpn) addButton(button("Permitir", true) {
                VpnService.prepare(this)?.let { startActivityForResult(it, 3) }
            })
        }
        val restricted = Build.VERSION.SDK_INT >= 33
        step(3, "Apagado automático (opcional)",
            "Sirve para que la protección se apague sola al salir de los juegos. Si tu celular no te deja activarlo, no pasa nada: " +
            "la protección queda prendida y todo funciona igual (WhatsApp y llamadas incluidos).\n\n" +
            if (restricted) "Como la app no viene de Play Store, Android pide destrabarlo primero:\n" +
                "1. Tocá \"Destrabar\" → arriba a la derecha los 3 puntitos → \"Permitir ajustes restringidos\".\n" +
                "2. Volvé y tocá \"Activar\" → prendé \"Juegos sin publicidad\"."
            else "Tocá \"Activar\" y prendé \"Juegos sin publicidad\".", perm) {
            if (!perm) {
                if (restricted) addButton(button("Destrabar", false) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                })
                addButton(button("Activar", true) { Config.openUsageSettings(this) })
            }
        }

        val auto = AutoSetup.done(this)
        step(4, "Usar en el auto (opcional)", "Si tenés Android Auto, te guío para que la app aparezca en la pantalla del auto con tu música, tus listas y la búsqueda.", auto) {
            if (!auto) addButton(button("Configurar Android Auto", false) { AutoSetup.start(this) { render() } })
        }

        val all = games && vpn
        col.addView(button(if (all) "¡Listo! Ir a mis juegos" else "Terminar después", all) {
            WelcomeActivity.setDone(this)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        if (!all) col.addView(tv("Podés terminarlo cuando quieras desde Configuración.", 13f, Config.SOFT).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
        })
    }

    private var stepBox: LinearLayout? = null
    private fun addButton(v: TextView) =
        stepBox?.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

    private fun step(n: Int, title: String, text: String, ok: Boolean, buttons: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(Color.parseColor("#2A3A80"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv(if (ok) "✓" else "$n", 18f, if (ok) Color.WHITE else Config.BLUE, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (ok) GREEN else Config.SUN) }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        head.addView(tv(title, 18f, bold = true).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        card.addView(tv(if (ok) "Listo." else text, 15f, Config.SOFT).apply { setPadding(0, dp(8), 0, 0) })
        stepBox = card
        buttons()
        stepBox = null
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        render()
    }
}
