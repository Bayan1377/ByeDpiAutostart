package ru.dsh.byediautostart

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/** Вопрос к DNS: молчит первый сервер — спрашиваем и второй, берём ответ того, кто успел. Без Android API. */
object DnsAsk {
    private const val NEXT_MS = 500L
    private const val WAIT_MS = 3_000L

    fun ask(
        socket: DatagramSocket,
        servers: List<InetAddress>,
        query: ByteArray,
        port: Int = 53,
        nextMs: Long = NEXT_MS,
        waitMs: Long = WAIT_MS,
    ): ByteArray? {
        val asked = mutableSetOf<InetAddress>()
        servers.forEachIndexed { i, server ->
            try {
                socket.send(DatagramPacket(query, query.size, server, port))
                asked += server
            } catch (e: Exception) {
                // До этого сервера сейчас не достучаться: сразу следующий, а ранее спрошенный ещё может ответить.
            }
            val last = i == servers.lastIndex
            if (asked.isNotEmpty() && (last || server in asked)) {
                receive(socket, asked, query, if (last) waitMs else nextMs)?.let { return it }
            }
        }
        return null
    }

    /** Чужие и запоздавшие пакеты пропускаем. */
    private fun receive(socket: DatagramSocket, from: Set<InetAddress>, query: ByteArray, waitMs: Long): ByteArray? {
        val until = System.nanoTime() + waitMs * 1_000_000
        while (true) {
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0) return null
            socket.soTimeout = left.toInt()
            val r = DatagramPacket(ByteArray(4_096), 4_096)
            try {
                socket.receive(r)
            } catch (e: SocketTimeoutException) {
                return null
            }
            if (r.address in from && r.length >= 12 && r.data[0] == query[0] && r.data[1] == query[1]) {
                return r.data.copyOf(r.length)
            }
        }
    }
}
