using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text.Json.Nodes;

namespace DealConnect;

/// <summary>Настоящая сетевая карта. При включённом VPN замеры и прямые сайты должны идти через неё, а не через наш адаптер.</summary>
public sealed partial record Card(string Name, int Index4, int Index6)
{
    [LibraryImport("iphlpapi.dll")] private static partial int GetBestInterface(uint address, out uint index);

    /// <summary>Пока VPN выключен, Windows точно знает, через что выходит в интернет.</summary>
    public static Card? Best()
    {
        if (!OperatingSystem.IsWindows()) return null;
        try
        {
            if (GetBestInterface(BitConverter.ToUInt32(IPAddress.Parse("1.1.1.1").GetAddressBytes()), out var index) != 0) return null;
            return All().FirstOrDefault(c => c.Index4 == index);
        }
        catch (Exception e) when (e is DllNotFoundException or EntryPointNotFoundException) { return null; }
    }

    /// <summary>При включённом VPN: первая карта с выходом в сеть, кроме нашей.</summary>
    public static Card? Real() => All().FirstOrDefault();

    /// <summary>Карта всё ещё подключена и у неё есть выход в сеть.</summary>
    public static bool IsAlive(Card card) => All().Any(c => c.Name == card.Name);

    private static IEnumerable<Card> All()
    {
        NetworkInterface[] cards;
        try { cards = NetworkInterface.GetAllNetworkInterfaces(); } catch (NetworkInformationException) { yield break; }
        foreach (var card in cards.Where(c => c.OperationalStatus == OperationalStatus.Up && c.Name != Net.Adapter && c.NetworkInterfaceType != NetworkInterfaceType.Loopback)
            .OrderBy(c => c.NetworkInterfaceType is NetworkInterfaceType.Ethernet or NetworkInterfaceType.GigabitEthernet or NetworkInterfaceType.Wireless80211 ? 0 : 1))
        {
            var about = card.GetIPProperties();
            if (!about.GatewayAddresses.Any(g => !g.Address.Equals(IPAddress.Any) && !g.Address.Equals(IPAddress.IPv6Any))) continue;
            int v4 = 0, v6 = 0;
            try { v4 = about.GetIPv4Properties()?.Index ?? 0; } catch (NetworkInformationException) { }
            try { v6 = about.GetIPv6Properties()?.Index ?? 0; } catch (NetworkInformationException) { }
            if (v4 + v6 > 0) yield return new(card.Name, v4, v6);
        }
    }

    /// <summary>Привязывает соединение к этой карте.</summary>
    public void Bind(Socket socket)
    {
        if (!OperatingSystem.IsWindows()) return;
        const int unicastInterface = 31;
        if (socket.AddressFamily == AddressFamily.InterNetworkV6) socket.SetRawSocketOption(41, unicastInterface, BitConverter.GetBytes(Index6));
        else socket.SetRawSocketOption(0, unicastInterface, BitConverter.GetBytes(IPAddress.HostToNetworkOrder(Index4)));
    }
}

