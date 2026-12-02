package ar.maty.juegossinpublicidad

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/** Guía paso a paso para que la app aparezca en Android Auto (no viene de Play Store). */
object AutoSetup {
    private const val GEARHEAD = "com.google.android.projection.gearhead"
    private fun p(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    fun done(c: Context) = p(c).getBoolean("autoDone", false)
    private fun setDone(c: Context) = p(c).edit().putBoolean("autoDone", true).apply()

    fun installed(c: Context) = try { c.packageManager.getPackageInfo(GEARHEAD, 0); true } catch (_: Exception) { false }

    /** Abre los ajustes de Android Auto; si el celular no deja, abre Ajustes y dice qué buscar. */
    fun openAuto(a: Activity) {
        val tries = listOfNotNull(
            a.packageManager.getLaunchIntentForPackage(GEARHEAD),
            Intent("android.settings.CONNECTED_DEVICE_SETTINGS"),
        )
        for (i in tries) {
            try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
        a.startActivity(Intent(Settings.ACTION_SETTINGS))
        Toast.makeText(a, "Tocá la lupa y escribí \"Android Auto\"", Toast.LENGTH_LONG).show()
    }

    fun start(a: Activity, onDone: () -> Unit = {}) {
        if (!installed(a)) {
            AlertDialog.Builder(a).setTitle("Android Auto")
                .setMessage("No encontré Android Auto en este celular. Instalalo desde Play Store y volvé a este paso.")
                .setPositiveButton("Ir a Play Store") { _, _ ->
                    try { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$GEARHEAD"))) }
                    catch (_: Exception) { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$GEARHEAD"))) }
                }.setNegativeButton("Cerrar", null).show()
            return
        }
        step(a, 1, "Abrí los ajustes de Android Auto",
            "Tocá \"Abrir Android Auto\". Bajá hasta abajo de todo, donde dice \"Versión\", y tocala 10 veces seguidas. Va a aparecer un cartel: tocá \"Aceptar\".\n\nDespués volvé acá y tocá \"Siguiente\".") {
            step(a, 2, "Activá \"Fuentes desconocidas\"",
                "En Android Auto, arriba a la derecha, tocá los 3 puntitos ⋮ → \"Configuración de desarrollador\".\n\nBuscá \"Fuentes desconocidas\" y activala.\n\nAndroid Auto pide esto para todas las apps que no vienen de Play Store.") {
                step(a, 3, "Conectá el celular al auto",
                    "\"Juegos sin publicidad\" va a aparecer en la lista de apps del auto.\n\nSi no la ves: en los ajustes de Android Auto entrá a \"Personalizar menú de apps\" (o \"Personalizar launcher\") y activala.", last = true) {
                    setDone(a); onDone()
                    Toast.makeText(a, "¡Listo para el auto!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun step(a: Activity, n: Int, title: String, text: String, last: Boolean = false, next: () -> Unit) {
        AlertDialog.Builder(a).setTitle("Paso $n de 3 · $title").setMessage(text)
            .setPositiveButton(if (last) "Ya está" else "Siguiente") { _, _ -> next() }
            .setNeutralButton("Abrir Android Auto", null)
            .setNegativeButton("Cancelar", null)
            .create().apply {
                setOnShowListener {
                    // "Abrir Android Auto" no cierra el paso: al volver seguís donde estabas
                    getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openAuto(a) }
                }
                show()
            }
    }
}
