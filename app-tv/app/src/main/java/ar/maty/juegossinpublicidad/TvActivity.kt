package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Pantalla principal de la versión para televisores: oscura, letras grandes, todo con el control remoto. */
class TvActivity : Activity() {

    companion object {
        const val BG = 0xFF0E0E10.toInt()
        const val RAIL = 0xFF16161A.toInt()
        const val CARD = 0xFF222228.toInt()
        const val TEXT2 = 0xFFA6A6B0.toInt()
        const val RED = 0xFFFF0033.toInt()

        /** Resultados de las filas de Inicio, para no buscar de nuevo cada vez. */
        private val cache = HashMap<String, List<Track>>()
        /** Búsquedas de Inicio que ya están en camino (la tele es lenta: no se piden dos veces). */
        private val pending = HashSet<String>()
        private const val REQ_VOZ = 41

        fun playVideo(c: Context, t: Track) {
            Music.tvMusic = false
            Music.addHistory(c, "hv", t)
            c.startActivity(Intent(c, YouTubeActivity::class.java)
                .putExtra("url", "https://m.youtube.com/watch?v=${t.id}&tvfull=1")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /** Un tema suelto arranca un mix (sigue con parecidos); si viene de una lista, sigue con la lista. */
        fun playMusic(c: Context, t: Track, list: List<Track>? = null, shuffle: Boolean = false) {
            Music.tvMusic = true
            Music.addHistory(c, "hm", t)
            val url = if (list != null && list.size > 1) Music.allUrl(c, list, shuffle, t.id) else Music.mixUrl(t.id)
            Engine.load(c, url)
            c.startActivity(Intent(c, TvPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val railItems = ArrayList<TextView>()
    private var section = -1
    private var query: EditText? = null
    private var results: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Tv.wrongDevice(this)) return
        Gecko.runtime(this)   // prende el motor de entrada, así las búsquedas y videos arrancan rápido
        window.statusBarColor = BG
        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(BG) }

        // menú de la izquierda
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(RAIL)
            setPadding(dp(16), dp(28), dp(16), dp(16))
        }
        rail.addView(TextView(this).apply {
            text = "Juegos sin\npublicidad"; setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), 0, 0, dp(28))
        })
        val names = listOf("Inicio" to R.drawable.ic_home, "Buscar" to R.drawable.ic_search, "Música" to R.drawable.ic_note_white,
            "Juegos" to R.drawable.ic_games, "Ajustes" to R.drawable.ic_settings, "YouTube TV" to R.drawable.ic_play_white)
        names.forEachIndexed { i, (n, ic) ->
            val tv = TextView(this).apply {
                text = n; textSize = 22f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                Ui.start(this, ic, Color.WHITE, 26)
                compoundDrawablePadding = dp(14)
                isFocusable = true; isClickable = true
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), round(Color.WHITE, 14))
                    addState(intArrayOf(android.R.attr.state_selected), round(0xFF2C2C34.toInt(), 14))
                    addState(intArrayOf(), round(Color.TRANSPARENT, 14))
                }
                foreground = GradientDrawable()   // así el borde genérico de la tele no se suma
                setOnFocusChangeListener { v, has ->
                    (v as TextView).setTextColor(if (has) Color.BLACK else Color.WHITE)
                    v.compoundDrawablesRelative[0]?.setTint(if (has) Color.BLACK else Color.WHITE)
                }
                setOnClickListener { show(i, true) }
            }
            railItems += tv
            rail.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        root.addView(rail, LinearLayout.LayoutParams(dp(230), -1))

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(36), dp(28), dp(24), dp(40)) }
        scroll = ScrollView(this).apply { addView(content); isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        setContentView(root)
        // Moverse por el menú cambia de sección; volver del contenido al menú cae en la sección actual.
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            val i = railItems.indexOf(new)
            if (i < 0) return@addOnGlobalFocusChangeListener
            if (old == null || old in railItems) show(i)
            else if (i != section && section >= 0) root.post { railItems[section].requestFocus() }
        }
        show(0)
        railItems[0].requestFocus()
    }

    override fun onResume() {
        super.onResume()
        Updater.check(this)
        Updater.ping(this)
        if (section == 0 || section == 2) refresh()
    }

    private fun round(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = r * d; setColor(color) }

    private fun refresh() { val s = section; section = -1; show(s) }

    private fun show(i: Int, enter: Boolean = false) {
        if (i == 3 && enter) { startActivity(Intent(this, MainActivity::class.java).putExtra("galeria", true)); return }
        if (i == 4 && enter) { startActivity(Intent(this, ParentActivity::class.java)); return }
        if (i == 5 && enter) { openYoutubeTv(); return }
        if (i == section) { if (enter) content.getChildAt(0)?.let { focusFirst(content) }; return }
        section = i
        railItems.forEachIndexed { k, v -> v.isSelected = k == i }
        content.removeAllViews(); query = null; results = null
        when (i) {
            0 -> home()
            1 -> search()
            2 -> music()
            3 -> games()
            4 -> settings()
            5 -> youtubeTv()
        }
        scroll.scrollTo(0, 0)
        if (enter) content.post { focusFirst(content) }
    }

    private fun focusFirst(v: View): Boolean {
        if (v.isFocusable && v.visibility == View.VISIBLE && v !is LinearLayout) { v.requestFocus(); return true }
        if (v is android.view.ViewGroup) for (k in 0 until v.childCount) if (focusFirst(v.getChildAt(k))) return true
        return false
    }

    // ---------- piezas ----------

    private fun title(s: String, sizeSp: Float = 30f) = TextView(this).apply {
        text = s; setTextColor(Color.WHITE); textSize = sizeSp; typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(14))
    }

    private fun note(s: String) = TextView(this).apply { text = s; setTextColor(TEXT2); textSize = 18f; setPadding(0, 0, 0, dp(18)) }

    private fun focusRing(r: Int) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            cornerRadius = r * d; setStroke(dp(4), Color.WHITE); setColor(Color.TRANSPARENT)
        })
        addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
    }

    private fun grow(v: View) = v.setOnFocusChangeListener { x, has ->
        x.animate().scaleX(if (has) 1.07f else 1f).scaleY(if (has) 1.07f else 1f).setDuration(120).start()
        x.elevation = if (has) dp(8).toFloat() else 0f
    }

    /** Botón grande tipo píldora. */
    private fun pill(s: String, icon: Int? = null, red: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(24), dp(14), dp(24), dp(14))
        icon?.let { Ui.start(this, it, Color.WHITE, 24) }
        isFocusable = true; isClickable = true
        background = round(if (red) RED else CARD, 30)
        foreground = focusRing(30)
        grow(this)
        setOnClickListener { onClick() }
    }

    /** Portada con título: OK reproduce, mantener OK abre opciones. */
    private fun card(t: Track, wDp: Int = 300, video: Boolean = false, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isFocusable = true; isClickable = true
        background = round(CARD, 14)
        foreground = focusRing(14)
        val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF000000.toInt()) }
        img.clipToOutline = true
        img.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height + dp(14), 14 * d) }
        }
        Thumbs.load(img, t.id)
        addView(img, LinearLayout.LayoutParams(-1, dp(wDp * 9 / 16)))
        addView(TextView(context).apply {
            text = t.title.ifBlank { "Sin título" }; setTextColor(Color.WHITE); textSize = 17f
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), dp(10), dp(12), 0)
        })
        if (t.artist.isNotBlank()) addView(TextView(context).apply {
            text = t.artist; setTextColor(TEXT2); textSize = 14f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), dp(2), dp(12), dp(10))
        }) else addView(View(context), LinearLayout.LayoutParams(1, dp(10)))
        grow(this)
        setOnClickListener { onClick() }
        setOnLongClickListener {
            if (!video) Music.menu(this@TvActivity, t) { refresh() }
            true
        }
    }

    /** Fila horizontal con título. */
    private fun row(name: String, sub: String? = null): LinearLayout {
        content.addView(title(name, 24f).apply { setPadding(0, dp(18), 0, dp(if (sub == null) 12 else 2)) })
        sub?.let { content.addView(note(it).apply { setPadding(0, 0, 0, dp(10)) }) }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(10), dp(8), dp(14)) }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; addView(line)
        })
        return line
    }

    private fun addCards(line: LinearLayout, l: List<Track>, video: Boolean = false, onClick: (Track) -> Unit) {
        l.filter { !video || !Music.isBlockedVideo(this, it.id) }.forEach { t -> line.addView(card(t, video = video) { onClick(t) }, LinearLayout.LayoutParams(dp(300), -2).apply { rightMargin = dp(20) }) }
    }

    // ---------- secciones ----------

    private fun home() {
        content.addView(title("Inicio", 34f))
        if (Gecko.title != null) {
            content.addView(pill("Sonando ahora: " + Gecko.title, R.drawable.ic_play_white, red = true) {
                startActivity(Intent(this, TvPlayerActivity::class.java))
            }.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })
        }
        Music.history(this, "hv").takeIf { it.isNotEmpty() }?.let { addCards(row("Seguir mirando"), it, video = true) { t -> playVideo(this, t) } }
        Music.history(this, "hm").takeIf { it.isNotEmpty() }?.let { addCards(row("Escuchado hace poco"), it) { t -> playMusic(this, t) } }
        Music.favorites(this).takeIf { it.isNotEmpty() }?.let { favs -> addCards(row("Me gusta"), favs) { t -> playMusic(this, t, favs) } }
        topics().forEach { (q, videos) ->
            val line = row(q, if (videos) "Videos" else "Música")
            fun fill(l: List<Track>) {
                line.removeAllViews()
                if (l.isEmpty()) {
                    line.addView(note("No cargó (la tele tardó demasiado).  "))
                    line.addView(pill("Reintentar") { cache.remove("$videos|$q"); refresh() })
                }
                addCards(line, l, videos) { t -> if (videos) playVideo(this, t) else playMusic(this, t) }
                line.addView(pill("Quitar de Inicio") { removeTopic(q, videos); refresh() }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_VERTICAL })
            }
            val key = "$videos|$q"
            val c = cache[key]
            if (c != null) fill(c) else {
                line.addView(note("Cargando…"))
                if (pending.add(key)) Engine.search(this, q, videos) { l ->
                    pending.remove(key)
                    cache[key] = l
                    if (!isFinishing && line.isAttachedToWindow) fill(l)   // se completa la fila sin mover el foco
                }
            }
        }
        content.addView(note("Para sumar una fila: buscá algo y tocá \"Fijar en Inicio\".").apply { setPadding(0, dp(24), 0, 0) })
    }

    private fun search() {
        content.addView(title("Buscar", 34f))
        val box = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val q = EditText(this).apply {
            hint = "Escribí qué querés ver o escuchar"; setHintTextColor(TEXT2); setTextColor(Color.WHITE); textSize = 22f
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(22), dp(16), dp(22), dp(16))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = 30 * d; setColor(CARD); setStroke(dp(4), Color.WHITE) })
                addState(intArrayOf(), round(CARD, 30))
            }
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { run(true); true } else false }
        }
        query = q
        box.addView(q, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(pill("Hablar", R.drawable.ic_mic) { voice() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        content.addView(box)
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(18), 0, dp(8)) }
        btns.addView(pill("Buscar videos", R.drawable.ic_play_white, red = true) { run(true) })
        btns.addView(pill("Buscar música", R.drawable.ic_note_white) { run(false) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        content.addView(btns)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(results)
    }

    private fun voice() {
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Qué querés buscar?"), REQ_VOZ)
        } catch (_: Exception) {
            Toast.makeText(this, "Esta tele no tiene búsqueda por voz. Usá el teclado.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOZ && resultCode == RESULT_OK) {
            val s = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            if (section != 1) show(1)
            query?.setText(s)
            run(true)
        }
    }

    private fun run(videos: Boolean) {
        val q = query?.text?.toString()?.trim().orEmpty()
        val box = results ?: return
        if (q.isEmpty()) { query?.requestFocus(); return }
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(query?.windowToken, 0)
        box.removeAllViews()
        box.addView(note("Buscando \"$q\"…").apply { setPadding(0, dp(20), 0, 0) })
        Engine.search(this, q, videos) { l ->
            if (isFinishing || results !== box) return@search
            box.removeAllViews()
            if (l.isEmpty()) { box.addView(note("No se encontró nada para \"$q\".").apply { setPadding(0, dp(20), 0, 0) }); return@search }
            box.addView(title((if (videos) "Videos" else "Música") + ": $q", 24f).apply { setPadding(0, dp(20), 0, dp(6)) })
            box.addView(pill("Fijar en Inicio") {
                addTopic(q, videos); cache["$videos|$q"] = l
                Toast.makeText(this, "Listo: \"$q\" aparece en Inicio", Toast.LENGTH_SHORT).show()
            }.let { p -> LinearLayout(this).apply { addView(p) } })
            // de a 4 por fila, para recorrer con las flechas
            l.filter { !videos || !Music.isBlockedVideo(this, it.id) }.chunked(4).forEach { part ->
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(14), dp(8), dp(6)) }
                part.forEach { t ->
                    line.addView(card(t, video = videos) { if (videos) playVideo(this, t) else playMusic(this, t) },
                        LinearLayout.LayoutParams(dp(300), -2).apply { rightMargin = dp(20) })
                }
                box.addView(line)
            }
            box.post { focusFirst(box) }
        }
    }

    private fun music() {
        content.addView(title("Música", 34f))
        val favs = Music.favorites(this)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
        if (favs.isNotEmpty()) {
            top.addView(pill("Reproducir Me gusta", R.drawable.ic_play_white, red = true) { playMusic(this, favs[0], favs) })
            top.addView(pill("Aleatorio", R.drawable.ic_shuffle) { val f = favs.shuffled(); playMusic(this, f[0], f, true) },
                LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        }
        if (Gecko.title != null) top.addView(pill("Sonando ahora", R.drawable.ic_note_white) {
            startActivity(Intent(this, TvPlayerActivity::class.java))
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        content.addView(top)
        if (favs.isEmpty()) content.addView(note("Todavía no marcaste temas con Me gusta. Mientras suena uno, tocá el corazón."))
        else addCards(row("Me gusta", "${favs.size} temas"), favs) { t -> playMusic(this, t, favs) }
        Music.listNames(this).forEach { n ->
            val l = Music.list(this, n)
            if (l.isNotEmpty()) addCards(row(n, "${l.size} temas · lista"), l) { t -> playMusic(this, t, l) }
        }
        Music.history(this, "hm").takeIf { it.isNotEmpty() }?.let { addCards(row("Escuchado hace poco"), it) { t -> playMusic(this, t) } }
        content.addView(note("Mantené apretado OK sobre un tema para agregarlo a una lista, marcarlo o bloquearlo.").apply { setPadding(0, dp(20), 0, 0) })
    }

    private fun games() {
        content.addView(title("Juegos", 34f))
        content.addView(note("Los juegos elegidos se abren sin publicidad."))
        content.addView(LinearLayout(this).apply {
            addView(pill("Abrir mis juegos", R.drawable.ic_games, red = true) {
                startActivity(Intent(this@TvActivity, MainActivity::class.java).putExtra("galeria", true))
            })
        })
    }

    /** Prueba: la pantalla de YouTube hecha para televisores (se maneja con el control). */
    private fun youtubeTv() {
        content.addView(title("YouTube TV", 34f))
        content.addView(note("La pantalla de YouTube para televisores, con su propio inicio, búsqueda y tu cuenta. " +
            "Se maneja con las flechas y OK. Para salir, apretá Atrás dos veces seguidas."))
        content.addView(LinearLayout(this).apply {
            addView(pill("Abrir YouTube TV", R.drawable.ic_play_white, red = true) { openYoutubeTv() })
        })
    }

    private fun openYoutubeTv() {
        Music.tvMusic = false
        startActivity(Intent(this, YouTubeActivity::class.java).putExtra("url", "https://www.youtube.com/tv"))
    }

    private fun settings() {
        content.addView(title("Ajustes", 34f))
        content.addView(note("Versión " + Updater.versionName(this)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(pill("Configuración", R.drawable.ic_settings) { startActivity(Intent(this, ParentActivity::class.java)) },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(14) })
        col.addView(pill("Buscar actualizaciones", R.drawable.ic_shield) { Updater.check(this, true) },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(14) })
        col.addView(pill("Reporte de errores (con el celular)", R.drawable.ic_alert, red = true) { ReporteQr.show(this) },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(14) })
        col.addView(pill("Ver diagnóstico en pantalla", R.drawable.ic_alert) { AppLog.showBig(this) })
        content.addView(col)
        content.addView(note("Si algo no anda: probalo, volvé acá, tocá \"Reporte de errores\" y escaneá el código con el celular (mismo WiFi).").apply { setPadding(0, dp(18), 0, 0) })
    }

    // ---------- filas fijadas en Inicio ----------

    private fun prefs() = getSharedPreferences("tv", MODE_PRIVATE)

    private fun topics(): List<Pair<String, Boolean>> {
        val raw = prefs().getString("temas", null)
            ?: return listOf("Videos para chicos" to true, "Éxitos del momento" to false)
        val a = JSONArray(raw)
        return List(a.length()) { a.getJSONObject(it).let { o -> o.getString("q") to o.getBoolean("v") } }
    }

    private fun saveTopics(l: List<Pair<String, Boolean>>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("q", it.first).put("v", it.second)) }
        prefs().edit().putString("temas", a.toString()).apply()
    }

    private fun addTopic(q: String, v: Boolean) = saveTopics(topics().filter { it != (q to v) } + (q to v))
    private fun removeTopic(q: String, v: Boolean) = saveTopics(topics().filter { it != (q to v) })

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        // Atrás desde el contenido vuelve al menú de la izquierda; desde el menú, sale.
        if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP && currentFocus != null && currentFocus !in railItems) {
            railItems.getOrNull(section)?.requestFocus(); return true
        }
        if (e.keyCode == KeyEvent.KEYCODE_BACK && currentFocus != null && currentFocus !in railItems) return true
        return super.dispatchKeyEvent(e)
    }
}