public static class Pinger
{
    /// <summary>Время открытия соединения в миллисекундах: примерно один оборот. null — сервер не ответил.</summary>
    public static async Task<int?> Tcp(string host, int port, int timeout, Card? card, CancellationToken stop = default)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(stop);
        limit.CancelAfter(timeout);
        try
        {
            var all = await Dns.GetHostAddressesAsync(host, limit.Token);
            if ((all.FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork) ?? all.FirstOrDefault()) is not { } address) return null;
            using var socket = new Socket(address.AddressFamily, SocketType.Stream, ProtocolType.Tcp);
            card?.Bind(socket);
            var watch = Stopwatch.StartNew();
            await socket.ConnectAsync(new IPEndPoint(address, port), limit.Token);
            return Math.Max(1, (int)watch.ElapsedMilliseconds);
        }
        catch (Exception e) when (e is SocketException or OperationCanceledException or ArgumentException) { return null; }
    }

    /// <summary>
    /// Некоторые роутеры и антивирусы принимают соединения сами, не дожидаясь сервера: тогда до любой страны «3 мс».
    /// Проверяем на адресах, которых в интернете нет: если и они «ответили», такому времени верить нельзя.
    /// </summary>
    public static async Task<bool> IsIntercepted(Card? card) =>
        (await Task.WhenAll(new[] { "192.0.2.1", "198.51.100.1" }.Select(a => Tcp(a, 443, 600, card)))).Any(t => t != null);

    /// <summary>Открывает страницу проверки через каждый сервер и засекает ответ. Ядро запускается ненадолго и сеть компьютера не меняет.</summary>
    public static async Task Through(IReadOnlyList<Server> servers, string core, string geo, string url, bool head, int timeout, Card? card, Action<Server, int?> show, CancellationToken stop)
    {
        var left = servers.ToHashSet();
        try
        {
            var gates = servers.Select(_ => Gate.Fresh()).ToList();
            var config = Config(servers, gates, card);
            await using var xray = new CoreProcess("Xray", core, "run -c stdin: -format json", config.ToJsonString(), geo, _ => { });
            // Входы открываются по порядку: ждём последний, который ядро действительно получило.
            if (config.Objects("inbounds").LastOrDefault() is not { } last) return;
            await xray.Listening(int.Parse(last.Text("port")), stop);
            using var pool = new SemaphoreSlim(6);
            await Task.WhenAll(servers.Select(async (server, i) =>
            {
                await pool.WaitAsync(stop);
                try
                {
                    var time = await One(gates[i], url, head, timeout, stop);
                    lock (left) left.Remove(server);
                    show(server, time);
                }
                finally { pool.Release(); }
            }));
        }
        catch (Exception e) when (e is Problem or IOException) { }
        finally { if (!stop.IsCancellationRequested) foreach (var server in left) show(server, null); }
    }

    private static async Task<int?> One(Gate gate, string url, bool head, int timeout, CancellationToken stop)
    {
        using var http = new HttpClient(new SocketsHttpHandler { Proxy = gate.Proxy(gate.Check), AllowAutoRedirect = false }) { Timeout = TimeSpan.FromMilliseconds(timeout) };
        int? best = null;
        // Первый запрос ещё и открывает соединение, поэтому честное время показывает второй.
        for (var i = 0; i < 2; i++)
        {
            try
            {
                var watch = Stopwatch.StartNew();
                using var request = new HttpRequestMessage(head ? HttpMethod.Head : HttpMethod.Get, url);
                using var answer = await http.SendAsync(request, stop);
                if ((int)answer.StatusCode >= 500) return best;
                best = Math.Max(1, (int)watch.ElapsedMilliseconds);
            }
            catch (Exception e) when (e is HttpRequestException || e is OperationCanceledException && !stop.IsCancellationRequested) { return best; }
        }
        return best;
    }

    /// <summary>Один конфиг на все серверы: у каждого свой местный вход. У автовыбора проверяем первый сервер.</summary>
    public static JsonObject Config(IReadOnlyList<Server> servers, IReadOnlyList<Gate> gates, Card? card)
    {
        JsonArray inbounds = [], outbounds = [], rules = [];
        for (var i = 0; i < servers.Count; i++)
        {
            JsonObject? outbound;
            try
            {
                outbound = servers[i].Source is { Link: { } link } ? ShareLink.ToOutbound(link)
                    : (Json.Parse(servers[i].Source.Config ?? "") as JsonObject)?.Objects("outbounds").FirstOrDefault(SubscriptionReader.IsServer) is { } ready ? XrayConfig.Clean(ready) : null;
            }
            catch (Problem) { outbound = null; }
            if (outbound == null) continue;
            outbound["tag"] = "s" + i;
            // Один сервер не должен зависеть от другого: цепочки здесь не нужны.
            outbound.Remove("proxySettings");
            if (card != null) XrayConfig.Socket(outbound)["interface"] = card.Name;
            outbounds.Add(outbound);
            inbounds.Add(XrayConfig.Socks("i" + i, gates[i].Check, gates[i], sniff: false));
            rules.Add(new JsonObject { ["inboundTag"] = Json.List(["i" + i]), ["outboundTag"] = "s" + i });
        }
        return new JsonObject { ["log"] = new JsonObject { ["loglevel"] = "none" }, ["inbounds"] = inbounds, ["outbounds"] = outbounds, ["routing"] = new JsonObject { ["rules"] = rules } };
    }
}
