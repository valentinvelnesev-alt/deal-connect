using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text.Json.Nodes;
using Xunit;

namespace DealConnect.Tests;

/// <summary>
/// Настоящие Xray и sing-box на этом компьютере. Вместо сетевого адаптера — обычный вход: сам адаптер есть только в Windows.
/// Путь запроса тот же: sing-box → Xray → «чужой» сервер, запущенный рядом → интернет.
/// </summary>
public abstract class RealCore
{
    private static readonly string Root = Find();
    private static readonly string Xray = Path.Combine(Root, ".tools/mac/xray");
    private static readonly string Box = "/opt/homebrew/bin/sing-box";
    private static readonly GeoData Geo = GeoData.Load(Path.Combine(Root, "assets/geo"));
    private const string Id = "11111111-2222-3333-4444-555555555555";

    private static string Find()
    {
        var folder = AppContext.BaseDirectory;
        while (!File.Exists(Path.Combine(folder, "NuGet.config"))) folder = Path.GetDirectoryName(folder)!;
        return folder;
    }

    private sealed class Running(Process process, List<string> log) : IDisposable
    {
        public string Log { get { lock (log) return string.Join("\n", log); } }
        public void Dispose() { try { process.Kill(true); } catch (InvalidOperationException) { } process.Dispose(); }
    }

    private static Running Start(string file, string arguments, string config)
    {
        var process = Process.Start(new ProcessStartInfo(file, arguments)
        {
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            Environment = { ["XRAY_LOCATION_ASSET"] = Path.Combine(Root, "assets/geo") },
        })!;
        var log = new List<string>();
        void Keep(object _, DataReceivedEventArgs e) { if (e.Data != null) lock (log) log.Add(e.Data); }
        process.OutputDataReceived += Keep; process.ErrorDataReceived += Keep;
        process.BeginOutputReadLine(); process.BeginErrorReadLine();
        process.StandardInput.Write(config); process.StandardInput.Close();
        return new(process, log);
    }

    private static int Port()
    {
        using var socket = new TcpListener(IPAddress.Loopback, 0);
        socket.Start();
        return ((IPEndPoint)socket.LocalEndpoint).Port;
    }

    private static async Task Open(int port, Running owner)
    {
        for (var i = 0; i < 80; i++)
        {
            try { using var c = new TcpClient(); await c.ConnectAsync(IPAddress.Loopback, port); return; }
            catch (SocketException) { await Task.Delay(100); }
        }
        Assert.Fail("Не запустилось: " + owner.Log);
    }

    private static string Keys(string arguments)
    {
        using var p = Process.Start(new ProcessStartInfo(Xray, arguments) { RedirectStandardOutput = true })!;
        return p.StandardOutput.ReadToEnd();
    }

