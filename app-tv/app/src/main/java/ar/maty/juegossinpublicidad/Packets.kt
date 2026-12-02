package ar.maty.juegossinpublicidad

/** Lectura y armado mínimo de paquetes IPv4/UDP con DNS. */
object Packets {

    class Query(val ipHeaderLen: Int, val srcPort: Int, val dns: ByteArray, val name: String)

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    fun parseDnsQuery(p: ByteArray): Query? {
        if (p.size < 28 || (p[0].toInt() shr 4) != 4) return null      // solo IPv4
        val ihl = (p[0].toInt() and 0x0F) * 4
        if (p[9].toInt() != 17 || p.size < ihl + 8) return null         // solo UDP
        val srcPort = u16(p, ihl)
        if (u16(p, ihl + 2) != 53) return null
        val udpLen = u16(p, ihl + 4)
        val end = minOf(p.size, ihl + udpLen)
        if (end - (ihl + 8) < 12) return null
        val dns = p.copyOfRange(ihl + 8, end)
        val name = readName(dns) ?: return null
        return Query(ihl, srcPort, dns, name)
    }

    private fun readName(dns: ByteArray): String? {
        val sb = StringBuilder()
        var i = 12
        while (i < dns.size) {
            val len = dns[i].toInt() and 0xFF
            if (len == 0) return sb.toString()
            if (len > 63 || i + 1 + len > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, i + 1, len, Charsets.US_ASCII))
            i += 1 + len
        }
        return null
    }

    /** Respuesta "ese dominio no existe" (NXDOMAIN) con la misma pregunta. */
    fun blockedAnswer(q: ByteArray): ByteArray {
        var i = 12
        while (i < q.size && q[i].toInt() != 0) i += 1 + (q[i].toInt() and 0xFF)
        val qEnd = minOf(q.size, i + 1 + 4)
        val r = q.copyOf(qEnd)
        r[2] = (0x80 or (q[2].toInt() and 0x01)).toByte()  // QR=1, copia RD
        r[3] = 0x83.toByte()                                // RA=1, NXDOMAIN
        r[4] = 0; r[5] = 1                                  // 1 pregunta
        for (k in 6 until 12) r[k] = 0                      // sin respuestas
        return r
    }

    /** Arma el paquete IPv4/UDP de vuelta hacia la app que preguntó. */
    fun buildUdpReply(orig: ByteArray, q: Query, dns: ByteArray): ByteArray {
        val total = 20 + 8 + dns.size
        val r = ByteArray(total)
        r[0] = 0x45; r[1] = 0
        r[2] = (total shr 8).toByte(); r[3] = total.toByte()
        r[6] = 0x40                                         // no fragmentar
        r[8] = 64; r[9] = 17
        System.arraycopy(orig, 16, r, 12, 4)                // origen = DNS falso
        System.arraycopy(orig, 12, r, 16, 4)                // destino = la app
        var sum = 0
        for (k in 0 until 20 step 2) sum += u16(r, k)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv() and 0xFFFF
        r[10] = (cs shr 8).toByte(); r[11] = cs.toByte()
        r[20] = 0; r[21] = 53
        r[22] = (q.srcPort shr 8).toByte(); r[23] = q.srcPort.toByte()
        val ul = 8 + dns.size
        r[24] = (ul shr 8).toByte(); r[25] = ul.toByte()
        // checksum UDP en 0 (permitido en IPv4)
        System.arraycopy(dns, 0, r, 28, dns.size)
        return r
    }
}
