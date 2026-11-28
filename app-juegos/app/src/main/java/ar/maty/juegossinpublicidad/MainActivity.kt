package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private val blue = Color.parseColor("#1D2B64")
    private val sun = Color.parseColor("#FFD23F")
    private val coral = Color.parseColor("#FF5A3C")
    private val green = Color.parseColor("#2F9E6B")

    private lateinit var big: Button
    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = blue

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }

        col.addView(TextView(this).apply {
            text = "Juegos sin publicidad"
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        col.addView(TextView(this).apply {
            text = "Frena los anuncios de los jueguitos y el contenido para adultos."
            textSize = 17f
            setTextColor(Color.parseColor("#D9DDFF"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(32))
        })

        big = Button(this).apply {
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(blue)
            isAllCaps = false
            elevation = dp(8).toFloat()
            setOnClickListener { toggle() }
        }
        col.addView(big, LinearLayout.LayoutParams(dp(240), dp(240)))

        status = TextView(this).apply {
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        }
        col.addView(status)
        warn = buildWarn()
        col.addView(warn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })

        col.addView(Button(this).apply {
            text = "Que se active solo al prender el celular"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setStroke(dp(2), Color.WHITE)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        col.addView(Button(this).apply {
            text = "Ver a qué se conectaron los juegos"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setStroke(dp(2), Color.WHITE)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showLog() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        col.addView(TextView(this).apply {
            text = "En esa pantalla tocá el engranaje de \"Juegos sin publicidad\" y activá " +
                "\"VPN siempre activada\".\n\nEl internet sigue funcionando normal. " +
                "Si algún juego te pide mirar un video para seguir, puede que ese no ande: " +
                "apagá el bloqueo un momento."
            textSize = 15f
            setTextColor(Color.parseColor("#B9BDE0"))
            setPadding(0, dp(16), 0, 0)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(blue)
            isFillViewport = true
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun toggle() {
        if (BlockerVpnService.running) {
            startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_STOP))
            big.postDelayed({ refresh() }, 400)
        } else {
            val ask = VpnService.prepare(this)
            if (ask != null) startActivityForResult(ask, 1) else start()
        }
    }

    private fun start() {
        startService(Intent(this, BlockerVpnService::class.java))
        big.postDelayed({ refresh() }, 600)
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) start()
    }

    private fun refresh() {
        val on = BlockerVpnService.running
        big.text = if (on) "ACTIVADO\n✓" else "ACTIVAR"
        big.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) green else sun)
            setStroke(dp(6), Color.WHITE)
        }
        big.setTextColor(if (on) Color.WHITE else blue)
        status.text = if (on) "Bloqueo encendido. Tocá el círculo para apagarlo."
                      else "Bloqueo apagado. Tocá el círculo para encenderlo."
        status.setTextColor(if (on) Color.parseColor("#8FE3B8") else coral)
        val strict = try {
            Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname"
        } catch (_: Exception) { false }
        warn.visibility = if (strict) android.view.View.VISIBLE else android.view.View.GONE
    }

    private lateinit var warn: Button

    private fun showLog() {
        val lines = synchronized(BlockerVpnService.log) { BlockerVpnService.log.toList() }
        val text = if (lines.isEmpty()) "Todavía no hay nada. Activá el bloqueo, jugá un rato y volvé a mirar."
                   else lines.joinToString("\n")
        val tv = TextView(this).apply {
            this.text = text; textSize = 13f; setTextIsSelectable(true)
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("⛔ bloqueado   ✓ permitido")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Copiar todo") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("dominios", text))
                android.widget.Toast.makeText(this, "Copiado. Pegalo en el chat.", android.widget.Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun buildWarn(): Button = Button(this).apply {
        text = "⚠ Tenés un \"DNS privado\" puesto a mano y choca con esta app " +
            "(te deja sin internet). Tocá acá, entrá a DNS privado y elegí \"Desactivado\" o \"Automático\"."
        isAllCaps = false
        textSize = 16f
        setTextColor(blue)
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(sun) }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
    }
}