    protected static async Task Chain(string kind)
    {
        Assert.SkipUnless(File.Exists(Xray) && File.Exists(Box), "Нет ядер для этого компьютера");
        var place = Port();
        var entry = new JsonObject { ["listen"] = "127.0.0.1", ["port"] = place, ["protocol"] = "vless", ["settings"] = new JsonObject { ["decryption"] = "none", ["users"] = new JsonArray(new JsonObject { ["id"] = Id }) } };
        var at = $"127.0.0.1:{place}";
        var link = $"vless://{Id}@{at}?type={kind}&path=%2Fdeal&serviceName=deal";
        string? ready = null;
        switch (kind)
        {
            case "ws": entry["streamSettings"] = new JsonObject { ["network"] = "ws", ["wsSettings"] = new JsonObject { ["path"] = "/deal" } }; break;
            case "xhttp": entry["streamSettings"] = new JsonObject { ["network"] = "xhttp", ["xhttpSettings"] = new JsonObject { ["path"] = "/deal" } }; break;
            case "grpc": entry["streamSettings"] = new JsonObject { ["network"] = "grpc", ["grpcSettings"] = new JsonObject { ["serviceName"] = "deal" } }; break;
            case "ss":
                entry["protocol"] = "shadowsocks";
                entry["settings"] = new JsonObject { ["method"] = "chacha20-ietf-poly1305", ["password"] = "p:w/1", ["network"] = "tcp,udp" };
                link = $"ss://{Convert.ToBase64String("chacha20-ietf-poly1305:p:w/1"u8)}@{at}";
                break;
            case "trojan":
                entry["protocol"] = "trojan";
                entry["settings"] = new JsonObject { ["users"] = new JsonArray(new JsonObject { ["password"] = "p@ss" }) };
                link = $"trojan://p%40ss@{at}?type=tcp";
                break;
            case "vmess":
                entry["protocol"] = "vmess";
                entry["settings"] = new JsonObject { ["users"] = new JsonArray(new JsonObject { ["id"] = Id }) };
                link = "vmess://" + Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes($"{{\"v\":\"2\",\"ps\":\"x\",\"add\":\"127.0.0.1\",\"port\":\"{place}\",\"id\":\"{Id}\",\"net\":\"tcp\",\"type\":\"none\",\"tls\":\"\"}}"));
                break;
            case "reality":
                var lines = Keys("x25519").Split('\n').Select(l => l.Split(':', 2)).Where(l => l.Length == 2).Select(l => l[1].Trim()).ToArray();
                ((JsonObject)entry["settings"]!).Objects("users").Single()["flow"] = "xtls-rprx-vision";
                entry["streamSettings"] = new JsonObject { ["network"] = "raw", ["security"] = "reality", ["realitySettings"] = new JsonObject { ["target"] = "www.microsoft.com:443", ["serverNames"] = Json.List(["www.microsoft.com"]), ["privateKey"] = lines[0], ["shortIds"] = Json.List(["0a"]) } };
                link = $"vless://{Id}@{at}?type=tcp&security=reality&pbk={lines[1]}&sid=0a&sni=www.microsoft.com&fp=chrome&flow=xtls-rprx-vision";
                break;
            case "config":
                // Подписка с готовым конфигом в старой записи, с балансировщиком и своими правилами.
                ready = $$$"""
                    {"remarks":"x","inbounds":[{"tag":"socks","port":1,"protocol":"socks"}],"dns":{"servers":["localhost","1.1.1.1"],"queryStrategy":"UseIPv4"},
                     "routing":{"domainStrategy":"IPIfNonMatch","balancers":[{"tag":"b","selector":["p"],"strategy":{"type":"leastPing"},"fallbackTag":"p1"}],
                       "rules":[{"domain":["geosite:category-ru","geosite:no-such-list"],"outboundTag":"direct"},{"ip":["geoip:private"],"outboundTag":"direct"},{"network":"tcp,udp","balancerTag":"b"}]},
                     "observatory":{"subjectSelector":["p"],"probeURL":"https://www.gstatic.com/generate_204","probeInterval":"1m"},
                     "outbounds":[{"tag":"p1","protocol":"vless","settings":{"vnext":[{"address":"localhost","port":{{{place}}},"users":[{"id":"{{{Id}}}","encryption":"none"}]}]},"streamSettings":{"network":"tcp"}},
                       {"tag":"direct","protocol":"freedom"},{"tag":"block","protocol":"blackhole"}]}
                    """;
                break;
        }
        var server = new JsonObject { ["log"] = new JsonObject { ["loglevel"] = "warning" }, ["inbounds"] = new JsonArray(entry), ["outbounds"] = new JsonArray(new JsonObject { ["protocol"] = "freedom" }) };

        var gate = new Gate(Port(), Port(), Port(), "deal", "secret");
        var config = new XrayConfig(Geo).Build(new(ready == null ? link : null, ready), Method.SingBox, gate, true);
        XrayConfig.Pin(config, XrayConfig.Hosts(config).ToDictionary(h => h, _ => new List<string> { "127.0.0.1" }));
        var box = SingBoxConfig.Build(gate, XrayConfig.Ips(config), true, "xray");
        int web = Port(), dns = Port();
        box["inbounds"] = new JsonArray(
            new JsonObject { ["type"] = "mixed", ["listen"] = "127.0.0.1", ["listen_port"] = web },
            new JsonObject { ["type"] = "direct", ["listen"] = "127.0.0.1", ["listen_port"] = dns, ["override_address"] = "8.8.8.8", ["override_port"] = 53 });

        using var far = Start(Xray, "run -c stdin: -format json", server.ToJsonString());
        await Open(place, far);
        using var core = Start(Xray, "run -c stdin: -format json", config.ToJsonString());
        await Open(gate.Entry, core);
        using var tun = Start(Box, "run -c stdin", box.ToJsonString());
        await Open(web, tun);

