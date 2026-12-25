package com.dealands.connect

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dealands.connect.model.Certificates
import com.dealands.connect.model.Journal
import com.dealands.connect.model.LogLevel
import com.dealands.connect.model.Pinger
import com.dealands.connect.model.RoutingProfile
import com.dealands.connect.model.Vault
import com.dealands.connect.vpn.CoreLog
import com.dealands.connect.vpn.DealVpnService
import com.dealands.connect.vpn.ProxyPing
import com.dealands.connect.vpn.XrayConfig
import com.dealands.connect.vpn.XrayCore
import com.dealands.connect.vpn.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Конфиги проверяет само ядро: собирает их целиком, но соединений не открывает. */
@RunWith(AndroidJUnit4::class)
class CoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val id = "11111111-2222-3333-4444-555555555555"
    private val key = "Z84J2IelR9ch3k8VtlVhhs5ycBUlXA7wHBWcBrjqnAw"

    /** Без профиля, оба готовых и свои: со всеми видами адресов и обоими путями для остального. */
    private val profiles = listOf(null) + RoutingProfile.builtIn + listOf(false, true).map { rest ->
        RoutingProfile("own", "x", rest, listOf("vk.com", "domain:ru", "192.0.2.0/24", "geoip:ru", "geosite:missing"),
            listOf("full:example.com", "keyword:tube", "regexp:.*\\.example$", "2001:db8::/32"), listOf("geosite:category-ads-all", "203.0.113.7"))
    }

    private fun log() = CoreLog(LogLevel.Info, Journal.Tunnel.path(context).path, Journal.Access.path(context).path)

    private val links = mapOf(
        "reality" to "vless://$id@de.example.com:443?encryption=none&flow=xtls-rprx-vision&type=tcp&security=reality&pbk=$key&sid=ab12&sni=example.com&fp=chrome#x",
        "xhttp" to "vless://$id@de.example.com:443?encryption=none&type=xhttp&path=%2Fa&mode=auto&security=tls&sni=example.com&fp=chrome&alpn=h2#x",
        "ws" to "vless://$id@de.example.com:443?encryption=none&type=ws&host=example.com&path=%2Fa&security=tls&sni=example.com#x",
        "grpc" to "vless://$id@de.example.com:443?encryption=none&type=grpc&serviceName=a&mode=gun&security=reality&pbk=$key&sni=example.com&fp=chrome#x",
        "trojan" to "trojan://pass@nl.example.com:443?security=tls&sni=example.com&type=tcp#x",
        "shadowsocks" to "ss://YWVzLTI1Ni1nY206cGFzcw@fi.example.com:8388#x",
        "hysteria2" to "hysteria2://pass@se.example.com:443?sni=example.com#x",
    )

    private fun accept(name: String, config: JSONObject) {
        XrayConfig.pin(XrayConfig.serverHosts(config).associateWith { listOf("192.0.2.10") }, config)
        try {
            XrayCore.call("testXray", json("xrayJson" to config.toString()))
        } catch (error: XrayCore.Failure) {
            throw AssertionError("$name: ${error.message}\n${config.toString(1)}")
        }
    }

    /** Подготовка ядра перед включением: то, что сервис делает до открытия туннеля. */
    @Test fun preparesTwice() {
        val guard = object : libXray.DialerController { override fun protectFd(fd: Long) = true }
        repeat(2) { XrayCore.prepare(guard) }
        libXray.LibXray.setDNS(guard, "77.88.8.8:53")
        XrayCore.stop()
    }

    @Test fun everyKindOfLink() {
        val geo = DealVpnService.geoData(context)
        for ((name, link) in links) for (profile in profiles) {
            accept(name, XrayConfig(profile, geo, log()).fromOutbound(XrayCore.outbound(link)))
        }
    }

    @Test fun subscriptionConfig() {
        val geo = DealVpnService.geoData(context)
        val source = """{"remarks":"x","log":{"loglevel":"info"},"stats":{},"policy":{"levels":{"0":{"statsUserUplink":true}}},
          "inbounds":[{"tag":"socks","port":10808,"protocol":"socks","settings":{"udp":true}},{"tag":"http","port":10809,"protocol":"http"}],
          "dns":{"queryStrategy":"UseIPv4","hosts":{"geosite:category-ads-all":"127.0.0.1"},"servers":["https://1.1.1.1/dns-query",{"address":"77.88.8.8","domains":["geosite:category-ru","geosite:missing"],"skipFallback":true,"expectIPs":["geoip:ru"]}]},
          "routing":{"domainStrategy":"IPIfNonMatch","domainMatcher":"hybrid","balancers":[{"tag":"best","selector":["proxy"],"strategy":{"type":"leastPing"},"fallbackTag":"proxy"}],
            "rules":[{"type":"field","protocol":["bittorrent"],"outboundTag":"direct"},{"type":"field","ip":["geoip:private","geoip:ru"],"outboundTag":"direct"},
              {"type":"field","domain":["geosite:private","geosite:category-ru","geosite:nothing"],"outboundTag":"direct"},{"type":"field","domain":["ext:my.dat:x"],"outboundTag":"block"},{"type":"field","network":"tcp,udp","balancerTag":"best"}]},
          "observatory":{"subjectSelector":["proxy"],"probeUrl":"https://www.gstatic.com/generate_204","probeInterval":"60s"},
          "outbounds":[
            {"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"de.example.com","port":443,"users":[{"id":"$id","encryption":"none","flow":"xtls-rprx-vision"}]}]},
             "streamSettings":{"network":"tcp","security":"reality","realitySettings":{"serverName":"example.com","publicKey":"$key","shortId":"ab12","fingerprint":"chrome"}}},
            {"tag":"proxy-2","protocol":"trojan","settings":{"servers":[{"address":"nl.example.com","port":443,"password":"pw"}]},"streamSettings":{"network":"tcp","security":"tls","tlsSettings":{"serverName":"example.com"}}},
            {"tag":"direct","protocol":"freedom","settings":{}},{"tag":"block","protocol":"blackhole"}]}"""
        for (profile in profiles) accept("json", XrayConfig(profile, geo, log()).fromSubscription(source))
    }

    /** Замер через прокси целиком, но вместо VPN-сервера обычный выход в интернет: проверяется сам замер. */
    @Test fun proxyPing() {
        val times = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        val out = { listOf(json("protocol" to "freedom")) }
        for (head in listOf(false, true)) {
            times.clear()
            ProxyPing.measureOutbounds(listOf(out(), out()), "https://www.gstatic.com/generate_204", head, 8000) { index, time -> times[index] = time ?: -1 }
            assertEquals(2, times.size)
            assertTrue(times.toString(), times.values.all { it in 1..7999 })
        }
        ProxyPing.measureOutbounds(listOf(out()), "https://missing.invalid/", false, 2000) { index, time -> times[index] = time ?: -1 }
        assertEquals(-1, times[0])
    }

    /** Проверка «за сервер отвечает сама сеть» не должна задерживать замер; сам ответ зависит от сети. */
    @Test fun interceptedNetwork() {
        val start = android.os.SystemClock.elapsedRealtime()
        val fake = Pinger.isIntercepted()
        assertTrue(android.os.SystemClock.elapsedRealtime() - start < 1500)
        android.util.Log.i("DealTest", "intercepted=$fake")
    }

    @Test fun everyFlagOpens() {
        for (name in context.assets.list("flags")!!) {
            val code = name.substringBefore('.').uppercase()
            val flag = code.map { String(Character.toChars(it.code + 127_397)) }.joinToString("")
            assertNotNull(name, com.dealands.connect.ui.Flags.image(com.dealands.connect.model.Server("$flag X", 0, "a.com", 443, com.dealands.connect.model.Source.Link("")), 120))
        }
    }

    @Test fun icmpPing() {
        assertNotNull(Pinger.icmp("127.0.0.1", 2000))
    }

    /** Библиотека QR рассчитана на Android 7, поэтому на шестом проверяем её отдельно. */
    @Test fun qrCode() {
        val text = RoutingProfile.builtIn[0].copy(name = "Тест").toLink()
        val code = com.dealands.connect.ui.Qr.make(text)!!
        val side = code.width * 6 + 48
        val picture = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        for (y in 0 until code.height * 6) for (x in 0 until code.width * 6) if (code[x / 6, y / 6]) picture.setPixel(x + 24, y + 24, 0xFF101217.toInt())
        assertEquals(text, com.dealands.connect.ui.Qr.read(picture))
    }

    @Test fun version() {
        val version = XrayCore.call("xrayVersion")
        assertNotNull(version)
        assertTrue(version.toString(), version.toString().contains(BuildConfig.XRAY_VERSION))
    }

    /** Сервер подписок и кабинет открываются по защищённому соединению даже на Android 6. */
    @Test fun certificates() {
        val http = java.net.URL("https://sub.vpndeal.icu/").openConnection() as javax.net.ssl.HttpsURLConnection
        Certificates.factory?.let { http.sslSocketFactory = it }
        assertTrue(http.responseCode > 0)
    }

    @Test fun deviceIdIsStable() = assertEquals(Vault.deviceId, Vault.deviceId)
}
