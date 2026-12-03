package ar.maty.juegossinpublicidad

import android.content.Context
import android.content.Intent
import android.graphics.Color

/** Qué juegos están en la galería y en qué modo (Sin internet / Filtrado). */
object Config {
    val BLUE = Color.parseColor("#1D2B64")
    val SUN = Color.parseColor("#FFD23F")
    val CORAL = Color.parseColor("#FF5A3C")
    val GREEN = Color.parseColor("#2F9E6B")
    val SOFT = Color.parseColor("#B9BDE0")

    private fun p(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun games(c: Context): Set<String> = p(c).getStringSet("games", emptySet())!!.toSet()

    fun setGame(c: Context, pkg: String, on: Boolean) {
        val s = games(c).toMutableSet()
        if (on) s.add(pkg) else s.remove(pkg)
        p(c).edit().putStringSet("games", s).apply()
    }

    /** Por defecto cada juego nuevo queda "Sin internet" (cero anuncios). */
    fun offline(c: Context, pkg: String) = p(c).getBoolean("off_$pkg", true)
    fun setOffline(c: Context, pkg: String, v: Boolean) = p(c).edit().putBoolean("off_$pkg", v).apply()

    fun wantOn(c: Context) = p(c).getBoolean("on", true)
    fun setWantOn(c: Context, v: Boolean) = p(c).edit().putBoolean("on", v).apply()

    /** Permiso "Acceso a datos de uso": para saber cuándo se dejó de jugar y apagar la VPN. */
    fun usageGranted(c: Context): Boolean {
        val ao = c.getSystemService(android.app.AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val m = if (android.os.Build.VERSION.SDK_INT >= 29)
            ao.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName)
        else ao.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName)
        return m == android.app.AppOpsManager.MODE_ALLOWED
    }

    fun askedUsage(c: Context) = p(c).getBoolean("askedUsage", false)
    fun setAskedUsage(c: Context) = p(c).edit().putBoolean("askedUsage", true).apply()

    /** Android 13+ bloquea este permiso en apps instaladas fuera de Play Store: primero hay que
     *  "Permitir ajustes restringidos" desde la información de la app. */
    fun explainUsage(a: android.app.Activity) {
        val restricted = android.os.Build.VERSION.SDK_INT >= 33
        val msg = "Para que la llavecita 🔑 se apague sola cuando dejás de jugar, la app necesita el permiso \"Acceso a datos de uso\"." +
            (if (restricted) "\n\nComo la app no viene de Play Store, Android lo bloquea. Se destraba así (una sola vez):\n" +
                "1. Tocá \"Destrabar\": se abre la información de la app.\n" +
                "2. Arriba a la derecha tocá los 3 puntitos ⋮ → \"Permitir ajustes restringidos\" y confirmá.\n" +
                "3. Volvé a la app y tocá \"Activar\"." else "")
        val b = android.app.AlertDialog.Builder(a).setTitle("Que la llavecita se apague sola").setMessage(msg)
            .setPositiveButton("Activar") { _, _ -> openUsageSettings(a) }
            .setNegativeButton("Ahora no", null)
        if (restricted) b.setNeutralButton("Destrabar") { _, _ ->
            a.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.packageName)))
        }
        b.show()
    }

    fun openUsageSettings(c: Context) {
        val i = Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
        try { c.startActivity(Intent(i).setData(android.net.Uri.parse("package:" + c.packageName))) }
        catch (_: Exception) {
            try { c.startActivity(i) }
            catch (_: Exception) {
                android.widget.Toast.makeText(c, "Este equipo no tiene la pantalla de \"acceso a uso\". La protección igual funciona mientras uses los juegos.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Avisa al servicio que cambió la configuración. */
    fun reload(c: Context) {
        if (BlockerVpnService.running)
            c.startService(Intent(c, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_RELOAD))
    }
}
