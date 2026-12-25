using System.Text;
using System.Text.Json.Nodes;
using Xunit;

namespace DealConnect.Tests;

public class SubscriptionTests
{
    private const string Germany = "vless://11111111-2222-3333-4444-555555555555@de.example.com:443?type=tcp&security=reality&pbk=abc&sni=ya.ru#%F0%9F%87%A9%F0%9F%87%AA%20%D0%93%D0%B5%D1%80%D0%BC%D0%B0%D0%BD%D0%B8%D1%8F";
    private const string Trojan = "trojan://p%40ss@w@nl.example.com:8443?security=tls#🇳🇱 | Нидерланды + YouTube";
    private static string B64(string text) => Convert.ToBase64String(Encoding.UTF8.GetBytes(text));
    private static readonly Dictionary<string, string> None = [];

    [Fact] public void PlainList()
    {
        var servers = SubscriptionReader.Servers($"{Germany}\r\n\r\n{Trojan}\n# комментарий\nhttps://example.com\n");
        Assert.Equal(["Германия", "Нидерланды + YouTube"], servers.Select(s => s.Title));
        Assert.Equal(["DE", "NL"], servers.Select(s => s.Country!));
        Assert.Equal([("de.example.com", 443), ("nl.example.com", 8443)], servers.Select(s => (s.Host, s.Port)));
        Assert.Equal(Germany, servers[0].Source.Link);
    }

    [Fact] public void Base64InEveryForm()
    {
        var text = $"{Germany}\n{Trojan}";
        var plain = B64(text);
        var wrapped = string.Join("\r\n", plain.Chunk(76).Select(c => new string(c)));
        foreach (var body in new[] { plain, plain.TrimEnd('='), plain.Replace('+', '-').Replace('/', '_'), wrapped })
            Assert.Equal(SubscriptionReader.Servers(text), SubscriptionReader.Servers(body));
    }

    [Fact] public void OtherProtocolsAndOddAddresses()
    {
        var servers = SubscriptionReader.Servers($"""
            ss://{B64("aes-256-gcm:pw@ss.example.com:8388")}#Старый
            ss://YWVzOnB3@ss2.example.com:8389#Новый
            hysteria2://pass@hy.example.com?sni=a.com#Без порта
            hy2://pass@hy.example.com:20000-30000/?sni=a.com#Диапазон
            vless://id@[2001:db8::1]:443?type=ws#v6
            vless://id@noname.example.com:443
            vless://broken
            """);
        Assert.Equal(["ss.example.com", "ss2.example.com", "hy.example.com", "hy.example.com", "2001:db8::1", "noname.example.com"], servers.Select(s => s.Host));
        Assert.Equal([8388, 8389, 443, 20000, 443, 443], servers.Select(s => s.Port));
        Assert.Equal("noname.example.com", servers[^1].Title);
    }

    [Fact] public void VmessInBothNotations()
    {
        var old = B64("""{"ps":"🇫🇮 Финляндия","add":"fi.example.com","port":"443","id":"x"}""");
        var servers = SubscriptionReader.Servers($"vmess://{old}\nvmess://11111111-2222-3333-4444-555555555555@se.example.com:80?type=ws#Швеция");
        Assert.Equal([("fi.example.com", 443), ("se.example.com", 80)], servers.Select(s => (s.Host, s.Port)));
        Assert.Equal("FI", servers[0].Country);
    }

    [Fact] public void JsonConfigsWithOldAndNewNotation()
    {
        var servers = SubscriptionReader.Servers("""
            [{"remarks":"🇩🇪 Германия","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"de.example.com","port":443,"users":[{"id":"x"}]}]}},{"protocol":"freedom"}]},
             {"remarks":"Обход","routing":{"balancers":[{"tag":"b"}]},"outbounds":[
               {"tag":"a","protocol":"vless","settings":{"address":"a.example.com","port":443,"id":"x"}},
               {"tag":"b","protocol":"trojan","settings":{"servers":[{"address":"b.example.com","port":444}]}}]},
             {"remarks":"Пустой","outbounds":[{"protocol":"freedom"}]}]
            """);
        Assert.Equal(["Германия", "Обход"], servers.Select(s => s.Title));
        Assert.Equal(["de.example.com", "a.example.com"], servers.Select(s => s.Host));
        Assert.Equal([0, 2], servers.Select(s => s.Choices));
        Assert.All(servers, s => Assert.NotNull(s.Source.Config));
    }

