using System.Text;
using System.Text.Json.Nodes;
using Xunit;

namespace DealConnect.Tests;

public class FeatureTests
{
    private static readonly GeoData Geo = new(["geosite:category-ru", "geosite:category-ads-all", "geoip:ru", "geosite:private", "geoip:private"]);
    private static readonly Source One = new("vless://11111111-2222-3333-4444-555555555555@de.example.com:443?type=tcp#x", null);
    private static RoutingProfile Mine(bool rest = false, string[]? direct = null, string[]? proxy = null, string[]? block = null) => new("1", "x", rest, direct ?? [], proxy ?? [], block ?? []);
    private static JsonObject Build(RoutingProfile? profile, Source? source = null, Card? card = null) => new XrayConfig(Geo, profile, card).Build(source ?? One, Method.SingBox, ConfigTests.Gate, true);
    private static List<JsonObject> Rules(JsonObject config) => ((JsonObject)config["routing"]!).Objects("rules").ToList();
    private static string Domains(JsonObject rule) => rule["domain"]?.ToJsonString() ?? "";

    // MARK: адреса и ссылки профилей

    [Theory]
    [InlineData(" VK.com ", "vk.com"), InlineData("https://www.youtube.com/watch?v=1", "www.youtube.com"), InlineData("*.example.com", "example.com"), InlineData(".ru", "domain:ru")]
    [InlineData("domain:su", "domain:su"), InlineData("пример.рф", "xn--e1afmkfd.xn--p1ai"), InlineData("example.com:8443", "example.com"), InlineData("10.0.0.0/8", "10.0.0.0/8")]
    [InlineData("1.1.1.1", "1.1.1.1"), InlineData("2001:DB8::/32", "2001:db8::/32"), InlineData("GEOSITE:category-ru", "geosite:category-ru"), InlineData("regexp:.*\\.ru$", "regexp:.*\\.ru$")]
    [InlineData("", null), InlineData("ru", null), InlineData("10.0.0.0/40", null), InlineData("300.1.1.1/8", null), InlineData("regexp:[", null), InlineData("a b.com", null), InlineData("geosite:", null), InlineData("full:", null)]
    public void Addresses(string raw, string? clean) => Assert.Equal(clean, Address.Clean(raw));

    [Fact] public void ProfileTravelsByLink()
    {
        var profile = new RoutingProfile("1", "Работа и дом", true, ["vk.com", "10.0.0.0/8", "geoip:ru"], ["youtube.com"], ["geosite:category-ads-all"]);
        var copy = RoutingProfile.Import(profile.ToLink())!;
        Assert.Equal(("Работа и дом", true), (copy.Name, copy.RestDirect));
        Assert.Equal(["domain:vk.com", "10.0.0.0/8", "geoip:ru"], copy.Direct);
        Assert.Equal(["domain:youtube.com"], copy.Proxy);
        Assert.Equal(profile.Block, copy.Block);
        Assert.NotEqual(profile.Id, copy.Id);
    }

    [Fact] public void ForeignAndBrokenLinks()
    {
        var body = Convert.ToBase64String(Encoding.UTF8.GetBytes("""{"Name":"X","GlobalProxy":"true","DirectSites":["geosite:category-ru"],"BlockIp":[]}"""));
        Assert.Equal(["geosite:category-ru"], RoutingProfile.Import("happ://routing/onadd/" + body)!.Direct);
        foreach (var text in new[] { "", "https://sub.vpndeal.icu/abc", "dealconnect://routing/add/", "dealconnect://routing/add/%%%", "{}", "[1]" }) Assert.Null(RoutingProfile.Import(text));
    }

    // MARK: правила в настройках ядра

