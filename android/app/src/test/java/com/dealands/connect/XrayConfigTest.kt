package com.dealands.connect

import com.dealands.connect.model.objects
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.vpn.GeoData
import com.dealands.connect.vpn.Routes
import com.dealands.connect.vpn.XrayConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayConfigTest {
    private val geo = GeoData("/geo", setOf("geosite:category-ru", "geosite:youtube", "geosite:private", "geoip:private", "geoip:ru"))
    private val outbound = JSONObject("""{"protocol":"vless","settings":{"address":"de.example.com","port":443,"id":"x"},"streamSettings":{"security":"reality"}}""")

    private fun rules(config: JSONObject) = config.getJSONObject("routing").getJSONArray("rules").objects()
    private fun JSONObject.strings(key: String) = getJSONArray(key).let { list -> (0 until list.length()).map { list.get(it) } }

    @Test fun `link becomes a tunnel config`() {
        val config = XrayConfig(null, geo).fromOutbound(outbound)
        val entry = config.getJSONArray("inbounds").objects().single()
        assertEquals("tun", entry.getString("protocol"))
        assertEquals("53", rules(config).first().getString("port"))
        assertEquals("proxy", rules(config).last().getString("outboundTag"))
        assertEquals("/geo", config.getJSONObject("env").getString("xray.location.asset"))
        assertFalse(config.toString().contains("77.88.8.8"))
        assertFalse("исходник не меняется", outbound.has("tag"))
        val tags = config.getJSONArray("outbounds").objects().map { it.getString("tag") }.toSet()
        assertTrue(rules(config).all { it.getString("outboundTag") in tags })
    }

    @Test fun `russian sites go direct before everything else`() {
        val config = XrayConfig(RoutingProfile.builtIn[0], geo).fromOutbound(outbound)
        val direct = rules(config).first { it.has("domain") }
        assertEquals("deal-direct", direct.getString("outboundTag"))
        assertTrue("geosite:category-ru" in direct.strings("domain"))
        assertEquals("77.88.8.8", config.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).getString("address"))
    }

    private val source = """{
      "remarks":"x","stats":{},"api":{"tag":"api"},"policy":{},
      "inbounds":[{"tag":"socks-in","port":10808,"protocol":"socks"}],
      "dns":{"servers":["1.1.1.1",{"address":"9.9.9.9","domains":["geosite:unknown"]},{"address":"8.8.4.4","domains":["geosite:youtube"],"expectIPs":["geoip:zz"]}],"hosts":{"geosite:nope":"1.1.1.1","a.com":"1.2.3.4"}},
      "routing":{"balancers":[{"tag":"best","selector":["p"]}],"rules":[
        {"inboundTag":["socks-in"],"domain":["geosite:youtube","geosite:unknown"],"outboundTag":"p1"},
        {"domain":["geosite:unknown"],"outboundTag":"p1"},
        {"ip":"geoip:ru, geoip:zz","outboundTag":"direct"},
        {"network":"tcp,udp","balancerTag":"best"}]},
      "outbounds":[
        {"tag":"p1","protocol":"vless","settings":{"vnext":[{"address":"a.example.com","port":443,"users":[{"id":"u","flow":"xtls-rprx-vision","encryption":"none"}]}]}},
        {"tag":"p2","protocol":"trojan","settings":{"servers":[{"address":"1.2.3.4","port":444,"password":"pw"}]}},
        {"tag":"direct","protocol":"freedom"},{"tag":"block","protocol":"blackhole"}]}"""

    @Test fun `subscription config keeps its rules and loses its entrance`() {
        val config = XrayConfig(null, geo).fromSubscription(source)
        for (key in listOf("remarks", "stats", "api", "policy")) assertFalse(key, config.has(key))
        assertEquals("socks-in", config.getJSONArray("inbounds").objects().single().getString("tag"))

        val own = rules(config).takeLast(3)
        assertEquals(listOf("geosite:youtube"), own[0].strings("domain"))
        assertEquals(listOf("geoip:ru"), own[1].strings("ip"))
        assertEquals("best", own[2].getString("balancerTag"))

        val servers = config.getJSONObject("dns").getJSONArray("servers")
        assertEquals("сервер только для неизвестных сайтов убран целиком", 2, servers.length())
        assertFalse(servers.getJSONObject(1).has("expectIPs"))
        assertEquals(setOf("a.com"), config.getJSONObject("dns").getJSONObject("hosts").keys().asSequence().toSet())
    }

    @Test fun `old server notation is flattened`() {
        val config = XrayConfig(null, geo).fromSubscription(source)
        val (first, second, direct) = config.getJSONArray("outbounds").objects()
        val settings = first.getJSONObject("settings")
        assertEquals("a.example.com", settings.getString("address"))
        assertEquals("xtls-rprx-vision", settings.getString("flow"))
        assertFalse(settings.has("vnext") || settings.has("users"))
        assertEquals("pw", second.getJSONObject("settings").getString("password"))
        assertEquals("UseIPv4", direct.getJSONObject("streamSettings").getJSONObject("sockopt").getString("domainStrategy"))
    }

    @Test fun `server addresses are pinned`() {
        val config = XrayConfig(null, geo).fromSubscription(source)
        assertEquals(listOf("a.example.com"), XrayConfig.serverHosts(config))
        XrayConfig.pin(mapOf("a.example.com" to listOf("5.6.7.8"), "b" to emptyList()), config)
        assertEquals("5.6.7.8", config.getJSONObject("dns").getJSONObject("hosts").getJSONArray("full:a.example.com").getString(0))
        val (first, second) = config.getJSONArray("outbounds").objects()
        assertEquals("UseIP", first.getJSONObject("streamSettings").getJSONObject("sockopt").getString("domainStrategy"))
        assertFalse(second.has("streamSettings"))
        XrayConfig.setTunnel(42, config)
        assertEquals("42", config.getJSONObject("env").getString("xray.tun.fd"))
    }

    @Test fun `geo rules are recognised in every form`() {
        for (rule in listOf("geoip:RU", "geoip:!ru", "geosite:youtube@ads")) assertTrue(rule, geo.has(rule))
        for (rule in listOf("geoip:us", "ext:custom.dat:list")) assertFalse(rule, geo.has(rule))
        assertTrue(XrayConfig.isIp("1.2.3.4") && XrayConfig.isIp("2001:db8::1") && !XrayConfig.isIp("1.2.3.example.com"))
    }

    @Test fun `routes cover the internet and leave home alone`() {
        val routes = Routes.publicV4()
        fun number(ip: String) = ip.split(".").fold(0L) { sum, part -> sum * 256 + part.toLong() }
        fun covered(ip: String) = routes.count { (from, prefix) -> number(ip) shr (32 - prefix) == number(from) shr (32 - prefix) }
        for (ip in listOf("1.1.1.1", "8.8.8.8", "9.255.255.255", "11.0.0.0", "172.15.255.255", "172.32.0.0", "192.167.1.1", "192.169.0.1", "198.18.0.2", "223.255.255.255", "100.128.0.0")) assertEquals(ip, 1, covered(ip))
        for (ip in listOf("10.0.2.2", "192.168.1.1", "172.16.0.1", "172.31.255.255", "127.0.0.1", "169.254.1.1", "224.0.0.251", "255.255.255.255", "100.64.0.1")) assertEquals(ip, 0, covered(ip))
        assertTrue(routes.size < 60)
        assertEquals(listOf("0.0.0.0" to 0), Routes.publicV4(emptyList()))
    }
}
