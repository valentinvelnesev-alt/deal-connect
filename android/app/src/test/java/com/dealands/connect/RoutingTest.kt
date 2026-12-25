package com.dealands.connect

import com.dealands.connect.model.Address
import com.dealands.connect.model.AppsMode
import com.dealands.connect.model.DevicesApi
import com.dealands.connect.model.Options
import com.dealands.connect.model.Pinger
import com.dealands.connect.model.PingMethod
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.Update
import com.dealands.connect.vpn.GeoData
import com.dealands.connect.vpn.XrayConfig
import com.dealands.connect.vpn.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {
    private val geo = GeoData("/geo", setOf("geosite:category-ru", "geosite:category-ads-all", "geoip:ru"))

    @Test fun addresses() {
        val good = mapOf(
            " VK.com " to "vk.com", "https://www.youtube.com/watch?v=1" to "www.youtube.com", "*.example.com" to "example.com", ".ru" to "domain:ru",
            "domain:su" to "domain:su", "пример.рф" to "xn--e1afmkfd.xn--p1ai", "example.com:8443" to "example.com", "10.0.0.0/8" to "10.0.0.0/8", "1.1.1.1" to "1.1.1.1",
            "2001:DB8::/32" to "2001:db8::/32", "GEOSITE:category-ru" to "geosite:category-ru", "geoip:ru" to "geoip:ru", "regexp:.*\\.ru$" to "regexp:.*\\.ru$",
        )
        for ((raw, clean) in good) assertEquals(raw, clean, Address.clean(raw))
        for (raw in listOf("", "ru", "10.0.0.0/40", "300.1.1.1/8", "regexp:[", "a b.com", "geosite:", "full:")) assertNull(raw, Address.clean(raw))
        assertEquals("domain:vk.com", Address.core("vk.com"))
        assertEquals("10.0.0.0/8", Address.core("10.0.0.0/8"))
    }

    @Test fun profileTravelsByLink() {
        val profile = RoutingProfile("1", "Работа и дом", true, listOf("vk.com", "10.0.0.0/8", "geoip:ru"), listOf("youtube.com"), listOf("geosite:category-ads-all"))
        val copy = RoutingProfile.import(profile.toLink())!!
        assertEquals(profile.name, copy.name)
        assertTrue(copy.restDirect)
        assertEquals(setOf("domain:vk.com", "10.0.0.0/8", "geoip:ru"), copy.direct.toSet())
        assertEquals(listOf("domain:youtube.com"), copy.proxy)
        assertEquals(profile.block, copy.block)
        assertTrue(copy.id != profile.id)
    }

    @Test fun foreignAndBrokenLinks() {
        val body = java.util.Base64.getEncoder().encodeToString("""{"Name":"X","GlobalProxy":"true","DirectSites":["geosite:category-ru"],"BlockIp":[]}""".toByteArray())
        assertEquals(listOf("geosite:category-ru"), RoutingProfile.import("happ://routing/onadd/$body")!!.direct)
        for (text in listOf("", "https://sub.vpndeal.icu/abc", "dealconnect://routing/add/", "dealconnect://routing/add/%%%", "{}", "[1]")) assertNull(text, RoutingProfile.import(text))
    }

    private fun rules(profile: RoutingProfile): List<JSONObject> {
        val config = XrayConfig(profile, geo).fromOutbound(json("protocol" to "vless", "settings" to json("address" to "de.example.com", "port" to 443)))
        return config.getJSONObject("routing").getJSONArray("rules").let { all -> (0 until all.length()).map(all::getJSONObject) }
    }

    @Test fun ownProfileIsDecisive() {
        val near = rules(RoutingProfile("1", "x", true, proxy = listOf("youtube.com"), block = listOf("ads.example", "geosite:unknown")))
        val block = near.indexOfFirst { it.optJSONArray("domain")?.toString()?.contains("ads.example") == true }
        val proxy = near.indexOfFirst { it.optJSONArray("domain")?.toString()?.contains("youtube.com") == true }
        val rest = near.indexOfFirst { it.optString("network") == "tcp,udp" }
        assertTrue(block in 0 until proxy)
        assertTrue(proxy < rest)
        assertEquals("proxy", near[proxy].getString("outboundTag"))
        assertEquals("deal-direct", near[rest].getString("outboundTag"))
        assertFalse(near.toString().contains("unknown"))
        assertEquals("proxy", rules(RoutingProfile("1", "x")).first { it.optString("network") == "tcp,udp" }.getString("outboundTag"))
    }

    @Test fun profileUsesBalancerOfSubscription() {
        val source = """{"outbounds":[{"tag":"a","protocol":"vless","settings":{"address":"a.example","port":1}}],"routing":{"balancers":[{"tag":"best","selector":["a"]}],"rules":[]}}"""
        val config = XrayConfig(RoutingProfile("1", "x", proxy = listOf("youtube.com")), geo).fromSubscription(source)
        assertTrue(config.getJSONObject("routing").getJSONArray("rules").toString().contains("\"balancerTag\":\"best\""))
    }

    @Test fun optionsSurviveSaving() {
        val options = Options(english = true, pingMethod = PingMethod.Head, pingTimeout = 9, routing = true, profileId = "1", profiles = listOf(RoutingProfile("1", "x", direct = listOf("vk.com"))), appsMode = AppsMode.Except, apps = setOf("a.b"))
        assertEquals(options, Options.fromJson(JSONObject(options.toJson().toString())))
        assertEquals(Options(), Options.fromJson(JSONObject("""{"theme":"Unknown","pingMethod":7}""")))
        assertEquals("1", options.profile?.id)
        assertNull(options.copy(routing = false).profile)
    }

    @Test fun testAddress() {
        assertEquals("https://ya.ru", Options.cleanUrl(" ya.ru "))
        for (text in listOf("", "ftp://a.ru", "https://", "https://u:p@a.ru", "https://a b")) assertNull(text, Options.cleanUrl(text))
    }

    @Test fun pingOutput() {
        assertEquals(42, Pinger.time("64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=41.6 ms"))
        assertNull(Pinger.time("1 packets transmitted, 0 received"))
    }

    @Test fun devicesAndUpdates() {
        assertEquals("Ab_1", DevicesApi.token("https://sub.vpndeal.icu/api/sub/Ab_1/?x=1"))
        val list = DevicesApi.read(JSONObject("""{"limit":3,"devices":[{"id":"a","name":"iPhone"},{"id":"b","name":"Pixel","current":true}]}"""))
        assertEquals(listOf("b", "a"), list.devices.map { it.id })
        val sum = "a".repeat(64)
        fun update(url: String) = Update.read(JSONObject("""{"code":3,"version":"1.2","notes":{"ru":["x"]},"url":"$url","sha256":"$sum"}"""))
        assertNotNull(update("https://dealands.com/app/a.apk"))
        assertNull(update("https://evil.example/a.apk"))
        assertNull(update("https://dealands.com.evil.example/a.apk"))
    }
}
