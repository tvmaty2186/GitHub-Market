package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Reproductor (carátula, título, barra de tiempo y controles). Se usa en la galería y en Mi música. */
class MiniPlayer(
    private val a: Activity,
    private val onChanged: () -> Unit,
    private val extraMenu: List<Pair<String, () -> Unit>> = emptyList(),
) {
    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 20) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
    private fun fmt(ms: Long): String { val t = ms / 1000; return "%d:%02d".format(t / 60, t % 60) }

    private lateinit var seek: SeekBar
    private lateinit var timeTv: TextView
    private lateinit var playBtn: ImageView
    private lateinit var artIv: ImageView
    private lateinit var titleTv: TextView
    private lateinit var artistTv: TextView
    private lateinit var likeBtn: ImageView
    private val musicOnly = ArrayList<View>()
    private lateinit var blockBtn: ImageView
    private var dragging = false

    private fun openVideo() = a.startActivity(Intent(a, YouTubeActivity::class.java))

    private fun cur(): Track? = Music.current().also {
        if (it == null) Toast.makeText(a, "Todavía no reconocí el tema. Esperá unos segundos y probá de nuevo.", Toast.LENGTH_SHORT).show()
    }

    val view: View by lazy { build() }

    private fun build(): View {
        val card = FrameLayout(a).apply {
            background = round(Color.parseColor("#2B1B1B"))
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        artIv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(artIv, FrameLayout.LayoutParams(-1, -1))
        card.addView(View(a).apply { setBackgroundColor(Color.parseColor("#A6000000")) }, FrameLayout.LayoutParams(-1, -1))

        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(10)) }
        box.addView(TextView(a).apply {
            text = "Sonando · tocá para abrir"; textSize = 13f; setTextColor(Color.parseColor("#FFB3B3"))
        })
        titleTv = TextView(a).apply {
            textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0)
        }
        box.addView(titleTv)
        artistTv = TextView(a).apply { textSize = 14f; setTextColor(Color.parseColor("#DDDDDD")); maxLines = 1 }
        box.addView(artistTv)

        seek = SeekBar(a).apply {
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#FF0033"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#80FFFFFF"))
            setPadding(dp(4), dp(14), dp(4), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) timeTv.text = fmt(p * 1000L) + "  /  " + fmt(Gecko.durationMs)
                }
                override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(sb: SeekBar) {
                    dragging = false
                    Gecko.media?.seekTo(sb.progress.toDouble(), false)
                    Gecko.positionMs = sb.progress * 1000L
                    Gecko.positionAt = SystemClock.elapsedRealtime()
                }
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))
        timeTv = TextView(a).apply { textSize = 12f; setTextColor(Color.parseColor("#DDDDDD")); setPadding(dp(4), 0, 0, 0) }
        box.addView(timeTv)

        val ctrls = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun ctl(icon: Int, size: Int, onClick: () -> Unit) = ImageView(a).apply {
            setImageResource(icon); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { onClick(); postDelayed({ update() }, 300) }
        }.also { ctrls.addView(it, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8); marginEnd = dp(8) }) }
        ctl(android.R.drawable.ic_media_previous, 52) { Gecko.media?.previousTrack() }
        playBtn = ctl(android.R.drawable.ic_media_pause, 64) { Gecko.media?.let { if (Gecko.playing) it.pause() else it.play() } }
        ctl(android.R.drawable.ic_media_next, 52) { Gecko.media?.nextTrack() }
        ctl(R.drawable.ic_stop, 52) { PlayerService.stopPlayback(a); onChanged() }
        box.addView(ctrls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

        val extra = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun iconBtn(res: Int, onClick: () -> Unit) = ImageView(a).apply {
            setImageResource(res); setColorFilter(Color.WHITE)
            background = round(Color.parseColor("#40FFFFFF"), 24); setPadding(dp(11), dp(11), dp(11), dp(11))
            setOnClickListener { onClick(); postDelayed({ update() }, 400) }
        }.also { extra.addView(it, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(10); marginEnd = dp(10) }) }
        likeBtn = iconBtn(R.drawable.ic_like) {
            cur()?.let {
                val on = Music.toggleFavorite(a, it)
                Toast.makeText(a, if (on) "Agregado a Me gusta" else "Quitado de Me gusta", Toast.LENGTH_SHORT).show()
                PlayerService.update(); onChanged()
            }
        }
        musicOnly += likeBtn
        musicOnly += iconBtn(R.drawable.ic_dislike) {
            if (cur() != null && Music.dislikeCurrent(a)) {
                Toast.makeText(a, "Bloqueado. No va a volver a sonar.", Toast.LENGTH_SHORT).show(); onChanged()
            }
        }
        musicOnly += iconBtn(R.drawable.ic_playlist_add) { cur()?.let { Music.pickList(a, it) { onChanged() } } }
        musicOnly += iconBtn(R.drawable.ic_more) { cur()?.let { t -> Music.menu(a, t, extraMenu) { onChanged() } } }
        // videos de YouTube: solo bloquear
        blockBtn = iconBtn(R.drawable.ic_block) {
            if (Music.blockCurrentVideo(a)) { Toast.makeText(a, "Video bloqueado. No va a volver a aparecer.", Toast.LENGTH_SHORT).show(); onChanged() }
        }
        box.addView(extra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(6) })

        card.addView(box, FrameLayout.LayoutParams(-1, -2))
        card.setOnClickListener { openVideo() }
        titleTv.setOnClickListener { openVideo() }
        card.post { update() }
        return card
    }

    fun update() {
        if (!::seek.isInitialized) return
        titleTv.text = Gecko.title ?: "YouTube sin anuncios"
        artistTv.text = Gecko.artist ?: ""
        Gecko.art?.let { if (artIv.tag !== it) { artIv.setImageBitmap(it); artIv.tag = it } }
        val m = Music.isMusic()
        musicOnly.forEach { it.visibility = if (m) View.VISIBLE else View.GONE }
        blockBtn.visibility = if (m) View.GONE else View.VISIBLE
        val c = Music.current()
        val liked = c != null && Music.isFavorite(a, c.id)
        likeBtn.background = round(if (liked) Color.parseColor("#FF0033") else Color.parseColor("#40FFFFFF"), 24)
        playBtn.setImageResource(if (Gecko.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        val dur = Gecko.durationMs
        if (!dragging) {
            seek.max = (dur / 1000).toInt().coerceAtLeast(1)
            seek.progress = (Gecko.currentMs() / 1000).toInt()
            timeTv.text = fmt(Gecko.currentMs()) + "  /  " + fmt(dur)
        }
    }
}


/** Barra "Continuar …": aparece cuando se cortó un video o tema al pasar de YouTube a Music (o al revés). */
object ResumeBar {
    fun view(a: android.app.Activity, onDone: () -> Unit): View? {
        val r = Gecko.resume ?: return null
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        return LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 18 * d; setColor(Color.parseColor("#262626")) }
            setPadding(dp(14), dp(10), dp(8), dp(10))
            addView(ImageView(a).apply {
                setImageResource(R.drawable.ic_play_white)
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#FF0033")) }
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0)
                addView(TextView(a).apply { text = if (r.music) "Continuar escuchando" else "Continuar viendo"; setTextColor(Color.parseColor("#BBBBBB")); textSize = 13f })
                addView(TextView(a).apply {
                    text = r.title; setTextColor(Color.WHITE); textSize = 16f; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(a).apply {
                setImageResource(R.drawable.ic_stop); setColorFilter(Color.parseColor("#BBBBBB"))
                setPadding(dp(10), dp(10), dp(10), dp(10)); contentDescription = "Descartar"
                setOnClickListener { Gecko.resume = null; onDone() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            setOnClickListener { Engine.resume(a); onDone() }
        }
    }
}
