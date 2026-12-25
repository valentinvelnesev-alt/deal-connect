package com.dealands.connect.model

import android.os.SystemClock
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.roundToInt

/** Быстрые замеры до самого сервера. Замеры через него — в [com.dealands.connect.vpn.ProxyPing]. */
object Pinger {
    /** Время открытия TCP-соединения в миллисекундах: примерно один оборот. */
    fun tcp(host: String, port: Int, timeout: Int): Int? = runCatching {
        val address = InetSocketAddress(InetAddress.getByName(host), port)
        Socket().use { socket ->
            val start = SystemClock.elapsedRealtimeNanos()
            socket.connect(address, timeout)
            ((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000).toInt().coerceAtLeast(1)
        }
    }.getOrNull()

    /**
     * Некоторые роутеры и сети принимают соединения сами, не дожидаясь сервера: тогда до любой страны «3 мс».
     * Проверяем на адресах, которых в интернете нет: если и они «ответили», такому времени верить нельзя.
     */
    fun isIntercepted(): Boolean = listOf("192.0.2.1", "198.51.100.1").any { tcp(it, 443, 500) != null }

    /** Обычный ping. Приложению сырые пакеты запрещены, поэтому зовём системную команду. */
    fun icmp(host: String, timeout: Int): Int? = runCatching {
        // В команду уходит только готовый адрес, а не текст из подписки.
        val address = InetAddress.getByName(host).hostAddress ?: return null
        val seconds = (timeout / 1000).coerceAtLeast(1).toString()
        val command = if (':' in address) "ping6" else "ping"
        val process = ProcessBuilder("/system/bin/$command", "-n", "-c", "1", "-W", seconds, "-w", seconds, address).redirectErrorStream(true).start()
        try {
            time(process.inputStream.bufferedReader().readText())
        } finally {
            process.destroy()
        }
    }.getOrNull()

    internal fun time(output: String): Int? =
        Regex("time[=<]([0-9.]+)").find(output)?.groupValues?.get(1)?.toDoubleOrNull()?.roundToInt()?.coerceAtLeast(1)
}
