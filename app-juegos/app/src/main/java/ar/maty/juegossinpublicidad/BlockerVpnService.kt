package ar.maty.juegossinpublicidad

import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * VPN local que se aplica SOLO a los juegos elegidos (WhatsApp, llamadas y el resto no pasan por acá).
 * Solo se capturan las consultas DNS de esos juegos:
 *  - juego "Sin internet": se le responde que ninguna dirección existe → no baja anuncios.
 *  - juego "Filtrado": se bloquean dominios de publicidad (lista propia + lista que se actualiza
 *    sola) y lo demás se consulta a AdGuard DNS Familiar (bloquea adultos y apuestas).
 */
class BlockerVpnService : VpnService() {

    companion object {
        const val ACTION_STOP = "ar.maty.juegossinpublicidad.STOP"
        const val ACTION_RELOAD = "ar.maty.juegossinpublicidad.RELOAD"
        const val ACTION_UPDATE = "ar.maty.juegossinpublicidad.UPDATE"
        private const val FAKE_DNS = "10.111.222.2"
        private val UPSTREAM = listOf("94.140.14.15", "94.140.15.16") // AdGuard Familiar
        private const val LIST_URL =
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/light.txt"
        private const val WEEK = 7L * 24 * 60 * 60 * 1000

        @Volatile var running = false
        @Volatile var listInfo = ""

        val log = java.util.ArrayDeque<String>()
        fun addLog(line: String) = synchronized(log) {
            log.addFirst(line); while (log.size > 300) log.removeLast()
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var watcher: Thread? = null
    private var pool: ExecutorService? = null
    @Volatile private var blocked: Set<String> = emptySet()
    @Volatile private var offlineUids: Set<Int> = emptySet()
    private val labels = ConcurrentHashMap<Int, String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopVpn(); stopSelf(); return START_NOT_STICKY }
            ACTION_RELOAD -> { stopVpn(); startVpn() }
            ACTION_UPDATE -> { Thread { updateList(force = true) }.start(); if (tun == null) startVpn() }
            else -> if (tun == null) startVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        val games = Config.games(this)
        if (games.isEmpty()) { stopSelf(); return }
        loadLists()
        val builder = Builder()
            .setSession("Juegos sin publicidad")
            .addAddress("10.111.222.1", 24)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
            .setBlocking(true)
        val off = HashSet<Int>()
        var any = false
        for (pkg in games) {
            try {
                builder.addAllowedApplication(pkg)
                any = true
                val ai = packageManager.getApplicationInfo(pkg, 0)
                labels[ai.uid] = packageManager.getApplicationLabel(ai).toString()
                if (Config.offline(this, pkg)) off.add(ai.uid)
            } catch (_: Exception) { /* juego desinstalado */ }
        }
        if (!any) { stopSelf(); return }
        offlineUids = off
        val fd = builder.establish() ?: return
        tun = fd
        pool = Executors.newFixedThreadPool(8)
        running = true
        reader = Thread({ loop(fd) }, "dns-reader").also { it.start() }
        Thread { updateList(force = false) }.start()
        startWatcher(games)
    }

    // ---------- apagado automático ----------

