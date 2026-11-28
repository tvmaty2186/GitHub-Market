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

    fun openUsageSettings(c: Context) {
        val i = Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
        try { c.startActivity(Intent(i).setData(android.net.Uri.parse("package:" + c.packageName))) }
        catch (_: Exception) { c.startActivity(i) }
    }

    /** Avisa al servicio que cambió la configuración. */
    fun reload(c: Context) {
        if (BlockerVpnService.running)
            c.startService(Intent(c, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_RELOAD))
    }
}
