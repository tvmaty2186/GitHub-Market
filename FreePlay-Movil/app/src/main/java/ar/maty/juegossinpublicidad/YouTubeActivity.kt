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
    private lateinit var teleUi: TeleUi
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
        teleUi = TeleUi(this, Hoja.TURQUESA, musica = false,
            traer = { t, ms -> busqueda = null; search.setText(""); mostrado = ""; Engine.playVideoDesde(this, t, ms); render() },
            buscarTitulo = { id -> (resultados + Engine.sugeridos + inicio.flatMap { it.temas }).firstOrNull { it.id == id }?.title })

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
        bar.addView(teleUi.boton(), LinearLayout.LayoutParams(dp(44), dp(44)))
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
        chip(R.drawable.ic_tele, "Tele") { teleUi.abrir() }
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
        outer.addView(teleUi.barra, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })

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
        val h = Hoja(this, cuenta ?: "Tú", if (cuenta != null) "Sesión iniciada con Google" else "Sin sesión iniciada")
        if (cuenta != null) {
            h.item(R.drawable.ic_person, "Suscripciones") { tabSel = 3; mostrarLista("Suscripciones") { cb -> Yt.suscripciones(this, cb) }; pintarBarra() }
            h.item(R.drawable.ic_library, "Mis listas de YouTube") { misListas() }
            h.item(R.drawable.ic_history, "Historial de YouTube") { tabSel = 2; mostrarLista("Historial") { cb -> Yt.historial(this, cb) }; pintarBarra() }
        } else h.item(R.drawable.ic_person, "Iniciar sesión con Google", sub = "Tus suscripciones, listas e historial", color = Hoja.TURQUESA) { iniciarSesion() }
        h.item(R.drawable.ic_history, "Visto en este celular") { tabSel = 2; mostrarLista("Visto en este celular") { cb -> cb(Music.history(this, "hv")) }; pintarBarra() }
        h.item(R.drawable.ic_tele, if (Tele.conectada) "Control de la tele" else "Ver en la tele") { teleUi.abrir() }
        h.item(R.drawable.ic_settings, "Opciones de YouTube", sub = "Calidad, subtítulos, SponsorBlock…") { opciones() }
        if (cuenta != null) h.item(R.drawable.ic_stop, "Cerrar sesión", color = Color.parseColor("#FF8A8A")) { cerrarSesion() }
        h.show()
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
        if (Tele.conectada) { teleUi.mandar(t); return }
        busqueda = null; search.setText(""); mostrado = ""
        Engine.playVideo(this, t)
        scroll.scrollTo(0, 0)
        render()
    }

    private fun menu(t: Track) {
        val h = Hoja(this, t.title, t.artist.ifBlank { null })
        h.item(R.drawable.ic_play_white, if (Tele.conectada) "Ver en la tele" else "Ver ahora") { elegir(t) }
        if (Tele.conectada) h.item(R.drawable.ic_play_small, "Ver en el celular") {
            busqueda = null; search.setText(""); mostrado = ""; Engine.playVideo(this, t); render()
        } else h.item(R.drawable.ic_tele, "Ver en la tele") { teleUi.abrir(t) }
        h.item(R.drawable.ic_note_white, "Escuchar como música (solo audio)") { Engine.playMix(this, t); startActivity(Intent(this, MusicActivity::class.java)) }
        h.item(R.drawable.ic_share, "Compartir") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${t.title}\nhttps://youtu.be/${t.id}"), "Compartir video"))
        }
        h.item(R.drawable.ic_block, "Bloquear este video", sub = "No vuelve a aparecer", color = Color.parseColor("#FF8A8A")) {
            Music.blockVideo(this, t)
            resultados = resultados.filter { it.id != t.id }
            Engine.sugeridos = Engine.sugeridos.filter { it.id != t.id }
            mostrado = ""; render()
        }
        h.show()
    }

    // ---------- menú ⋮ (todas las opciones de YouTube) ----------

    private fun siNo(v: Boolean) = if (v) "Sí" else "No"

    private fun opciones() {
        val video = Engine.hayAlgo() && !Engine.music
        val cuenta = Yt.cuenta()
        val h = Hoja(this, "YouTube", cuenta?.let { "Cuenta: $it" } ?: "Sin sesión iniciada")
        h.item(R.drawable.ic_tele, if (Tele.conectada) "Control de la tele" else "Ver en la tele",
            sub = Tele.actual?.let { "Conectado a ${it.nombre}" }) { teleUi.abrir() }
        if (video) {
            h.seccion("Este video")
            if (!Engine.info?.capitulos.isNullOrEmpty()) h.item(R.drawable.ic_library, "Capítulos") { capitulos() }
            h.item(R.drawable.ic_more, "Comentarios") { comentarios() }
            h.item(R.drawable.ic_home, "Ver el canal") { verCanal() }
        }
        if (cuenta != null) {
            h.seccion("Tu cuenta")
            h.item(R.drawable.ic_person, "Suscripciones") { mostrarLista("Suscripciones") { cb -> Yt.suscripciones(this, cb) } }
            h.item(R.drawable.ic_library, "Mis listas de YouTube") { misListas() }
            h.item(R.drawable.ic_history, "Historial de YouTube") { mostrarLista("Historial") { cb -> Yt.historial(this, cb) } }
        }
        h.seccion("Reproducción")
        h.item(R.drawable.ic_settings, "Calidad", valor = Ajustes.nombreCalidad()) { elegirCalidad() }
        h.item(R.drawable.ic_next, "Velocidad", valor = Ajustes.nombreVelocidad()) { elegirVelocidad() }
        h.item(R.drawable.ic_library, "Subtítulos", valor = nombreSubtitulos()) { elegirSubtitulos() }
        h.interruptor(R.drawable.ic_shield, "Saltear publicidad de los youtubers", "Intros, \"suscribite\" y promociones (SponsorBlock)", Ajustes.sponsor) { Ajustes.sponsor = it }
        h.interruptor(R.drawable.ic_history, "Seguir donde lo dejé", "Los videos arrancan donde quedaron", Ajustes.retomar) { Ajustes.retomar = it }
        h.seccion("Inicio")
        h.interruptor(R.drawable.ic_shorts, "Mostrar Shorts", "Videos cortos verticales en las listas", Ajustes.shorts) { Ajustes.shorts = it; recargar() }
        h.interruptor(R.drawable.ic_alert, "Títulos sin clickbait", "Títulos normales en vez de exagerados (DeArrow)", Ajustes.dearrow) { Ajustes.dearrow = it; recargar() }
        h.seccion("Cuenta")
        if (cuenta != null) h.item(R.drawable.ic_stop, "Cerrar sesión", sub = cuenta, color = Color.parseColor("#FF8A8A")) { cerrarSesion() }
        else h.item(R.drawable.ic_person, "Iniciar sesión con Google", color = Hoja.TURQUESA) { iniciarSesion() }
        h.show()
    }

    private fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    /** Vuelve a pedir el inicio y lo que se está mostrando (al cambiar Shorts, DeArrow o la cuenta). */
    private fun recargar() {
        inicio = emptyList(); inicioEstado = 0; mostrado = ""
        render()
    }

    private fun elegirCalidad() {
        val h = Hoja(this, "Calidad del video", "Menos calidad gasta menos datos")
        Ajustes.calidades.forEach { (v, n) -> h.opcion(n, v == Ajustes.calidad) { Ajustes.calidad = v; Engine.aplicarCalidad(); aviso("Calidad: $n") } }
        h.show()
    }

    private fun elegirVelocidad() {
        val h = Hoja(this, "Velocidad")
        Ajustes.velocidades.forEach { v -> h.opcion(Ajustes.nombreVelocidad(v), v == Ajustes.velocidad) { Ajustes.velocidad = v; Engine.aplicarVelocidad() } }
        h.show()
    }

    private fun nombreSubtitulos(): String {
        val lang = Ajustes.subtitulos
        if (lang.isBlank()) return "No"
        return Engine.subtitulosDisponibles().firstOrNull { it.first == lang }?.second
            ?: java.util.Locale(lang).getDisplayLanguage(java.util.Locale("es")).replaceFirstChar { it.uppercase() }
    }

    private fun elegirSubtitulos() {
        val disp = Engine.subtitulosDisponibles()
        if (disp.isEmpty() && Engine.hayAlgo()) aviso("Este video no tiene subtítulos")
        // Sin video andando se puede elegir igual español o inglés para los próximos.
        val opciones = if (disp.isEmpty()) listOf("" to "Sin subtítulos", "es" to "Español", "en" to "Inglés") else listOf("" to "Sin subtítulos") + disp
        val h = Hoja(this, "Subtítulos")
        opciones.forEach { (k, n) -> h.opcion(n, k == Ajustes.subtitulos) { Ajustes.subtitulos = k; Engine.aplicarSubtitulos() } }
        h.show()
    }

    private fun fmt(ms: Long): String { val t = ms / 1000; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }

    private fun capitulos() {
        val caps = Engine.info?.capitulos.orEmpty()
        if (caps.isEmpty()) { aviso("Este video no tiene capítulos"); return }
        val ahora = Engine.currentMs()
        val actual = caps.indexOfLast { it.second <= ahora }
        val h = Hoja(this, "Capítulos", Engine.title)
        caps.forEachIndexed { i, (n, ms) -> h.opcion(n, i == actual, sub = fmt(ms)) { Engine.seekTo(ms) } }
        h.show()
    }

    private fun verCanal() {
        val d = Engine.info
        val id = d?.canalId
        val nombre = d?.canal?.ifBlank { null } ?: Engine.artist?.ifBlank { null }
        if (id.isNullOrBlank()) {
            // Si los datos del canal no llegaron, se buscan sus videos por el nombre.
            if (nombre == null) { aviso("Todavía no llegaron los datos del canal, probá en un momento"); return }
            mostrarLista("Canal: $nombre") { cb -> Yt.buscar(this, nombre, false, cb) }
            return
        }
        mostrarLista("Canal: ${nombre.orEmpty()}") { cb -> Yt.canal(this, id, nombre, cb) }
    }

    // ----- comentarios -----

    private fun comentarios() {
        val clave = Engine.info?.comentarios
        if (clave.isNullOrBlank()) { aviso("Este video no tiene comentarios (o todavía no cargaron)"); return }
        val h = Hoja(this, "Comentarios", Engine.title)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        h.vista(col)
        h.show()
        fun cargarComentarios(k: String) {
            val espera = TextView(this).apply { text = "Cargando comentarios…"; setTextColor(GRAY); setPadding(0, dp(12), 0, dp(12)) }
            col.addView(espera)
            Yt.comentarios(this, k) { l, sig ->
                if (!h.abierta) return@comentarios
                col.removeView(espera)
                if (l.isEmpty() && col.childCount == 0) col.addView(TextView(this).apply { text = "No se pudieron cargar los comentarios."; setTextColor(GRAY) })
                l.forEach { cm -> col.addView(filaComentario(cm)) }
                if (sig != null) col.addView(TextView(this).apply {
                    text = "Ver más comentarios"; setTextColor(Hoja.TURQUESA); textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(12), 0, dp(16))
                    setOnClickListener { col.removeView(this); cargarComentarios(sig) }
                })
            }
        }
        cargarComentarios(clave)
    }

    private fun filaComentario(cm: Comentario): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        b.addView(TextView(this).apply {
            text = listOf(cm.autor, cm.fecha).filter { it.isNotBlank() }.joinToString("  ·  ")
            textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(GRAY)
        })
        b.addView(TextView(this).apply { text = cm.texto; textSize = 15f; setTextColor(Color.parseColor("#EEEEEE")); setPadding(0, dp(3), 0, 0); setLineSpacing(0f, 1.1f) })
        val pie = listOfNotNull(cm.likes.takeIf { it.isNotBlank() && it != "0" }?.let { "👍 $it" },
            cm.respuestas?.let { "${cm.nResp.ifBlank { "Ver" }} respuestas" }).joinToString("    ")
        if (pie.isNotBlank()) b.addView(TextView(this).apply {
            text = pie; textSize = 13f; setTextColor(Hoja.TURQUESA); setPadding(0, dp(5), 0, 0)
            cm.respuestas?.let { k -> setOnClickListener { respuestas(cm, k) } }
        })
        return b
    }

    private fun respuestas(cm: Comentario, clave: String) {
        val h = Hoja(this, "Respuestas", cm.autor)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(filaComentario(Comentario(cm.autor, cm.texto, cm.likes, cm.fecha, null, "")))
        h.vista(col)
        h.show()
        Yt.comentarios(this, clave) { l, _ ->
            if (!h.abierta) return@comentarios
            l.forEach { r -> col.addView(filaComentario(r).apply { setPadding(dp(18), paddingTop, 0, paddingBottom) }) }
        }
    }

    // ----- cuenta de Google -----

    private fun iniciarSesion() = CuentaUi.iniciar(this, Hoja.TURQUESA) { recargar() }

    private fun cerrarSesion() = CuentaUi.cerrar(this, Hoja.TURQUESA) { recargar() }

    private fun misListas() {
        aviso("Buscando tus listas…")
        Yt.misListas(this) { l ->
            if (l.isEmpty()) { aviso("No encontré listas en tu cuenta"); return@misListas }
            val h = Hoja(this, "Mis listas de YouTube")
            l.forEach { (n, item) -> h.item(R.drawable.ic_library, n) { mostrarLista(n) { cb -> Yt.abrirLista(this, item, cb) } } }
            h.show()
        }
    }

    // ---------- pantalla completa y ventanita ----------

    private fun setFull(on: Boolean) {
        fullScreen = on
        val visible = if (on || inPip) View.GONE else View.VISIBLE
        bar.visibility = visible; scroll.visibility = visible; nav.visibility = visible
        teleUi.oculta = on || inPip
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
        teleUi.alVolver()
        mostrado = ""
        render()
    }

    override fun onPause() {
        super.onPause()
        Engine.oyentes.remove(alCambiar)
        teleUi.alIrse()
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
