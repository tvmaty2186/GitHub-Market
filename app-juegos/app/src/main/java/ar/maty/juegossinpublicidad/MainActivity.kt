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
        seek = null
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
        half(R.drawable.ic_play_white, "YouTube") {
            if (Gecko.currentUrl?.contains("music.youtube") == true || Gecko.session == null) Music.open(this, "https://m.youtube.com/")
            else openYouTube()
        }
        half(R.drawable.ic_note_white, "YouTube Music") {
            if (Gecko.currentUrl?.contains("music.youtube") == true) openYouTube() else Music.open(this, Music.MUSIC_HOME)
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
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---------- mini reproductor de YouTube en la galería ----------

    private var seek: android.widget.SeekBar? = null
    private var timeTv: TextView? = null
    private var playBtn: ImageView? = null
    private var artIv: ImageView? = null
    private var titleTv: TextView? = null
    private var artistTv: TextView? = null
    private var dragging = false
    private var favChip: ImageView? = null
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { updateMiniPlayer(); ticker.postDelayed(this, 1000) }
    }

    private fun openYouTube() = startActivity(Intent(this, YouTubeActivity::class.java))

    private fun fmt(ms: Long): String { val t = ms / 1000; return "%d:%02d".format(t / 60, t % 60) }

    private fun addMiniPlayer() {
        val card = android.widget.FrameLayout(this).apply {
            background = round(Color.parseColor("#2B1B1B"))
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        artIv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(artIv, android.widget.FrameLayout.LayoutParams(-1, -1))
        card.addView(View(this).apply { setBackgroundColor(Color.parseColor("#A6000000")) }, android.widget.FrameLayout.LayoutParams(-1, -1))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        box.addView(TextView(this).apply {
            text = "YouTube sin anuncios · tocá para abrir"
            textSize = 13f; setTextColor(Color.parseColor("#FFB3B3"))
        })
        titleTv = TextView(this).apply {
            textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0)
        }
        box.addView(titleTv)
        artistTv = TextView(this).apply { textSize = 14f; setTextColor(Color.parseColor("#DDDDDD")); maxLines = 1 }
        box.addView(artistTv)

        seek = android.widget.SeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF0033"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#80FFFFFF"))
            setPadding(dp(4), dp(14), dp(4), dp(4))
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) timeTv?.text = fmt(p * 1000L) + "  /  " + fmt(Gecko.durationMs)
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar) { dragging = true }
                override fun onStopTrackingTouch(sb: android.widget.SeekBar) {
                    dragging = false
                    Gecko.media?.seekTo(sb.progress.toDouble(), false)
                    Gecko.positionMs = sb.progress * 1000L
                    Gecko.positionAt = android.os.SystemClock.elapsedRealtime()
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
        timeTv = TextView(this).apply { textSize = 12f; setTextColor(Color.parseColor("#DDDDDD")); setPadding(dp(4), 0, 0, 0) }
        box.addView(timeTv)

        val ctrls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun ctl(icon: Int, size: Int, onClick: () -> Unit) = ImageView(this).apply {
            setImageResource(icon); setColorFilter(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { onClick(); ticker.postDelayed({ updateMiniPlayer() }, 300) }
        }.also { ctrls.addView(it, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8); marginEnd = dp(8) }) }
        ctl(android.R.drawable.ic_media_previous, 52) { Gecko.media?.previousTrack() }
        playBtn = ctl(android.R.drawable.ic_media_pause, 64) { Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() } }
        ctl(android.R.drawable.ic_media_next, 52) { Gecko.media?.nextTrack() }
        ctl(R.drawable.ic_stop, 52) { PlayerService.stopPlayback(this@MainActivity); render() }
        box.addView(ctrls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        val extra = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun iconBtn(res: Int, onClick: () -> Unit) = ImageView(this).apply {
            setImageResource(res); setColorFilter(Color.WHITE)
            background = round(Color.parseColor("#40FFFFFF"), 24); setPadding(dp(11), dp(11), dp(11), dp(11))
            setOnClickListener { onClick(); ticker.postDelayed({ updateMiniPlayer() }, 400) }
        }.also { extra.addView(it, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(10); marginEnd = dp(10) }) }
        fun cur(): Track? = Music.current().also {
            if (it == null) Toast.makeText(this, "Todavía no reconocí el tema. Esperá unos segundos y probá de nuevo.", Toast.LENGTH_SHORT).show()
        }
        favChip = iconBtn(R.drawable.ic_like) {
            cur()?.let { val on = Music.toggleFavorite(this, it); Toast.makeText(this, if (on) "Agregado a Me gusta" else "Quitado de Me gusta", Toast.LENGTH_SHORT).show() }
        }
        iconBtn(R.drawable.ic_dislike) {
            if (cur() != null && Music.dislikeCurrent(this)) Toast.makeText(this, "Bloqueado. No va a volver a sonar.", Toast.LENGTH_SHORT).show()
        }
        iconBtn(R.drawable.ic_playlist_add) { cur()?.let { Music.pickList(this, it) { render() } } }
        iconBtn(R.drawable.ic_more) { cur()?.let { t -> Music.menu(this, t, listOf<Pair<String, () -> Unit>>("Ir a Mi música" to { startActivity(Intent(this, MusicActivity::class.java)) })) { render() } } }
        box.addView(extra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(6) })

        card.addView(box, android.widget.FrameLayout.LayoutParams(-1, -2))
        card.setOnClickListener { openYouTube() }
        titleTv?.setOnClickListener { openYouTube() }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16); marginStart = dp(5); marginEnd = dp(5) })
        updateMiniPlayer()
    }

    private fun updateMiniPlayer() {
        val sb = seek ?: return
        titleTv?.text = Gecko.title ?: "YouTube sin anuncios"
        artistTv?.text = Gecko.artist ?: ""
        Gecko.art?.let { if (artIv?.tag !== it) { artIv?.setImageBitmap(it); artIv?.tag = it } }
        val cur = Music.current()
        val liked = cur != null && Music.isFavorite(this, cur.id)
        favChip?.background = round(if (liked) Color.parseColor("#FF0033") else Color.parseColor("#40FFFFFF"), 24)
        playBtn?.setImageResource(if (Gecko.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        val dur = Gecko.durationMs
        if (!dragging) {
            sb.max = (dur / 1000).toInt().coerceAtLeast(1)
            sb.progress = (Gecko.currentMs() / 1000).toInt()
            timeTv?.text = fmt(Gecko.currentMs()) + "  /  " + fmt(dur)
        }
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
