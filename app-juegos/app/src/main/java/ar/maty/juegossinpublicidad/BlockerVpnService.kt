package ar.maty.juegossinpublicidad

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * VPN local: solo pasan por acá las consultas DNS (el resto del tráfico va directo).
 * Si el dominio es de publicidad responde "no existe"; si no, pregunta a AdGuard DNS Familiar,
 * que además bloquea contenido para adultos y apuestas.
 */
class BlockerVpnService : VpnService() {

    companion object {
        const val ACTION_STOP = "ar.maty.juegossinpublicidad.STOP"
        private const val FAKE_DNS = "10.111.222.2"
        private val UPSTREAM = listOf("94.140.14.15", "94.140.15.16") // AdGuard Familiar
        @Volatile var running = false
        /** Últimos dominios consultados (más nuevo primero), para ver qué usa cada juego. */
        val log = java.util.ArrayDeque<String>()
        fun addLog(line: String) = synchronized(log) {
            log.addFirst(line); while (log.size > 300) log.removeLast()
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var pool: ExecutorService? = null
    private var blocked: Set<String> = emptySet()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }
        if (tun == null) startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        blocked = assets.open("bloqueados.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .toHashSet()
        }
        val builder = Builder()
            .setSession("Juegos sin publicidad")
            .addAddress("10.111.222.1", 24)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
            .setBlocking(true)
        try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
        val fd = builder.establish() ?: return
        tun = fd
        pool = Executors.newFixedThreadPool(8)
        running = true
        reader = Thread({ loop(fd) }, "dns-reader").also { it.start() }
    }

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
        } catch (_: Exception) {
            // el túnel se cerró
        }
    }

    private fun handle(pkt: ByteArray, out: FileOutputStream) {
        try {
            val q = Packets.parseDnsQuery(pkt) ?: return
            val isBad = isBlocked(q.name)
            addLog((if (isBad) "⛔ " else "✓ ") + q.name)
            val answer = if (isBad) {
                Packets.blockedAnswer(q.dns)
            } else {
                forward(q.dns) ?: return
            }
            val reply = Packets.buildUdpReply(pkt, q, answer)
            synchronized(out) { out.write(reply) }
        } catch (_: Exception) {
        }
    }

    private fun isBlocked(name: String): Boolean {
        var n = name.lowercase().trimEnd('.')
        while (true) {
            if (n in blocked) return true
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
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun stopVpn() {
        running = false
        reader?.interrupt()
        reader = null
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        pool?.shutdownNow()
        pool = null
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
