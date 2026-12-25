package com.dealands.connect.vpn

import com.dealands.connect.model.Address
import com.dealands.connect.model.LogLevel
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.Source
import com.dealands.connect.model.SubscriptionReader
import com.dealands.connect.model.objects
import org.json.JSONArray
import org.json.JSONObject

/** Списки адресов, которые лежат в приложении: папка с базами и всё, что в них есть. */
class GeoData(val folder: String, private val known: Set<String>) {
    /** Ядро не запустится с правилом, которого нет в базе, поэтому такие правила отбрасываем заранее. */
    fun has(rule: String): Boolean {
        val clean = rule.lowercase().replace(":!", ":").substringBefore("@")
        return clean in known
    }
}

/** Куда и как подробно ядру писать журналы. */
class CoreLog(val level: LogLevel, val tunnel: String, val access: String?)

/** Собирает конфиг Xray для туннеля Android из выбранного сервера и профиля маршрутизации. */
class XrayConfig(private val profile: RoutingProfile?, private val geo: GeoData, private val log: CoreLog? = null) {

    /** [outbound] — ссылка сервера, уже разобранная ядром. */
    fun fromOutbound(outbound: JSONObject): JSONObject {
        val proxy = copy(outbound).put("tag", "proxy")
        val config = json(
            "dns" to json("servers" to list("https://1.1.1.1/dns-query", "8.8.8.8"), "queryStrategy" to "UseIPv4"),
            "outbounds" to list(proxy),
            "routing" to json(
                "domainStrategy" to "AsIs",
                "rules" to list(json("network" to "tcp,udp", "outboundTag" to "proxy")),
            ),
        )
        return finish(config, "tun")
    }

    /** Готовый конфиг из подписки: серверы, балансировка, DNS и правила остаются, вход заменяется туннелем. */
    fun fromSubscription(source: String): JSONObject {
        val config = JSONObject(source)
        // Правила подписки могут ссылаться на свой входящий тег, поэтому туннель берёт его себе.
        val tag = config.optJSONArray("inbounds")?.objects()?.firstNotNullOfOrNull { it.optString("tag").ifEmpty { null } } ?: "tun"
        for (key in listOf("api", "metrics", "stats", "policy", "remarks", "meta", "fakedns", "reverse", "geodata")) config.remove(key)

        val routing = config.optJSONObject("routing") ?: JSONObject()
        routing.put("rules", JSONArray(routing.optJSONArray("rules")?.objects().orEmpty().mapNotNull(::withKnownGeo)))
        config.put("routing", routing)
        config.put("outbounds", JSONArray(config.getJSONArray("outbounds").objects().map { withDomainStrategy(flattened(it)) }))

        val dns = config.optJSONObject("dns") ?: json("queryStrategy" to "UseIPv4")
        val servers = dns.optJSONArray("servers")?.values().orEmpty().mapNotNull { if (it is JSONObject) withKnownGeo(it) else it }
        dns.put("servers", JSONArray(servers.ifEmpty { listOf("https://1.1.1.1/dns-query", "8.8.8.8") }))
        dns.optJSONObject("hosts")?.let { hosts ->
            for (key in hosts.keys().asSequence().toList()) if (isGeo(key) && !geo.has(key)) hosts.remove(key)
        }
        config.put("dns", dns)
        return finish(config, tag)
    }

    private fun finish(config: JSONObject, inboundTag: String): JSONObject {
        val outbounds = config.getJSONArray("outbounds")
        outbounds.put(json("tag" to DIRECT, "protocol" to "freedom", "streamSettings" to json("sockopt" to json("domainStrategy" to "UseIPv4"))))
        outbounds.put(json("tag" to DNS_OUT, "protocol" to "dns"))
        outbounds.put(json("tag" to BLOCK, "protocol" to "blackhole"))

        val rules = mutableListOf<Any>(
            json("inboundTag" to list(inboundTag), "port" to "53", "outboundTag" to DNS_OUT),
            // Android пробует шифрованный DNS на том же адресе: сразу отвечаем отказом, иначе он ждёт.
            json("ip" to list(TUN_DNS), "outboundTag" to BLOCK),
            json("ip" to JSONArray(Routes.privateV4 + Routes.privateV6), "outboundTag" to DIRECT),
        )
        val dns = config.getJSONObject("dns")
        if (!dns.has("tag")) dns.put("tag", "deal-resolver")
        val routing = config.getJSONObject("routing")
        if (profile != null) rules.addAll(profileRules(profile, config, dns))
        routing.put("rules", JSONArray(rules + routing.optJSONArray("rules")?.values().orEmpty()))

        config.put("inbounds", list(json(
            "tag" to inboundTag,
            "protocol" to "tun",
            "settings" to json("name" to "deal", "mtu" to MTU),
            "sniffing" to json("enabled" to true, "destOverride" to list("http", "tls", "quic")),
        )))
        val level = log?.level ?: LogLevel.None
        config.put("log", json("loglevel" to level.core, "access" to "none").apply {
            if (log == null || level == LogLevel.None) return@apply
            put("error", log.tunnel)
            log.access?.let { put("access", it) }
        })
        config.put("env", json("xray.location.asset" to geo.folder, CONNTRACK to "true"))
        return config
    }

