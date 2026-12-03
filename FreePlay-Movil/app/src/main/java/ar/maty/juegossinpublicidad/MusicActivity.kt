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
    private var tab = 0   // 0 Explorar · 1 Me gusta · 2 Listas · 3 Bloqueados
    private var consulta = ""
    private var resultados: List<Track>? = null   // null = mostrar el inicio de música
    private var buscando = false
    private var inicio: List<Seccion> = emptyList()
    private var inicioFallo = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 12) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(40)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(col) })
        Yt.init(this)
        if (savedInstanceState == null && !intent.getBooleanExtra("explorar", false) && Music.favorites(this).isNotEmpty()) tab = 1
        pedirInicio()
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
        add(head, 18)

        // ----- reproductor (el mismo de la galería) -----
        player = null
        if (Engine.hayAlgo()) {
            val p = MiniPlayer(this, { render() })
            player = p
            add(p.view, 20)
        }
        shownState = nowState()

        // ----- adentro de una lista -----
        openName?.let { renderList(it); return }

        // ----- pestañas -----
        val favs = Music.favorites(this); val lists = Music.listNames(this); val bl = Music.blocked(this)
        // botones de pestaña: mismo ancho, centrados, con ícono; el elegido en rojo
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(Color.parseColor("#1A1A1A"), 18); setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        data class T(val label: String, val n: Int, val icon: Int)
        listOf(T("Explorar", -1, R.drawable.ic_search), T("Me gusta", favs.size, R.drawable.ic_like), T("Listas", lists.size, R.drawable.ic_library),
               T("Bloqueados", bl.size, R.drawable.ic_dislike)).forEachIndexed { i, t ->
            val sel = i == tab
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = round(if (sel) RED else Color.TRANSPARENT, 14)
                setPadding(dp(4), dp(10), dp(4), dp(10))
                isClickable = true
                foreground = android.util.TypedValue().let { v ->
                    theme.resolveAttribute(android.R.attr.selectableItemBackground, v, true); getDrawable(v.resourceId)
                }
                setOnClickListener { tab = i; render() }
                addView(ImageView(this@MusicActivity).apply {
                    setImageResource(t.icon); setColorFilter(if (sel) Color.WHITE else GRAY)
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(tv(t.label, 14f, if (sel) Color.WHITE else GRAY, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
                if (t.n >= 0) addView(tv("${t.n}", 12f, if (sel) Color.parseColor("#FFD6DC") else Color.parseColor("#777777")).apply { gravity = Gravity.CENTER })
            }
            tabs.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        add(tabs, 18)

        when (tab) {
            0 -> explorar()
            1 -> {
                if (favs.isEmpty()) empty("Todavía no hay temas", "Tocá Me gusta mientras suena un tema y aparece acá.")
                else {
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    r.addView(pill("Reproducir todo", true, R.drawable.ic_play_small) { Music.playAll(this, favs, false) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                    r.addView(pill("Aleatorio", false, R.drawable.ic_shuffle) { Music.playAll(this, favs, true) }, LinearLayout.LayoutParams(0, -2, 1f))
                    add(r, 14)
                    favs.forEach { t -> trackRow(t) }
                }
            }
            2 -> {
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

    private fun pedirInicio() {
        inicioFallo = false
        Yt.inicioMusica(this) { s -> inicio = s; inicioFallo = s.isEmpty(); if (tab == 0 && resultados == null) render() }
    }

    // ---------- Explorar: buscar música y el inicio de YouTube Music ----------

    private fun explorar() {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val et = EditText(this).apply {
            hint = "Buscar temas o artistas"; setHintTextColor(Color.parseColor("#888888")); setTextColor(Color.WHITE)
            setText(consulta); textSize = 16f; isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = round(CARD, 20); setPadding(dp(16), dp(11), dp(16), dp(11))
        }
        val hacer = {
            val q = et.text.toString().trim()
            if (q.isNotEmpty()) {
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(et.windowToken, 0)
                consulta = q; resultados = emptyList(); buscando = true; render()
                Yt.buscar(this, q, true) { l ->
                    if (consulta != q) return@buscar
                    buscando = false
                    resultados = l.filter { !Music.isBlocked(this, it.id) }
                    if (tab == 0) render()
                }
            }
        }
        et.setOnEditorActionListener { _, a, _ -> if (a == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { hacer(); true } else false }
        fila.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        fila.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { hacer() }
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        add(fila, 14)

        val r = resultados
        if (r != null) {
            val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            h.addView(tv("Resultados", 20f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            h.addView(pill("✕ Cerrar", false) { consulta = ""; resultados = null; buscando = false; render() })
            add(h, 10)
            when {
                buscando -> empty("Buscando…", "")
                r.isEmpty() -> empty("No se encontró nada", "Probá con otras palabras o revisá la conexión.")
                else -> r.forEach { trackRow(it) }
            }
            return
        }
        if (inicio.isEmpty()) {
            if (inicioFallo) {
                empty("No se pudo cargar la música", "Revisá la conexión. Igual podés buscar arriba.")
                add(pill("Reintentar", true) { pedirInicio(); render() }, 12)
            } else empty("Cargando música…", "Si tarda mucho, revisá la conexión.")
            return
        }
        inicio.forEach { sec ->
            add(tv(sec.titulo.ifBlank { "Para escuchar" }, 20f, bold = true).apply { setPadding(0, dp(10), 0, 0) }, 8)
            sec.temas.take(12).forEach { trackRow(it) }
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
            setOnClickListener { openName = name; render() }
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

    // ---------- pantalla de una lista ----------

    private var openName: String? = null
    private var player: MiniPlayer? = null
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { if (nowState() != shownState) render() else player?.update(); ticker.postDelayed(this, 1000) }
    }
    private var shownState = ""
    private fun nowState() = "${Engine.hayAlgo()}|${Engine.music}"

    override fun onPause() { super.onPause(); ticker.removeCallbacks(tick) }
    override fun onPostResume() { super.onPostResume(); ticker.removeCallbacks(tick); ticker.post(tick) }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        if (openName != null) { openName = null; render() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun renderList(name: String) {
        val l = Music.list(this, name)
        // encabezado: volver · nombre · ⋮
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("‹  Listas", 16f, GRAY, true).apply {
            setPadding(0, dp(8), dp(12), dp(8)); setOnClickListener { openName = null; render() }
        })
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { listMenu(name) }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        add(head, 4)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(thumb(l.firstOrNull()?.id, 96, 96))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0) }
        tx.addView(tv(name, 24f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        tx.addView(tv("Lista · ${l.size} ${if (l.size == 1) "tema" else "temas"}", 14f, GRAY))
        top.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        add(top, 16)

        if (l.isEmpty()) {
            empty("La lista está vacía", "Mientras suena un tema, tocá el botón de lista para agregarlo acá.")
            return
        }
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(pill("Reproducir todo", true, R.drawable.ic_play_small) { Music.playAll(this, l, false) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        r.addView(pill("Aleatorio", false, R.drawable.ic_shuffle) { Music.playAll(this, l, true) }, LinearLayout.LayoutParams(0, -2, 1f))
        add(r, 14)
        l.forEach { t ->
            trackRow(t, listOf<Pair<String, () -> Unit>>("Quitar de esta lista" to { Music.removeFromList(this, name, t.id); render() }))
        }
    }

    private fun listMenu(name: String) {
        val l = Music.list(this, name)
        val items = listOf<Pair<String, () -> Unit>>(
            "Reproducir todo" to { Music.playAll(this, l, false) },
            "Aleatorio" to { Music.playAll(this, l, true) },
            "Cambiar nombre" to {
                val et = EditText(this).apply { setText(name); setPadding(dp(20), dp(16), dp(20), dp(16)) }
                AlertDialog.Builder(this).setTitle("Cambiar nombre").setView(et)
                    .setPositiveButton("Guardar") { _, _ ->
                        val n = et.text.toString().trim()
                        Music.renameList(this, name, n)
                        if (n.isNotEmpty() && n in Music.listNames(this)) openName = n
                        render()
                    }.setNegativeButton("Cancelar", null).show()
            },
            "Borrar lista" to {
                AlertDialog.Builder(this).setMessage("¿Borrar la lista \"$name\"?")
                    .setPositiveButton("Borrar") { _, _ -> Music.deleteList(this, name); openName = null; render() }
                    .setNegativeButton("No", null).show()
            },
        )
        AlertDialog.Builder(this).setTitle(name).setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }
}
