package ar.maty.juegossinpublicidad

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Mandar videos a la tele y manejarlos desde el celular, igual que el botón "Transmitir" de YouTube.
 *
 * Usa el mismo sistema que la app oficial de YouTube ("vincular con código de TV"), así que funciona con
 * FreePlay TV (Configuración → Control remoto → Añadir dispositivo) y también con la app de YouTube
 * de cualquier Smart TV (Ajustes → Vincular con código de TV). El código se pide una sola vez por tele.
 */
object Tele {
    data class Pantalla(val id: String, val nombre: String)

    private const val API = "https://www.youtube.com/api/lounge"
    private val main = Handler(Looper.getMainLooper())
    private val cola = Executors.newSingleThreadExecutor()

    // ---------- teles guardadas ----------

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("teles", Context.MODE_PRIVATE)

    fun guardadas(c: Context): List<Pantalla> = try {
        val a = JSONArray(prefs(c).getString("lista", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Pantalla(o.getString("id"), o.optString("n", "Tele")) } }
    } catch (e: Throwable) { emptyList() }

    private fun guardar(c: Context, l: List<Pantalla>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("n", it.nombre)) }
        prefs(c).edit().putString("lista", a.toString()).apply()
    }

    fun olvidar(c: Context, p: Pantalla) {
        if (actual?.id == p.id) desconectar(false)
        guardar(c, guardadas(c).filter { it.id != p.id })
    }

    private fun idCelular(c: Context): String = prefs(c).getString("yo", null)
        ?: UUID.randomUUID().toString().also { prefs(c).edit().putString("yo", it).apply() }

    // ---------- estado de la conexión ----------

    @Volatile var actual: Pantalla? = null; private set
    /** Conectado a una tele (se puede mandar videos). */
    @Volatile var conectada = false; private set
    @Volatile private var token: String? = null
    @Volatile private var sid: String? = null
    @Volatile private var gsid: String? = null
    @Volatile private var aid = 0
    @Volatile private var rid = 1
    @Volatile private var ofs = 0
    @Volatile private var sesion = 0
    private var yo = ""
    private var nombreCelular = "FreePlay"

    // Lo que está pasando en la tele (lo cuenta la propia tele).
    @Volatile var videoId: String? = null; private set
    @Volatile var titulo: String? = null
    /** 1 reproduciendo · 2 pausado · 3 cargando · 0 terminó · -1 sin empezar */
    @Volatile var estado = -1; private set
    @Volatile var duracionMs = 0L; private set
    @Volatile var volumen = -1; private set
    @Volatile private var posMs = 0L
    @Volatile private var posCuando = 0L

    /** Posición estimada del video en la tele (sigue avanzando entre avisos). */
    fun posicionMs(): Long = if (estado == 1) posMs + (System.currentTimeMillis() - posCuando) else posMs

    private val oyentes = LinkedHashSet<() -> Unit>()
    fun escuchar(f: () -> Unit) { oyentes += f }
    fun dejarDeEscuchar(f: () -> Unit) { oyentes -= f }
    private fun avisar() = main.post { oyentes.toList().forEach { try { it() } catch (e: Throwable) {} } }

    // ---------- red ----------

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun form(m: Map<String, Any?>) = m.filterValues { it != null }.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value.toString())}" }

    private class Respuesta(val codigo: Int, val texto: String)

    private fun pedir(url: String, cuerpo: String?, timeout: Int = 15000): Respuesta {
        val con = URL(url).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15000; con.readTimeout = timeout
            con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) FreePlay")
            token?.let { con.setRequestProperty("X-YouTube-LoungeId-Token", it) }
            if (cuerpo != null) {
                con.requestMethod = "POST"; con.doOutput = true
                con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                con.outputStream.use { it.write(cuerpo.toByteArray()) }
            }
            val cod = con.responseCode
            val s = (if (cod in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return Respuesta(cod, s)
        } finally { con.disconnect() }
    }

    private fun bindUrl(extra: Map<String, Any?>) = "$API/bc/bind?" + form(mapOf(
        "device" to "REMOTE_CONTROL", "id" to yo, "name" to nombreCelular, "app" to "android-phone-freeplay",
        "loungeIdToken" to token, "VER" to 8, "v" to 2, "CVER" to 1, "zx" to UUID.randomUUID().toString().take(12).replace("-", "")
    ) + extra)

    /** Lee los paquetes de la tele ("largo\n[[n,[tipo,{...}]],...]") y los procesa. */
    private fun leerEventos(texto: String) {
        var i = 0
        while (i < texto.length) {
            val nl = texto.indexOf('\n', i); if (nl < 0) break
            val largo = texto.substring(i, nl).trim().toIntOrNull()
            if (largo == null) { i = nl + 1; continue }
            val fin = minOf(texto.length, nl + 1 + largo)
            procesar(texto.substring(nl + 1, fin)); i = fin
        }
    }

    private fun procesar(paquete: String) {
        val a = try { JSONArray(paquete) } catch (e: Throwable) { return }
        for (k in 0 until a.length()) {
            val ev = a.optJSONArray(k) ?: continue
            aid = maxOf(aid, ev.optInt(0))
            val cmd = ev.optJSONArray(1) ?: continue
            val tipo = cmd.optString(0)
            val datos = cmd.optJSONObject(1)
            when (tipo) {
                "c" -> sid = cmd.optString(1)
                "S" -> gsid = cmd.optString(1)
                "nowPlaying" -> {
                    if (datos == null || !datos.has("videoId")) { videoId = null; estado = -1 }
                    else {
                        val nuevo = datos.optString("videoId")
                        if (nuevo != videoId) titulo = null
                        videoId = nuevo; tiempo(datos)
                    }
                    avisar()
                }
                "onStateChange" -> { if (datos != null) tiempo(datos); avisar() }
                "onVolumeChanged" -> { volumen = datos?.optString("volume")?.toIntOrNull() ?: volumen; avisar() }
                "loungeStatus" -> AppLog.i("Tele: conectada (${actual?.nombre})")
                "remoteDisconnected", "loungeScreenDisconnected" -> {}
            }
        }
    }

    private fun tiempo(d: JSONObject) {
        d.optString("state").toIntOrNull()?.let { estado = it }
        d.optString("currentTime").toDoubleOrNull()?.let { posMs = (it * 1000).toLong(); posCuando = System.currentTimeMillis() }
        d.optString("duration").toDoubleOrNull()?.let { if (it > 0) duracionMs = (it * 1000).toLong() }
    }

    /** Pide un pase nuevo para la tele (vencen cada tanto). */
    private fun renovarToken(p: Pantalla): Boolean {
        val r = pedir("$API/pairing/get_lounge_token_batch", form(mapOf("screen_ids" to p.id)))
        if (r.codigo != 200) { AppLog.i("Tele: no se pudo renovar el pase (${r.codigo})"); return false }
        val s = JSONObject(r.texto).optJSONArray("screens")?.optJSONObject(0) ?: return false
        token = s.optString("loungeToken").ifBlank { return false }
        return true
    }

    private fun unirse(): Boolean {
        sid = null; gsid = null; aid = 0; rid = 1; ofs = 0
        val r = pedir(bindUrl(mapOf("RID" to rid++, "auth_failure_option" to "send_error")), form(mapOf("count" to 0)))
        if (r.codigo != 200) { AppLog.i("Tele: no se pudo conectar (${r.codigo}) ${r.texto.take(120)}"); return false }
        leerEventos(r.texto)
        return sid != null && gsid != null
    }

    /** Escucha lo que cuenta la tele (estado, tiempo, volumen) mientras dure la sesión. */
    private fun escucharTele(mia: Int) = Thread {
        var fallas = 0
        while (sesion == mia && conectada) {
            try {
                val con = URL(bindUrl(mapOf("SID" to sid, "gsessionid" to gsid, "RID" to "rpc", "CI" to 0, "TYPE" to "xmlhttp", "AID" to aid)))
                    .openConnection() as HttpURLConnection
                con.connectTimeout = 15000; con.readTimeout = 5 * 60_000
                token?.let { con.setRequestProperty("X-YouTube-LoungeId-Token", it) }
                val cod = con.responseCode
                if (cod != 200) {
                    con.disconnect()
                    AppLog.i("Tele: la escucha devolvió $cod, reconectando")
                    if (cod == 401) actual?.let { renovarToken(it) }
                    if (!unirse()) { fallas++; Thread.sleep(3000L * fallas) }
                    if (fallas > 4) { main.post { if (sesion == mia) desconectar(false, "Se perdió la conexión con la tele") }; return@Thread }
                    continue
                }
                fallas = 0
                val r = BufferedReader(InputStreamReader(con.inputStream))
                val buf = StringBuilder()
                while (sesion == mia) {
                    val linea = r.readLine() ?: break
                    if (buf.isEmpty() && linea.trim().toIntOrNull() != null) continue
                    buf.append(linea).append('\n')
                    val s = buf.toString()
                    if (try { JSONArray(s); true } catch (e: Throwable) { false }) { procesar(s); buf.setLength(0) }
                }
                con.disconnect()
            } catch (e: Throwable) {
                if (sesion != mia) return@Thread
                fallas++
                try { Thread.sleep(2000) } catch (x: Throwable) {}
                if (fallas > 6) { main.post { if (sesion == mia) desconectar(false, "Se perdió la conexión con la tele") }; return@Thread }
            }
        }
    }.apply { isDaemon = true; name = "tele-escucha" }.start()

    private fun mandar(cmd: String, datos: Map<String, Any?> = emptyMap(), forzar: Boolean = false, listo: ((Boolean) -> Unit)? = null) {
        val mia = sesion
        cola.execute {
            var ok = false
            try {
                for (intento in 0..1) {
                    if (!forzar && (sesion != mia || !conectada)) break
                    val cuerpo = mutableMapOf<String, Any?>("count" to 1, "ofs" to ofs, "req0__sc" to cmd)
                    datos.forEach { (k, v) -> cuerpo["req0_$k"] = v }
                    val r = pedir(bindUrl(mapOf("SID" to sid, "gsessionid" to gsid, "RID" to rid++, "AID" to aid)), form(cuerpo))
                    if (r.codigo == 200) { ofs++; ok = true; break }
                    AppLog.i("Tele: '$cmd' devolvió ${r.codigo}, reconectando")
                    if (r.codigo == 401) actual?.let { renovarToken(it) }
                    if (forzar) break
                    unirse()
                }
            } catch (e: Throwable) { AppLog.e("Tele: $cmd", e) }
            listo?.let { f -> main.post { f(ok) } }
        }
    }

    // ---------- lo que se usa desde las pantallas ----------

    /**
     * Vincula una tele nueva con el código que muestra (12 números). [listo] recibe la tele o un error.
     */
    fun vincular(c: Context, codigo: String, listo: (Pantalla?, String?) -> Unit) {
        val limpio = codigo.filter { it.isDigit() }
        cola.execute {
            try {
                val r = pedir("$API/pairing/get_screen", form(mapOf("pairing_code" to limpio)))
                val s = if (r.codigo == 200) JSONObject(r.texto).optJSONObject("screen") else null
                if (s == null) {
                    main.post { listo(null, if (r.codigo == 404 || r.codigo == 400) "El código no es válido o ya venció. Pedí uno nuevo en la tele." else "No se pudo vincular (error ${r.codigo}).") }
                    return@execute
                }
                val p = Pantalla(s.getString("screenId"), s.optString("name").ifBlank { "Tele" })
                token = s.optString("loungeToken")
                guardar(c, guardadas(c).filter { it.id != p.id } + p)
                AppLog.i("Tele vinculada: ${p.nombre}")
                main.post { listo(p, null) }
            } catch (e: Throwable) {
                AppLog.e("Vincular tele", e)
                main.post { listo(null, "No se pudo vincular: revisá la conexión a internet.") }
            }
        }
    }

    /** Se conecta a una tele guardada. */
    fun conectar(c: Context, p: Pantalla, listo: (String?) -> Unit) {
        desconectar(false)
        yo = idCelular(c)
        nombreCelular = "FreePlay (${android.os.Build.MODEL ?: "celular"})"
        val mia = ++sesion
        actual = p; videoId = null; estado = -1; duracionMs = 0; volumen = -1
        cola.execute {
            val ok = try { renovarToken(p) && unirse() } catch (e: Throwable) { AppLog.e("Conectar tele", e); false }
            main.post {
                if (sesion != mia) return@post
                if (!ok) { actual = null; listo("No se pudo conectar con \"${p.nombre}\". Fijate que la tele esté prendida con FreePlay (o YouTube) abierto."); return@post }
                conectada = true
                escucharTele(mia)
                avisar()
                listo(null)
            }
        }
    }

    /** Manda un video a la tele, desde [desdeMs]. Los [siguientes] quedan en la fila de la tele. */
    fun ver(t: Track, desdeMs: Long = 0, siguientes: List<Track> = emptyList(), listo: ((Boolean) -> Unit)? = null) {
        titulo = t.title; videoId = t.id; estado = 3; posMs = desdeMs; posCuando = System.currentTimeMillis()
        val ids = (listOf(t.id) + siguientes.map { it.id }.filter { it != t.id }).take(20)
        AppLog.i("Tele: mandar ${t.title} (${t.id})")
        mandar("setPlaylist", mapOf(
            "videoId" to t.id, "currentTime" to desdeMs / 1000, "currentIndex" to 0,
            "videoIds" to ids.joinToString(","), "audioOnly" to "false",
        ), listo = listo)
        avisar()
    }

    fun play() { estado = 1; posCuando = System.currentTimeMillis(); mandar("play"); avisar() }
    fun pausa() { posMs = posicionMs(); estado = 2; mandar("pause"); avisar() }
    fun alternar() { if (estado == 1 || estado == 3) pausa() else play() }
    fun ir(ms: Long) {
        val m = ms.coerceIn(0, if (duracionMs > 0) duracionMs else Long.MAX_VALUE)
        posMs = m; posCuando = System.currentTimeMillis()
        mandar("seekTo", mapOf("newTime" to m / 1000)); avisar()
    }
    fun siguiente() = mandar("next")
    fun anterior() = mandar("previous")
    fun volumen(v: Int) { volumen = v.coerceIn(0, 100); mandar("setVolume", mapOf("volume" to volumen)); avisar() }

    /** Corta la transmisión. [pararVideo]: también apaga el video en la tele. */
    fun desconectar(pararVideo: Boolean = true, motivo: String? = null) {
        if (!conectada && actual == null) return
        if (pararVideo && conectada) mandar("stopVideo", forzar = true)
        val nombre = actual?.nombre
        sesion++
        conectada = false; actual = null; videoId = null; estado = -1
        AppLog.i("Tele: desconectada${motivo?.let { " ($it)" } ?: ""}")
        if (motivo != null) app?.let { a -> main.post { android.widget.Toast.makeText(a, "$motivo${nombre?.let { " ($it)" } ?: ""}", android.widget.Toast.LENGTH_LONG).show() } }
        avisar()
    }

    private var app: Context? = null
    fun init(c: Context) { if (app == null) app = c.applicationContext }
}