    /** Правила профиля в порядке силы: закрытое, через VPN, напрямую, затем всё остальное. */
    private fun profileRules(profile: RoutingProfile, config: JSONObject, dns: JSONObject): List<JSONObject> {
        val (key, server) = target(config)
        val result = mutableListOf<JSONObject>()
        fun add(addresses: List<String>, field: String, tag: String) {
            val (ips, sites) = addresses.map(Address::core).filter { !isGeo(it) || geo.has(it) }.partition(Address::isIp)
            if (sites.isNotEmpty()) result += json("domain" to JSONArray(sites), field to tag)
            if (ips.isNotEmpty()) result += json("ip" to JSONArray(ips), field to tag)
        }
        add(profile.block, "outboundTag", BLOCK)
        add(profile.proxy, key, server)
        val near = profile.direct.map(Address::core).filter { !Address.isIp(it) && (!isGeo(it) || geo.has(it)) }
        if (near.isNotEmpty()) {
            // Адреса прямых сайтов узнаём у ближнего DNS: через VPN они указали бы на зарубежные серверы.
            result += json("ip" to list(NEAR_DNS), "port" to "53", "outboundTag" to DIRECT)
            dns.put("servers", JSONArray(listOf(json("address" to NEAR_DNS, "domains" to JSONArray(near), "skipFallback" to true)) + dns.getJSONArray("servers").values()))
        }
        add(profile.direct, "outboundTag", DIRECT)
        if (profile.restDirect) {
            // Сам DNS остаётся за VPN: зарубежные DNS напрямую часто закрыты.
            result += json("inboundTag" to list(dns.getString("tag")), key to server)
            result += json("network" to "tcp,udp", "outboundTag" to DIRECT)
        } else if (!profile.isBuiltIn) {
            result += json("network" to "tcp,udp", key to server)
        }
        return result
    }

    /** Чем в этом конфиге ходят через VPN: балансировщиком, если он есть, иначе первым сервером. */
    private fun target(config: JSONObject): Pair<String, String> {
        val balancer = config.getJSONObject("routing").optJSONArray("balancers")?.objects()?.firstOrNull()?.optString("tag").orEmpty()
        if (balancer.isNotEmpty()) return "balancerTag" to balancer
        val main = servers(config).first()
        if (main.optString("tag").isEmpty()) main.put("tag", "proxy")
        return "outboundTag" to main.getString("tag")
    }

    /** Правило без адресов, которых нет в базах. Если условий не осталось, убираем всё правило: иначе оно поймало бы весь трафик. */
    private fun withKnownGeo(rule: JSONObject): JSONObject? {
        for (key in GEO_KEYS) {
            val items = when (val value = rule.opt(key)) {
                is JSONArray -> value.values()
                is String -> value.split(",").map(String::trim)
                else -> continue
            }
            val clean = items.filter { it !is String || !isGeo(it) || geo.has(it) }
            if (clean.isEmpty() && items.isNotEmpty()) {
                if (key.startsWith("expect") || key.startsWith("unexpect")) rule.remove(key) else return null
            } else {
                rule.put(key, JSONArray(clean))
            }
        }
        return rule
    }

