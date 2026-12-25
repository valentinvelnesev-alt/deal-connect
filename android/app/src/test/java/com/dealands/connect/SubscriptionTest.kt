package com.dealands.connect

import com.dealands.connect.model.Problem
import com.dealands.connect.model.Server
import com.dealands.connect.model.Source
import com.dealands.connect.model.Plural
import com.dealands.connect.model.Subscription
import com.dealands.connect.model.SubscriptionLoader
import com.dealands.connect.model.SubscriptionReader
import com.dealands.connect.ui.Format
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SubscriptionTest {
    private val germany = "vless://11111111-2222-3333-4444-555555555555@de.example.com:443?type=tcp&security=reality&pbk=abc&sni=ya.ru#%F0%9F%87%A9%F0%9F%87%AA%20%D0%93%D0%B5%D1%80%D0%BC%D0%B0%D0%BD%D0%B8%D1%8F"
    private val trojan = "trojan://p%40ss@w@nl.example.com:8443?security=tls#🇳🇱 | Нидерланды + YouTube"

    @Test fun `plain list of links`() {
        val servers = SubscriptionReader.servers("$germany\r\n\r\n$trojan\n# комментарий\nhttps://example.com\n")
        assertEquals(listOf("Германия", "Нидерланды + YouTube"), servers.map { it.title })
        assertEquals(listOf("DE", "NL"), servers.map { it.country })
        assertEquals("🇩🇪", servers[0].flag)
        assertEquals("de.example.com" to 443, servers[0].host to servers[0].port)
        assertEquals("nl.example.com" to 8443, servers[1].host to servers[1].port)
        assertEquals(Source.Link(germany), servers[0].source)
    }

    @Test fun `base64 list, padded, unpadded, url-safe and wrapped`() {
        val text = "$germany\n$trojan"
        val expected = SubscriptionReader.servers(text)
        val plain = Base64.getEncoder().encodeToString(text.toByteArray())
        val variants = listOf(plain, plain.trimEnd('='), Base64.getUrlEncoder().encodeToString(text.toByteArray()), plain.chunked(76).joinToString("\r\n"))
        for (variant in variants) assertEquals(expected, SubscriptionReader.servers(variant))
    }

    @Test fun `other protocols and odd addresses`() {
        val legacy = Base64.getEncoder().encodeToString("aes-256-gcm:pw@ss.example.com:8388".toByteArray())
        val servers = SubscriptionReader.servers(
            """
            ss://$legacy#Старый
            ss://YWVzOnB3@ss2.example.com:8389#Новый
            hysteria2://pass@hy.example.com?sni=a.com#Без порта
            hy2://pass@hy.example.com:20000-30000/?sni=a.com#Диапазон
            vless://id@[2001:db8::1]:443?type=ws#v6
            vless://id@noname.example.com:443
            vless://broken
            """.trimIndent())
        assertEquals(listOf("ss.example.com", "ss2.example.com", "hy.example.com", "hy.example.com", "2001:db8::1", "noname.example.com"), servers.map { it.host })
        assertEquals(listOf(8388, 8389, 443, 20000, 443, 443), servers.map { it.port })
        assertEquals("noname.example.com", servers.last().title)
    }

    @Test fun `vmess in both notations`() {
        val old = Base64.getEncoder().encodeToString("""{"ps":"🇫🇮 Финляндия","add":"fi.example.com","port":"443","id":"x"}""".toByteArray())
        val servers = SubscriptionReader.servers("vmess://$old\nvmess://11111111-2222-3333-4444-555555555555@se.example.com:80?type=ws#Швеция")
        assertEquals(listOf("fi.example.com" to 443, "se.example.com" to 80), servers.map { it.host to it.port })
        assertEquals("FI", servers[0].country)
    }

    @Test fun `json configs with old and new server notation`() {
        val body = """[
          {"remarks":"🇩🇪 Германия","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"de.example.com","port":443,"users":[{"id":"x"}]}]}},{"protocol":"freedom"}]},
          {"remarks":"Обход","routing":{"balancers":[{"tag":"b"}]},"outbounds":[
             {"tag":"a","protocol":"vless","settings":{"address":"a.example.com","port":443,"id":"x"}},
             {"tag":"b","protocol":"trojan","settings":{"servers":[{"address":"b.example.com","port":444}]}}]},
          {"remarks":"Пустой","outbounds":[{"protocol":"freedom"}]}]"""
        val servers = SubscriptionReader.servers(body)
        assertEquals(listOf("Германия", "Обход"), servers.map { it.title })
        assertEquals(listOf("de.example.com", "a.example.com"), servers.map { it.host })
        assertEquals(listOf(null, "Автовыбор из 2"), servers.map { it.detail })
        assertTrue(servers.all { it.source is Source.Config })
        assertEquals(1, SubscriptionReader.servers(JSONObject().put("outbounds", org.json.JSONArray("""[{"protocol":"vless","settings":{"address":"h","port":1000}}]""")).toString()).size)
    }

    @Test fun `panel notices are not servers`() {
        val body = "vless://id@0.0.0.0:1?type=tcp#Лимит устройств\nvless://id@127.0.0.1:443#Напишите в поддержку"
        val result = SubscriptionReader.read(body, emptyMap())
        assertTrue(result.servers.isEmpty())
        assertEquals("Лимит устройств\nНапишите в поддержку", result.notice)
    }

    @Test fun `headers`() {
        val now = 1_800_000_000_000
        val result = SubscriptionReader.read(germany, mapOf(
            "subscription-userinfo" to "upload=1000; download=2500.7; total=10000; expire=1800086400",
            "support-url" to "https://t.me/help", "profile-update-interval" to "6"), now)
        assertEquals(3500L, result.used)
        assertEquals(10_000L, result.limit)
        assertEquals(1, result.daysLeft(now))
        assertEquals("https://t.me/help", result.support)
        assertFalse(result.isStale(now + 5 * 3_600_000))
        assertTrue(result.isStale(now + 7 * 3_600_000))
        assertTrue(result.isExpired(now + 86_400_000))
        val bare = SubscriptionReader.read(germany, mapOf("support-url" to "tg://x", "subscription-userinfo" to "expire=0"), now)
        assertNull(bare.expires)
        assertNull(bare.support)
        assertEquals(12, bare.refreshHours)
    }

    @Test fun `cache keeps everything`() {
        val source = SubscriptionReader.read("$germany\n$trojan", mapOf("subscription-userinfo" to "download=5; expire=1800086400"))
        assertEquals(source, Subscription.fromJson(JSONObject(source.toJson().toString())))
    }

    @Test fun `garbage gives nothing and does not crash`() {
        for (body in listOf("", "   ", "<html>502</html>", "{", "[1,2]", "{\"outbounds\":5}", "vmess://%%%", "\u0000\u0001")) {
            assertTrue(body, SubscriptionReader.servers(body).isEmpty())
        }
    }

    @Test fun `only our links are accepted`() {
        val ours = "https://sub.vpndeal.icu/AbC123"
        for (text in listOf(ours, "  $ours\n", "Ваша подписка: $ours спасибо", "dealconnect://add/$ours", "dealconnect://add/https%3A%2F%2Fsub.vpndeal.icu%2FAbC123")) {
            assertEquals(ours, SubscriptionLoader.link(text))
        }
        val foreign = listOf("https://example.com/x", "https://sub.vpndeal.icu.evil.com/x", "https://evil.com/https://sub.vpndeal.icu/x",
            "https://user@sub.vpndeal.icu/x", "https://sub.vpndeal.icu:8443/x", "http://sub.vpndeal.icu/x", "vless://id@host:1", "привет", "", "https://sub.vpndeal.icu/", "https://sub.vpndeal.icu")
        for (text in foreign) assertThrows(text, Problem::class.java) { SubscriptionLoader.link(text) }
    }

    @Test fun `flags and titles`() {
        fun server(name: String) = Server(name, host = "h", port = 443, source = Source.Link(""))
        assertEquals("США" to "US", server("🇺🇸 | США").let { it.title to it.country })
        assertEquals("⚡️ Быстрый" to null, server("⚡️ Быстрый").let { it.title to it.country })
        assertEquals("h", server("🇺🇸").title)
        assertEquals("h", server("").title)
    }

    @Test fun `numbers for people`() {
        assertEquals(listOf("день", "дня", "дней", "дней", "день", "дней"), listOf(1, 2, 5, 11, 21, 112).map(Plural::days))
        assertEquals("36,7 ГБ", Format.size(36_700_000_000))
        assertEquals("100 ГБ", Format.size(100_000_000_000))
        assertEquals("0 КБ", Format.size(3))
        assertEquals("1 ГБ", Format.size(999_990_000))
        assertEquals("47 Мбит/с", Format.speed(5_900_000))
        assertEquals("2,5 Мбит/с", Format.speed(310_000))
        assertEquals("25:01:05", Format.clock(90_065))
    }

    /** Подписи среди серверов видны, но подключиться к ним нельзя. */
    @Test fun labels() {
        fun server(name: String, choices: Int = 0) = com.dealands.connect.model.Server(name, choices, "a.example.com", 443, com.dealands.connect.model.Source.Link(""))
        for (name in listOf("Вкл. при белых списках 👇🏼", "Вкл. при белых списках 👇", "Вкл. при белых списках", "Ниже резерв ⬇️", "ВКЛ при глушилках 👇🏿 ")) assertTrue(name, server(name).isLabel)
        for (name in listOf("🇷🇺 LTE-ДОСТУП", "🇩🇪 Германия", "Обход глушилок", "🇷🇺 Россия | Youtube TG inst", "Включить быстрее")) assertFalse(name, server(name).isLabel)
        assertEquals("Россия → Германия", server("🇷🇺 Россия -> Германия").title)
        assertEquals("4 сервера", server("🇪🇺 Автовыбор", 4).detail)
        assertEquals("Автовыбор из 2", server("🇺🇸 США", 2).detail)
    }

    /** Кеш версии 1.1 хранил готовый текст вместо числа. */
    @Test fun oldCache() {
        val json = JSONObject("""{"name":"🇺🇸 США","detail":"Автовыбор из 5","host":"a.com","port":443,"source":{"link":""}}""")
        val server = com.dealands.connect.model.Server.fromJson(json)
        assertEquals(5, server.choices)
        assertEquals(server, com.dealands.connect.model.Server.fromJson(server.toJson()))
    }
}
