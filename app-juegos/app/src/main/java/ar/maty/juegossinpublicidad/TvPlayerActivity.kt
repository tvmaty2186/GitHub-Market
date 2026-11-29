package ar.maty.juegossinpublicidad

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/** "Sonando ahora" de la tele: portada grande, título y botones grandes para el control remoto. */
class TvPlayerActivity : Activity() {
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    private lateinit var art: ImageView
    private lateinit var bg: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var bar: ProgressBar
    private lateinit var time: TextView
    private lateinit var playBtn: ImageView
    private lateinit var likeBtn: ImageView
    private var shownId: String? = null
    private val tick = object : Runnable { override fun run() { update(); art.postDelayed(this, 1000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // fondo: la portada agrandada y oscurecida
        bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.25f }
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply { setBackgroundColor(0x99000000.toInt()) }, FrameLayout.LayoutParams(-1, -1))

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(64), dp(40), dp(64), dp(40))
        }
        art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply { cornerRadius = 20 * d; setColor(0xFF222228.toInt()) }
        }
        main.addView(art, LinearLayout.LayoutParams(dp(400), dp(400)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(48), 0, 0, 0) }
        col.addView(TextView(this).apply { text = "SONANDO AHORA"; setTextColor(TvActivity.TEXT2); textSize = 16f; letterSpacing = 0.15f })
        title = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 38f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(8), 0, dp(6))
        }
        artist = TextView(this).apply { setTextColor(TvActivity.TEXT2); textSize = 24f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(title); col.addView(artist)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
        }
        col.addView(bar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(32) })
        time = TextView(this).apply { setTextColor(TvActivity.TEXT2); textSize = 16f; setPadding(0, dp(8), 0, dp(24)) }
        col.addView(time)

        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ctl.addView(btn(R.drawable.ic_dislike, 64, "No me gusta") {
            if (Music.dislikeCurrent(this)) Toast.makeText(this, "Bloqueado: no vuelve a sonar", Toast.LENGTH_SHORT).show()
        })
        ctl.addView(btn(R.drawable.ic_prev, 72, "Anterior") { Gecko.media?.previousTrack() })
        playBtn = btn(R.drawable.ic_pause, 96, "Pausa", big = true) { Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() } }
        ctl.addView(playBtn)
        ctl.addView(btn(R.drawable.ic_next, 72, "Siguiente") { Gecko.media?.nextTrack() })
        likeBtn = btn(R.drawable.ic_like_outline, 64, "Me gusta") {
            Music.current()?.let { t -> Music.toggleFavorite(this, t); update() }
        }
        ctl.addView(likeBtn)
        ctl.addView(btn(R.drawable.ic_mix, 64, "Mix de parecidos") {
            Gecko.currentId?.let { Engine.load(this, Music.mixUrl(it)); Toast.makeText(this, "Armando un mix de temas parecidos", Toast.LENGTH_SHORT).show() }
        })
        ctl.addView(btn(R.drawable.ic_playlist_add, 64, "Agregar a una lista") { Music.current()?.let { Music.pickList(this, it) } })
        col.addView(ctl)
        col.addView(TextView(this).apply {
            text = "Atrás: volver al inicio (la música sigue sonando)"; setTextColor(TvActivity.TEXT2); textSize = 15f
            setPadding(0, dp(28), 0, 0)
        })
        main.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(main, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        playBtn.requestFocus()
    }

    private fun btn(icon: Int, sizeDp: Int, desc: String, big: Boolean = false, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(if (big) Color.BLACK else Color.WHITE)
        contentDescription = desc
        val pad = dp(sizeDp / 4); setPadding(pad, pad, pad, pad)
        isFocusable = true; isClickable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(if (big) Color.WHITE else 0x55FFFFFF); setStroke(dp(4), Color.WHITE)
            })
            addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (big) 0xDDFFFFFF.toInt() else 0x22FFFFFF) })
        }
        foreground = GradientDrawable()
        setOnFocusChangeListener { v, has -> v.animate().scaleX(if (has) 1.12f else 1f).scaleY(if (has) 1.12f else 1f).setDuration(120).start() }
        setOnClickListener { onClick(); postDelayed({ update() }, 400) }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { rightMargin = dp(22) }
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private fun update() {
        title.text = Gecko.title ?: "Cargando…"
        artist.text = Gecko.artist ?: ""
        val id = Gecko.currentId
        if (id != null && id != shownId) { shownId = id; Thumbs.load(art, id, big = true); Thumbs.load(bg, id, big = true) }
        playBtn.setImageResource(if (Gecko.playing) R.drawable.ic_pause else R.drawable.ic_play)
        likeBtn.setImageResource(if (id != null && Music.isFavorite(this, id)) R.drawable.ic_like else R.drawable.ic_like_outline)
        val dur = Gecko.durationMs
        if (dur > 0) {
            bar.max = (dur / 1000).toInt().coerceAtLeast(1); bar.progress = (Gecko.currentMs() / 1000).toInt()
            time.text = fmt(Gecko.currentMs()) + " / " + fmt(dur)
        } else { bar.progress = 0; time.text = "" }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) when (e.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() }; return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { Gecko.media?.nextTrack(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Gecko.media?.previousTrack(); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onResume() { super.onResume(); art.post(tick) }
    override fun onPause() { art.removeCallbacks(tick); super.onPause() }
}
