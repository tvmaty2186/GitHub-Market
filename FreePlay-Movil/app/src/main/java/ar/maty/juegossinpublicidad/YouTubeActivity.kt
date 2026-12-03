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
    /** Qué muestra la lista: resultados de una búsqueda (si hay) o, si no, los sugeridos / el inicio. */
    private var busqueda: String? = null
    private var resultados: List<Track> = emptyList()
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
        chanTv = TextView(this).apply { textSize = 13f; setTextColor(GRAY); maxLines = 1 }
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
        busqueda = q; resultados = emptyList(); mostrado = ""
        render()
        Yt.buscar(this, q, false) { l ->
            if (busqueda != q) return@buscar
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

    private fun render() {
        val video = Engine.hayAlgo() && !Engine.music
        playerBox.visibility = if (video) View.VISIBLE else View.GONE
        info.visibility = if (video && !fullScreen) View.VISIBLE else View.GONE
        if (video) {
            Engine.attach(pv)
            titleTv.text = Engine.title ?: ""
            chanTv.text = Engine.artist ?: ""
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
            q != null -> "b|$q|${resultados.size}"
            video -> "s|${Engine.currentId}|${Engine.sugeridos.size}"
            else -> "i|${inicio.size}|$inicioEstado"
        }
        if (clave == mostrado) return
        mostrado = clave
        list.removeAllViews()
        when {
            q != null -> {
                header("Resultados: $q", "✕ Cerrar") { busqueda = null; search.setText(""); mostrado = ""; render() }
                if (resultados.isEmpty()) cargando("Buscando…") else resultados.forEach { fila(it) }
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
        busqueda = null; search.setText(""); mostrado = ""
        Engine.playVideo(this, t)
        scroll.scrollTo(0, 0)
        render()
    }

    private fun menu(t: Track) {
        val items = listOf<Pair<String, () -> Unit>>(
            "Ver ahora" to { elegir(t) },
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

    // ---------- pantalla completa y ventanita ----------

    private fun setFull(on: Boolean) {
        fullScreen = on
        val visible = if (on || inPip) View.GONE else View.VISIBLE
        bar.visibility = visible; scroll.visibility = visible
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
        mostrado = ""
        render()
    }

    override fun onPause() {
        super.onPause()
        Engine.oyentes.remove(alCambiar)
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
