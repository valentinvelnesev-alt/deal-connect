using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.Json.Nodes;

using static DealConnect.Lang;

namespace DealConnect.Service;

/// <summary>Включает и выключает VPN. Каждый шаг пишет в журнал, поэтому видно, на каком именно всё остановилось.</summary>
internal sealed class Engine(string folder, string version)
{
    private const string XrayFile = "deal-xray.exe", BoxFile = "deal-sing-box.exe";
    private const string Spare = "https://cp.cloudflare.com/generate_204";

    private readonly Lock guard = new();
    private readonly SemaphoreSlim turn = new(1, 1);
    private readonly GeoData geo = GeoData.Load(Path.Combine(folder, "geo"));
    private readonly List<string> log = [];
    private readonly Queue<DateTime> falls = new();
    private readonly List<CoreProcess> cores = [];
    private Card? card;
    private string page = Options.UsualUrl;
    private long logStart;
    private CancellationTokenSource work = new();
    private Order? last;
    private string[] secrets = [];

    private string phase = Status.Off, step = "";
    private string? problem, place;
    private int method;
    private DateTimeOffset? since;
    private (long Down, long Up) zero;

    // MARK: журнал

    private void Note(string text)
    {
        lock (guard)
        {
            foreach (var secret in secrets) text = text.Replace(secret, "•••");
            var line = $"{DateTime.Now:HH:mm:ss} {text}";
            log.Add(line);
            if (log.Count > 3000) { log.RemoveRange(0, 1000); logStart += 1000; }
            // Открытые сайты видны только в окне: на диск они не попадают.
            if (!text.StartsWith(CoreProcess.Sites)) try { File.AppendAllText(Path.Combine(folder, "logs", "service.log"), $"{DateTime.Now:yyyy-MM-dd} {line}\n"); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
    }

    private void Step(string text) { lock (guard) step = text; Note("▸ " + text); }

    public Status State(long from)
    {
        var (down, up) = Traffic();
        lock (guard)
        {
            var skip = (int)Math.Clamp(from - logStart, 0, log.Count);
            return new(phase, problem, step, method, since, Math.Max(0, down - zero.Down), Math.Max(0, up - zero.Up), place, version, logStart + log.Count, log.Skip(skip).ToList());
        }
    }

    // MARK: команды

    public void Start(Order order)
    {
        if (order.Source is not { } source || (source.Link ?? source.Config) == null) return;
        // Команда пришла от обычной программы, а служба работает с правами системы: чужие строки проверяем ещё раз.
        string[] Checked(string[]? list) => (list ?? []).Take(5000).Select(Address.Clean).OfType<string>().ToArray();
        if (order.Profile is { } p) order = order with { Profile = p with { Id = p.Id ?? "", Name = "", Direct = Checked(p.Direct), Proxy = Checked(p.Proxy), Block = Checked(p.Block) } };
        lock (guard) falls.Clear();
        Start(order with { Method = Math.Clamp(order.Method, 0, 2) }, false);
    }

    private void Start(Order order, bool again)
    {
        CancellationToken stop;
        lock (guard)
        {
            English = order.English;
            page = Options.CleanUrl(order.TestUrl ?? "") ?? Options.UsualUrl;
            work.Cancel();
            work = new();
            stop = work.Token;
            last = order;
            (phase, problem, place, since, method) = (Status.Connecting, null, null, null, 0);
        }
        _ = Task.Run(() => Connect(order, again, stop));
    }

    public Task Stop(string? reason = null)
    {
        CancellationToken stop;
        lock (guard)
        {
            work.Cancel();
            // Если сразу попросят включить снова, выключение не должно затереть новое подключение.
            work = new();
            stop = work.Token;
            last = null;
            falls.Clear();
            if (phase != Status.Off) phase = Status.Stopping;
        }
        return Task.Run(() => Finish(reason, stop));
    }

    /// <summary>Компьютер проснулся: старые соединения мертвы, поэтому собираем подключение заново.</summary>
    public void Refresh(string reason)
    {
        Order? order;
        lock (guard) order = phase == Status.Off ? null : last;
        if (order == null) return;
        Note(reason);
        Start(order, true);
    }

    /// <summary>Сменилась сеть. Если карта, через которую мы работали, пропала, собираем подключение на новой.</summary>
    public void NetworkChanged()
    {
        lock (guard) if (phase != Status.On || card == null) return;
        if (Card.IsAlive(card) || Card.Real() == null) return;
        Refresh(Tr("Сеть сменилась", "Network changed"));
    }

    private async Task Finish(string? reason, CancellationToken stop)
    {
        await turn.WaitAsync(CancellationToken.None);
        try
        {
            if (stop.IsCancellationRequested) return;
            var active = cores.Count > 0;
            await Clear();
            lock (guard) { (phase, problem, step, since, place) = (Status.Off, reason, "", null, null); }
            if (reason != null) Note("✕ " + reason); else if (active) Note(Tr("Отключено", "Disconnected"));
        }
        finally { turn.Release(); }
    }

    private async Task Clear()
    {
        // Сначала адаптер, потом ядро: сеть компьютера возвращается сразу.
        foreach (var core in cores.AsEnumerable().Reverse()) await core.DisposeAsync();
        if (cores.Count > 0) Native.FlushDns();
        cores.Clear();
    }

    // MARK: подключение

    /// <param name="again">Переподключаемся сами: сеть может ещё не проснуться, поэтому сразу не сдаёмся.</param>
    private async Task Connect(Order order, bool again, CancellationToken stop)
    {
        for (var attempt = 1; ; attempt++)
        {
            var failure = await Attempt(order, again, stop);
            if (failure == null || stop.IsCancellationRequested) return;
            if (!again || attempt >= 5) { await Finish(failure, stop); return; }
            Note($"✕ {failure}");
            lock (guard) if (!stop.IsCancellationRequested) step = Tr("Пробую ещё раз", "Trying again");
            try { await Task.Delay(attempt * 3000, stop); } catch (OperationCanceledException) { return; }
        }
    }

    /// <summary>Возвращает причину неудачи или null.</summary>
    private async Task<string?> Attempt(Order order, bool again, CancellationToken stop)
    {
        await turn.WaitAsync(CancellationToken.None);
        string? failure = null;
        try
        {
            stop.ThrowIfCancellationRequested();
            await Clear();
            for (var i = 0; again && Card.Real() == null && i < 60; i++) await Task.Delay(500, stop);
            Note($"——— {Tr("Подключение", "Connecting")}: {order.Name}");
            Describe();
            await Raise(order, stop);
            lock (guard) if (!stop.IsCancellationRequested) (phase, since, step) = (Status.On, DateTimeOffset.UtcNow, "");
        }
        catch (OperationCanceledException) when (stop.IsCancellationRequested) { await Clear(); }
        catch (Problem e) { failure = e.Message; }
        catch (Exception e) { Note(e.ToString()); failure = Tr("Внутренняя ошибка: ", "Internal error: ") + e.Message; }
        finally { turn.Release(); }
        return failure;
    }

    private void Describe()
    {
        Note($"Windows {Environment.OSVersion.Version}, приложение {version}, IPv6 {(HasIpv6() ? "есть" : "выключен")}");
        foreach (var net in Adapters().Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback))
            Note($"Сеть: {net.Name} ({net.Description}), DNS {string.Join(", ", net.GetIPProperties().DnsAddresses.Take(3))}");
    }

    private async Task Raise(Order order, CancellationToken stop)
    {
        var ipv6 = HasIpv6();
        var source = order.Source!;
        var gate = Gate.Fresh();
        card = Card.Best() ?? Card.Real();
        var builder = new XrayConfig(geo, order.Profile, card);

        Step(Tr("Готовлю настройки", "Preparing settings"));
        var probe = builder.Build(source, null, gate, ipv6);
        lock (guard) secrets = Secrets(probe).Append(gate.Password).Distinct().ToArray();
        var hosts = XrayConfig.Hosts(probe);
        var found = new Dictionary<string, List<string>>();
        if (hosts.Count > 0) Step(Tr("Узнаю адрес сервера", "Looking up the server"));
        foreach (var (host, ips) in await Task.WhenAll(hosts.Select(async h => (h, await Resolve(h, ipv6, stop)))))
        {
            found[host] = ips;
            Note($"{host} → {(ips.Count > 0 ? string.Join(", ", ips) : "не найден")}");
        }
        if (hosts.Count > 0 && found.Values.All(i => i.Count == 0) && XrayConfig.Ips(probe).Count == 0)
            throw new Problem(Tr("Не удалось узнать адрес сервера. Проверьте интернет.", "Could not find the server. Check your internet."));

        // Проверка до включения адаптера: если не отвечает сам сервер, сеть компьютера трогать незачем.
        Step(Tr("Проверяю сервер", "Checking the server"));
        XrayConfig.Pin(probe, found);
        await using (var test = Xray(probe, false))
        {
            await test.Listening(gate.Check, stop);
            var time = await Answers(gate, stop) ?? throw new Problem(Tr("Сервер не отвечает. Выберите другой или попробуйте позже.", "The server is not responding. Choose another or try later."));
            Note($"Сервер ответил за {time} мс");
        }

        Method[] ways = order.Method == 0 ? [Method.SingBox, Method.Xray] : [(Method)order.Method];
        foreach (var way in ways)
        {
            try
            {
                lock (guard) method = (int)way;
                await TurnOn(way, order, builder, found, ipv6, stop);
                return;
            }
            catch (Problem e) when (way != ways[^1])
            {
                Note($"✕ Способ {(int)way} не сработал: {e.Message}");
                await Clear();
                await Task.Delay(1500, stop);
            }
        }
    }

    private async Task TurnOn(Method way, Order order, XrayConfig builder, Dictionary<string, List<string>> found, bool ipv6, CancellationToken stop)
    {
        Step(Tr($"Включаю VPN, способ {(int)way}", $"Turning on VPN, method {(int)way}"));
        var gate = Gate.Fresh();
        lock (guard) secrets = [.. secrets, gate.Password];
        var config = builder.Build(order.Source!, way, gate, ipv6, order.Level, order.Visits);
        XrayConfig.Pin(config, found);
        zero = Traffic();
        var xray = Own(Xray(config, way == Method.Xray));
        await xray.Listening(gate.Check, stop);
        var holder = xray;
        if (way == Method.SingBox)
        {
            await xray.Listening(gate.Entry, stop);
            var ips = XrayConfig.Ips(config).Concat(found.Values.SelectMany(i => i)).Distinct();
            holder = Own(new CoreProcess("sing-box", Path.Combine(folder, "core", BoxFile), "run -c stdin", SingBoxConfig.Build(gate, ips, ipv6, XrayFile, order.Level).ToJsonString(), Path.Combine(folder, "geo"), Note) { Gently = true });
        }

        Step(Tr("Включаю сетевой адаптер", "Starting the network adapter"));
        var watch = Stopwatch.StartNew();
        while (!AdapterReady())
        {
            if (!xray.IsAlive || !holder.IsAlive) throw new Problem(Tr("Сетевой адаптер не создан. Причина в журнале.", "The network adapter was not created. See the log."));
            if (watch.Elapsed > TimeSpan.FromSeconds(40)) throw new Problem(Tr("Windows не включила сетевой адаптер за 40 секунд.", "Windows did not start the network adapter in 40 seconds."));
            await Task.Delay(200, stop);
        }
        Note($"Адаптер включён за {watch.ElapsedMilliseconds} мс");
        Native.FlushDns();

        Step(Tr("Проверяю интернет", "Checking the internet"));
        await Verify(() => xray.IsAlive && holder.IsAlive, stop);
    }

    /// <summary>«Подключено» говорим, только если интернет открывается обычным путём, как в браузере.</summary>
    private async Task Verify(Func<bool> alive, CancellationToken stop)
    {
        string byIp = "", byName = "";
        for (var i = 0; i < 6; i++)
        {
            if (!alive()) throw new Problem(Tr("Ядро закрылось сразу после включения. Причина в журнале.", "The core stopped right after start. See the log."));
            // Адрес цифрами не требует DNS: если он открылся, а сайт по имени нет, дело именно в DNS.
            var ip = Open("https://1.1.1.1/cdn-cgi/trace", null, stop);
            var name = Open(i % 2 == 0 ? page : Spare, null, stop);
            await Task.WhenAll(ip, name);
            (byIp, byName) = (ip.Result.Error ?? "работает", name.Result.Error ?? "работает");
            var through = GoesThroughUs();
            if (name.Result.Error == null && through)
            {
                var country = ip.Result.Body?.Split('\n').FirstOrDefault(l => l.StartsWith("loc="))?[4..];
                lock (guard) place = country;
                Note($"✓ Интернет работает через VPN{(country == null ? "" : ", страна выхода " + country)}");
                return;
            }
            Note($"Попытка {i + 1}: по адресу — {byIp}; по имени — {byName}; путь {(through ? "через VPN" : "мимо VPN")}");
            await Task.Delay(1000, stop);
        }
        throw new Problem(byIp == "работает" && byName != "работает" ? Tr("VPN включился, но не работает DNS.", "VPN is on but DNS does not work.") : byName == "работает" ? Tr("Интернет есть, но он идёт мимо VPN.", "The internet works but bypasses the VPN.") : Tr("VPN включился, но интернет через него не открывается.", "VPN is on but the internet does not open through it."));
    }

    // MARK: программы

    private CoreProcess Xray(JsonObject config, bool gently) =>
        new("Xray", Path.Combine(folder, "core", XrayFile), "run -c stdin: -format json", config.ToJsonString(), Path.Combine(folder, "geo"), Note) { Gently = gently };

    private CoreProcess Own(CoreProcess core)
    {
        cores.Add(core);
        core.Died += Fell;
        return core;
    }

    /// <summary>Ядро упало при работающем VPN: поднимаем снова, но не бесконечно.</summary>
    private void Fell(CoreProcess core)
    {
        lock (guard)
        {
            if (phase != Status.On) return;
            while (falls.Count > 0 && falls.Peek() < DateTime.UtcNow.AddMinutes(-10)) falls.Dequeue();
            falls.Enqueue(DateTime.UtcNow);
            if (falls.Count > 3) { _ = Stop(Tr($"{core.Name} несколько раз закрылся сам. Причина в журнале.", $"{core.Name} stopped several times. See the log.")); return; }
        }
        Refresh(Tr("Поднимаю подключение заново", "Restarting the connection"));
    }

    // MARK: сеть

    private static async Task<List<string>> Resolve(string host, bool ipv6, CancellationToken stop)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(stop);
        limit.CancelAfter(8000);
        try
        {
            var all = await Dns.GetHostAddressesAsync(host, limit.Token);
            var v4 = all.Where(a => a.AddressFamily == AddressFamily.InterNetwork).Select(a => a.ToString()).ToList();
            return v4.Count > 0 ? v4 : ipv6 ? all.Select(a => a.ToString()).ToList() : [];
        }
        catch (Exception e) when (e is SocketException || e is OperationCanceledException && !stop.IsCancellationRequested) { return []; }
    }