    [Fact] public void OwnProfileIsDecisive()
    {
        var rules = Rules(Build(Mine(true, proxy: ["youtube.com"], block: ["ads.example", "geosite:unknown"])));
        int block = rules.FindIndex(r => Domains(r).Contains("ads.example")), proxy = rules.FindIndex(r => Domains(r).Contains("youtube.com")), rest = rules.FindIndex(r => r.Text("network") == "tcp,udp");
        Assert.True(block >= 0 && block < proxy && proxy < rest);
        Assert.Equal((XrayConfig.Block, "proxy", XrayConfig.Direct), (rules[block].Text("outboundTag"), rules[proxy].Text("outboundTag"), rules[rest].Text("outboundTag")));
        Assert.DoesNotContain("unknown", string.Join("", rules.Select(r => r.ToJsonString())));
        Assert.Equal("proxy", Rules(Build(Mine()))[^1].Text("outboundTag"));
    }

    [Fact] public void EveryRuleHasItsExit()
    {
        foreach (var profile in new[] { null, RoutingProfile.BuiltIn[0], RoutingProfile.BuiltIn[1], Mine(true, ["vk.com"], ["a.com"], ["b.com"]) })
        {
            var config = Build(profile);
            var tags = config.Objects("outbounds").Select(o => o.Text("tag")).ToHashSet();
            Assert.All(Rules(config).Where(r => r.ContainsKey("outboundTag")), r => Assert.Contains(r.Text("outboundTag"), tags));
        }
    }

    [Fact] public void RussianSitesGoDirectWithNearEncryptedDns()
    {
        var config = Build(RoutingProfile.BuiltIn[0], card: new("Wi-Fi 2", 7, 7));
        var direct = Rules(config).First(r => Domains(r).Contains("category-ru"));
        Assert.Equal(XrayConfig.Direct, direct.Text("outboundTag"));
        var near = ((JsonObject)config["dns"]!).Objects("servers").First();
        Assert.Equal("https://77.88.8.8/dns-query", near.Text("address"));
        Assert.Contains("geosite:category-ru", near["domains"]!.ToJsonString());
        // Прямые сайты выходят через настоящую карту, иначе они вернулись бы в наш же адаптер.
        var exit = config.Objects("outbounds").First(o => o.Text("tag") == XrayConfig.Direct);
        Assert.Equal("Wi-Fi 2", exit["streamSettings"]!["sockopt"]!["interface"]!.ToString());
        // Без профиля все запросы имён идут через VPN.
        Assert.DoesNotContain("77.88.8.8", Build(null).ToJsonString());
    }

    [Fact] public void ProfileUsesBalancerOfSubscription()
    {
        const string source = """{"outbounds":[{"tag":"a","protocol":"vless","settings":{"address":"a.example","port":1}}],"routing":{"balancers":[{"tag":"best","selector":["a"]}],"rules":[]}}""";
        Assert.Contains("\"balancerTag\":\"best\"", Build(Mine(proxy: ["youtube.com"]), new(null, source))["routing"]!["rules"]!.ToJsonString());
    }

    // MARK: настройки

    [Fact] public void OptionsSurviveSaving()
    {
        var options = new Options { English = true, PingMethod = PingMethod.Head, PingTimeout = 9, Routing = true, ProfileId = "1", Profiles = [Mine(direct: ["vk.com"])], Method = 2, LogLevel = LogLevel.Debug };
        Assert.Equal(options.ToJson(), Options.FromJson(options.ToJson()).ToJson());
        Assert.Equal("1", options.Profile?.Id);
        Assert.Null((options with { Routing = false }).Profile);
        foreach (var broken in new[] { "", "{", "[]", """{"Theme":"Unknown"}""", """{"PingTimeout":"x"}""" }) Assert.Equal(new Options().ToJson(), Options.FromJson(broken).ToJson());
        Assert.Equal((15, 2), Options.FromJson("""{"PingTimeout":900,"Method":7}""") is var o ? (o.PingTimeout, o.Method) : default);
        // Внешний вид туннеля не касается, поэтому смена темы не рвёт подключение.
        Assert.Equal(options.TunnelPart, (options with { Theme = ThemeChoice.Dark, English = false }).TunnelPart);
        Assert.NotEqual(options.TunnelPart, (options with { Routing = false }).TunnelPart);
    }

