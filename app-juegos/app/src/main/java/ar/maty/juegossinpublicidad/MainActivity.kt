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
        if (Tv.wrongDevice(this)) return
        // En la tele la pantalla principal es otra (hecha para el control remoto); la galería queda en "Juegos".
        if (Tv.on && !intent.getBooleanExtra("galeria", false)) {
            startActivity(Intent(this, TvActivity::class.java)); finish(); return
        }
        window.statusBarColor = Config.BLUE
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Config.BLUE); isFillViewport = true; addView(col)
        })
        if (!WelcomeActivity.done(this)) {
            if (WelcomeActivity.allOk(this)) WelcomeActivity.setDone(this)
            else startActivity(Intent(this, WelcomeActivity::class.java))
        }
    }

    override fun onDestroy() {
        miniVideo?.let { Engine.detach(it) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        Updater.check(this)
        Updater.ping(this)
        render()
        autoStart()
        ticker.removeCallbacks(tick)
        ticker.post(tick)
    }

    private var askedVpn = false

    /** Al abrir la app se prende sola la protección; se apaga sola al dejar de jugar. */
    private fun autoStart() {
        if (Config.games(this).isEmpty() || BlockerVpnService.running) return
        val ask = VpnService.prepare(this)
        if (ask == null) {
            startService(Intent(this, BlockerVpnService::class.java))
            col.postDelayed({ render() }, 500)
        } else if (!askedVpn) {
            askedVpn = true
            startActivityForResult(ask, 8)
        }
    }

    private fun askUsageOnce() {
        return   // el permiso de uso ahora es opcional: no se insiste (en algunos celulares no se puede dar)
        Config.setAskedUsage(this)
        Config.explainUsage(this)
    }

    private fun render() {
        miniVideo?.let { Engine.detach(it) }; miniVideo = null
        col.removeAllViews()
        player = null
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
            text = if (on) "Protegido: sin anuncios" else "Protección apagada · tocá para encender"
            Ui.start(this, if (on) R.drawable.ic_shield else R.drawable.ic_alert, if (on) Color.WHITE else Config.BLUE, 18)
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (on) Color.WHITE else Config.BLUE)
            background = round(if (on) Config.GREEN else Config.SUN, 30)
            if (!on) setOnClickListener { askedVpn = false; autoStart() }
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10); bottomMargin = dp(20) })

        if (false) {   // ya no se pide: sin el permiso la protección queda prendida y funciona igual
            col.addView(TextView(this).apply {
                text = "Falta un permiso para bloquear bien la publicidad · Activar"
                textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(Config.BLUE)
                Ui.start(this, R.drawable.ic_alert, Config.BLUE, 18)
                background = round(Config.SUN, 16); setPadding(dp(14), dp(12), dp(14), dp(12))
                setOnClickListener { startActivity(Intent(this@MainActivity, WelcomeActivity::class.java)) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14); marginStart = dp(5); marginEnd = dp(5) })
        }

        val games = Config.games(this).mapNotNull { pkg ->
            try {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                Triple(pkg, packageManager.getApplicationLabel(ai).toString(), packageManager.getApplicationIcon(ai))
            } catch (_: Exception) { null }
        }.sortedBy { it.second.lowercase() }

        // YouTube | YouTube Music, mitad y mitad
        val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun half(icon: Int, label: String, onClick: () -> Unit) = TextView(this).apply {
            text = label; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0)
            compoundDrawablePadding = dp(4)
            background = round(Color.parseColor("#FF0000"), 22)
            setPadding(dp(8), dp(14), dp(8), dp(14))
            setOnClickListener { onClick() }
        }.also { split.addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5); marginEnd = dp(5) }) }
        // Pasar de uno al otro = detener lo que suena (como el botón ■) y abrir el otro.
        half(R.drawable.ic_play_white, "YouTube") {
            if (Gecko.session != null && Gecko.currentUrl?.contains("music.youtube") != true) openYouTube()
            else { PlayerService.stopPlayback(this); Gecko.resume = null; Music.open(this, Tv.ytHome()) }
        }
        half(R.drawable.ic_note_white, "YouTube Music") {
            if (Gecko.currentUrl?.contains("music.youtube") == true) openYouTube()
            else { PlayerService.stopPlayback(this); Gecko.resume = null; Music.open(this, Music.MUSIC_HOME) }
        }.setOnLongClickListener { startActivity(Intent(this, MusicActivity::class.java)); true }
        col.addView(split, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val nFav = Music.favorites(this).size; val nList = Music.listNames(this).size; val nBl = Music.blocked(this).size
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = round(Color.parseColor("#0F0F0F"), 18)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_note_white)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#FF0033")) }
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                addView(TextView(this@MainActivity).apply { text = "Mi música"; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE) })
                addView(TextView(this@MainActivity).apply {
                    text = "$nFav me gusta  ·  $nList ${if (nList == 1) "lista" else "listas"}  ·  $nBl bloqueados"
                    textSize = 13f; setTextColor(Color.parseColor("#AAAAAA"))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@MainActivity).apply { text = "›"; textSize = 26f; setTextColor(Color.parseColor("#AAAAAA")) })
            setOnClickListener { startActivity(Intent(this@MainActivity, MusicActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16); marginStart = dp(5); marginEnd = dp(5) })

        if (Gecko.media != null && Gecko.title != null) addMiniPlayer()
        else ResumeBar.view(this) { render() }?.let {
            col.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16); marginStart = dp(5); marginEnd = dp(5) })
        }
        shownState = nowState()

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
            text = "Configuración"
            Ui.start(this, R.drawable.ic_settings, Config.SOFT, 18)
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
        // Atrás en la galería sale de la app (queda sonando de fondo); antes volvía a YouTube y no salía nunca.
        if (Tv.on) @Suppress("DEPRECATION") super.onBackPressed() else moveTaskToBack(true)
    }

    // ---------- reproductor de YouTube en la galería ----------

    private var player: MiniPlayer? = null
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            // si cambió lo que suena (empezó, se cortó o quedó para continuar), se redibuja
            if (nowState() != shownState) render() else player?.update()
            ticker.postDelayed(this, 1000)
        }
    }
    private var shownState = ""
    private fun nowState() = "${Gecko.media != null && Gecko.title != null}|${Gecko.resume?.url}|${Music.isMusic()}|${YouTubeActivity.inPip}"
    private var miniVideo: org.mozilla.geckoview.GeckoView? = null

    private fun openYouTube() = startActivity(Intent(this, YouTubeActivity::class.java))

    private fun addMiniPlayer() {
        val p = MiniPlayer(this, { render() }, listOf<Pair<String, () -> Unit>>("Ir a Mi música" to { startActivity(Intent(this, MusicActivity::class.java)) }))
        player = p
        // Video de YouTube: se ve el video en miniatura arriba de los controles (tocarlo lo agranda).
        if (!Music.isMusic() && !YouTubeActivity.inPip && Gecko.session != null) {
            val frame = android.widget.FrameLayout(this).apply {
                clipToOutline = true
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 18 * resources.displayMetrics.density; setColor(Color.BLACK) }
            }
            val gv = org.mozilla.geckoview.GeckoView(this)
            frame.addView(gv, android.widget.FrameLayout.LayoutParams(-1, -1))
            frame.addView(android.view.View(this).apply { setOnClickListener { openYouTube() } }, android.widget.FrameLayout.LayoutParams(-1, -1))
            val w = resources.displayMetrics.widthPixels - dp(16) * 2 - dp(10)
            col.addView(frame, LinearLayout.LayoutParams(-1, w * 9 / 16).apply { bottomMargin = dp(8); marginStart = dp(5); marginEnd = dp(5) })
            miniVideo = gv
            Engine.attach(gv, true)
        }
        col.addView(p.view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16); marginStart = dp(5); marginEnd = dp(5) })
    }

    override fun onPause() {
        super.onPause()
        ticker.removeCallbacks(tick)
    }

    private fun play(pkg: String) {
        if (BlockerVpnService.running) { launch(pkg); return }
        val ask = VpnService.prepare(this)
        if (ask != null) { pendingLaunch = pkg; startActivityForResult(ask, 7); return }
        startService(Intent(this, BlockerVpnService::class.java))
        col.postDelayed({ launch(pkg) }, 600)
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: packageManager.getLeanbackLaunchIntentForPackage(pkg)
        if (i == null) Toast.makeText(this, "No se pudo abrir el juego", Toast.LENGTH_SHORT).show()
        else startActivity(i)
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8) {
            if (resultCode == RESULT_OK) {
                startService(Intent(this, BlockerVpnService::class.java))
                col.postDelayed({ render() }, 500)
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
