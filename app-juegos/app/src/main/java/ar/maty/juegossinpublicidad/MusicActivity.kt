package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** "Mi música": estilo YouTube Music (negro, rojo, blanco). Sonando ahora, Me gusta, listas y bloqueados. */
class MusicActivity : Activity() {

    private lateinit var col: LinearLayout
    private val BG = Color.parseColor("#030303")
    private val CARD = Color.parseColor("#1A1A1A")
    private val RED = Color.parseColor("#FF0033")
    private val GRAY = Color.parseColor("#AAAAAA")
    private var tab = 0   // 0 Me gusta · 1 Listas · 2 Bloqueados

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 12) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(40)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(col) })
    }

    override fun onResume() { super.onResume(); render() }

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun add(v: View, bottom: Int = 12) =
        col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(bottom) })

    private fun pill(t: String, filled: Boolean, icon: Int? = null, onClick: () -> Unit) = tv(t, 14f, if (filled) Color.BLACK else Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        if (icon != null) {
            Ui.start(this, icon, if (filled) Color.BLACK else Color.WHITE, 18)
            if (t.isEmpty()) compoundDrawablePadding = 0
        }
        background = if (filled) round(Color.WHITE, 20) else GradientDrawable().apply {
            cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#555555"))
        }
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
    }

    private fun thumb(id: String?, w: Int, h: Int) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = round(Color.parseColor("#2A2A2A"), 8)
        outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        if (id != null) Thumbs.load(this, id)
        layoutParams = LinearLayout.LayoutParams(dp(w), dp(h))
    }

    private fun render() {
        col.removeAllViews()

        // ----- encabezado -----
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_note_white)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        head.addView(tv("Mi música", 26f, bold = true).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(pill("Abrir", true) { Music.open(this, Music.MUSIC_HOME) })
        add(head, 18)

        // ----- sonando ahora -----
        Music.current()?.let { cur ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(CARD, 16); setPadding(dp(14), dp(14), dp(14), dp(14)) }
            card.addView(tv(if (Gecko.playing) "SONANDO AHORA" else "EN PAUSA", 11f, RED, true))
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(12)) }
            r.addView(thumb(cur.id, 112, 63))
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            tx.addView(tv(cur.title, 16f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            tx.addView(tv(cur.artist, 13f, GRAY).apply { maxLines = 1 })
            r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(r)
            val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val fav = Music.isFavorite(this, cur.id)
            data class A(val t: String, val icon: Int, val on: Boolean, val f: () -> Unit)
            listOf(
                A(if (fav) "Te gusta" else "Me gusta", R.drawable.ic_like, fav) { Music.toggleFavorite(this, cur); render() },
                A("", R.drawable.ic_dislike, false) { Music.dislikeCurrent(this); col.postDelayed({ render() }, 900) },
                A("Lista", R.drawable.ic_playlist_add, false) { Music.pickList(this, cur) { render() } },
                A("", R.drawable.ic_more, false) { Music.menu(this, cur) { render() } },
            ).forEach { a -> acts.addView(pill(a.t, a.on, a.icon, a.f), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }) }
            card.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) })
            card.setOnClickListener { Music.open(this, "") }
            add(card, 20)
        }

        // ----- pestañas -----
        val favs = Music.favorites(this); val lists = Music.listNames(this); val bl = Music.blocked(this)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Me gusta · ${favs.size}", "Listas · ${lists.size}", "Bloqueados · ${bl.size}").forEachIndexed { i, t ->
            tabs.addView(pill(t, i == tab) { tab = i; render() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        add(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, 16)

        when (tab) {
            0 -> {
                if (favs.isEmpty()) empty("Todavía no hay temas", "Tocá Me gusta mientras suena un tema y aparece acá.")
                else {
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    r.addView(pill("Reproducir todo", true, R.drawable.ic_play_small) { Music.playAll(this, favs, false) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                    r.addView(pill("Aleatorio", false, R.drawable.ic_shuffle) { Music.playAll(this, favs, true) }, LinearLayout.LayoutParams(0, -2, 1f))
                    add(r, 14)
                    favs.forEach { t -> trackRow(t) }
                }
            }
            1 -> {
                add(pill("Nueva lista", false, R.drawable.ic_playlist_add) { newList() }, 14)
                if (lists.isEmpty()) empty("Sin listas todavía", "Creá una lista o tocá Lista mientras suena un tema.")
                lists.forEach { name -> listRow(name) }
            }
            else -> {
                if (bl.isEmpty()) empty("No hay temas bloqueados", "Los temas con No me gusta se saltean solos y aparecen acá.")
                bl.forEach { t -> trackRow(t, listOf<Pair<String, () -> Unit>>("Desbloquear" to { Music.unblock(this, t.id); render() })) }
            }
        }
    }

    private fun empty(t: String, sub: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(36), dp(16), dp(36)) }
        box.addView(tv(t, 17f, bold = true).apply { gravity = Gravity.CENTER })
        box.addView(tv(sub, 14f, GRAY).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        add(box)
    }

    private fun trackRow(t: Track, extra: List<Pair<String, () -> Unit>> = emptyList()) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            setOnClickListener { Music.playOne(this@MusicActivity, t) }
        }
        r.addView(thumb(t.id, 96, 54))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
        tx.addView(tv(t.title, 15f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        tx.addView(tv(t.artist, 13f, GRAY).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(GRAY); setPadding(dp(10), dp(10), dp(6), dp(10))
            setOnClickListener { Music.menu(this@MusicActivity, t, extra) { render() } }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        add(r, 8)
    }

    private fun listRow(name: String) {
        val l = Music.list(this, name)
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            setOnClickListener { openList(name) }
        }
        val cover = FrameLayout(this)
        cover.addView(thumb(l.firstOrNull()?.id, 72, 72).apply { layoutParams = FrameLayout.LayoutParams(dp(72), dp(72)) })
        if (l.isEmpty()) cover.addView(tv("♪", 28f, GRAY).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(dp(72), dp(72)))
        r.addView(cover)
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        tx.addView(tv(name, 16f, bold = true))
        tx.addView(tv("Lista · ${l.size} ${if (l.size == 1) "tema" else "temas"}", 13f, GRAY))
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_play_small); setColorFilter(Color.BLACK); setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            setOnClickListener { Music.playAll(this@MusicActivity, l, false) }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        add(r, 10)
    }

    private fun newList() {
        val et = EditText(this).apply { hint = "Ej: Para el auto"; setPadding(dp(20), dp(16), dp(20), dp(16)) }
        AlertDialog.Builder(this).setTitle("Nueva lista").setView(et)
            .setPositiveButton("Crear") { _, _ -> val n = et.text.toString().trim(); if (n.isNotEmpty()) { Music.createList(this, n); render() } }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun openList(name: String) {
        val l = Music.list(this, name)
        val items = (listOf("Reproducir todo", "Aleatorio") + l.map { "   ${it.title}" } + "Borrar lista").toTypedArray()
        AlertDialog.Builder(this).setTitle("$name · ${l.size} temas").setItems(items) { _, w ->
            when {
                w == 0 -> Music.playAll(this, l, false)
                w == 1 -> Music.playAll(this, l, true)
                w == items.size - 1 -> AlertDialog.Builder(this).setMessage("¿Borrar la lista \"$name\"?")
                    .setPositiveButton("Borrar") { _, _ -> Music.deleteList(this, name); render() }
                    .setNegativeButton("No", null).show()
                else -> {
                    val t = l[w - 2]
                    Music.menu(this, t, listOf<Pair<String, () -> Unit>>("Quitar de \"$name\"" to { Music.removeFromList(this, name, t.id); render() })) { render() }
                }
            }
        }.show()
    }
}