    [Fact] public void NoticesAreNotServers()
    {
        var result = SubscriptionReader.Read("vless://id@0.0.0.0:1?type=tcp#Лимит устройств\nvless://id@127.0.0.1:443#Напишите в поддержку", None);
        Assert.Empty(result.Servers);
        Assert.Equal("Лимит устройств\nНапишите в поддержку", result.Notice);
    }

    [Fact] public void Headers()
    {
        var result = SubscriptionReader.Read(Germany, new Dictionary<string, string> { ["subscription-userinfo"] = "upload=1000; download=2500.7; total=10000; expire=1800086400" });
        Assert.Equal((3500L, 10_000L), (result.Used, result.Limit));
        Assert.True(result.IsExpired(DateTimeOffset.FromUnixTimeSeconds(1800086400)));
        Assert.False(result.IsExpired(DateTimeOffset.FromUnixTimeSeconds(1800086399)));
        Assert.Null(SubscriptionReader.Read(Germany, new Dictionary<string, string> { ["subscription-userinfo"] = "expire=0" }).Expires);
    }

    [Theory]
    [InlineData("")] [InlineData("   ")] [InlineData("<html>502</html>")] [InlineData("{")] [InlineData("[1,2]")]
    [InlineData("{\"outbounds\":5}")] [InlineData("vmess://%%%")] [InlineData("\0\u0001")]
    public void GarbageGivesNothing(string body) => Assert.Empty(SubscriptionReader.Servers(body));

    [Fact] public void OnlyOurLinks()
    {
        const string ours = "https://sub.vpndeal.icu/AbC123";
        foreach (var text in new[] { ours, $"  {ours}\n", $"Ваша подписка: {ours} спасибо", $"dealconnect://add/{ours}", "dealconnect://add/https%3A%2F%2Fsub.vpndeal.icu%2FAbC123" })
            Assert.Equal(ours, SubscriptionLoader.Link(text));
        foreach (var text in new[] { "https://example.com/x", "https://sub.vpndeal.icu.evil.com/x", "https://evil.com/https://sub.vpndeal.icu/x", "https://user@sub.vpndeal.icu/x",
                     "https://sub.vpndeal.icu:8443/x", "http://sub.vpndeal.icu/x", "vless://id@host:1", "привет", "", "https://sub.vpndeal.icu/", "https://sub.vpndeal.icu" })
            Assert.Throws<Problem>(() => SubscriptionLoader.Link(text));
    }

    [Fact] public void FlagsTitlesAndLabels()
    {
        static Server One(string name) => new(name, 0, "h", 443, new("", null));
        Assert.Equal(("США", "US"), (One("🇺🇸 | США").Title, One("🇺🇸 | США").Country));
        Assert.Equal(("⚡️ Быстрый", null), (One("⚡️ Быстрый").Title, One("⚡️ Быстрый").Country));
        Assert.Equal("h", One("🇺🇸").Title);
        Assert.Equal("Россия → Германия", One("🇷🇺 Россия -> Германия").Title);
        foreach (var name in new[] { "Вкл. при белых списках 👇🏼", "Вкл. при белых списках 👇", "Вкл. при белых списках", "Ниже резерв ⬇️", "ВКЛ при глушилках 👇🏿 " }) Assert.True(One(name).IsLabel, name);
        foreach (var name in new[] { "🇷🇺 LTE-ДОСТУП", "🇩🇪 Германия", "Обход глушилок", "🇷🇺 Россия | Youtube TG inst", "Включить быстрее" }) Assert.False(One(name).IsLabel, name);
    }
}
