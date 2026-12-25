using System.Text.Json.Nodes;
using Xunit;

namespace DealConnect.Tests;

public class ConfigTests
{
    private static readonly GeoData Geo = new(["geosite:category-ru", "geosite:youtube", "geosite:private", "geoip:private", "geoip:ru"]);
    public static readonly Gate Gate = new(21001, 21002, 21003, "deal", "secret");
    private const string Link = "vless://11111111-2222-3333-4444-555555555555@de.example.com:443?type=tcp&security=reality&pbk=abc&sid=01&sni=ya.ru&fp=firefox&flow=xtls-rprx-vision#x";

    private const string Ready = """
        {"remarks":"x","stats":{},"api":{"tag":"api"},"policy":{},"env":{"A":"B"},"log":{"error":"C:\\Windows\\x"},
         "inbounds":[{"tag":"socks-in","port":10808,"protocol":"socks"}],
         "dns":{"servers":["1.1.1.1","localhost",{"address":"9.9.9.9","domains":["geosite:unknown"]},{"address":"8.8.4.4","domains":["geosite:youtube"],"expectIPs":["geoip:zz"]}],"hosts":{"geosite:nope":"1.1.1.1","a.com":"1.2.3.4"}},
         "routing":{"balancers":[{"tag":"best","selector":["p"]}],"rules":[
           {"inboundTag":["socks-in"],"domain":["geosite:youtube","geosite:unknown"],"outboundTag":"p1"},
           {"domain":["geosite:unknown"],"outboundTag":"p1"},{"ip":"geoip:ru, geoip:zz","outboundTag":"direct"},{"network":"tcp,udp","balancerTag":"best"}]},
         "outbounds":[
           {"tag":"p1","protocol":"vless","settings":{"vnext":[{"address":"a.example.com","port":443,"users":[{"id":"u","flow":"xtls-rprx-vision","encryption":"none"}]}]},"streamSettings":{"security":"tls","tlsSettings":{"allowInsecure":true,"masterKeyLog":"C:\\x"}}},
           {"tag":"p2","protocol":"trojan","settings":{"servers":[{"address":"1.2.3.4","port":444,"password":"pw"}]}},
           {"tag":"direct","protocol":"freedom"},{"tag":"block","protocol":"blackhole"}]}
        """;

    private static JsonObject Build(Source source, Method? method = Method.SingBox, bool ipv6 = true) => new XrayConfig(Geo).Build(source, method, Gate, ipv6);
    private static List<JsonObject> Rules(JsonObject config) => ((JsonObject)config["routing"]!).Objects("rules").ToList();

    [Fact] public void LinkBecomesConfig()
    {
        var config = Build(new(Link, null));
        var proxy = config.Objects("outbounds").First();
        var settings = (JsonObject)proxy["settings"]!;
        Assert.Equal(("de.example.com", "443", "xtls-rprx-vision", "none"), (settings.Text("address"), settings.Text("port"), settings.Text("flow"), settings.Text("encryption")));
        Assert.False(settings.ContainsKey("vnext"));
        var reality = (JsonObject)proxy["streamSettings"]!["realitySettings"]!;
        Assert.Equal(("abc", "01", "ya.ru", "firefox"), (reality.Text("publicKey"), reality.Text("shortId"), reality.Text("serverName"), reality.Text("fingerprint")));
        Assert.Equal(["deal-check", "tun", "deal-dns-in"], config.Objects("inbounds").Select(i => i.Text("tag")));
        var tags = config.Objects("outbounds").Select(o => o.Text("tag")).ToHashSet();
        Assert.All(Rules(config), r => Assert.Contains(r.Text("outboundTag"), tags));
        Assert.Equal("proxy", Rules(config)[^1].Text("outboundTag"));
    }

    [Fact] public void CheckDoesNotTouchTheNetwork() =>
        Assert.Equal(["deal-check"], Build(new(Link, null), null).Objects("inbounds").Select(i => i.Text("tag")));

    [Fact] public void EveryLocalEntranceIsLocked()
    {
        foreach (var entry in Build(new(Link, null)).Objects("inbounds"))
        {
            Assert.Equal("127.0.0.1", entry.Text("listen"));
            if (entry.Text("protocol") == "socks") Assert.Equal("secret", ((JsonObject)entry["settings"]!).Objects("users").Single().Text("pass"));
        }
    }

