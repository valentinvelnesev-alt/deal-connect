package com.dealands.connect.model

import org.json.JSONArray
import org.json.JSONObject
import java.net.IDN
import java.net.URLDecoder

/**
 * Профиль маршрутизации: какие адреса идут мимо VPN, какие через него, какие закрыты.
 * Адреса хранятся так, как их видит человек: `vk.com`, `10.0.0.0/8`, `geosite:category-ru`.
 */
data class RoutingProfile(
    val id: String,
    val name: String,
    /** Куда идёт всё, чего нет в списках: напрямую или через VPN. */
    val restDirect: Boolean = false,
    val direct: List<String> = emptyList(),
    val proxy: List<String> = emptyList(),
    val block: List<String> = emptyList(),
) {
    val isBuiltIn get() = id == RUSSIA || id == ADS

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("restDirect", restDirect)
        .put("direct", JSONArray(direct)).put("proxy", JSONArray(proxy)).put("block", JSONArray(block))

    /** Ссылка для обмена. Поля называются так же, как в других клиентах, поэтому профиль можно перенести и туда. */
    fun toLink(): String {
        val (directIp, directSites) = direct.partition(Address::isIp)
        val (proxyIp, proxySites) = proxy.partition(Address::isIp)
        val (blockIp, blockSites) = block.partition(Address::isIp)
        val json = JSONObject().put("Name", name).put("GlobalProxy", (!restDirect).toString())
            .put("DirectSites", JSONArray(directSites.map(Address::core))).put("DirectIp", JSONArray(directIp))
            .put("ProxySites", JSONArray(proxySites.map(Address::core))).put("ProxyIp", JSONArray(proxyIp))
            .put("BlockSites", JSONArray(blockSites.map(Address::core))).put("BlockIp", JSONArray(blockIp))
        return LINK + Base64Url.encode(json.toString())
    }

    companion object {
        const val RUSSIA = "russia"
        const val ADS = "ads"
        const val LINK = "dealconnect://routing/add/"

        val builtIn = listOf(
            RoutingProfile(RUSSIA, "", direct = listOf("domain:ru", "domain:su", "domain:xn--p1ai", "geosite:category-ru")),
            RoutingProfile(ADS, "", block = listOf("geosite:category-ads-all")),
        )

        fun fresh(name: String = "") = RoutingProfile(java.util.UUID.randomUUID().toString(), name)

        fun fromJson(json: JSONObject): RoutingProfile? {
            val id = json.optString("id").ifEmpty { return null }
            return RoutingProfile(
                id, json.optString("name"), json.optBoolean("restDirect"),
                json.optJSONArray("direct")?.strings().orEmpty(), json.optJSONArray("proxy")?.strings().orEmpty(), json.optJSONArray("block")?.strings().orEmpty(),
            )
        }

        fun isLink(text: String): Boolean = Regex("^[a-z0-9]+://routing/", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())

        /** Понимает нашу ссылку, такую же ссылку другого клиента и просто JSON профиля. */
        fun import(text: String): RoutingProfile? {
            val clean = text.trim()
            if (clean.length > 400_000) return null
            val body = if (clean.startsWith("{")) clean else {
                if (!isLink(clean)) return null
                val code = clean.substringBefore('?').substringBefore('#').substringAfterLast('/').ifEmpty { clean.substringAfter("add/", "") }
                SubscriptionReader.base64(runCatching { URLDecoder.decode(code.replace("+", "%2B"), "UTF-8") }.getOrDefault(code)) ?: return null
            }
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            fun list(vararg keys: String) = keys.flatMap { json.optJSONArray(it)?.strings().orEmpty() }.mapNotNull(Address::clean).distinct()
            val profile = fresh(json.optString("Name").ifEmpty { json.optString("name") }.take(60)).copy(
                restDirect = json.optString("GlobalProxy", "true").equals("false", ignoreCase = true),
                direct = list("DirectSites", "DirectIp"), proxy = list("ProxySites", "ProxyIp"), block = list("BlockSites", "BlockIp"),
            )
            return profile.takeIf { json.has("GlobalProxy") || (it.direct + it.proxy + it.block).isNotEmpty() }
        }
    }
}

