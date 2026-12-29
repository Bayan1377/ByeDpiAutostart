package ru.dsh.byediautostart

/** Разбор и сборка пакетов для «VK Видео без рекламы». Без Android API — проверяется автотестами. */
object AdPackets {

    private val ADS = setOf(
        "ad.mail.ru", "sdk.mail.ru", "mradx.net", "mradx.ru", "target.my.com", "my.target.com", "adriver.ru",
    )

    /** Шифрованный DNS, через который VK Видео узнаёт адреса рекламы в обход фильтра. */
    private val DNS_BYPASS = setOf(
        "dns.google", "dns.google.com", "dot.dns.yandex.net", "cloudflare-dns.com",
    )

    /** Их адреса закрываем и напрямую: приложение могло узнать их раньше. */
    val AD_SERVERS = listOf(
        "ad.mail.ru", "sdk.mail.ru", "r.mradx.net", "m.mradx.net", "d.mradx.net", "r.mradx.ru",
        "my.target.com", "ad.adriver.ru",
    )

    fun isBlocked(name: String) = ADS.has(name) || isDnsBypass(name)
    fun isDnsBypass(name: String) = DNS_BYPASS.has(name)
    private fun Set<String>.has(name: String) = any { name == it || name.endsWith(".$it") }

    /** Куда идёт пакет IPv4. */
    fun target(p: ByteArray) = (16..19).joinToString(".") { (p[it].toInt() and 255).toString() }

    fun isIpv4(p: ByteArray) = p.size >= 28 && (p[0].toInt() shr 4 and 15) == 4
    fun headerSize(p: ByteArray) = (p[0].toInt() and 15) * 4
    fun isTcp(p: ByteArray) = p[9].toInt() == 6 && p.size >= headerSize(p) + 20

    /** Запрос DNS из пакета UDP или null. */
    fun dnsQuery(p: ByteArray): ByteArray? {
        val ip = headerSize(p)
        if (p[9].toInt() != 17 || p.size < ip + 8 + 12 || u16(p, ip + 2) != 53) return null
        return p.copyOfRange(ip + 8, p.size)
    }

    /** Имя из первого вопроса. */
    fun name(q: ByteArray): String? {
        val parts = mutableListOf<String>()
        var i = 12
        while (i < q.size) {
            val n = q[i].toInt() and 255
            if (n == 0) return if (i + 5 <= q.size) parts.joinToString(".").lowercase() else null
            if (n > 63 || i + n >= q.size) return null
            parts += String(q, i + 1, n, Charsets.US_ASCII)
            i += n + 1
        }
        return null
    }

    /** Ответ «такого адреса нет». Вопрос уже проверен в [name]. */
    fun missing(q: ByteArray): ByteArray {
        var end = 12
        while (q[end].toInt() != 0) end += (q[end].toInt() and 255) + 1
        val r = q.copyOf(end + 5)
        r[2] = 0x81.toByte()
        r[3] = 0x83.toByte()
        r[4] = 0
        r[5] = 1
        for (i in 6..11) r[i] = 0
        return r
    }

    /** Ответ DNS [dns] на пакет [q]. */
    fun udpReply(q: ByteArray, dns: ByteArray): ByteArray {
        val r = answer(q, 28 + dns.size, 17)
        put16(r, 24, 8 + dns.size) // контрольная сумма UDP в IPv4 необязательна
        dns.copyInto(r, 28)
        return r
    }

    /** Мгновенный отказ (RST): при молчании плеер ждал бы рекламу до тайм-аута. */
    fun refuse(q: ByteArray): ByteArray? {
        val ip = headerSize(q)
        val flags = q[ip + 13].toInt()
        if (flags and 0x04 != 0) return null // на отказ отказом не отвечают
        val r = answer(q, 40, 6)
        var ack = 0L
        for (i in 4..7) ack = ack shl 8 or (q[ip + i].toLong() and 255)
        ack += u16(q, 2) - ip - (q[ip + 12].toInt() shr 4 and 15) * 4 + (flags shr 1 and 1) + (flags and 1)
        for (i in 0..3) r[28 + i] = (ack shr (24 - 8 * i)).toByte()
        r[32] = 0x50
        r[33] = 0x14
        put16(r, 36, checksum(r, 12, 40, 6 + 20))
        return r
    }

    /** Заголовок обратного пакета: адреса и порты меняются местами. */
    private fun answer(q: ByteArray, size: Int, protocol: Int): ByteArray {
        val ip = headerSize(q)
        val r = ByteArray(size)
        r[0] = 0x45
        put16(r, 2, size)
        r[8] = 64
        r[9] = protocol.toByte()
        q.copyInto(r, 12, 16, 20)
        q.copyInto(r, 16, 12, 16)
        put16(r, 10, checksum(r, 0, 20, 0))
        put16(r, 20, u16(q, ip + 2))
        put16(r, 22, u16(q, ip))
        return r
    }

    fun checksum(b: ByteArray, from: Int, to: Int, start: Int): Int {
        var sum = start
        for (i in from until to step 2) sum += u16(b, i)
        while (sum > 0xffff) sum = (sum and 0xffff) + (sum shr 16)
        return sum.inv() and 0xffff
    }

    private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 255 shl 8) or (b[i + 1].toInt() and 255)

    private fun put16(b: ByteArray, i: Int, v: Int) {
        b[i] = (v shr 8).toByte()
        b[i + 1] = v.toByte()
    }
}
