package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Zona de padres: elegir juegos, modo de cada uno, encender/apagar y ver el registro. */
class ParentActivity : Activity() {

    private lateinit var col: LinearLayout
    private var showAll = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private class App(val pkg: String, val label: String, val ai: ApplicationInfo, val isGame: Boolean)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Config.BLUE
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.WHITE); addView(col) })
    }

    // limpieza de caché guiada: Android no deja que una app borre la caché de otra,
    // así que abrimos la pantalla de cada juego, uno atrás del otro.
    private var cleanQueue = ArrayList<Pair<String, String>>()
    private var cleanStarted = false

    override fun onResume() {
        super.onResume()
        render()
        if (cleanStarted) nextClean()
    }

    // ----- limpieza automática (modo técnico) -----

    private fun cleanClicked() {
        if (AdbTools.supported() && AdbTools.ready(this)) { autoClean(); return }
        val opts = if (AdbTools.supported())
            arrayOf("Configurar limpieza automática (una sola vez)", "Hacerlo a mano, juego por juego")
        else arrayOf("Hacerlo a mano, juego por juego")
        AlertDialog.Builder(this).setTitle("Limpiar caché")
            .setItems(opts) { _, w -> if (opts[w].startsWith("Configurar")) setupStep1() else startClean() }
            .show()
    }

    private fun autoClean() {
        if (!AdbTools.onWifi(this)) {
            AlertDialog.Builder(this).setMessage("Para la limpieza automática el celular tiene que estar conectado a un WiFi (es una regla de Android).")
                .setPositiveButton("OK", null).show(); return
        }
        val dlg = AlertDialog.Builder(this).setTitle("🧹 Limpiando…")
            .setMessage("Esperá unos segundos. Si aparece un aviso de \"depuración inalámbrica\", tocá \"Permitir\".")
            .setCancelable(false).show()
        val games = Config.games(this)
        Thread {
            val msg = AdbTools.clean(applicationContext, games)
            runOnUiThread {
                dlg.dismiss()
                AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
            }
        }.start()
    }

    private fun setupStep1() {
        AlertDialog.Builder(this).setTitle("Paso 1 de 2: Opciones de desarrollador")
            .setMessage("Si ya las tenés activadas, tocá \"Ya está\".\n\n" +
                "Si no: en la pantalla que se abre tocá \"Información de software\" y después tocá 7 veces seguidas " +
                "\"Número de compilación\" hasta que diga que se activaron. Después volvé acá.")
            .setPositiveButton("Ya está") { _, _ -> setupStep2() }
            .setNeutralButton("Abrir Ajustes") { _, _ -> startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
            .show()
    }

    private fun setupStep2() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
        AlertDialog.Builder(this).setTitle("Paso 2 de 2: Vincular")
            .setMessage("Asegurate de estar conectado al WiFi. En la pantalla que se abre:\n\n" +
                "1. Buscá y activá \"Depuración inalámbrica\" (si pregunta, elegí \"Permitir siempre en esta red\").\n" +
                "2. Entrá a \"Depuración inalámbrica\" y tocá \"Vincular dispositivo con código de vinculación\".\n" +
                "3. Con el código en pantalla, bajá la barra de notificaciones, tocá \"Escribir código\" en el aviso de esta app y escribí los 6 números.\n\n" +
                "Cuando el aviso diga \"✓ Vinculado\", listo para siempre.")
            .setPositiveButton("Ir") { _, _ ->
                AdbTools.showCodeNotification(this)
                startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun startClean() {
        cleanQueue = ArrayList(Config.games(this).mapNotNull { pkg ->
            try { pkg to packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }
            catch (_: Exception) { null }
        }.sortedBy { it.second.lowercase() })
        if (cleanQueue.isEmpty()) { Toast.makeText(this, "No hay juegos en la galería", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Limpiar caché de ${cleanQueue.size} juegos")
            .setMessage("Te voy a abrir la pantalla de cada juego, uno por uno.\n\nEn cada una tocá:\n" +
                "  1. Almacenamiento\n  2. Borrar caché (NO \"Borrar datos\", que borra el progreso)\n  3. Atrás ← hasta volver acá\n\n" +
                "Y te abro el siguiente.")
            .setPositiveButton("Empezar") { _, _ -> cleanStarted = true; nextClean() }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun nextClean() {
        if (cleanQueue.isEmpty()) {
            cleanStarted = false
            AlertDialog.Builder(this).setMessage("✓ Listo, se limpiaron todos los juegos.").setPositiveButton("OK", null).show()
            return
        }
        val (pkg, label) = cleanQueue.removeAt(0)
        Toast.makeText(this, "$label: Almacenamiento → Borrar caché → Atrás", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg")))
    }

    private fun title(t: String, size: Float = 22f) = TextView(this).apply {
        text = t; textSize = size; setTypeface(typeface, Typeface.BOLD); setTextColor(Config.BLUE)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t; textSize = 15f; setTextColor(Color.parseColor("#4B5486")); setPadding(0, 0, 0, dp(8))
    }

    private fun btn(t: String, filled: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 16f
        setTextColor(if (filled) Config.BLUE else Config.BLUE)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (filled) setColor(Config.SUN) else setStroke(dp(2), Config.BLUE)
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnClickListener { onClick() }
    }

    private fun addFull(v: android.view.View) =
        col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

    private fun render() {
        col.removeAllViews()
        // título + menú ⋮ con las opciones avanzadas
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(title("Configuración", 28f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@ParentActivity).apply {
                setImageResource(R.drawable.ic_more); setColorFilter(Config.BLUE)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = "Más opciones"
                setOnClickListener { advancedMenu() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        })

        // ----- encendido -----
        val on = BlockerVpnService.running
        addFull(btn(if (on) "Protección ENCENDIDA · tocá para apagar" else "Protección APAGADA · tocá para encender", filled = !on) {
            if (on) {
                startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_STOP))
                col.postDelayed({ render() }, 400)
            } else turnOn()
        })
        if (BlockerVpnService.listInfo.isNotEmpty()) col.addView(note(BlockerVpnService.listInfo))

        val strict = try { Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname" } catch (_: Exception) { false }
        if (strict) addFull(btn("Atención: tenés un \"DNS privado\" puesto a mano y choca con esta app. Tocá, entrá a DNS privado y elegí \"Automático\".", filled = true) {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        })

        // ----- juegos -----
        col.addView(title("Juegos de la galería"))
        col.addView(note("Tildá los juegos que querés que aparezcan. Cada uno tiene su modo:\n" +
            "• Sin internet: cero anuncios. Para jueguitos que andan sin conexión.\n" +
            "• Filtrado: tiene internet pero sin anuncios ni contenido para adultos.\n" +
            "WhatsApp, llamadas y el resto del celular no se tocan."))

        val selected = Config.games(this)
        val apps = launchableApps()
        val list = if (showAll) apps else apps.filter { it.isGame || it.pkg in selected }
        if (list.isEmpty()) col.addView(note("No encontré juegos marcados como juego. Tocá \"Mostrar todas las apps\"."))
        list.forEach { addRow(it, it.pkg in selected) }

        addFull(btn(if (showAll) "Mostrar solo juegos" else "Mostrar todas las apps") { showAll = !showAll; render() })

        // ----- herramientas -----
        col.addView(title("Herramientas"))
        addFull(btn("Compartir la app", filled = true) { Updater.share(this) })
        addFull(btn("Buscar actualizaciones") { Updater.check(this, manual = true) })
        addFull(btn(if (Config.usageGranted(this)) "Permiso para el bloqueo de publicidad: activado"
                    else "Activar permiso para el bloqueo de publicidad", filled = !Config.usageGranted(this)) {
            if (Config.usageGranted(this)) Toast.makeText(this, "El permiso ya está activado", Toast.LENGTH_SHORT).show()
            else startActivity(Intent(this, WelcomeActivity::class.java))
        })
        addFull(btn(if (AutoSetup.done(this)) "Android Auto: configurado (ver pasos)" else "Habilitar para Android Auto") {
            AutoSetup.start(this) { render() }
        })
        col.addView(footer())
    }

    /** Opciones avanzadas: las que un usuario común casi nunca usa. */
    private fun advancedMenu() {
        val items = listOf<Pair<String, () -> Unit>>(
            "Actualizar bloqueador de YouTube" to {
                Toast.makeText(this, "Revisando el bloqueador…", Toast.LENGTH_SHORT).show()
                Gecko.updateBlocker(applicationContext) { msg ->
                    runOnUiThread { AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show() }
                }
            },
            "Actualizar la lista de anuncios ahora" to {
                startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_UPDATE))
                Toast.makeText(this, "Actualizando… tarda unos segundos", Toast.LENGTH_LONG).show()
                col.postDelayed({ render() }, 6000)
            },
            "Ver a qué se conectaron los juegos" to { showLog() },
            "Videos bloqueados" to { blockedVideos() },
            "Reporte de errores" to { AppLog.show(this) },
        )
        AlertDialog.Builder(this).setTitle("Más opciones")
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    /** Videos de YouTube bloqueados: tocar uno lo desbloquea. */
    private fun blockedVideos() {
        val l = Music.blockedVideos(this)
        if (l.isEmpty()) { AlertDialog.Builder(this).setMessage("No hay videos bloqueados.").setPositiveButton("OK", null).show(); return }
        AlertDialog.Builder(this).setTitle("Tocá uno para desbloquearlo")
            .setItems(l.map { it.title.ifBlank { it.id } }.toTypedArray()) { _, w ->
                Music.unblockVideo(this, l[w].id)
                android.widget.Toast.makeText(this, "Desbloqueado", android.widget.Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun footer() = note("Versión " + Updater.versionName(this) +
        "\nLa app cuenta cuántos celulares la usan, de forma anónima (no se envía ningún dato tuyo).")

    private fun addRow(a: App, isSel: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setColor(if (isSel) Color.parseColor("#FFF3C4") else Color.parseColor("#F3F4FA"))
            }
        }
        row.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(a.ai)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        row.addView(CheckBox(this).apply {
            text = a.label; textSize = 16f; isChecked = isSel; setTextColor(Config.BLUE)
            setOnCheckedChangeListener { _, c -> Config.setGame(this@ParentActivity, a.pkg, c); Config.reload(this@ParentActivity); render() }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        if (isSel) {
            val off = Config.offline(this, a.pkg)
            row.addView(Button(this).apply {
                text = if (off) "Sin internet" else "Filtrado"
                isAllCaps = false; textSize = 14f
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(if (off) Config.CORAL else Config.GREEN) }
                setOnClickListener { Config.setOffline(this@ParentActivity, a.pkg, !off); Config.reload(this@ParentActivity); render() }
            }, LinearLayout.LayoutParams(dp(120), dp(44)))
        }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private var appsCache: List<App>? = null

    private fun launchableApps(): List<App> = appsCache ?: loadApps().also { appsCache = it }

    private fun loadApps(): List<App> {
        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val tele = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        return (pm.queryIntentActivities(main, 0) + pm.queryIntentActivities(tele, 0))
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != packageName }
            .map { ai ->
                @Suppress("DEPRECATION")
                val game = (Build.VERSION.SDK_INT >= 26 && ai.category == ApplicationInfo.CATEGORY_GAME) ||
                    (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                App(ai.packageName, pm.getApplicationLabel(ai).toString(), ai, game)
            }
            .sortedWith(compareBy({ !it.isGame }, { it.label.lowercase() }))
    }

    private fun turnOn() {
        if (Config.games(this).isEmpty()) {
            Toast.makeText(this, "Primero tildá al menos un juego", Toast.LENGTH_LONG).show(); return
        }
        val ask = VpnService.prepare(this)
        if (ask != null) startActivityForResult(ask, 9)
        else { startService(Intent(this, BlockerVpnService::class.java)); col.postDelayed({ render() }, 600) }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9 && resultCode == RESULT_OK) {
            startService(Intent(this, BlockerVpnService::class.java)); col.postDelayed({ render() }, 600)
        }
    }

    private fun showLog() {
        val lines = synchronized(BlockerVpnService.log) { BlockerVpnService.log.toList() }
        val text = if (lines.isEmpty()) "Todavía no hay nada. Encendé la protección, jugá un rato y volvé a mirar."
                   else lines.joinToString("\n")
        val tv = TextView(this).apply {
            this.text = text; textSize = 13f; setTextIsSelectable(true); setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("🚫 sin internet   ⛔ anuncio   ✓ permitido")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Copiar todo") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("dominios", text))
                Toast.makeText(this, "Copiado. Pegalo en el chat.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cerrar", null).show()
    }
}
