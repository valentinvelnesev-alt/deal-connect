package com.dealands.connect.vpn

import android.os.SystemClock
import android.util.Base64
import com.dealands.connect.model.Certificates
import com.dealands.connect.model.Source
import com.dealands.connect.model.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Пинг через прокси: открывает страницу проверки через каждый сервер и засекает ответ.
 * Ядро ненадолго запускается в процессе приложения, без туннеля. Включённому VPN это не мешает: он живёт в своём процессе.
 */
object ProxyPing {
    private const val PER_SERVER = 5

    private class Line(val server: Int, val tag: String, val port: Int)

    /** Сообщает время каждого сервера по мере готовности: номер в списке и миллисекунды или `null`. Не для главного потока. */
    @Synchronized
    fun measure(sources: List<Source>, url: String, head: Boolean, timeout: Int, report: (Int, Int?) -> Unit) {
        val groups = sources.map { source -> runCatching { XrayConfig.outbounds(source) }.getOrDefault(emptyList()) }
        measureOutbounds(groups, url, head, timeout, report)
    }

    internal fun measureOutbounds(groups: List<List<JSONObject>>, url: String, head: Boolean, timeout: Int, report: (Int, Int?) -> Unit) {
        val outbounds = mutableListOf<JSONObject>()
        val lines = mutableListOf<Line>()
        val ports = freePorts(groups.sumOf { it.size.coerceAtMost(PER_SERVER) })
        groups.forEachIndexed { index, group ->
            // Метки разных серверов могут совпадать, поэтому у каждого своя приставка.
            group.forEachIndexed { place, item -> if (item.optString("tag").isEmpty()) item.put("tag", "out-$place") }
            for (item in group) {
                item.put("tag", "$index/${item.getString("tag")}")
                val socket = item.optJSONObject("streamSettings")?.optJSONObject("sockopt")
                socket?.optString("dialerProxy")?.takeIf(String::isNotEmpty)?.let { socket.put("dialerProxy", "$index/$it") }
                outbounds += item
            }
            val servers = group.filter { it.optString("protocol") !in setOf("freedom", "blackhole", "dns") }.ifEmpty { group.take(1) }
            for (item in servers.take(PER_SERVER)) lines += Line(index, item.getString("tag"), ports[lines.size])
        }
        val best = HashMap<Int, Int>()
        val waiting = lines.groupingBy(Line::server).eachCount().toMutableMap()
        for (index in groups.indices) if (index !in waiting) report(index, null)
        if (lines.isEmpty()) return

        // Порты видны другим приложениям телефона, поэтому вход закрыт случайным паролем.
        val password = ByteArray(18).also(SecureRandom()::nextBytes).let { Base64.encodeToString(it, Base64.NO_WRAP or Base64.URL_SAFE) }
        val config = json(
            "log" to json("loglevel" to "none", "access" to "none"),
            "dns" to json("servers" to JSONArray(listOf("8.8.8.8")), "queryStrategy" to "UseIPv4"),
            "inbounds" to JSONArray(lines.mapIndexed { index, line ->
                json("tag" to "in-$index", "listen" to "127.0.0.1", "port" to line.port, "protocol" to "http",
                    "settings" to json("accounts" to JSONArray(listOf(json("user" to "deal", "pass" to password)))))
            }),
            "outbounds" to JSONArray(outbounds),
            "routing" to json("domainStrategy" to "AsIs", "rules" to JSONArray(lines.mapIndexed { index, line ->
                json("inboundTag" to JSONArray(listOf("in-$index")), "outboundTag" to line.tag)
            })),
        )
        XrayConfig.pin(Resolver.find(XrayConfig.serverHosts(config)), config)

        val pool = Executors.newFixedThreadPool(6)
        try {
            XrayCore.stop()
            XrayCore.run(config)
            val key = Base64.encodeToString("deal:$password".toByteArray(), Base64.NO_WRAP)
            for (line in lines) pool.execute {
                val time = runCatching { request(line.port, key, URL(url), head, timeout) }.getOrNull()
                synchronized(best) {
                    if (time != null) best[line.server] = minOf(time, best[line.server] ?: time)
                    val left = waiting.getValue(line.server) - 1
                    waiting[line.server] = left
                    if (left == 0) report(line.server, best[line.server])
                }
            }
            pool.shutdown()
            pool.awaitTermination(timeout * (lines.size / 6 + 2L), TimeUnit.MILLISECONDS)
        } finally {
            pool.shutdownNow()
            XrayCore.stop()
        }
    }

    /** Первый запрос прокладывает соединение, время берём у второго: это чистый оборот до сайта через сервер и обратно. */
    private fun request(port: Int, key: String, url: URL, head: Boolean, timeout: Int): Int? {
        val end = SystemClock.elapsedRealtime() + timeout
        fun left() = (end - SystemClock.elapsedRealtime()).toInt().also { if (it <= 0) throw IOException("timeout") }
        val target = if (url.port > 0) url.port else url.defaultPort
        Socket().use { raw ->
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), left())
            raw.soTimeout = left()
            raw.getOutputStream().write("CONNECT ${url.host}:$target HTTP/1.1\r\nHost: ${url.host}:$target\r\nProxy-Authorization: Basic $key\r\n\r\n".toByteArray())
            if (answer(raw.getInputStream()).first !in 200..299) return null
            val socket = if (url.protocol != "https") raw else {
                val factory = Certificates.factory ?: SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(raw, url.host, target, true) as SSLSocket).also {
                    it.soTimeout = left()
                    it.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(url.host, it.session)) return null
                }
            }
            val path = url.file.ifEmpty { "/" }
            val text = "${if (head) "HEAD" else "GET"} $path HTTP/1.1\r\nHost: ${url.host}\r\nUser-Agent: DealConnect\r\nAccept: */*\r\nConnection: keep-alive\r\n\r\n".toByteArray()
            var time: Int? = null
            for (turn in 0..1) {
                val result = runCatching {
                    socket.soTimeout = left()
                    val start = SystemClock.elapsedRealtimeNanos()
                    socket.getOutputStream().run { write(text); flush() }
                    val (code, size) = answer(socket.getInputStream())
                    if (code !in 200..499) return time
                    time = ((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000).toInt().coerceAtLeast(1)
                    skip(socket.getInputStream(), if (head || code == 204 || code == 304) 0 else size ?: return time)
                }
                if (result.isFailure) return time
            }
            return time
        }
    }

    /** Код ответа и длина тела. Длины нет — второй запрос по этому соединению невозможен. */
    private fun answer(input: InputStream): Pair<Int, Long?> {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val byte = input.read()
            if (byte < 0 || head.length > 32_000) throw IOException("closed")
            head.append(byte.toChar())
        }
        val lines = head.lines()
        val size = lines.firstOrNull { it.startsWith("content-length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toLongOrNull()
        return (lines.first().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("bad answer")) to size?.takeIf { it < 200_000 }
    }

    private fun skip(input: InputStream, size: Long) {
        var left = size
        val part = ByteArray(8192)
        while (left > 0) {
            val read = input.read(part, 0, minOf(left, part.size.toLong()).toInt())
            if (read < 0) throw IOException("closed")
            left -= read
        }
    }

    private fun freePorts(count: Int): List<Int> {
        val open = List(count) { ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) }
        return open.map { it.localPort }.also { open.forEach(ServerSocket::close) }
    }
}