    /** Apps que no cuentan como "saliste": diálogos del sistema y Play Store (por anuncios). */
    private val exempt = setOf("com.android.systemui", "com.android.vending", "com.android.vpndialogs",
        "com.google.android.packageinstaller", "com.android.packageinstaller", "com.samsung.android.packageinstaller",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller")

    private fun startWatcher(games: Set<String>) {
        if (!Config.usageGranted(this)) return
        val usm = getSystemService(android.app.usage.UsageStatsManager::class.java)
        watcher = Thread({
            var last: String? = null
            var outside = 0
            while (running && !Thread.currentThread().isInterrupted) {
                try { Thread.sleep(4000) } catch (_: InterruptedException) { break }
                val now = System.currentTimeMillis()
                val ev = usm.queryEvents(now - 60_000, now)
                val e = android.app.usage.UsageEvents.Event()
                while (ev.hasNextEvent()) {
                    ev.getNextEvent(e)
                    if (e.eventType == 1) last = e.packageName  // pasó a primer plano
                }
                val inside = last == null || last == packageName || last in games || last in exempt
                outside = if (inside) 0 else outside + 4
                if (outside >= 16) {
                    addLog("— Se apagó la protección: dejaste de jugar —")
                    stopVpn(); stopSelf()
                    break
                }
            }
        }, "watcher").also { it.start() }
    }

    // ---------- listas ----------

    private fun listFile() = File(filesDir, "lista.txt")

    private fun loadLists() {
        val set = HashSet<String>()
        fun add(line: String) {
            val d = line.trim().lowercase().removePrefix("0.0.0.0 ").removePrefix("*.").trim()
            if (d.isNotEmpty() && !d.startsWith("#") && !d.startsWith("!") && ' ' !in d) set.add(d)
        }
        assets.open("bloqueados.txt").bufferedReader().useLines { it.forEach(::add) }
        val local = set.size
        val f = listFile()
        if (f.exists()) f.bufferedReader().useLines { it.forEach(::add) }
        blocked = set
        listInfo = if (f.exists())
            "${set.size} direcciones de anuncios (lista actualizada el " +
                java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
                    .format(java.util.Date(f.lastModified())) + ")"
        else "$local direcciones de anuncios (todavía sin la lista grande)"
    }

    private fun updateList(force: Boolean) {
        val f = listFile()
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < WEEK) return
        try {
            val c = URL(LIST_URL).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 30000
            if (c.responseCode == 200) {
                val tmp = File(filesDir, "lista.tmp")
                c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                if (tmp.length() > 1000) { tmp.renameTo(f); loadLists() }
            }
            c.disconnect()
        } catch (_: Exception) { /* sin conexión: se reintenta la próxima vez */ }
    }

    // ---------- DNS ----------

    private fun loop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (!Thread.currentThread().isInterrupted) {
                val n = input.read(buf)
                if (n <= 0) continue
                val pkt = buf.copyOf(n)
                pool?.execute { handle(pkt, output) }
            }
        } catch (_: Exception) { }
    }

    private fun ownerUid(pkt: ByteArray, q: Packets.Query): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        return try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val src = InetAddress.getByAddress(pkt.copyOfRange(12, 16))
            val dst = InetAddress.getByAddress(pkt.copyOfRange(16, 20))
            cm.getConnectionOwnerUid(OsConstants.IPPROTO_UDP,
                InetSocketAddress(src, q.srcPort), InetSocketAddress(dst, 53))
        } catch (_: Exception) { -1 }
    }

    private fun handle(pkt: ByteArray, out: FileOutputStream) {
        try {
            val q = Packets.parseDnsQuery(pkt) ?: return
            val uid = ownerUid(pkt, q)
            val who = labels[uid]?.let { "  ($it)" } ?: ""
            val answer = when {
                uid in offlineUids -> { addLog("🚫 ${q.name}$who"); Packets.blockedAnswer(q.dns) }
                isBlocked(q.name) -> { addLog("⛔ ${q.name}$who"); Packets.blockedAnswer(q.dns) }
                else -> { addLog("✓ ${q.name}$who"); forward(q.dns) ?: return }
            }
            val reply = Packets.buildUdpReply(pkt, q, answer)
            synchronized(out) { out.write(reply) }
        } catch (_: Exception) { }
    }

    private fun isBlocked(name: String): Boolean {
        val set = blocked
        var n = name.lowercase().trimEnd('.')
        while (true) {
            if (n in set) return true
            val i = n.indexOf('.')
            if (i < 0) return false
            n = n.substring(i + 1)
        }
    }

    private fun forward(query: ByteArray): ByteArray? {
        for (server in UPSTREAM) {
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 4000
                    s.send(DatagramPacket(query, query.size, InetAddress.getByName(server), 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    return rb.copyOf(rp.length)
                }
            } catch (_: Exception) { }
        }
        return null
    }

    private fun stopVpn() {
        running = false
        reader?.interrupt(); reader = null
        if (Thread.currentThread() != watcher) watcher?.interrupt()
        watcher = null
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        pool?.shutdownNow(); pool = null
    }

    override fun onRevoke() { stopVpn(); super.onRevoke() }
    override fun onDestroy() { stopVpn(); super.onDestroy() }
}