    private async Task<long?> Answers(Gate gate, CancellationToken stop)
    {
        for (var i = 0; i < 4; i++)
        {
            var watch = Stopwatch.StartNew();
            var answer = await Open(i % 2 == 0 ? page : Spare, gate.Proxy(gate.Check), stop);
            if (answer.Error == null) return watch.ElapsedMilliseconds;
            Note($"Проверка {i + 1}: {answer.Error}");
            await Task.Delay(700, stop);
        }
        return null;
    }

    private static async Task<(string? Body, string? Error)> Open(string url, IWebProxy? proxy, CancellationToken stop)
    {
        using var http = new HttpClient(new SocketsHttpHandler { UseProxy = proxy != null, Proxy = proxy, AllowAutoRedirect = false }) { Timeout = TimeSpan.FromSeconds(8) };
        try
        {
            using var answer = await http.GetAsync(url, stop);
            return (int)answer.StatusCode < 400 ? (await answer.Content.ReadAsStringAsync(stop), null) : (null, $"код {(int)answer.StatusCode}");
        }
        catch (OperationCanceledException) when (!stop.IsCancellationRequested) { return (null, "нет ответа 8 секунд"); }
        catch (HttpRequestException e) { return (null, e.GetBaseException().Message); }
    }

    private static NetworkInterface[] Adapters() { try { return NetworkInterface.GetAllNetworkInterfaces(); } catch (NetworkInformationException) { return []; } }

