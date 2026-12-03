package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.exoplayer2.ui.PlayerView

/** YouTube sin anuncios y sin navegador: buscar, inicio, el video arriba y los sugeridos abajo. */
class YouTubeActivity : Activity() {

    companion object { @Volatile var inPip = false }

    private val BG = Color.parseColor("#0F0F0F")
    private val GRAY = Color.parseColor("#AAAAAA")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 20) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    private lateinit var bar: LinearLayout
    private lateinit var search: EditText
    private lateinit var playerBox: FrameLayout
    private lateinit var pv: PlayerView
    private lateinit var fullBtn: ImageView
    private lateinit var info: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var chanTv: TextView
    private lateinit var estadoTv: TextView
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout

    private var fullScreen = false
    private var capChip: TextView? = null
    private lateinit var nav: LinearLayout
    private lateinit var teleBar: LinearLayout
    private lateinit var teleTv: TextView
    private lateinit var telePlay: ImageView
    private lateinit var castBtn: ImageView
    private val navBtns = ArrayList<Pair<ImageView, TextView>>()
    /** Botón de abajo elegido: 0 Inicio · 1 Shorts · 2 Historial · 3 Tú (-1: una búsqueda u otra lista). */
    private var tabSel = 0
    /** Qué muestra la lista: resultados de una búsqueda (si hay) o, si no, los sugeridos / el inicio. */
    private var busqueda: String? = null
    private var resultados: List<Track> = emptyList()
    private var buscando = false
    private var inicio: List<Seccion> = emptyList()
    private var inicioEstado = 0   // 0 sin pedir · 1 pidiendo · 2 listo · 3 falló
    private var mostrado = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        Yt.init(this)

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }

        // ----- barra de arriba: minimizar (sigue sonando) y buscar -----
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#141414"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "Opciones de YouTube"
            setOnClickListener { opciones() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) })
        bar.addView(TextView(this).apply {
            text = "⌄ Juegos"; setTextColor(Color.WHITE); textSize = 15f
            setPadding(dp(12), dp(9), dp(12), dp(9)); background = round(Color.parseColor("#2A2A2A"))
            setOnClickListener { minimize() }
        })
        search = EditText(this).apply {
            hint = "Buscar en YouTube"; setHintTextColor(Color.parseColor("#888888")); setTextColor(Color.WHITE)
            textSize = 16f; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = round(Color.parseColor("#262626")); setPadding(dp(14), dp(9), dp(14), dp(9))
            setOnEditorActionListener { _, a, e ->
                if (a == EditorInfo.IME_ACTION_SEARCH || e?.keyCode == KeyEvent.KEYCODE_ENTER) { buscar(); true } else false
            }
        }
        bar.addView(search, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        castBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_cast); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "Ver en la tele"
            setOnClickListener { tele() }
        }
        bar.addView(castBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { buscar() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        outer.addView(bar, LinearLayout.LayoutParams(-1, -2))

        // ----- el video -----
        playerBox = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        pv = PlayerView(this).apply { setShutterBackgroundColor(Color.BLACK); controllerShowTimeoutMs = 3000 }
        playerBox.addView(pv, FrameLayout.LayoutParams(-1, -1))
        fullBtn = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_crop); setColorFilter(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10)); background = round(Color.parseColor("#66000000"), 22)
            contentDescription = "Pantalla completa"
            setOnClickListener { setFull(!fullScreen) }
        }
        playerBox.addView(fullBtn, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        outer.addView(playerBox, LinearLayout.LayoutParams(-1, resources.displayMetrics.widthPixels * 9 / 16))

        // ----- título, canal y botones -----
        info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(4)) }
        titleTv = TextView(this).apply { textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        chanTv = TextView(this).apply { textSize = 13f; setTextColor(GRAY); maxLines = 2; setOnClickListener { verCanal() } }
        estadoTv = TextView(this).apply { textSize = 13f; setTextColor(Color.parseColor("#FF6B6B")); visibility = View.GONE }
        info.addView(titleTv); info.addView(chanTv); info.addView(estadoTv)
        val botones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(4)) }
        fun chip(icon: Int, t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            Ui.start(this, icon, Color.WHITE, 16)
            background = round(Color.parseColor("#272727")); setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { onClick() }
        }.also { botones.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }) }
        chip(R.drawable.ic_prev, "") { Engine.prev() }
        chip(R.drawable.ic_next, "Siguiente") { Engine.next() }
        chip(R.drawable.ic_cast, "Tele") { tele() }
        capChip = chip(R.drawable.ic_library, "Capítulos") { capitulos() }
        chip(R.drawable.ic_more, "Comentarios") { comentarios() }
        chip(R.drawable.ic_home, "Canal") { verCanal() }
        chip(R.drawable.ic_block, "Bloquear") {
            if (Music.blockCurrentVideo(this)) Toast.makeText(this, "Video bloqueado: no vuelve a aparecer", Toast.LENGTH_SHORT).show()
        }
        chip(R.drawable.ic_share, "Compartir") {
            val id = Engine.currentId ?: return@chip
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${Engine.title}\nhttps://youtu.be/$id"), "Compartir video"))
        }
        info.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(botones) })
        outer.addView(info, LinearLayout.LayoutParams(-1, -2))

        // ----- lista (inicio, resultados o sugeridos) -----
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(40)) }
        scroll = ScrollView(this).apply { addView(list) }
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // ----- barra de abajo, como la de YouTube: Inicio · Shorts · Historial · Tú -----
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0F0F0F")); setPadding(0, dp(6), 0, dp(6))
            elevation = dp(8).toFloat()
        }
        listOf(R.drawable.ic_home to "Inicio", R.drawable.ic_shorts to "Shorts",
               R.drawable.ic_history to "Historial", R.drawable.ic_person to "Tú").forEachIndexed { i, (icon, label) ->
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                isClickable = true
                foreground = android.util.TypedValue().let { v -> theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true); getDrawable(v.resourceId) }
                setOnClickListener { pestana(i) }
            }
            val iv = ImageView(this).apply { setImageResource(icon) }
            val tv = TextView(this).apply { text = label; textSize = 11f; gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
            b.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26)))
            b.addView(tv)
            navBtns += iv to tv
            nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        // ----- "en la tele": aparece mientras se transmite -----
        teleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B3D3A")); setPadding(dp(12), dp(6), dp(6), dp(6))
            visibility = View.GONE
            setOnClickListener { controlTele() }
        }
        teleBar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_cast); setColorFilter(TURQUESA) }, LinearLayout.LayoutParams(dp(24), dp(24)))
        teleTv = TextView(this).apply { textSize = 13f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, dp(6), 0) }
        teleBar.addView(teleTv, LinearLayout.LayoutParams(0, -2, 1f))
        telePlay = ImageView(this).apply { setColorFilter(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8)); setOnClickListener { Tele.alternar() } }
        teleBar.addView(telePlay, LinearLayout.LayoutParams(dp(42), dp(42)))
        teleBar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_stop); setColorFilter(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Dejar de transmitir"
            setOnClickListener { dejarTele(false) }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        outer.addView(teleBar, LinearLayout.LayoutParams(-1, -2))

        outer.addView(nav, LinearLayout.LayoutParams(-1, -2))
        setContentView(outer)

        manejar(intent)
    }

    private fun manejar(i: Intent?) {
        val q = i?.getStringExtra("buscar")
        if (!q.isNullOrBlank()) { search.setText(q); buscar() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        manejar(intent)
    }

    // ---------- búsqueda e inicio ----------

    private fun buscar() {
        val q = search.text.toString().trim()
        if (q.isEmpty()) return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
        tabSel = -1
        mostrarLista("Resultados: $q") { cb -> Yt.buscar(this, q, false, cb) }
    }

    /** Muestra una lista de videos con título (búsqueda, canal, suscripciones, una lista...). */
    private fun mostrarLista(titulo: String, pedir: ((List<Track>) -> Unit) -> Unit) {
        busqueda = titulo; resultados = emptyList(); buscando = true; mostrado = ""
        scroll.scrollTo(0, 0)
        render()
        pedir { l ->
            if (busqueda != titulo) return@pedir
            buscando = false
            resultados = l.filter { !Music.isBlockedVideo(this, it.id) }
            mostrado = ""
            render()
            if (l.isEmpty()) Toast.makeText(this, "No se encontró nada. Revisá la conexión.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Se pide una sola vez (antes se pedía en cada redibujado y quedaba en un bucle). */
    private fun cargarInicio() {
        if (inicioEstado == 1 || inicioEstado == 2) return
        inicioEstado = 1
        Yt.inicio(this) { s -> inicio = s; inicioEstado = if (s.isEmpty()) 3 else 2; mostrado = ""; render() }
    }

    // ---------- dibujar ----------

    private val alCambiar: () -> Unit = { render() }

    private fun pintarBarra() {
        if (busqueda == null) tabSel = 0
        navBtns.forEachIndexed { i, (iv, tv) ->
            val on = i == tabSel
            iv.setColorFilter(if (on) Color.WHITE else Color.parseColor("#8A8A8A"))
            tv.setTextColor(if (on) Color.WHITE else Color.parseColor("#8A8A8A"))
            tv.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Botones de la barra de abajo. */
    private fun pestana(i: Int) {
        when (i) {
            0 -> {   // Inicio
                tabSel = 0; busqueda = null; search.setText(""); mostrado = ""
                scroll.smoothScrollTo(0, 0); render()
            }
            1 -> { tabSel = 1; mostrarLista("Shorts") { cb -> Yt.shorts(this, cb) } }
            2 -> {   // Historial: el de la cuenta de YouTube (con sesión) o lo visto en este celular
                tabSel = 2
                val local = Music.history(this, "hv")
                if (Yt.conSesion()) mostrarLista("Historial") { cb -> Yt.historial(this) { l -> cb(l.ifEmpty { local }) } }
                else mostrarLista("Historial") { cb -> cb(local) }
            }
            3 -> tu()
        }
        pintarBarra()
    }

    /** "Tú": la cuenta y lo tuyo de YouTube. */
    private fun tu() {
        val cuenta = Yt.cuenta()
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (cuenta != null) {
            items += "Suscripciones" to { tabSel = 3; mostrarLista("Suscripciones") { cb -> Yt.suscripciones(this, cb) }; pintarBarra() }
            items += "Mis listas de YouTube" to { misListas() }
            items += "Cerrar sesión ($cuenta)" to { cerrarSesion() }
        } else items += "Iniciar sesión con Google" to { iniciarSesion() }
        items += "Opciones (calidad, subtítulos, SponsorBlock…)" to { opciones() }
        android.app.AlertDialog.Builder(this).setTitle(cuenta ?: "Sin sesión iniciada")
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    private fun render() {
        pintarBarra()
        val video = Engine.hayAlgo() && !Engine.music
        playerBox.visibility = if (video) View.VISIBLE else View.GONE
        info.visibility = if (video && !fullScreen) View.VISIBLE else View.GONE
        if (video) {
            Engine.attach(pv)
            titleTv.text = Engine.title ?: ""
            val d = Engine.info
            chanTv.text = listOf(d?.canal?.ifBlank { null } ?: Engine.artist.orEmpty(), d?.vistas.orEmpty(), d?.fecha.orEmpty())
                .filter { it.isNotBlank() }.joinToString("  ·  ")
            capChip?.visibility = if (d?.capitulos.isNullOrEmpty()) View.GONE else View.VISIBLE
            val err = Engine.detalle.startsWith("No se pudo")
            estadoTv.visibility = if (err || Engine.loading) View.VISIBLE else View.GONE
            estadoTv.text = if (err) Engine.detalle else "Cargando…"
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (fullScreen) setFull(false)
        }

        // la lista solo se redibuja si cambió lo que muestra
        val q = busqueda
        val clave = when {
            q != null -> "b|$q|${resultados.size}|$buscando"
            video -> "s|${Engine.currentId}|${Engine.sugeridos.size}"
            else -> "i|${inicio.size}|$inicioEstado"
        }
        if (clave == mostrado) return
        mostrado = clave
        list.removeAllViews()
        when {
            q != null -> {
                header(q, "✕ Cerrar") { busqueda = null; search.setText(""); mostrado = ""; render() }
                if (buscando) cargando("Buscando…")
                else if (resultados.isEmpty()) cargando("No hay nada para mostrar")
                else resultados.forEach { fila(it) }
            }
            video -> {
                header("A continuación", null, null)
                if (Engine.sugeridos.isEmpty()) cargando("Buscando videos parecidos…") else Engine.sugeridos.forEach { fila(it) }
            }
            else -> {
                cargarInicio()
                if (inicioEstado == 3) header("No se pudo cargar YouTube. Revisá la conexión.", "Reintentar") { inicioEstado = 0; mostrado = ""; render() }
                else if (inicio.isEmpty()) cargando("Cargando YouTube…")
                inicio.forEach { s -> header(s.titulo.ifBlank { "Para ver" }, null, null); s.temas.forEach { fila(it) } }
            }
        }
    }

    private fun header(t: String, accion: String?, onClick: (() -> Unit)?) {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(14), dp(2), dp(8)) }
        r.addView(TextView(this).apply { text = t; textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, -2, 1f))
        if (accion != null && onClick != null) r.addView(TextView(this).apply {
            text = accion; textSize = 14f; setTextColor(Color.WHITE); background = round(Color.parseColor("#272727"))
            setPadding(dp(12), dp(6), dp(12), dp(6)); setOnClickListener { onClick() }
        })
        list.addView(r)
    }

    private fun cargando(t: String) {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(30), 0, dp(30)) }
        r.addView(ProgressBar(this), LinearLayout.LayoutParams(dp(28), dp(28)))
        r.addView(TextView(this).apply { text = "  $t"; setTextColor(GRAY); textSize = 15f })
        list.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    private fun fila(t: Track) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { elegir(t) }
            setOnLongClickListener { menu(t); true }
        }
        val box = FrameLayout(this)
        box.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(Color.parseColor("#2A2A2A"), 10); outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
            Thumbs.load(this, t.id)
        }, FrameLayout.LayoutParams(dp(160), dp(90)))
        if (t.dur.isNotEmpty()) box.addView(TextView(this).apply {
            text = t.dur; textSize = 11f; setTextColor(Color.WHITE); background = round(Color.parseColor("#CC000000"), 4)
            setPadding(dp(4), dp(1), dp(4), dp(1))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })
        r.addView(box, LinearLayout.LayoutParams(dp(160), dp(90)))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        tx.addView(TextView(this).apply { text = t.title; textSize = 14f; setTextColor(Color.WHITE); maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
        tx.addView(TextView(this).apply { text = t.artist; textSize = 12f; setTextColor(GRAY); maxLines = 1; setPadding(0, dp(4), 0, 0) })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(GRAY); setPadding(dp(8), dp(8), dp(4), dp(8))
            setOnClickListener { menu(t) }
        }, LinearLayout.LayoutParams(dp(36), dp(40)))
        list.addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    private fun elegir(t: Track) {
        if (Tele.conectada) { mandarATele(t, 0); return }
        busqueda = null; search.setText(""); mostrado = ""
        Engine.playVideo(this, t)
        scroll.scrollTo(0, 0)
        render()
    }

    private fun menu(t: Track) {
        val items = listOf<Pair<String, () -> Unit>>(
            "Ver ahora" to { elegir(t) },
            (if (Tele.conectada) "Ver en el celular" else "Ver en la tele") to {
                if (Tele.conectada) { busqueda = null; search.setText(""); mostrado = ""; Engine.playVideo(this, t); render() }
                else { teleDespues = t; tele() }
            },
            "Escuchar como música (solo audio)" to { Engine.playMix(this, t); startActivity(Intent(this, MusicActivity::class.java)) },
            "Compartir" to {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "${t.title}\nhttps://youtu.be/${t.id}"), "Compartir video"))
            },
            "Bloquear este video" to {
                Music.blockVideo(this, t)
                resultados = resultados.filter { it.id != t.id }
                Engine.sugeridos = Engine.sugeridos.filter { it.id != t.id }
                mostrado = ""; render()
            },
        )
        android.app.AlertDialog.Builder(this).setTitle(t.title).setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    // ---------- menú ⋮ (todas las opciones de YouTube) ----------

    private fun siNo(v: Boolean) = if (v) "Sí" else "No"

    private fun opciones() {
        val video = Engine.hayAlgo() && !Engine.music
        val cuenta = Yt.cuenta()
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (cuenta != null) {
            items += "Suscripciones" to { mostrarLista("Suscripciones") { cb -> Yt.suscripciones(this, cb) } }
            items += "Mis listas de YouTube" to { misListas() }
            items += "Historial de YouTube" to { mostrarLista("Historial") { cb -> Yt.historial(this, cb) } }
        }
        items += "Calidad: ${Ajustes.nombreCalidad()}" to { elegirCalidad() }
        items += "Velocidad: ${Ajustes.nombreVelocidad()}" to { elegirVelocidad() }
        items += "Subtítulos: ${nombreSubtitulos()}" to { elegirSubtitulos() }
        if (video) {
            if (!Engine.info?.capitulos.isNullOrEmpty()) items += "Capítulos" to { capitulos() }
            items += "Comentarios" to { comentarios() }
            items += "Ver el canal" to { verCanal() }
        }
        items += "Saltear publicidad de los youtubers: ${siNo(Ajustes.sponsor)}" to {
            Ajustes.sponsor = !Ajustes.sponsor
            aviso(if (Ajustes.sponsor) "Se van a saltear solas las partes de publicidad, intros y \"suscribite\" (SponsorBlock)" else "Ya no se saltean")
        }
        items += "Seguir donde lo dejé: ${siNo(Ajustes.retomar)}" to {
            Ajustes.retomar = !Ajustes.retomar
            aviso(if (Ajustes.retomar) "Los videos van a seguir donde los dejaste" else "Los videos van a arrancar desde el principio")
        }
        items += "Mostrar Shorts: ${siNo(Ajustes.shorts)}" to {
            Ajustes.shorts = !Ajustes.shorts; recargar()
            aviso(if (Ajustes.shorts) "Se muestran los Shorts" else "Los Shorts quedan ocultos")
        }
        items += "Títulos sin clickbait (DeArrow): ${siNo(Ajustes.dearrow)}" to {
            Ajustes.dearrow = !Ajustes.dearrow; recargar()
            aviso(if (Ajustes.dearrow) "Los títulos exagerados se cambian por títulos normales" else "Títulos originales")
        }
        items += (if (cuenta != null) "Cuenta: $cuenta · Cerrar sesión" else "Iniciar sesión con Google") to {
            if (cuenta != null) cerrarSesion() else iniciarSesion()
        }
        android.app.AlertDialog.Builder(this).setTitle("YouTube")
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    private fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    /** Vuelve a pedir el inicio y lo que se está mostrando (al cambiar Shorts, DeArrow o la cuenta). */
    private fun recargar() {
        inicio = emptyList(); inicioEstado = 0; mostrado = ""
        render()
    }

    private fun elegirCalidad() {
        val l = Ajustes.calidades
        android.app.AlertDialog.Builder(this).setTitle("Calidad del video")
            .setSingleChoiceItems(l.map { it.second }.toTypedArray(), l.indexOfFirst { it.first == Ajustes.calidad }) { d, w ->
                Ajustes.calidad = l[w].first; Engine.aplicarCalidad(); d.dismiss()
                aviso("Calidad: ${l[w].second}")
            }.show()
    }

    private fun elegirVelocidad() {
        val l = Ajustes.velocidades
        android.app.AlertDialog.Builder(this).setTitle("Velocidad")
            .setSingleChoiceItems(l.map { Ajustes.nombreVelocidad(it) }.toTypedArray(), l.indexOf(Ajustes.velocidad)) { d, w ->
                Ajustes.velocidad = l[w]; Engine.aplicarVelocidad(); d.dismiss()
            }.show()
    }

    private fun nombreSubtitulos(): String {
        val lang = Ajustes.subtitulos
        if (lang.isBlank()) return "No"
        return Engine.subtitulosDisponibles().firstOrNull { it.first == lang }?.second
            ?: java.util.Locale(lang).getDisplayLanguage(java.util.Locale("es")).replaceFirstChar { it.uppercase() }
    }

    private fun elegirSubtitulos() {
        val disp = Engine.subtitulosDisponibles()
        val l = listOf("" to "Sin subtítulos") + disp
        if (disp.isEmpty() && Engine.hayAlgo()) aviso("Este video no tiene subtítulos")
        // Sin video andando se puede elegir igual español o inglés para los próximos.
        val opciones = if (disp.isEmpty()) listOf("" to "Sin subtítulos", "es" to "Español", "en" to "Inglés") else l
        android.app.AlertDialog.Builder(this).setTitle("Subtítulos")
            .setSingleChoiceItems(opciones.map { it.second }.toTypedArray(), opciones.indexOfFirst { it.first == Ajustes.subtitulos }.coerceAtLeast(0)) { d, w ->
                Ajustes.subtitulos = opciones[w].first; Engine.aplicarSubtitulos(); d.dismiss()
            }.show()
    }

    private fun fmt(ms: Long): String { val t = ms / 1000; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }

    private fun capitulos() {
        val caps = Engine.info?.capitulos.orEmpty()
        if (caps.isEmpty()) { aviso("Este video no tiene capítulos"); return }
        android.app.AlertDialog.Builder(this).setTitle("Capítulos")
            .setItems(caps.map { "${fmt(it.second)}   ${it.first}" }.toTypedArray()) { _, w -> Engine.seekTo(caps[w].second) }.show()
    }

    private fun verCanal() {
        val d = Engine.info
        val id = d?.canalId
        if (id.isNullOrBlank()) { aviso("Todavía no llegaron los datos del canal, probá en un momento"); return }
        mostrarLista("Canal: ${d?.canal?.ifBlank { null } ?: Engine.artist.orEmpty()}") { cb -> Yt.canal(this, id, cb) }
    }

    // ----- comentarios -----

    private fun comentarios() {
        val clave = Engine.info?.comentarios
        if (clave.isNullOrBlank()) { aviso("Este video no tiene comentarios (o todavía no cargaron)"); return }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Comentarios")
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Cerrar", null).show()
        fun cargarComentarios(k: String) {
            val espera = TextView(this).apply { text = "Cargando comentarios…"; setPadding(0, dp(12), 0, dp(12)) }
            col.addView(espera)
            Yt.comentarios(this, k) { l, sig ->
                if (!dlg.isShowing) return@comentarios
                col.removeView(espera)
                if (l.isEmpty() && col.childCount == 0) col.addView(TextView(this).apply { text = "No se pudieron cargar los comentarios." })
                l.forEach { cm -> col.addView(filaComentario(cm)) }
                if (sig != null) col.addView(TextView(this).apply {
                    text = "Ver más comentarios"; setTextColor(Color.parseColor("#1A73E8")); textSize = 15f
                    setPadding(0, dp(12), 0, dp(16))
                    setOnClickListener { col.removeView(this); cargarComentarios(sig) }
                })
            }
        }
        cargarComentarios(clave)
    }

    private fun filaComentario(cm: Comentario): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(10)) }
        b.addView(TextView(this).apply {
            text = listOf(cm.autor, cm.fecha).filter { it.isNotBlank() }.joinToString("  ·  ")
            textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#555555"))
        })
        b.addView(TextView(this).apply { text = cm.texto; textSize = 15f; setTextColor(Color.parseColor("#111111")); setPadding(0, dp(2), 0, 0) })
        val pie = listOfNotNull(cm.likes.takeIf { it.isNotBlank() && it != "0" }?.let { "👍 $it" },
            cm.respuestas?.let { "${cm.nResp.ifBlank { "Ver" }} respuestas" }).joinToString("    ")
        if (pie.isNotBlank()) b.addView(TextView(this).apply {
            text = pie; textSize = 13f; setTextColor(Color.parseColor("#1A73E8")); setPadding(0, dp(4), 0, 0)
            cm.respuestas?.let { k -> setOnClickListener { respuestas(cm, k) } }
        })
        return b
    }

    private fun respuestas(cm: Comentario, clave: String) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        col.addView(filaComentario(Comentario(cm.autor, cm.texto, cm.likes, cm.fecha, null, "")))
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Respuestas")
            .setView(ScrollView(this).apply { addView(col) }).setPositiveButton("Cerrar", null).show()
        Yt.comentarios(this, clave) { l, _ ->
            if (!dlg.isShowing) return@comentarios
            l.forEach { r -> col.addView(filaComentario(r).apply { setPadding(dp(16), paddingTop, 0, paddingBottom) }) }
        }
    }

    // ----- cuenta de Google -----

    private fun iniciarSesion() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val paso = TextView(this).apply { text = "Pidiendo un código a YouTube…"; textSize = 15f; setTextColor(Color.parseColor("#333333")) }
        val codigoTv = TextView(this).apply {
            textSize = 30f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); setTextColor(Color.BLACK)
            gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(14)); setTextIsSelectable(true)
        }
        col.addView(paso); col.addView(codigoTv)
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Iniciar sesión con Google").setView(col)
            .setPositiveButton("Copiar código y abrir YouTube", null)
            .setNegativeButton("Cancelar") { _, _ -> Yt.cancelarSesion() }
            .setOnCancelListener { Yt.cancelarSesion() }
            .show()
        val abrir = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
        abrir.isEnabled = false
        abrir.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Código", codigoTv.text))
            aviso("Código copiado: pegalo en la página y entrá con tu cuenta")
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/activate"))) }
            catch (e: Exception) { aviso("Abrí youtube.com/activate en el navegador") }
        }
        Yt.iniciarSesion(this,
            codigo = { c ->
                codigoTv.text = c
                paso.text = "1. Tocá el botón de abajo (copia el código y abre YouTube).\n" +
                    "2. Entrá con tu cuenta, pegá el código y tocá Permitir UNA sola vez.\n" +
                    "3. Volvé a FreePlay: se conecta solo.\n\n" +
                    "Si la página dice \"already redeemed\" (código ya usado), no pasa nada: volvé a FreePlay, ya quedó conectado."
                abrir.isEnabled = true
            },
            listo = {
                if (!isDestroyed) {
                    if (dlg.isShowing) dlg.dismiss()
                    recargar()
                }
            },
            error = { e -> paso.text = "No se pudo pedir el código ($e). Revisá la conexión y probá de nuevo." })
    }

    private fun cerrarSesion() {
        android.app.AlertDialog.Builder(this).setMessage("¿Cerrar la sesión de ${Yt.cuenta() ?: "Google"} en FreePlay?")
            .setPositiveButton("Cerrar sesión") { _, _ -> Yt.cerrarSesion(this) { aviso("Sesión cerrada"); recargar() } }
            .setNegativeButton("No", null).show()
    }

    private fun misListas() {
        aviso("Buscando tus listas…")
        Yt.misListas(this) { l ->
            if (l.isEmpty()) { aviso("No encontré listas en tu cuenta"); return@misListas }
            android.app.AlertDialog.Builder(this).setTitle("Mis listas de YouTube")
                .setItems(l.map { it.first }.toTypedArray()) { _, w ->
                    mostrarLista(l[w].first) { cb -> Yt.abrirLista(this, l[w].second, cb) }
                }.show()
        }
    }


    // ---------- ver en la tele (como "Transmitir" de YouTube) ----------

    private val TURQUESA = Color.parseColor("#2EC4B6")
    /** Video a mandar apenas se conecte (cuando se eligió "Ver en la tele" desde una lista). */
    private var teleDespues: Track? = null
    private var panelTele: android.app.AlertDialog? = null
    private val alCambiarTele: () -> Unit = { pintarTele() }

    private fun tituloEnTele(): String {
        Tele.titulo?.let { return it }
        val id = Tele.videoId ?: return "Nada todavía: elegí un video"
        val t = (resultados + Engine.sugeridos + inicio.flatMap { it.temas } + Engine.fila()).firstOrNull { it.id == id }
        if (t != null) Tele.titulo = t.title
        return t?.title ?: "Un video"
    }

    private fun pintarTele() {
        if (!::teleBar.isInitialized) return
        val on = Tele.conectada
        castBtn.setColorFilter(if (on) TURQUESA else Color.WHITE)
        teleBar.visibility = if (on && !fullScreen && !inPip) View.VISIBLE else View.GONE
        if (on) {
            teleTv.text = "En ${Tele.actual?.nombre ?: "la tele"}: ${tituloEnTele()}"
            telePlay.setImageResource(if (Tele.estado == 1 || Tele.estado == 3) R.drawable.ic_pause else R.drawable.ic_play_white)
        }
    }

    /** Botón de la tele: si ya está transmitiendo abre el control; si no, elegir la tele. */
    private fun tele() {
        if (Tele.conectada) { controlTele(); return }
        val teles = Tele.guardadas(this)
        if (teles.isEmpty()) { agregarTele(); return }
        val nombres = teles.map { "📺  ${it.nombre}" } + "➕  Agregar otra tele" + "🗑  Olvidar una tele"
        android.app.AlertDialog.Builder(this).setTitle("Ver en la tele")
            .setItems(nombres.toTypedArray()) { _, w ->
                when {
                    w < teles.size -> conectarTele(teles[w])
                    w == teles.size -> agregarTele()
                    else -> android.app.AlertDialog.Builder(this).setTitle("¿Cuál olvidar?")
                        .setItems(teles.map { it.nombre }.toTypedArray()) { _, i -> Tele.olvidar(this, teles[i]); aviso("Listo, la olvidé") }.show()
                }
            }
            .setNegativeButton("Cancelar") { _, _ -> teleDespues = null }
            .show()
    }

    private fun agregarTele() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), 0) }
        box.addView(TextView(this).apply {
            textSize = 14f
            text = "Se hace una sola vez por tele:\n\n" +
                "• FreePlay en la tele: Configuración → Control remoto → Añadir dispositivo.\n" +
                "• Tele con la app de YouTube: Ajustes → Vincular con código de TV.\n\n" +
                "Escribí acá el código de 12 números que aparece en la tele:"
        })
        val et = EditText(this).apply {
            hint = "123 456 789 012"; inputType = android.text.InputType.TYPE_CLASS_NUMBER
            textSize = 20f; isSingleLine = true
        }
        box.addView(et)
        val estado = TextView(this).apply { textSize = 13f; setTextColor(Color.parseColor("#FF6B6B")); setPadding(0, dp(6), 0, 0) }
        box.addView(estado)
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Agregar una tele").setView(box)
            .setPositiveButton("Vincular", null)
            .setNegativeButton("Cancelar") { _, _ -> teleDespues = null }
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cod = et.text.toString().filter { it.isDigit() }
                if (cod.length < 8) { estado.text = "Faltan números: el código tiene 12."; return@setOnClickListener }
                estado.setTextColor(GRAY); estado.text = "Vinculando…"
                Tele.vincular(this, cod) { p, err ->
                    if (isDestroyed) return@vincular
                    if (p == null) { estado.setTextColor(Color.parseColor("#FF6B6B")); estado.text = err; return@vincular }
                    dlg.dismiss()
                    conectarTele(p)
                }
            }
        }
        dlg.show()
    }

    private fun conectarTele(p: Tele.Pantalla) {
        aviso("Conectando con ${p.nombre}…")
        Tele.conectar(this, p) { err ->
            if (isDestroyed) return@conectar
            if (err != null) { teleDespues = null; android.app.AlertDialog.Builder(this).setTitle("No se pudo").setMessage(err).setPositiveButton("OK", null).show(); return@conectar }
            aviso("Conectado a ${p.nombre}")
            val pedido = teleDespues; teleDespues = null
            when {
                pedido != null -> mandarATele(pedido, 0)
                Engine.hayAlgo() && !Engine.music && Engine.currentId != null -> {
                    // lo que se estaba viendo sigue en la tele, en el mismo momento
                    val t = Track(Engine.currentId!!, Engine.title ?: "", Engine.artist ?: "")
                    mandarATele(t, Engine.currentMs())
                }
                else -> { pintarTele(); controlTele() }
            }
        }
    }

    private fun mandarATele(t: Track, desde: Long) {
        if (Engine.playing) Engine.pause()
        val sig = if (Engine.currentId == t.id) Engine.sugeridos else emptyList()
        Tele.ver(t, desde, sig) { ok -> if (!ok && !isDestroyed) aviso("No llegó a la tele. Probá de nuevo.") }
        aviso("Mandado a la tele: ${t.title}")
        pintarTele()
        if (panelTele?.isShowing != true) controlTele()
    }

    /** Volver a ver en el celular (desde donde iba en la tele) o solo cortar. */
    private fun dejarTele(traerAlCelular: Boolean) {
        val id = Tele.videoId; val ms = Tele.posicionMs(); val tit = tituloEnTele()
        Tele.desconectar(true)
        panelTele?.dismiss()
        if (traerAlCelular && id != null) {
            busqueda = null; search.setText(""); mostrado = ""
            Engine.playVideoDesde(this, Track(id, tit, ""), ms)
            render()
        }
        pintarTele()
    }

    /** El control remoto: pausa, adelantar, volumen, siguiente… */
    private fun controlTele() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val tit = TextView(this).apply { textSize = 16f; setTypeface(typeface, Typeface.BOLD); maxLines = 3 }
        val est = TextView(this).apply { textSize = 13f; setTextColor(GRAY); setPadding(0, dp(4), 0, dp(4)) }
        val barra = android.widget.SeekBar(this).apply { max = 1000 }
        val tiempos = TextView(this).apply { textSize = 12f; setTextColor(GRAY); gravity = Gravity.CENTER }
        box.addView(tit); box.addView(est); box.addView(barra); box.addView(tiempos)
        var tocando = false
        barra.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar, p: Int, u: Boolean) {
                if (u && Tele.duracionMs > 0) tiempos.text = "${fmt(Tele.duracionMs * p / 1000)} / ${fmt(Tele.duracionMs)}"
            }
            override fun onStartTrackingTouch(s: android.widget.SeekBar) { tocando = true }
            override fun onStopTrackingTouch(s: android.widget.SeekBar) {
                tocando = false
                if (Tele.duracionMs > 0) Tele.ir(Tele.duracionMs * s.progress / 1000)
            }
        })
        fun boton(fila: LinearLayout, icon: Int?, txt: String, grande: Boolean = false, f: () -> Unit) = TextView(this).apply {
            text = txt; textSize = if (grande) 15f else 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            if (icon != null) Ui.start(this, icon, Color.WHITE, if (grande) 26 else 20)
            background = round(Color.parseColor(if (grande) "#1E6F68" else "#333333"), 22)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { f() }
        }.also { fila.addView(it, LinearLayout.LayoutParams(0, -2, if (grande) 1.4f else 1f).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }) }
        val fila1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        boton(fila1, R.drawable.ic_prev, "") { Tele.anterior() }
        boton(fila1, null, "−10s") { Tele.ir(Tele.posicionMs() - 10_000) }
        val pp = boton(fila1, R.drawable.ic_pause, "", grande = true) { Tele.alternar() }
        boton(fila1, null, "+10s") { Tele.ir(Tele.posicionMs() + 10_000) }
        boton(fila1, R.drawable.ic_next, "") { Tele.siguiente() }
        box.addView(fila1)
        val fila2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        boton(fila2, null, "🔉 Bajar") { Tele.volumen((if (Tele.volumen < 0) 50 else Tele.volumen) - 10) }
        val vol = TextView(this).apply { gravity = Gravity.CENTER; setTextColor(GRAY); textSize = 13f }
        fila2.addView(vol, LinearLayout.LayoutParams(0, -2, 0.8f))
        boton(fila2, null, "🔊 Subir") { Tele.volumen((if (Tele.volumen < 0) 50 else Tele.volumen) + 10) }
        box.addView(fila2)
        box.addView(TextView(this).apply {
            textSize = 12f; setTextColor(GRAY); setPadding(dp(4), dp(8), dp(4), 0)
            text = "Tocá cualquier video de la lista y se ve en la tele."
        })

        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val pintar = object : Runnable {
            override fun run() {
                tit.text = tituloEnTele()
                est.text = when {
                    !Tele.conectada -> "Desconectado"
                    else -> "En ${Tele.actual?.nombre ?: "la tele"} · " + when (Tele.estado) {
                        1 -> "reproduciendo"; 2 -> "en pausa"; 3 -> "cargando…"; 0 -> "terminó"; else -> "esperando"
                    }
                }
                Ui.start(pp, if (Tele.estado == 1 || Tele.estado == 3) R.drawable.ic_pause else R.drawable.ic_play_white, Color.WHITE, 26)
                val d = Tele.duracionMs; val pos = Tele.posicionMs().coerceAtMost(if (d > 0) d else Long.MAX_VALUE)
                if (!tocando) {
                    barra.progress = if (d > 0) (pos * 1000 / d).toInt() else 0
                    tiempos.text = if (d > 0) "${fmt(pos)} / ${fmt(d)}" else fmt(pos)
                }
                vol.text = if (Tele.volumen >= 0) "Volumen ${Tele.volumen}" else "Volumen"
                if (panelTele?.isShowing == true) h.postDelayed(this, 500)
            }
        }
        panelTele?.dismiss()
        panelTele = android.app.AlertDialog.Builder(this).setTitle("📺 Control de la tele").setView(box)
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Ver en el celular") { _, _ -> dejarTele(true) }
            .setNegativeButton("Dejar de transmitir") { _, _ -> dejarTele(false) }
            .create()
        panelTele!!.setOnDismissListener { h.removeCallbacks(pintar) }
        panelTele!!.show()
        h.post(pintar)
    }

    // ---------- pantalla completa y ventanita ----------

    private fun setFull(on: Boolean) {
        fullScreen = on
        val visible = if (on || inPip) View.GONE else View.VISIBLE
        bar.visibility = visible; scroll.visibility = visible; nav.visibility = visible
        teleBar.visibility = if (on || inPip || !Tele.conectada) View.GONE else View.VISIBLE
        info.visibility = if (on || inPip || !Engine.hayAlgo() || Engine.music) View.GONE else View.VISIBLE
        fullBtn.visibility = if (inPip) View.GONE else View.VISIBLE
        playerBox.layoutParams = (playerBox.layoutParams as LinearLayout.LayoutParams).apply {
            if (on || inPip) { height = 0; weight = 1f } else { height = resources.displayMetrics.widthPixels.coerceAtMost(resources.displayMetrics.heightPixels) * 9 / 16; weight = 0f }
        }
        if (inPip) return
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                if (on) {
                    it.hide(WindowInsets.Type.systemBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else it.show(WindowInsets.Type.systemBars())
            }
        }
        requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                               else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** Va a la galería sin cortar el video. */
    private fun minimize() {
        AppLog.i("Minimizar (video sigue: ${Engine.playing})")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    @Deprecated("Activity API")
    override fun onBackPressed() {
        when {
            fullScreen -> setFull(false)
            busqueda != null && Engine.hayAlgo() && !Engine.music -> { busqueda = null; search.setText(""); mostrado = ""; render() }
            else -> minimize()   // vuelve a la galería SIN cortar el video
        }
    }

    // ventanita flotante al salir con un video andando
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Engine.playing && !Engine.music && Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: Exception) { AppLog.e("No se pudo abrir la ventanita", e) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        pv.useController = !isInPictureInPictureMode
        setFull(fullScreen)
        AppLog.i("Ventanita: $isInPictureInPictureMode")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!fullScreen && !inPip) setFull(false)
    }

    override fun onResume() {
        super.onResume()
        Engine.oyentes.add(alCambiar)
        Tele.escuchar(alCambiarTele); pintarTele()
        mostrado = ""
        render()
    }

    override fun onPause() {
        super.onPause()
        Engine.oyentes.remove(alCambiar)
        Tele.dejarDeEscuchar(alCambiarTele)
    }

    override fun onStop() {
        super.onStop()
        // sin la pantalla, el video sigue sonando de fondo (solo audio)
        if (!inPip) Engine.detach(pv)
    }

    override fun onStart() {
        super.onStart()
        if (Engine.hayAlgo() && !Engine.music) Engine.attach(pv)
    }
}
