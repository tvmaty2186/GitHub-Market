package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Pantalla "Música": tema actual, favoritos, listas propias y temas bloqueados. */
class MusicActivity : Activity() {

    private lateinit var col: LinearLayout
    private val BG = Color.parseColor("#120E1F")
    private val CARD = Color.parseColor("#221B38")
    private val ACC = Color.parseColor("#FF0033")
    private val SOFT = Color.parseColor("#B9B3D6")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, r: Int = 16) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(20), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(col) })
    }

    override fun onResume() { super.onResume(); render() }

    private fun title(t: String, size: Float = 20f) = TextView(this).apply {
        text = t; textSize = size; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun note(t: String) = TextView(this).apply { text = t; textSize = 14f; setTextColor(SOFT); setPadding(0, 0, 0, dp(8)) }

    private fun pill(t: String, color: Int = CARD, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = round(color, 22); setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: TextView) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) }) }
    }

    private fun add(v: android.view.View, bottom: Int = 10) =
        col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(bottom) })

    private fun render() {
        col.removeAllViews()
        col.addView(title("🎵  Música", 30f))
        add(pill("▶  Abrir YouTube Music sin anuncios", ACC) { Music.open(this, Music.MUSIC_HOME) })

        // ----- sonando ahora -----
        val cur = Music.current()
        if (cur != null) {
            col.addView(title("Sonando ahora"))
            add(TextView(this).apply {
                text = "${cur.title}\n${cur.artist}"; textSize = 16f; setTextColor(Color.WHITE)
                background = round(CARD); setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { Music.open(this@MusicActivity, "") }
            })
            val fav = Music.isFavorite(this, cur.id)
            add(row(
                pill(if (fav) "★ Favorito" else "☆ Favorito") { Music.toggleFavorite(this, cur); render() },
                pill("👎 No me gusta") { Music.dislikeCurrent(this); toast("Bloqueado. No va a volver a sonar."); col.postDelayed({ render() }, 800) }
            ))
            add(row(
                pill("➕ A una lista") { pickList(cur) },
                pill("📻 Mix parecido") { Music.mix(this, cur.id) }
            ))
        } else {
            add(note("Cuando estés escuchando algo, acá vas a poder marcarlo como favorito, bloquearlo, sumarlo a una lista o armar un mix de temas parecidos."))
        }

        // ----- favoritos -----
        val favs = Music.favorites(this)
        col.addView(title("⭐  Favoritos (${favs.size})"))
        if (favs.isEmpty()) add(note("Tocá ☆ Favorito mientras suena un tema para guardarlo acá."))
        else {
            add(row(pill("▶ Reproducir todo", ACC) { Music.playAll(this, favs, false) },
                    pill("🔀 Aleatorio") { Music.playAll(this, favs, true) }))
            favs.take(30).forEach { t -> add(trackRow(t, "Quitar de favoritos") { Music.removeFavorite(this, t.id); render() }, 6) }
        }

        // ----- listas -----
        col.addView(title("📋  Mis listas"))
        add(pill("＋  Nueva lista") { newList(null) })
        Music.listNames(this).forEach { name ->
            val n = Music.list(this, name).size
            add(TextView(this).apply {
                text = "📋  $name   ·   $n ${if (n == 1) "tema" else "temas"}"
                textSize = 16f; setTextColor(Color.WHITE); background = round(CARD)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { openList(name) }
            }, 6)
        }

        // ----- bloqueados -----
        val bl = Music.blocked(this)
        col.addView(title("👎  Temas bloqueados (${bl.size})"))
        if (bl.isEmpty()) add(note("Los temas que marques con 👎 se saltean solos y aparecen acá."))
        else bl.take(30).forEach { t -> add(trackRow(t, "Desbloquear") { Music.unblock(this, t.id); render() }, 6) }
    }

    private fun trackRow(t: Track, removeLabel: String, onRemove: () -> Unit) = TextView(this).apply {
        text = "♪  ${t.title}" + if (t.artist.isNotEmpty()) "\n     ${t.artist}" else ""
        textSize = 15f; setTextColor(Color.WHITE); background = round(CARD)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnClickListener { Music.playOne(this@MusicActivity, t) }
        setOnLongClickListener {
            AlertDialog.Builder(this@MusicActivity).setTitle(t.title)
                .setItems(arrayOf("▶ Reproducir", "📻 Mix parecido", removeLabel)) { _, w ->
                    when (w) { 0 -> Music.playOne(this@MusicActivity, t); 1 -> Music.mix(this@MusicActivity, t.id); 2 -> onRemove() }
                }.show(); true
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun newList(then: ((String) -> Unit)?) {
        val et = EditText(this).apply { hint = "Ej: Para el auto"; setPadding(dp(20), dp(16), dp(20), dp(16)) }
        AlertDialog.Builder(this).setTitle("Nueva lista").setView(et)
            .setPositiveButton("Crear") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) { Music.createList(this, n); then?.invoke(n); render() }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun pickList(t: Track) {
        val names = Music.listNames(this)
        val opts = (names + "＋ Nueva lista").toTypedArray()
        AlertDialog.Builder(this).setTitle("Agregar a…").setItems(opts) { _, w ->
            if (w == names.size) newList { n -> Music.addToList(this, n, t); toast("Agregado a $n") }
            else toast(if (Music.addToList(this, names[w], t)) "Agregado a ${names[w]}" else "Ya estaba en ${names[w]}")
            render()
        }.show()
    }

    private fun openList(name: String) {
        val l = Music.list(this, name)
        val items = (listOf("▶ Reproducir todo", "🔀 Aleatorio") + l.map { "♪ ${it.title}" } + "🗑 Borrar lista").toTypedArray()
        AlertDialog.Builder(this).setTitle("$name (${l.size})").setItems(items) { _, w ->
            when {
                w == 0 -> Music.playAll(this, l, false)
                w == 1 -> Music.playAll(this, l, true)
                w == items.size - 1 -> AlertDialog.Builder(this).setMessage("¿Borrar la lista \"$name\"?")
                    .setPositiveButton("Borrar") { _, _ -> Music.deleteList(this, name); render() }
                    .setNegativeButton("No", null).show()
                else -> {
                    val t = l[w - 2]
                    AlertDialog.Builder(this).setTitle(t.title).setItems(arrayOf("▶ Reproducir", "📻 Mix parecido", "Quitar de la lista")) { _, x ->
                        when (x) { 0 -> Music.playOne(this, t); 1 -> Music.mix(this, t.id); 2 -> { Music.removeFromList(this, name, t.id); render() } }
                    }.show()
                }
            }
        }.show()
    }
}
