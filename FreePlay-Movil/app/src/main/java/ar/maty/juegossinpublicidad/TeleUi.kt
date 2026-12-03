package ar.maty.juegossinpublicidad

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference

/**
 * Todo lo de "ver en la tele" en pantalla, igual para YouTube y para Música:
 * el botón de transmitir, la franja "En la tele" y el control remoto.
 *
 * [traer]: qué hacer con "Ver en el celular" (el video o el tema, desde donde iba en la tele).
 * [buscarTitulo]: el título de un video que la pantalla ya conoce (si la tele no lo dijo).
 */
class TeleUi(
    private val a: Activity,
    private val acento: Int,
    private val musica: Boolean,
    private val traer: (Track, Long) -> Unit,
    private val buscarTitulo: (String) -> String? = { null },
) {
    companion object {
        private var ultima: WeakReference<TeleUi>? = null
        /** La de la pantalla abierta (para los menús que no saben en qué pantalla están). */
        fun de(a: Activity): TeleUi? = ultima?.get()?.takeIf { it.a === a }
    }

    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private fun redondo(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
    private fun aviso(t: String) = Toast.makeText(a, t, Toast.LENGTH_SHORT).show()

    private val iconos = ArrayList<ImageView>()
    private var pendiente: Track? = null
    private var panel: Hoja? = null
    /** Se oculta (pantalla completa, ventanita). */
    var oculta = false; set(v) { field = v; pintar() }

    /** La franja de abajo: "En (tele): título", pausa y cortar. */
    val barra: LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = redondo(Color.parseColor(if (musica) "#3A0A12" else "#0B3D3A"), 14)
        setPadding(dp(12), dp(6), dp(6), dp(6))
        visibility = View.GONE; elevation = dp(4).toFloat()
        setOnClickListener { control() }
    }
    private val barraTv = TextView(a).apply { textSize = 13f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, dp(6), 0) }
    private val barraPlay = ImageView(a).apply { setColorFilter(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8)); setOnClickListener { Tele.alternar() } }

    init {
        barra.addView(ImageView(a).apply { setImageResource(R.drawable.ic_tele); setColorFilter(acento) }, LinearLayout.LayoutParams(dp(24), dp(24)))
        barra.addView(barraTv, LinearLayout.LayoutParams(0, -2, 1f))
        barra.addView(barraPlay, LinearLayout.LayoutParams(dp(42), dp(42)))
        barra.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_stop); setColorFilter(Color.WHITE); setPadding(dp(9), dp(9), dp(9), dp(9))
            contentDescription = "Dejar de transmitir"
            setOnClickListener { dejar(false) }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
    }

    /** Un botón de transmitir (se pinta del color de la pantalla mientras se transmite). */
    fun boton(): ImageView = ImageView(a).apply {
        setImageResource(R.drawable.ic_tele); setPadding(dp(10), dp(10), dp(10), dp(10))
        contentDescription = "Ver en la tele"
        setOnClickListener { abrir() }
    }.also { iconos += it; pintar() }

    private val alCambiar: () -> Unit = { pintar() }
    fun alVolver() { ultima = WeakReference(this); Tele.escuchar(alCambiar); pintar() }
    fun alIrse() { Tele.dejarDeEscuchar(alCambiar) }

    fun titulo(): String {
        Tele.titulo?.let { return it }
        val id = Tele.videoId ?: return if (musica) "Nada todavía: elegí un tema" else "Nada todavía: elegí un video"
        val t = buscarTitulo(id) ?: Engine.fila().firstOrNull { it.id == id }?.title ?: Engine.sugeridos.firstOrNull { it.id == id }?.title
        if (t != null) Tele.titulo = t
        return t ?: (if (musica) "Un tema" else "Un video")
    }

    fun pintar() {
        val on = Tele.conectada
        iconos.forEach { it.setColorFilter(if (on) acento else Color.WHITE) }
        barra.visibility = if (on && !oculta) View.VISIBLE else View.GONE
        if (on) {
            barraTv.text = "En ${Tele.actual?.nombre ?: "la tele"}: ${titulo()}"
            barraPlay.setImageResource(if (Tele.estado == 1 || Tele.estado == 3) R.drawable.ic_pause else R.drawable.ic_play_white)
        }
    }

    /** El botón de transmitir: si ya está conectado, el control; si no, elegir la tele. [t]: mandarlo apenas conecte. */
    fun abrir(t: Track? = null) {
        if (Tele.conectada) { if (t != null) mandar(t) else control(); return }
        pendiente = t
        val teles = Tele.guardadas(a)
        if (teles.isEmpty()) { agregar(); return }
        val h = Hoja(a, "Ver en la tele", "Elegí la tele", acento = acento)
        teles.forEach { p -> h.item(R.drawable.ic_tele, p.nombre, sub = "Tocá para conectar") { conectar(p) } }
        h.item(R.drawable.ic_playlist_add, "Agregar otra tele", sub = "Con el código que muestra la tele", color = acento) { agregar() }
        h.item(R.drawable.ic_block, "Olvidar una tele", color = Hoja.GRIS) {
            val o = Hoja(a, "¿Cuál olvidar?", acento = acento)
            teles.forEach { p -> o.item(R.drawable.ic_tele, p.nombre) { Tele.olvidar(a, p); aviso("Listo, la olvidé") } }
            o.show()
        }
        h.show()
    }

    private fun agregar() {
        val h = Hoja(a, "Agregar una tele", "Se hace una sola vez por tele", acento = acento)
        h.texto("• FreePlay en la tele: Configuración → Control remoto → Añadir dispositivo.\n" +
                "• Tele con la app de YouTube: Ajustes → Vincular con código de TV.\n\n" +
                "Escribí el código de 12 números que aparece en la tele:")
        val et = h.campo("123 456 789 012", numeros = true)
        val estado = TextView(a).apply { textSize = 13f; setTextColor(Color.parseColor("#FF8A8A")); setPadding(0, dp(4), 0, dp(4)) }
        h.vista(estado)
        h.boton("Cancelar") { pendiente = null }
        h.boton("Vincular", principal = true, cerrar = false) {
            val cod = et.text.toString().filter { it.isDigit() }
            if (cod.length < 8) { estado.text = "Faltan números: el código tiene 12."; return@boton }
            estado.setTextColor(Hoja.GRIS); estado.text = "Vinculando…"
            Tele.vincular(a, cod) { p, err ->
                if (a.isDestroyed) return@vincular
                if (p == null) { estado.setTextColor(Color.parseColor("#FF8A8A")); estado.text = err; return@vincular }
                h.cerrar()
                conectar(p)
            }
        }
        h.show()
        h.dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        et.requestFocus()
    }

    private fun conectar(p: Tele.Pantalla) {
        aviso("Conectando con ${p.nombre}…")
        Tele.conectar(a, p) { err ->
            if (a.isDestroyed) return@conectar
            if (err != null) {
                pendiente = null
                Hoja(a, "No se pudo conectar", acento = acento).texto(err).also { it.boton("OK", principal = true) }.show()
                return@conectar
            }
            aviso("Conectado a ${p.nombre}")
            val pedido = pendiente; pendiente = null
            when {
                pedido != null -> mandar(pedido)
                // lo que sonaba en el celular sigue en la tele, en el mismo momento
                Engine.hayAlgo() && Engine.currentId != null -> {
                    val t = Track(Engine.currentId!!, Engine.title ?: "", Engine.artist ?: "")
                    val sig = if (Engine.music) Engine.fila().drop(Engine.posicionEnFila() + 1) else Engine.sugeridos
                    mandar(t, Engine.currentMs(), sig)
                }
                else -> { pintar(); control() }
            }
        }
    }

    /** Manda un video o tema a la tele (y pausa el celular). */
    fun mandar(t: Track, desde: Long = 0, siguientes: List<Track> = emptyList()) {
        if (Engine.playing) Engine.pause()
        val sig = siguientes.ifEmpty { if (Engine.currentId == t.id) Engine.sugeridos else emptyList() }
        Tele.ver(t, desde, sig) { ok -> if (!ok && !a.isDestroyed) aviso("No llegó a la tele. Probá de nuevo.") }
        aviso("En la tele: ${t.title}")
        pintar()
        if (panel?.abierta != true) control()
    }

    /** Cortar la tele; con [alCelular] sigue en el celular desde donde iba. */
    fun dejar(alCelular: Boolean) {
        val id = Tele.videoId; val ms = Tele.posicionMs(); val tit = titulo()
        Tele.desconectar(true)
        panel?.cerrar()
        if (alCelular && id != null) traer(Track(id, tit, ""), ms)
        pintar()
    }

    private fun fmt(ms: Long): String { val t = ms / 1000; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }

    /** El control remoto. */
    fun control() {
        val h = Hoja(a, titulo(), "En ${Tele.actual?.nombre ?: "la tele"}", acento = acento)
        val est = TextView(a).apply { textSize = 13f; setTextColor(acento); setTypeface(typeface, Typeface.BOLD) }
        val barraT = SeekBar(a).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(acento)
            thumbTintList = android.content.res.ColorStateList.valueOf(acento)
        }
        val tiempos = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val pos = TextView(a).apply { textSize = 12f; setTextColor(Hoja.GRIS) }
        val dur = TextView(a).apply { textSize = 12f; setTextColor(Hoja.GRIS); gravity = Gravity.END }
        tiempos.addView(pos, LinearLayout.LayoutParams(0, -2, 1f)); tiempos.addView(dur, LinearLayout.LayoutParams(0, -2, 1f))
        h.vista(est); h.vista(barraT, 8); h.vista(tiempos)
        var tocando = false
        barraT.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { if (u && Tele.duracionMs > 0) pos.text = fmt(Tele.duracionMs * p / 1000) }
            override fun onStartTrackingTouch(s: SeekBar) { tocando = true }
            override fun onStopTrackingTouch(s: SeekBar) { tocando = false; if (Tele.duracionMs > 0) Tele.ir(Tele.duracionMs * s.progress / 1000) }
        })

        // botones redondos: anterior · -10 · pausa · +10 · siguiente
        fun redondoBtn(fila: LinearLayout, icon: Int?, txt: String?, grande: Boolean = false, f: () -> Unit): View {
            val tam = if (grande) 68 else 50
            val v: View = if (icon != null) ImageView(a).apply {
                setImageResource(icon); setColorFilter(if (grande) Color.BLACK else Color.WHITE)
                setPadding(dp(if (grande) 18 else 13), dp(if (grande) 18 else 13), dp(if (grande) 18 else 13), dp(if (grande) 18 else 13))
            } else TextView(a).apply { text = txt; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD) }
            v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (grande) acento else Color.parseColor("#333333")) }
            v.setOnClickListener { f() }
            fila.addView(v, LinearLayout.LayoutParams(dp(tam), dp(tam)).apply { setMargins(dp(6), 0, dp(6), 0) })
            return v
        }
        val fila = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        redondoBtn(fila, R.drawable.ic_prev, null) { Tele.anterior() }
        redondoBtn(fila, null, "-10") { Tele.ir(Tele.posicionMs() - 10_000) }
        val pp = redondoBtn(fila, R.drawable.ic_pause, null, grande = true) { Tele.alternar() } as ImageView
        redondoBtn(fila, null, "+10") { Tele.ir(Tele.posicionMs() + 10_000) }
        redondoBtn(fila, R.drawable.ic_next, null) { Tele.siguiente() }
        h.vista(fila, 0)

        // volumen
        val vol = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        fun volBtn(t: String, f: () -> Unit) = TextView(a).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#333333")) }
            setOnClickListener { f() }
        }
        val volTv = TextView(a).apply { textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        val volBar = android.widget.ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(acento)
        }
        val centro = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), 0); addView(volTv); addView(volBar) }
        vol.addView(volBtn("−") { Tele.volumen((if (Tele.volumen < 0) 50 else Tele.volumen) - 10) }, LinearLayout.LayoutParams(dp(46), dp(46)))
        vol.addView(centro, LinearLayout.LayoutParams(0, -2, 1f))
        vol.addView(volBtn("+") { Tele.volumen((if (Tele.volumen < 0) 50 else Tele.volumen) + 10) }, LinearLayout.LayoutParams(dp(46), dp(46)))
        h.vista(vol)
        h.texto(if (musica) "Tocá cualquier tema y suena en la tele." else "Tocá cualquier video de la lista y se ve en la tele.", Hoja.GRIS, 13f)

        h.item(R.drawable.ic_play_white, if (musica) "Escuchar en el celular" else "Ver en el celular", sub = "Sigue desde donde iba en la tele") { dejar(true) }
        h.item(R.drawable.ic_stop, "Dejar de transmitir", color = Color.parseColor("#FF8A8A")) { dejar(false) }

        val hd = Handler(Looper.getMainLooper())
        val run = object : Runnable {
            override fun run() {
                h.titulo(titulo())
                est.text = if (!Tele.conectada) "DESCONECTADO" else when (Tele.estado) {
                    1 -> "▶  REPRODUCIENDO"; 2 -> "❚❚  EN PAUSA"; 3 -> "CARGANDO…"; 0 -> "TERMINÓ"; else -> "ESPERANDO"
                }
                pp.setImageResource(if (Tele.estado == 1 || Tele.estado == 3) R.drawable.ic_pause else R.drawable.ic_play_white)
                val d = Tele.duracionMs; val p = Tele.posicionMs().coerceAtMost(if (d > 0) d else Long.MAX_VALUE)
                if (!tocando) {
                    barraT.progress = if (d > 0) (p * 1000 / d).toInt() else 0
                    pos.text = fmt(p); dur.text = if (d > 0) fmt(d) else ""
                }
                volTv.text = if (Tele.volumen >= 0) "Volumen ${Tele.volumen}" else "Volumen"
                volBar.progress = Tele.volumen.coerceAtLeast(0)
                if (h.abierta) hd.postDelayed(this, 500)
            }
        }
        panel?.cerrar()
        panel = h
        h.alCerrar = { hd.removeCallbacks(run) }
        h.show()
        hd.post(run)
    }
}