    [Fact] public void TestAddress()
    {
        Assert.Equal("https://ya.ru", Options.CleanUrl(" ya.ru "));
        foreach (var text in new[] { "", "ftp://a.ru", "https://", "https://u:p@a.ru", "https://a b" }) Assert.Null(Options.CleanUrl(text));
    }

    // MARK: обновления, устройства, статистика

    [Fact] public void Updates()
    {
        static Update? Read(string url, int code = 10203) => Update.Read($$$"""{"code":{{{code}}},"version":"1.2.3","notes":{"ru":["а"],"en":["b"]},"url":"{{{url}}}","sha256":"{{{new string('A', 64)}}}"}""");
        Assert.Equal(new string('a', 64), Read("https://dealands.com/app/DealConnect.exe")!.Sha256);
        foreach (var url in new[] { "https://evil.example/a.exe", "https://dealands.com.evil.example/a.exe", "http://dealands.com/a.exe", "https://dealands.com/a.apk" }) Assert.Null(Read(url));
        Assert.Null(Read("https://dealands.com/a.exe", 0));
        Assert.Null(Update.Read("<!doctype html><html></html>"));
        Assert.Equal((10203, 1000, 10000), (Update.CodeOf("1.2.3"), Update.CodeOf("0.10.0"), Update.CodeOf("1.0.0")));
    }

    [Fact] public void Devices()
    {
        var list = DevicesApi.Read((JsonObject)JsonNode.Parse("""{"limit":3,"devices":[{"id":"a","name":"iPhone"},{"id":"b","name":"Pixel","current":true}]}""")!);
        Assert.Equal((3, "b,a", true), (list.Limit, string.Join(",", list.Devices.Select(d => d.Id)), list.Devices[0].IsThis));
        Assert.Equal("Ab_1", DevicesApi.Token("https://sub.vpndeal.icu/api/sub/Ab_1/?x=1"));
    }

    [Fact] public void StatisticsSurviveRestart()
    {
        var file = Path.Combine(Directory.CreateTempSubdirectory("deal-").FullName, "s.json");
        var first = new Statistics(file);
        first.Add(100, 10, 5); first.Add(1, 1, 1); first.Add(-5, 0, 0); first.Save();
        var days = new Statistics(file).Last(3);
        Assert.Equal((3, 101L, 11L, 6L, 0L), (days.Count, days[2].Down, days[2].Up, days[2].Seconds, days[1].Total));
        File.WriteAllText(file, "{broken");
        Assert.All(new Statistics(file).Last(3), d => Assert.Equal(0, d.Total));
        Directory.Delete(Path.GetDirectoryName(file)!, true);
    }

    [Fact] public void PingConfigSeparatesServers()
    {
        Server[] servers = [new("a", 0, "a.example", 443, One), new("b", 0, "b.example", 443, new("мусор", null)), new("c", 0, "c.example", 443, One)];
        var config = Pinger.Config(servers, [new(1, 2, 3, "u", "p"), new(4, 5, 6, "u", "p"), new(7, 8, 9, "u", "p")], new("Ethernet", 3, 3));
        Assert.Equal(["s0", "s2"], config.Objects("outbounds").Select(o => o.Text("tag")));
        Assert.All(config.Objects("outbounds"), o => Assert.Equal("Ethernet", o["streamSettings"]!["sockopt"]!["interface"]!.ToString()));
        Assert.All(config.Objects("inbounds"), i => Assert.Equal("127.0.0.1", i.Text("listen")));
    }

    [Fact] public void VersionsMatchDownloadedCores()
    {
        var folder = AppContext.BaseDirectory;
        while (!File.Exists(Path.Combine(folder, "NuGet.config"))) folder = Path.GetDirectoryName(folder)!;
        var script = File.ReadAllText(Path.Combine(folder, "scripts/fetch-core.sh"));
        Assert.Contains($"/v{Versions.Xray}/", script);
        Assert.Contains($"/v{Versions.SingBox}/", script);
    }
}
