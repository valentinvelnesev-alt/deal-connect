package com.dealands.connect.model

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import kotlin.math.ceil

data class Subscription(
    val servers: List<Server>,
    /** Сообщение панели вместо серверов: лимит устройств, конец срока и т. п. */
    val notice: String?,
    /** Конец срока, миллисекунды с 1970 года. */
    val expires: Long?,
    val used: Long,
    val limit: Long,
    val support: String?,
    val updated: Long,
    val refreshHours: Int,
) {
    /** Серверы, к которым можно подключиться: без строк-подписей. */
    val real: List<Server> = servers.filterNot(Server::isLabel)

    fun isExpired(now: Long = System.currentTimeMillis()): Boolean = expires != null && expires <= now

    /** Полные и неполные сутки до конца, как в личном кабинете. */
    fun daysLeft(now: Long = System.currentTimeMillis()): Int? =
        expires?.let { ceil((it - now) / DAY).toInt().coerceAtLeast(0) }

    fun isStale(now: Long = System.currentTimeMillis()): Boolean = updated + refreshHours * 3_600_000L < now

    fun toJson(): JSONObject = JSONObject()
        .put("servers", JSONArray(servers.map(Server::toJson)))
        .putOpt("notice", notice).putOpt("expires", expires)
        .put("used", used).put("limit", limit).putOpt("support", support)
        .put("updated", updated).put("refreshHours", refreshHours)

    companion object {
        const val DAY = 86_400_000.0

        fun fromJson(json: JSONObject) = Subscription(
            servers = json.getJSONArray("servers").objects().map(Server::fromJson),
            notice = json.optString("notice").ifEmpty { null },
            expires = if (json.has("expires")) json.getLong("expires") else null,
            used = json.getLong("used"),
            limit = json.getLong("limit"),
            support = json.optString("support").ifEmpty { null },
            updated = json.getLong("updated"),
            refreshHours = json.getInt("refreshHours"),
        )
    }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

/** Читает ответ панели: список ссылок, его же в base64 или готовые конфиги Xray в JSON. */
object SubscriptionReader {
    private val kinds = setOf(
        "vless", "vmess", "trojan", "ss", "shadowsocks", "hysteria2", "hy2", "hysteria", "wireguard",
    )

    /** Ключи [headers] — в нижнем регистре. */
    fun read(body: String, headers: Map<String, String>, now: Long = System.currentTimeMillis()): Subscription {
        val all = servers(body)
        val real = all.filterNot(Server::isNotice)
        val info = userInfo(headers["subscription-userinfo"])
        val expire = info["expire"] ?: 0
        return Subscription(
            servers = real,
            notice = if (real.isEmpty()) all.joinToString("\n") { it.title }.ifBlank { null } else null,
            expires = if (expire > 0) expire * 1000 else null,
            used = (info["upload"] ?: 0) + (info["download"] ?: 0),
            limit = info["total"] ?: 0,
            support = headers["support-url"]?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) },
            updated = now,
            refreshHours = (headers["profile-update-interval"]?.trim()?.toIntOrNull() ?: 12).coerceAtLeast(1),
        )
    }

    fun servers(body: String): List<Server> {
        var text = body.trim().removePrefix("\uFEFF")
        if ("://" !in text && !isJson(text)) base64(text)?.let { text = it.trim() }
        val found = if (isJson(text)) fromJson(text) else text.lines().mapNotNull(::fromLink)
        return found.distinctBy(Server::id)
    }

    fun isServer(outbound: JSONObject): Boolean = outbound.optString("protocol") in kinds

    private fun isJson(text: String) = text.startsWith("[") || text.startsWith("{")

    private fun fromLink(raw: String): Server? {
        val line = raw.trim()
        val scheme = line.substringBefore("://", "").lowercase()
        if (scheme !in kinds) return null
        val rest = line.substringAfter("://")

        if (scheme == "vmess") {
            base64(rest)?.let { plain ->
                val item = runCatching { JSONObject(plain) }.getOrNull() ?: return null
                val host = item.optString("add").ifEmpty { return null }
                val port = item.optString("port").toIntOrNull() ?: return null
                return Server(item.optString("ps").ifEmpty { host }, host = host, port = port, source = Source.Link(line))
            }
        }

        val name = decode(rest.substringAfter("#", ""))
        // Логин и пароль могут содержать любые символы, поэтому адрес берём после последней @.
        var place = rest.substringBefore("#").takeWhile { it != '?' && it != '/' }
        if ('@' !in place && scheme == "ss") place = base64(place) ?: return null
        place = place.substringAfterLast("@")
        val port = place.substringAfterLast(":", "").takeWhile(Char::isDigit).toIntOrNull()
            ?: if (scheme == "hysteria2" || scheme == "hy2") 443 else return null
        val bare = if (place.endsWith("]") || ':' !in place) place else place.substringBeforeLast(":")
        val host = bare.trim('[', ']')
        if (port !in 0..65_535) return null
        return Server(name.ifEmpty { host }, host = host, port = port, source = Source.Link(line))
    }

    private fun fromJson(text: String): List<Server> {
        val items = runCatching {
            if (text.startsWith("[")) JSONArray(text).objects() else listOf(JSONObject(text))
        }.getOrDefault(emptyList())
        return items.mapIndexedNotNull { index, item ->
            val servers = item.optJSONArray("outbounds")?.objects().orEmpty().filter(::isServer)
            val main = servers.firstOrNull() ?: return@mapIndexedNotNull null
            val settings = main.optJSONObject("settings") ?: JSONObject()
            val nested = settings.optJSONArray("vnext") ?: settings.optJSONArray("servers")
            val place = nested?.optJSONObject(0) ?: settings
            val balanced = (item.optJSONObject("routing")?.optJSONArray("balancers")?.length() ?: 0) > 0
            Server(
                name = item.optString("remarks").ifEmpty { "${tr("Сервер", "Server")} ${index + 1}" },
                choices = if (balanced && servers.size > 1) servers.size else 0,
                host = place.optString("address"),
                port = place.optInt("port"),
                source = Source.Config(item.toString()),
            )
        }
    }

    private fun userInfo(header: String?): Map<String, Long> = header.orEmpty().split(";").mapNotNull { part ->
        val pair = part.split("=").map(String::trim)
        // Панель может прислать дробное число, поэтому лишнее отбрасываем.
        val value = pair.getOrNull(1)?.substringBefore(".")?.toLongOrNull() ?: return@mapNotNull null
        pair[0].lowercase() to value
    }.toMap()

    private fun decode(text: String): String =
        runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)

    /** Свой разбор base64: системный есть только с Android 8, а в тестах нет андроидного. */
    fun base64(value: String): String? {
        val out = java.io.ByteArrayOutputStream(value.length * 3 / 4)
        var bits = 0
        var count = 0
        for (char in value) {
            if (char.isWhitespace() || char == '=') continue
            val code = when (char) {
                in 'A'..'Z' -> char - 'A'
                in 'a'..'z' -> char - 'a' + 26
                in '0'..'9' -> char - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            bits = (bits shl 6) or code
            count += 6
            if (count >= 8) {
                count -= 8
                out.write((bits shr count) and 0xFF)
            }
        }
        if (out.size() == 0) return null
        val text = out.toByteArray().toString(Charsets.UTF_8)
        return text.takeUnless { '\uFFFD' in it }
    }
}
