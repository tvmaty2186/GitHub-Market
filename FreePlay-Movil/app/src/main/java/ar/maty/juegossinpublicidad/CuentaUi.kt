package ar.maty.juegossinpublicidad

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast

/** Iniciar y cerrar la sesión de Google, igual desde YouTube y desde Música. */
object CuentaUi {

    fun iniciar(a: Activity, acento: Int, listo: () -> Unit) {
        val h = Hoja(a, "Iniciar sesión con Google", "Para ver tus suscripciones, listas e historial", acento = acento)
        val paso = TextView(a).apply { text = "Pidiendo un código a YouTube…"; textSize = 15f; setTextColor(Color.parseColor("#DDDDDD")); setLineSpacing(0f, 1.15f) }
        val codigoTv = TextView(a).apply {
            textSize = 32f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); setTextColor(acento)
            gravity = Gravity.CENTER; setPadding(0, 28, 0, 28); setTextIsSelectable(true)
        }
        h.vista(codigoTv); h.vista(paso)
        h.boton("Cancelar") { Yt.cancelarSesion() }
        val abrir = h.boton("Copiar código y abrir YouTube", principal = true, cerrar = false) {
            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Código", codigoTv.text))
            Toast.makeText(a, "Código copiado: pegalo en la página y entrá con tu cuenta", Toast.LENGTH_SHORT).show()
            try { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/activate"))) }
            catch (e: Exception) { Toast.makeText(a, "Abrí youtube.com/activate en el navegador", Toast.LENGTH_SHORT).show() }
        }
        abrir.isEnabled = false; abrir.alpha = 0.4f
        h.dlg.setOnCancelListener { Yt.cancelarSesion() }
        h.show()
        Yt.iniciarSesion(a,
            codigo = { c ->
                codigoTv.text = c
                paso.text = "1. Tocá el botón de abajo (copia el código y abre YouTube).\n" +
                    "2. Entrá con tu cuenta, pegá el código y tocá Permitir UNA sola vez.\n" +
                    "3. Volvé a FreePlay: se conecta solo.\n\n" +
                    "Si la página dice \"already redeemed\" (código ya usado), no pasa nada: volvé a FreePlay, ya quedó conectado."
                abrir.isEnabled = true; abrir.alpha = 1f
            },
            listo = { if (!a.isDestroyed) { h.cerrar(); listo() } },
            error = { e -> paso.text = "No se pudo pedir el código ($e). Revisá la conexión y probá de nuevo." })
    }

    fun cerrar(a: Activity, acento: Int, listo: () -> Unit) {
        Hoja.confirmar(a, "¿Cerrar la sesión de ${Yt.cuenta() ?: "Google"} en FreePlay?", "Cerrar sesión", acento) {
            Yt.cerrarSesion(a) { Toast.makeText(a, "Sesión cerrada", Toast.LENGTH_SHORT).show(); listo() }
        }
    }
}
