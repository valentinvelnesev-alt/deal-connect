package com.dealands.connect.model

import android.os.Build
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Ошибка, текст которой показываем прямо на экране. */
class Problem(message: String) : Exception(message)

object SubscriptionLoader {
    /** Приложение работает только с подписками Deal. */
    val hosts = setOf("sub.vpndeal.icu")

    private val notOurs get() = tr("Подходит только подписка Deal VPN. Скопируйте её в личном кабинете.", "Only a Deal VPN subscription works here. Copy it from your account.")
    private val badLink get() = tr("Это не похоже на ссылку подписки.", "This doesn't look like a subscription link.")
    private const val MAX_SIZE = 12_000_000

    /** Находит нашу ссылку в любом тексте, в том числе внутри dealconnect://add/… */
    fun link(text: String): String {
        val clean = text.trim()
        // Внутри dealconnect://add/ ссылка может прийти закодированной.
        val decoded = if (clean.contains("https://", ignoreCase = true)) clean
        else runCatching { java.net.URLDecoder.decode(clean.replace("+", "%2B"), "UTF-8") }.getOrDefault(clean)
        val start = decoded.indexOf("https://", ignoreCase = true)
        if (start < 0) throw Problem(if ("://" in decoded) notOurs else badLink)
        val tail = decoded.substring(start).takeWhile { !it.isWhitespace() && it !in "<>\"'" }
        val uri = runCatching { java.net.URI(tail) }.getOrNull()
        val host = uri?.host?.lowercase() ?: throw Problem(badLink)
        if (host !in hosts || uri.userInfo != null || uri.port != -1) throw Problem(notOurs)
        if (uri.path.orEmpty().length < 2) throw Problem(badLink)
        return uri.toString()
    }

    /** Сетевой вызов: не запускать в главном потоке. */
    fun load(link: String, deviceId: String, agent: String): Subscription {
        val (code, headers, body) = try {
            fetch(link, deviceId, agent, hops = 3)
        } catch (_: IOException) {
            throw Problem(tr("Нет связи с сервером подписок. Проверьте интернет.", "Can't reach the subscription server. Check your internet."))
        }
        if (listOf("x-hwid-max-devices-reached", "x-hwid-limit").any { headers[it].equals("true", ignoreCase = true) }) {
            throw Problem(tr("Занят лимит устройств. Удалите лишнее в личном кабинете.", "Device limit reached. Remove one in your account."))
        }
        when (code) {
            200 -> Unit
            404 -> throw Problem(tr("Подписка не найдена. Скопируйте ссылку ещё раз.", "Subscription not found. Copy the link again."))
            else -> throw Problem(tr("Сервер подписок не ответил (код $code). Попробуйте позже.", "The subscription server returned code $code. Try again later."))
        }
        val result = SubscriptionReader.read(body, headers)
        // Закончившуюся подписку показываем: по ней видно дату и кнопку продления.
        if (result.real.isEmpty() && !result.isExpired()) throw Problem(result.notice ?: tr("В подписке пока нет серверов.", "No servers in this subscription yet."))
        return result
    }

    private fun fetch(link: String, deviceId: String, agent: String, hops: Int): Triple<Int, Map<String, String>, String> {
        val http = URL(link).openConnection() as HttpsURLConnection
        try {
            Certificates.factory?.let { http.sslSocketFactory = it }
            http.connectTimeout = 12_000
            http.readTimeout = 20_000
            http.useCaches = false
            // Номер устройства не должен уйти на чужой адрес, поэтому переходы проверяем сами.
            http.instanceFollowRedirects = false
            // Панель выбирает формат ответа по имени приложения и знает Happ, поэтому представляемся совместимо.
            http.setRequestProperty("User-Agent", plain(agent))
            // По этим полям панель считает устройства подписки.
            http.setRequestProperty("x-hwid", deviceId)
            http.setRequestProperty("x-device-os", "Android")
            http.setRequestProperty("x-ver-os", plain(Build.VERSION.RELEASE))
            http.setRequestProperty("x-device-model", plain(deviceName()))
            val code = http.responseCode
            if (code in 300..399 && hops > 0) {
                val next = http.getHeaderField("Location")?.let { URL(URL(link), it) }
                if (next != null && next.protocol == "https" && next.host.lowercase() in hosts) {
                    return fetch(next.toString(), deviceId, agent, hops - 1)
                }
            }
            val headers = http.headerFields.entries.filter { it.key != null }
                .associate { it.key.lowercase() to it.value.first() }
            val body = if (code == HttpURLConnection.HTTP_OK) http.inputStream.use(::readText) else ""
            return Triple(code, headers, body)
        } finally {
            http.disconnect()
        }
    }

    private fun readText(stream: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(16_384)
        while (true) {
            val size = stream.read(part)
            if (size < 0) return out.toByteArray().toString(Charsets.UTF_8)
            out.write(part, 0, size)
            if (out.size() > MAX_SIZE) throw IOException("too big")
        }
    }

    fun deviceName(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar(Char::uppercase)
        return if (Build.MODEL.startsWith(maker, ignoreCase = true)) Build.MODEL else "$maker ${Build.MODEL}"
    }

    /** В заголовках разрешены только простые символы. */
    private fun plain(text: String) = text.filter { it in ' '..'~' }.ifBlank { "Android" }
}
