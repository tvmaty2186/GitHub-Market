package ar.maty.juegossinpublicidad

import android.app.Activity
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
    private var tab = 0   // 0 Inicio · 1 Me gusta · 2 Listas · 3 Historial · 4 Bloqueados (desde el menú ⋮)
    private lateinit var scroll: ScrollView
    private lateinit var teleUi: TeleUi
    private val navBtns = ArrayList<Pair<ImageView, TextView>>()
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
        window.navigationBarColor = Color.parseColor("#0A0A0A")
        Yt.init(this)
        teleUi = TeleUi(this, RED, musica = true,
            traer = { t, ms -> Engine.playMusicaDesde(this, t, ms); render() },
            buscarTitulo = { id -> ((resultados ?: emptyList()) + inicio.flatMap { it.temas } + Music.favorites(this)).firstOrNull { it.id == id }?.title })

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }

        // ----- barra de arriba: ⋮ · Mi música · tele · buscar -----
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "Opciones de música"
            setOnClickListener { opciones() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_note_white)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) })
        top.addView(tv("Mi música", 21f, bold = true).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(teleUi.boton(), LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { tab = 0; openName = null; render(); scroll.scrollTo(0, 0) }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        outer.addView(top, LinearLayout.LayoutParams(-1, -2))

        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(30)) }
        scroll = ScrollView(this).apply { addView(col) }
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        outer.addView(teleUi.barra, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })

        // ----- barra de abajo, como YouTube Music: Inicio · Me gusta · Listas · Historial -----
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0A")); setPadding(0, dp(6), 0, dp(6)); elevation = dp(8).toFloat()
        }
        listOf(R.drawable.ic_home to "Inicio", R.drawable.ic_like to "Me gusta",
               R.drawable.ic_library to "Listas", R.drawable.ic_history to "Historial").forEachIndexed { i, (icon, label) ->
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true
                foreground = android.util.TypedValue().let { v -> theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true); getDrawable(v.resourceId) }
                setOnClickListener { tab = i; openName = null; render(); scroll.scrollTo(0, 0) }
            }
            val iv = ImageView(this).apply { setImageResource(icon) }
            val t = TextView(this).apply { text = label; textSize = 11f; gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
            b.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26))); b.addView(t)
            navBtns += iv to t
            nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        outer.addView(nav, LinearLayout.LayoutParams(-1, -2))
        setContentView(outer)
        if (savedInstanceState == null && !intent.getBooleanExtra("explorar", false) && Music.favorites(this).isNotEmpty()) tab = 1
        pedirInicio()
    }

    override fun onResume() { super.onResume(); teleUi.alVolver(); render() }

    private fun pintarBarra() {
        navBtns.forEachIndexed { i, (iv, t) ->
            val on = i == tab
            iv.setColorFilter(if (on) Color.WHITE else Color.parseColor("#8A8A8A"))
            t.setTextColor(if (on) Color.WHITE else Color.parseColor("#8A8A8A"))
            t.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    // ---------- menú ⋮ ----------

    private fun opciones() {
        val cuenta = Yt.cuenta()
        val h = Hoja(this, "Música", cuenta?.let { "Cuenta: $it" } ?: "Sin sesión iniciada", acento = RED)
        h.item(R.drawable.ic_cast, if (Tele.conectada) "Control de la tele" else "Escuchar en la tele",
            sub = Tele.actual?.let { "Conectado a ${it.nombre}" }) { teleUi.abrir() }
        if (Engine.hayAlgo() && Engine.music) Engine.currentId?.let { id ->
            val t = Track(id, Engine.title ?: "", Engine.artist ?: "")
            h.seccion("Sonando ahora")
            h.item(R.drawable.ic_mix, "Mix de temas parecidos", sub = t.title) { Music.mix(this, t) }
            h.item(R.drawable.ic_playlist_add, "Agregar a una lista") { Music.pickList(this, t) { render() } }
        }
        h.seccion("Tu música")
        h.item(R.drawable.ic_playlist_add, "Nueva lista") { newList() }
        h.item(R.drawable.ic_dislike, "Temas bloqueados", valor = "${Music.blocked(this).size}") { tab = 4; openName = null; render() }
        h.item(R.drawable.ic_play_small, "Ir a YouTube (videos)") { startActivity(android.content.Intent(this, YouTubeActivity::class.java)) }
        h.seccion("Cuenta")
        if (cuenta != null) h.item(R.drawable.ic_stop, "Cerrar sesión", sub = cuenta, color = Color.parseColor("#FF8A8A")) {
            CuentaUi.cerrar(this, RED) { inicio = emptyList(); pedirInicio(); render() }
        } else h.item(R.drawable.ic_person, "Iniciar sesión con Google", sub = "Tu música y recomendaciones", color = RED) {
            CuentaUi.iniciar(this, RED) { inicio = emptyList(); pedirInicio(); render() }
        }
        h.show()
    }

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

        pintarBarra()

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

        val favs = Music.favorites(this); val lists = Music.listNames(this); val bl = Music.blocked(this)
        fun titulo(t: String, sub: String? = null) {
            add(tv(t, 24f, bold = true), if (sub == null) 12 else 2)
            if (sub != null) add(tv(sub, 13f, GRAY), 12)
        }

        when (tab) {
            0 -> explorar()
            1 -> {
                titulo("Me gusta", "${favs.size} ${if (favs.size == 1) "tema" else "temas"}")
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
                titulo("Listas", "${lists.size} ${if (lists.size == 1) "lista" else "listas"}")
                add(pill("Nueva lista", false, R.drawable.ic_playlist_add) { newList() }, 14)
                if (lists.isEmpty()) empty("Sin listas todavía", "Creá una lista o tocá Lista mientras suena un tema.")
                lists.forEach { name -> listRow(name) }
            }
            3 -> {
                val hist = Music.history(this, "hm")
                titulo("Historial", "Lo último que escuchaste")
                if (hist.isEmpty()) empty("Todavía no escuchaste nada", "Lo que escuches va a aparecer acá.")
                hist.forEach { t -> trackRow(t) }
            }
            else -> {
                titulo("Bloqueados", "No vuelven a sonar")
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
        Hoja.preguntar(this, "Nueva lista", "Ej: Para el auto", boton = "Crear", acento = RED) { n -> Music.createList(this, n); tab = 2; render() }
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

    override fun onPause() { super.onPause(); ticker.removeCallbacks(tick); teleUi.alIrse() }
    override fun onPostResume() { super.onPostResume(); ticker.removeCallbacks(tick); ticker.post(tick) }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        if (openName != null) { openName = null; render() } else if (tab != 0) { tab = 0; render() } else @Suppress("DEPRECATION") super.onBackPressed()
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
        val h = Hoja(this, name, "Lista · ${l.size} temas", acento = RED)
        h.item(R.drawable.ic_play_white, if (Tele.conectada) "Reproducir en la tele" else "Reproducir todo") { Music.playAll(this, l, false) }
        h.item(R.drawable.ic_shuffle, "Aleatorio") { Music.playAll(this, l, true) }
        h.item(R.drawable.ic_settings, "Cambiar nombre") {
            Hoja.preguntar(this, "Cambiar nombre", "Nombre de la lista", name, acento = RED) { n ->
                Music.renameList(this, name, n)
                if (n in Music.listNames(this)) openName = n
                render()
            }
        }
        h.item(R.drawable.ic_block, "Borrar lista", color = Color.parseColor("#FF8A8A")) {
            Hoja.confirmar(this, "¿Borrar la lista \"$name\"?", "Borrar", RED) { Music.deleteList(this, name); openName = null; render() }
        }
        h.show()
    }
}