/** Один адрес в списке профиля. */
object Address {
    private val siteKinds = listOf("domain:", "full:", "keyword:", "regexp:", "geosite:")
    private val domain = Regex("[a-z0-9_-]+(\\.[a-z0-9_-]+)*")

    fun isIp(value: String): Boolean = value.startsWith("geoip:") || (siteKinds.none(value::startsWith) && (isV4(value) || ':' in value))

    /** Запись для ядра. Просто `vk.com` для него — любое совпадение в середине адреса, поэтому уточняем. */
    fun core(value: String): String = if (isIp(value) || siteKinds.any(value::startsWith)) value else "domain:$value"

    /** Приводит введённое к одному виду или возвращает `null`, если это не адрес. */
    fun clean(raw: String): String? {
        var text = raw.trim().trimEnd(',', ';')
        if (text.isEmpty() || text.length > 500) return null
        val kind = (siteKinds + "geoip:").firstOrNull { text.startsWith(it, ignoreCase = true) }
        if (kind != null) {
            val value = text.substring(kind.length).trim()
            return when (kind) {
                "regexp:" -> "regexp:$value".takeIf { value.isNotEmpty() && runCatching { Regex(value) }.isSuccess }
                "keyword:" -> "keyword:${value.lowercase()}".takeIf { value.isNotEmpty() && value.none(Char::isWhitespace) }
                "geosite:", "geoip:" -> (kind + value.lowercase()).takeIf { Regex("!?[a-z0-9_@!.-]+").matches(value.lowercase()) }
                else -> site(value)?.let { kind + it }
            }
        }
        if (isV4(text) || isV6(text)) return text.lowercase()
        text = text.substringAfter("://").substringBefore('/').substringBefore('?')
        if (text.count { it == ':' } == 1) text = text.substringBefore(':')
        if (text.startsWith("*.")) text = text.drop(2)
        // `.ru` означает всю зону.
        if (text.startsWith(".")) return site(text.drop(1))?.let { "domain:$it" }
        // Зон из одних цифр не бывает: `300.1.1.1` или `10.0.0.0/40` — это IP с ошибкой.
        return site(text)?.takeIf { '.' in it && !it.substringAfterLast('.').all(Char::isDigit) }
    }

    private fun site(value: String): String? =
        runCatching { IDN.toASCII(value.lowercase()) }.getOrNull()?.takeIf { it.length <= 253 && domain.matches(it) }

    private fun isV4(value: String): Boolean {
        val parts = value.substringBefore('/').split(".")
        val prefix = value.substringAfter('/', "32").toIntOrNull()
        return parts.size == 4 && parts.all { it.length in 1..3 && it.all(Char::isDigit) && it.toInt() <= 255 } && prefix in 0..32
    }

    private fun isV6(value: String): Boolean {
        val body = value.substringBefore('/')
        if (body.count { it == ':' } < 2 || !Regex("[0-9a-fA-F:.]+").matches(body) || value.substringAfter('/', "128").toIntOrNull() !in 0..128) return false
        // Двоеточия в тексте значат, что это готовый адрес: искать его в DNS система не станет.
        return runCatching { java.net.InetAddress.getByName(body) }.isSuccess
    }
}

/** Свой base64: системный появился только в Android 8, а в тестах нет андроидного. */
object Base64Url {
    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(text: String): String = buildString {
        var bits = 0
        var count = 0
        for (byte in text.toByteArray()) {
            bits = (bits shl 8) or (byte.toInt() and 0xFF)
            count += 8
            while (count >= 6) { count -= 6; append(LETTERS[(bits shr count) and 63]) }
            bits = bits and ((1 shl count) - 1)
        }
        if (count > 0) append(LETTERS[(bits shl (6 - count)) and 63])
    }
}