    private static NetworkInterface? Ours() => Adapters().FirstOrDefault(n => n.Name == Net.Adapter);

    private static bool AdapterReady()
    {
        try
        {
            return Ours() is { OperationalStatus: OperationalStatus.Up } net
                && net.GetIPProperties().UnicastAddresses.Any(a => a.Address.ToString() == Net.V4.Split('/')[0] && a.DuplicateAddressDetectionState == DuplicateAddressDetectionState.Preferred);
        }
        catch (NetworkInformationException) { return false; }
    }

    /// <summary>Спрашивает у Windows, через какой адаптер она отправит обычный трафик. Сами данные при этом не уходят.</summary>
    private static bool GoesThroughUs()
    {
        try
        {
            using var probe = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            probe.Connect(IPAddress.Parse("8.8.4.4"), 443);
            return ((IPEndPoint)probe.LocalEndPoint!).Address.ToString() == Net.V4.Split('/')[0];
        }
        catch (SocketException) { return false; }
    }

    private static (long Down, long Up) Traffic()
    {
        try { return Ours()?.GetIPStatistics() is { } s ? (s.BytesReceived, s.BytesSent) : (0, 0); }
        catch (NetworkInformationException) { return (0, 0); }
    }

    /// <summary>На части компьютеров IPv6 отключён в реестре, и адаптер с адресом IPv6 там не включится.</summary>
    private static bool HasIpv6()
    {
        if (!Socket.OSSupportsIPv6) return false;
        return Microsoft.Win32.Registry.GetValue(@"HKEY_LOCAL_MACHINE\SYSTEM\CurrentControlSet\Services\Tcpip6\Parameters", "DisabledComponents", 0) is not int off || (off & 0x11) == 0;
    }

    /// <summary>Ключи и пароли, которых не должно быть в журнале: его пользователь может отправить в поддержку.</summary>
    private static IEnumerable<string> Secrets(JsonNode? node, string name = "")
    {
        if (node is JsonObject item) return item.SelectMany(p => Secrets(p.Value, p.Key));
        if (node is JsonArray list) return list.SelectMany(v => Secrets(v, name));
        return name is "id" or "password" or "auth" or "publicKey" or "shortId" or "secretKey" or "pass" && node?.ToString() is { Length: > 5 } text ? [text] : [];
    }
}