    [Fact] public void XrayAdapterTakesAllTrafficAndDns()
    {
        var tun = Build(new(Link, null), Method.Xray).Objects("inbounds").Single(i => i.Text("protocol") == "tun");
        Assert.Equal(["0.0.0.0/0", "::/0"], tun["settings"]!["autoSystemRoutingTable"]!.AsArray().Select(v => v!.ToString()));
        Assert.Equal(["0.0.0.0/0"], Build(new(Link, null), Method.Xray, ipv6: false).Objects("inbounds").Last()["settings"]!["autoSystemRoutingTable"]!.AsArray().Select(v => v!.ToString()));
        Assert.Equal("deal-dns", Rules(Build(new(Link, null), Method.Xray)).Single(r => r.Text("port") == "53").Text("outboundTag"));
    }

    [Fact] public void SubscriptionKeepsItsRulesAndLosesItsEntrance()
    {
        var config = Build(new(null, Ready));
        foreach (var key in new[] { "remarks", "stats", "api", "policy", "env" }) Assert.False(config.ContainsKey(key), key);
        Assert.Contains("socks-in", config.Objects("inbounds").Select(i => i.Text("tag")));
        var own = Rules(config).TakeLast(3).ToList();
        Assert.Equal("""["geosite:youtube"]""", own[0]["domain"]!.ToJsonString());
        Assert.Equal("""["geoip:ru"]""", own[1]["ip"]!.ToJsonString());
        Assert.Equal("best", own[2].Text("balancerTag"));
        Assert.Equal("best", Rules(config)[0].Text("balancerTag"));
        var dns = (JsonObject)config["dns"]!;
        Assert.Equal(["1.1.1.1", "https://77.88.8.8/dns-query", "8.8.4.4"], dns["servers"]!.AsArray().Select(s => s is JsonObject o ? o.Text("address") : s!.ToString()));
        Assert.Equal(["a.com"], ((JsonObject)dns["hosts"]!).Select(h => h.Key));
    }

    [Fact] public void OldNotationIsFlattenedAndFilesAreForbidden()
    {
        var config = Build(new(null, Ready));
        var all = config.Objects("outbounds").ToList();
        var first = (JsonObject)all[0]["settings"]!;
        Assert.Equal(("a.example.com", "xtls-rprx-vision", "u"), (first.Text("address"), first.Text("flow"), first.Text("id")));
        Assert.Equal("pw", ((JsonObject)all[1]["settings"]!).Text("password"));
        var text = config.ToJsonString();
        foreach (var word in new[] { "vnext", "\"servers\":[{\"address\":\"1.2.3.4\"", "allowInsecure", "masterKeyLog", "C:\\\\" }) Assert.DoesNotContain(word, text);
    }

    [Fact] public void ServerAddressesArePinnedAndGoAroundTheAdapter()
    {
        var config = Build(new(null, Ready));
        Assert.Equal(["a.example.com"], XrayConfig.Hosts(config));
        Assert.Equal(["1.2.3.4"], XrayConfig.Ips(config));
        XrayConfig.Pin(config, new Dictionary<string, List<string>> { ["a.example.com"] = ["5.6.7.8"], ["b"] = [] });
        Assert.Equal("""["5.6.7.8"]""", config["dns"]!["hosts"]!["full:a.example.com"]!.ToJsonString());
        Assert.Equal("UseIP", config.Objects("outbounds").First()["streamSettings"]!["sockopt"]!["domainStrategy"]!.ToString());
        var box = SingBoxConfig.Build(Gate, ["5.6.7.8", "2001:db8::1"], true, "deal-xray.exe");
        var skip = box.Objects("inbounds").Single()["route_exclude_address"]!.AsArray().Select(v => v!.ToString()).ToList();
        Assert.Contains("5.6.7.8/32", skip);
        Assert.Contains("2001:db8::1/128", skip);
        Assert.DoesNotContain(SingBoxConfig.Build(Gate, ["2001:db8::1"], false, "x").Objects("inbounds").Single()["route_exclude_address"]!.AsArray(), v => v!.ToString().Contains(':'));
    }
}
