package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Galería de juegos para el chico: toca un juego y se abre protegido. */
class MainActivity : Activity() {

    private lateinit var col: LinearLayout
    private var pendingLaunch: String? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 20) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Config.BLUE
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Config.BLUE); isFillViewport = true; addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        Updater.check(this)
        render()
        autoStart()
    }

    private var askedVpn = false

    /** Al abrir la app se prende sola la protección; se apaga sola al dejar de jugar. */
    private fun autoStart() {
        if (Config.games(this).isEmpty() || BlockerVpnService.running) return
        val ask = VpnService.prepare(this)
        if (ask == null) {
            startService(Intent(this, BlockerVpnService::class.java))
            col.postDelayed({ render() }, 500)
            askUsageOnce()
        } else if (!askedVpn) {
            askedVpn = true
            startActivityForResult(ask, 8)
        }
    }

    private fun askUsageOnce() {
        if (Config.usageGranted(this) || Config.askedUsage(this)) return
        Config.setAskedUsage(this)
        Config.explainUsage(this)
    }

    private fun render() {
        col.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = "Mis juegos"
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_share)
            setColorFilter(Color.WHITE)
            contentDescription = "Compartir"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { Updater.share(this@MainActivity) }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        col.addView(head)

        val on = BlockerVpnService.running
        col.addView(TextView(this).apply {
            text = if (on) "🛡  Protegido: sin anuncios" else "⚠  Protección apagada (tocá para encender)"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (on) Color.WHITE else Config.BLUE)
            background = round(if (on) Config.GREEN else Config.SUN, 30)
            if (!on) setOnClickListener { askedVpn = false; autoStart() }
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10); bottomMargin = dp(20) })

        val games = Config.games(this).mapNotNull { pkg ->
            try {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                Triple(pkg, packageManager.getApplicationLabel(ai).toString(), packageManager.getApplicationIcon(ai))
            } catch (_: Exception) { null }
        }.sortedBy { it.second.lowercase() }

        col.addView(TextView(this).apply {
            text = if (Gecko.playing) "🔊   YouTube sonando — tocá para volver" else "▶   YouTube sin anuncios"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#E53935"))
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setOnClickListener { startActivity(Intent(this@MainActivity, YouTubeActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16); marginStart = dp(5); marginEnd = dp(5) })

        if (games.isEmpty()) {
            col.addView(TextView(this).apply {
                text = "Todavía no hay juegos.\n\nMantené apretado el botón \"Configuración\" de abajo y elegí los juegos."
                textSize = 20f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, dp(40), 0, dp(40))
            })
        } else {
            var row: LinearLayout? = null
            games.forEachIndexed { i, (pkg, label, icon) ->
                if (i % 3 == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
                }
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = round(Color.parseColor("#2A3A80"))
                    setPadding(dp(8), dp(14), dp(8), dp(12))
                    setOnClickListener { play(pkg) }
                    addView(ImageView(this@MainActivity).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(68), dp(68)))
                    addView(TextView(this@MainActivity).apply {
                        text = label; textSize = 14f; maxLines = 2
                        setTextColor(Color.WHITE); gravity = Gravity.CENTER
                        setPadding(0, dp(8), 0, 0)
                    })
                }
                row!!.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5); marginEnd = dp(5) })
            }
            // completa la última fila para que los cuadros no se estiren
            val rest = (3 - games.size % 3) % 3
            repeat(rest) { row!!.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(5); marginEnd = dp(5) }) }
        }

        col.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(Button(this).apply {
            text = "⚙  Configuración"
            isAllCaps = false
            textSize = 15f
            setTextColor(Config.SOFT)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), Config.SOFT) }
            setOnClickListener { Toast.makeText(this@MainActivity, "Mantené apretado 2 segundos para entrar", Toast.LENGTH_SHORT).show() }
            setOnLongClickListener { startActivity(Intent(this@MainActivity, ParentActivity::class.java)); true }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
    }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        if (BlockerVpnService.running)
            startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_STOP))
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun play(pkg: String) {
        if (BlockerVpnService.running) { launch(pkg); return }
        val ask = VpnService.prepare(this)
        if (ask != null) { pendingLaunch = pkg; startActivityForResult(ask, 7); return }
        startService(Intent(this, BlockerVpnService::class.java))
        col.postDelayed({ launch(pkg) }, 600)
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) Toast.makeText(this, "No se pudo abrir el juego", Toast.LENGTH_SHORT).show()
        else startActivity(i)
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8) {
            if (resultCode == RESULT_OK) {
                startService(Intent(this, BlockerVpnService::class.java))
                col.postDelayed({ render(); askUsageOnce() }, 500)
            }
            return
        }
        val pkg = pendingLaunch ?: return
        pendingLaunch = null
        if (requestCode == 7 && resultCode == RESULT_OK) {
            startService(Intent(this, BlockerVpnService::class.java))
                col.postDelayed({ launch(pkg) }, 600)
        }
    }
}