        async Task<HttpStatusCode> Get(string proxy, ICredentials? who)
        {
            using var http = new HttpClient(new SocketsHttpHandler { Proxy = new WebProxy(proxy) { Credentials = who } }) { Timeout = TimeSpan.FromSeconds(20) };
            return (await http.GetAsync("https://www.gstatic.com/generate_204", TestContext.Current.CancellationToken)).StatusCode;
        }
        string Logs() => $"сервер:\n{far.Log}\nядро:\n{core.Log}\nsing-box:\n{tun.Log}";
        try
        {
            Assert.Equal(HttpStatusCode.NoContent, await Get($"socks5://127.0.0.1:{gate.Check}", new NetworkCredential("deal", "secret")));
            Assert.Equal(HttpStatusCode.NoContent, await Get($"http://127.0.0.1:{web}", null));
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException) { Assert.Fail($"{e.GetBaseException().Message}\n{Logs()}"); }
        await Assert.ThrowsAnyAsync<Exception>(() => Get($"socks5://127.0.0.1:{gate.Entry}", null));
        Assert.True(await Resolves(dns), "DNS не отвечает\n" + Logs());
        // Строка про работу «чужого» сервера: запросы действительно прошли через него.
        Assert.Contains("accepted", far.Log);
    }

    private static JsonObject Far(int place) => new()
    {
        ["log"] = new JsonObject { ["loglevel"] = "warning" }, ["outbounds"] = new JsonArray(new JsonObject { ["protocol"] = "freedom" }),
        ["inbounds"] = new JsonArray(new JsonObject { ["listen"] = "127.0.0.1", ["port"] = place, ["protocol"] = "vless", ["settings"] = new JsonObject { ["decryption"] = "none", ["users"] = new JsonArray(new JsonObject { ["id"] = Id }) } }),
    };

    /// <summary>Профиль: .ru мимо сервера, реклама закрыта, остальное через сервер.</summary>
    protected static async Task Split()
    {
        Assert.SkipUnless(File.Exists(Xray), "Нет ядра для этого компьютера");
        var (place, gate) = (Port(), new Gate(Port(), Port(), Port(), "deal", "secret"));
        var profile = new RoutingProfile("1", "x", false, RoutingProfile.BuiltIn[0].Direct, [], RoutingProfile.BuiltIn[1].Block);
        var config = new XrayConfig(Geo, profile).Build(new($"vless://{Id}@127.0.0.1:{place}?type=tcp", null), Method.SingBox, gate, true, LogLevel.Info, true);
        using var far = Start(Xray, "run -c stdin: -format json", Far(place).ToJsonString());
        await Open(place, far);
        using var core = Start(Xray, "run -c stdin: -format json", config.ToJsonString());
        await Open(gate.Entry, core);
        async Task<bool> Opens(string url)
        {
            using var http = new HttpClient(new SocketsHttpHandler { AllowAutoRedirect = false, Proxy = new WebProxy($"socks5://127.0.0.1:{gate.Entry}") { Credentials = new NetworkCredential("deal", "secret") } }) { Timeout = TimeSpan.FromSeconds(15) };
            try { using var answer = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, TestContext.Current.CancellationToken); return true; }
            catch (Exception e) when (e is HttpRequestException or TaskCanceledException) { return false; }
        }
        var opened = await Task.WhenAll(Opens("https://ya.ru"), Opens("https://www.gstatic.com/generate_204"), Opens("https://googleads.g.doubleclick.net"));
        await Task.Delay(300, TestContext.Current.CancellationToken);
        string Visits(Running who, string site) => string.Join("\n", who.Log.Split('\n').Where(l => l.Contains(" accepted ") && l.Contains(site)));
        Assert.True(opened is [true, true, false], $"{string.Join(",", opened)}\n{core.Log}");
        Assert.Contains(XrayConfig.Direct, Visits(core, "ya.ru:443"));
        Assert.Contains("proxy", Visits(core, "gstatic.com:443"));
        Assert.Contains(XrayConfig.Block, Visits(core, "doubleclick.net:443"));
        Assert.NotEqual("", Visits(far, ":443"));
        Assert.DoesNotContain("ya.ru", far.Log);
        Assert.DoesNotContain("doubleclick", far.Log);
    }

    /// <summary>Пинг через сервер: живой показывает время, мёртвый и непонятный — прочерк.</summary>
    protected static async Task Ping(bool head)
    {
        Assert.SkipUnless(File.Exists(Xray), "Нет ядра для этого компьютера");
        var place = Port();
        using var far = Start(Xray, "run -c stdin: -format json", Far(place).ToJsonString());
        await Open(place, far);
        Server Make(string name, int port) => new(name, 0, "127.0.0.1", port, new($"vless://{Id}@127.0.0.1:{port}?type=tcp", null));
        Server[] servers = [Make("живой", place), Make("мёртвый", Port()), new("мусор", 0, "x", 1, new("мусор", null))];
        var times = new System.Collections.Concurrent.ConcurrentDictionary<string, int?>();
        await Pinger.Through(servers, Xray, Path.Combine(Root, "assets/geo"), Options.UsualUrl, head, 5000, null, (s, t) => times[s.Title] = t, TestContext.Current.CancellationToken);
        Assert.Equal(3, times.Count);
        Assert.InRange(times["живой"] ?? -1, 1, 5000);
        Assert.Null(times["мёртвый"]);
        Assert.Null(times["мусор"]);
    }

    /// <summary>Обычный DNS-вопрос «example.com, A», как его задаёт Windows.</summary>
    private static async Task<bool> Resolves(int port)
    {
        byte[] question = [0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 7, .. "example"u8, 3, .. "com"u8, 0, 0, 1, 0, 1];
        for (var i = 0; i < 3; i++)
        {
            using var udp = new UdpClient();
            await udp.SendAsync(question, new IPEndPoint(IPAddress.Loopback, port), CancellationToken.None);
            using var stop = new CancellationTokenSource(5000);
            try { var answer = (await udp.ReceiveAsync(stop.Token)).Buffer; return answer[0] == 0x12 && (answer[3] & 15) == 0 && answer[7] > 0; }
            catch (OperationCanceledException) { }
        }
        return false;
    }

    /// <summary>Ядро само проверяет настройки с адаптером Windows, ничего не запуская.</summary>
    protected static async Task Adapter(bool ipv6)
    {
        Assert.SkipUnless(File.Exists(Xray), "Нет ядра для этого компьютера");
        var config = new XrayConfig(Geo).Build(new($"vless://{Id}@example.com:443?type=ws&security=tls&sni=example.com", null), Method.Xray, ConfigTests.Gate, ipv6);
        using var core = Start(Xray, "run -test -c stdin: -format json", config.ToJsonString());
        for (var i = 0; i < 50 && !core.Log.Contains("Configuration OK"); i++) await Task.Delay(100, TestContext.Current.CancellationToken);
        Assert.Contains("Configuration OK", core.Log);

        // То же для sing-box: файл остаётся в out, чтобы его проверила и Windows-версия.
        Assert.SkipUnless(File.Exists(Box), "Нет sing-box для этого компьютера");
        var file = Path.Combine(Directory.CreateDirectory(Path.Combine(Root, "out")).FullName, $"box-{ipv6}.json");
        await File.WriteAllTextAsync(file, SingBoxConfig.Build(ConfigTests.Gate, ["5.6.7.8", "2001:db8::1"], ipv6, "deal-xray.exe").ToJsonString(), TestContext.Current.CancellationToken);
        using var check = Process.Start(new ProcessStartInfo(Box, ["check", "-c", file]) { RedirectStandardError = true })!;
        var errors = await check.StandardError.ReadToEndAsync(TestContext.Current.CancellationToken);
        await check.WaitForExitAsync(TestContext.Current.CancellationToken);
        Assert.True(check.ExitCode == 0, errors);
    }
}

// Каждый класс идёт в своём потоке, поэтому проверки не ждут друг друга.
public class RealityTests : RealCore { [Fact] public Task Works() => Chain("reality"); }
public class ConfigChainTests : RealCore { [Fact] public Task Works() => Chain("config"); }
public class WsAndGrpcTests : RealCore { [Theory, InlineData("ws"), InlineData("grpc")] public Task Works(string kind) => Chain(kind); }
public class XhttpAndSsTests : RealCore { [Theory, InlineData("xhttp"), InlineData("ss")] public Task Works(string kind) => Chain(kind); }
public class TrojanAndVmessTests : RealCore { [Theory, InlineData("trojan"), InlineData("vmess")] public Task Works(string kind) => Chain(kind); }
public class AdapterTests : RealCore { [Theory, InlineData(true), InlineData(false)] public Task CoreAcceptsAdapterSettings(bool ipv6) => Adapter(ipv6); }
public class SplitTests : RealCore { [Fact] public Task Works() => Split(); }
public class PingTests : RealCore { [Theory, InlineData(true), InlineData(false)] public Task Works(bool head) => Ping(head); }