    companion object {
        const val MTU = 1500
        const val TUN_DNS = "198.18.0.2"
        const val CONNTRACK = "libxray.conntrack"
        private const val DIRECT = "deal-direct"
        private const val DNS_OUT = "deal-dns"
        private const val BLOCK = "deal-block"
        private const val NEAR_DNS = "77.88.8.8"
        private val GEO_KEYS = listOf(
            "domain", "domains", "ip", "source", "sourceIP", "localIP", "expectIPs", "expectedIPs", "unexpectedIPs",
        )

        private fun isGeo(value: String) =
            listOf("geosite:", "geoip:", "ext:", "ext-domain:", "ext-ip:").any { value.startsWith(it, ignoreCase = true) }

        /** Прямые соединения ищут адреса через DNS самого ядра: системный DNS меняется вместе с сетью. */
        private fun withDomainStrategy(outbound: JSONObject): JSONObject {
            if (outbound.optString("protocol") != "freedom") return outbound
            if (outbound.optJSONObject("settings")?.has("domainStrategy") == true) return outbound
            val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
            val socket = stream.optJSONObject("sockopt") ?: JSONObject()
            if (!socket.has("domainStrategy")) socket.put("domainStrategy", "UseIPv4")
            outbound.put("streamSettings", stream.put("sockopt", socket))
            return outbound
        }

        /** Все исходящие сервера без остального конфига: этого хватает, чтобы проверить его скорость ответа. */
        fun outbounds(source: Source): List<JSONObject> = when (source) {
            is Source.Link -> listOf(XrayCore.outbound(source.text))
            is Source.Config -> JSONObject(source.text).getJSONArray("outbounds").objects().map { withDomainStrategy(flattened(it)) }
        }

        /** Новое ядро не принимает старую запись сервера (`vnext`, `servers`): поля переезжают прямо в `settings`. */
        fun flattened(outbound: JSONObject): JSONObject {
            val settings = outbound.optJSONObject("settings") ?: return outbound
            for (key in listOf("vnext", "servers")) {
                val server = settings.optJSONArray(key)?.optJSONObject(0) ?: continue
                val user = server.optJSONArray("users")?.optJSONObject(0)
                settings.remove(key)
                for (name in server.keys()) if (name != "users") settings.put(name, server.get(name))
                user?.keys()?.forEach { settings.put(it, user.get(it)) }
            }
            return outbound
        }

        /** Исходящие, которые ведут на серверы, а не напрямую и не в никуда. */
        fun servers(config: JSONObject): List<JSONObject> =
            config.getJSONArray("outbounds").objects().filter(SubscriptionReader::isServer)

        /** Домены серверов, которые нужно узнать до включения туннеля. */
        fun serverHosts(config: JSONObject): List<String> =
            config.getJSONArray("outbounds").objects().flatMap(::addresses).filterNot(::isIp).distinct()

        /** Запоминает найденные адреса: ядру не придётся искать сервер через ещё не поднятый туннель. */
        fun pin(found: Map<String, List<String>>, config: JSONObject) {
            val known = found.filterValues { it.isNotEmpty() }
            if (known.isEmpty()) return
            val dns = config.getJSONObject("dns")
            val hosts = dns.optJSONObject("hosts") ?: JSONObject()
            for ((host, ips) in known) hosts.put("full:$host", JSONArray(ips))
            dns.put("hosts", hosts)
            for (outbound in config.getJSONArray("outbounds").objects()) {
                if (addresses(outbound).none(known::containsKey)) continue
                val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
                val socket = stream.optJSONObject("sockopt") ?: JSONObject()
                if (!socket.has("domainStrategy")) socket.put("domainStrategy", "UseIP")
                outbound.put("streamSettings", stream.put("sockopt", socket))
            }
        }

        fun setTunnel(fd: Int, config: JSONObject) {
            config.getJSONObject("env").put("xray.tun.fd", fd.toString())
        }

        private fun addresses(outbound: JSONObject): List<String> {
            if (outbound.optString("protocol") in setOf("dns", "freedom", "blackhole")) return emptyList()
            val settings = outbound.optJSONObject("settings") ?: return emptyList()
            val peers = settings.optJSONArray("peers")?.objects().orEmpty()
                .map { it.optString("endpoint").substringBeforeLast(":").trim('[', ']') }
            return (peers + settings.optString("address")).filter(String::isNotEmpty)
        }

        fun isIp(host: String): Boolean =
            ':' in host || host.split(".").let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } }

        private fun copy(source: JSONObject) = JSONObject(source.toString())
    }
}

fun json(vararg pairs: Pair<String, Any>) = JSONObject().apply { for ((key, value) in pairs) put(key, value) }
private fun list(vararg items: Any) = JSONArray(items.toList())
private fun JSONArray.values(): List<Any> = (0 until length()).map(::get)
