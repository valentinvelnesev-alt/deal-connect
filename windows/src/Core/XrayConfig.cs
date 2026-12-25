using System.Net;
using System.Text.Json.Nodes;

namespace DealConnect;

/// <summary>Кто ловит трафик всего компьютера.</summary>
public enum Method
{
    /// <summary>sing-box держит сетевой адаптер и отдаёт всё ядру Xray через локальный вход.</summary>
    SingBox = 1,
    /// <summary>Адаптер держит сам Xray.</summary>
    Xray = 2,
}

/// <summary>Местные порты и пароль: их видят и другие программы компьютера, поэтому вход закрыт случайным паролем.</summary>
public sealed record Gate(int Entry, int Dns, int Check, string User, string Password)
{
    /// <summary>Три свободных порта и новый пароль.</summary>
    public static Gate Fresh()
    {
        var open = Enumerable.Range(0, 3).Select(_ => { var l = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0); l.Start(); return l; }).ToList();
        var ports = open.Select(l => ((IPEndPoint)l.LocalEndpoint).Port).ToArray();
        open.ForEach(l => l.Stop());
        return new(ports[0], ports[1], ports[2], "deal", Convert.ToHexString(System.Security.Cryptography.RandomNumberGenerator.GetBytes(16)));
    }

    public WebProxy Proxy(int port) => new($"socks5://127.0.0.1:{port}") { Credentials = new NetworkCredential(User, Password) };
}

/// <summary>Списки адресов, которые лежат рядом с ядром.</summary>
public sealed class GeoData(IEnumerable<string> known)
{
    private readonly HashSet<string> known = [.. known];
    public static GeoData Load(string folder) => new(File.ReadAllLines(Path.Combine(folder, "index.txt")));

    /// <summary>Ядро не запустится с правилом, которого нет в базе, поэтому такие правила отбрасываем заранее.</summary>
    public bool Has(string rule) => known.Contains(rule.ToLowerInvariant().Replace(":!", ":").Split('@')[0]);
}

public static class Net
{
    public const string Adapter = "Deal Connect";
    public const string V4 = "198.18.213.1/30", V6 = "fd00:dea1::1/126";
    /// <summary>DNS внутри адаптера: следующий адрес после своего.</summary>
    public const string Dns4 = "198.18.213.2", Dns6 = "fd00:dea1::2";
    public const int Mtu = 1500;
    /// <summary>Домашняя сеть: принтеры, телевизоры и роутер остаются доступны.</summary>
    public static readonly string[] HomeV4 =
        ["10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/3"];
    public static readonly string[] HomeV6 = ["::1/128", "fc00::/7", "fe80::/10", "ff00::/8"];
}

/// <summary>Собирает настройки Xray из выбранного сервера.</summary>
/// <param name="card">Настоящая сетевая карта: через неё идёт всё, что мимо VPN.</param>
public sealed class XrayConfig(GeoData geo, RoutingProfile? profile = null, Card? card = null)
{
    public const string Direct = "deal-direct", DnsOut = "deal-dns", CheckIn = "deal-check", DnsIn = "deal-dns-in", Block = "deal-block", Resolver = "deal-resolver";
    /// <summary>Ближний DNS для сайтов, которые идут мимо VPN. Только шифрованный: обычный порт 53 при включённом VPN закрыт для всех программ, чтобы запросы не утекали.</summary>
    private const string NearIp = "77.88.8.8", NearDns = "https://77.88.8.8/dns-query";
    private static readonly string[] GeoKeys = ["domain", "domains", "ip", "source", "sourceIP", "localIP", "expectIPs", "expectedIPs", "unexpectedIPs"];

    /// <param name="method">null — только проверка сервера, сеть компьютера не меняется.</param>
    public JsonObject Build(Source source, Method? method, Gate gate, bool ipv6, LogLevel level = LogLevel.Warning, bool visits = false)
    {
        var config = source.Config is { } ready ? FromSubscription(ready) : FromLink(source.Link!);
        var tag = EntryTag(source);
        var outbounds = (JsonArray)config["outbounds"]!;
        outbounds.Add(new JsonObject { ["tag"] = Direct, ["protocol"] = "freedom", ["streamSettings"] = new JsonObject { ["sockopt"] = new JsonObject { ["domainStrategy"] = "UseIPv4" } } });
        outbounds.Add(new JsonObject { ["tag"] = DnsOut, ["protocol"] = "dns" });
        // Прямые соединения привязаны к настоящей карте: так они не попадут обратно в наш адаптер и не пойдут по кругу.
        if (card != null && method != null) foreach (var direct in config.Objects("outbounds").Where(o => o.Text("protocol") == "freedom")) Socket(direct)["interface"] = card.Name;

        var (key, server) = Target(config);
        var rules = new JsonArray(new JsonObject { ["inboundTag"] = Json.List([CheckIn]), [key] = server });
        var inbounds = new JsonArray(Socks(CheckIn, gate.Check, gate, sniff: false));
        if (method == Method.SingBox)
        {
            inbounds.Add(Socks(tag, gate.Entry, gate, sniff: true));
            inbounds.Add(new JsonObject
            {
                ["tag"] = DnsIn, ["listen"] = "127.0.0.1", ["port"] = gate.Dns, ["protocol"] = "dokodemo-door",
                ["settings"] = new JsonObject { ["address"] = "1.1.1.1", ["port"] = 53, ["network"] = "tcp,udp" },
            });
            rules.Add(new JsonObject { ["inboundTag"] = Json.List([DnsIn]), ["outboundTag"] = DnsOut });
        }
        else if (method == Method.Xray)
        {
            var settings = new JsonObject
            {
                ["name"] = Net.Adapter, ["desc"] = "Deal", ["mtu"] = Net.Mtu,
                ["gateway"] = Json.List(ipv6 ? [Net.V4, Net.V6] : [Net.V4]),
                ["dns"] = Json.List(ipv6 ? [Net.Dns4, Net.Dns6] : [Net.Dns4]),
                ["autoSystemRoutingTable"] = Json.List(ipv6 ? ["0.0.0.0/0", "::/0"] : ["0.0.0.0/0"]),
                ["autoOutboundsInterface"] = "auto",
                ["autoSystemWfpBlockLeak"] = Json.List(["dns", "misconfigtun"]),
            };
            inbounds.Add(new JsonObject { ["tag"] = tag, ["port"] = 0, ["protocol"] = "tun", ["settings"] = settings, ["sniffing"] = Sniffing() });
            rules.Add(new JsonObject { ["inboundTag"] = Json.List([tag]), ["port"] = "53", ["outboundTag"] = DnsOut });
        }
        rules.Add(new JsonObject { ["ip"] = Json.List(Net.HomeV4.Concat(Net.HomeV6)), ["outboundTag"] = Direct });
        var routing = (JsonObject)config["routing"]!;
        var dns = (JsonObject)config["dns"]!;
        if (dns.Text("tag").Length == 0) dns["tag"] = Resolver;
        if (profile != null) foreach (var rule in ProfileRules(profile, dns, outbounds, key, server)) rules.Add(rule);
        if (dns["servers"] is JsonArray list && list.Any(s => (s is JsonObject o ? o.Text("address") : s?.ToString()) == NearDns))
            rules.Insert(1, new JsonObject { ["inboundTag"] = Json.List([dns.Text("tag")]), ["ip"] = Json.List([NearIp]), ["outboundTag"] = Direct });
        foreach (var rule in routing["rules"] as JsonArray ?? []) rules.Add(rule!.DeepClone());
        routing["rules"] = rules;

        config["inbounds"] = inbounds;
        config["log"] = new JsonObject { ["loglevel"] = level.ToString().ToLowerInvariant(), ["access"] = visits && level != LogLevel.None ? "" : "none" };
        return config;
    }

    /// <summary>Правила профиля в порядке силы: закрытое, через VPN, напрямую, затем всё остальное.</summary>
    private List<JsonObject> ProfileRules(RoutingProfile profile, JsonObject dns, JsonArray outbounds, string key, string server)
    {
        var result = new List<JsonObject>();
        List<string> Known(string[] list) => list.Select(Address.Core).Where(a => !IsGeo(a) || geo.Has(a)).ToList();
        void Add(string[] list, string field, string tag)
        {
            var all = Known(list);
            if (all.Where(a => !Address.IsIp(a)).ToList() is { Count: > 0 } sites) result.Add(new() { ["domain"] = Json.List(sites), [field] = tag });
            if (all.Where(Address.IsIp).ToList() is { Count: > 0 } ips) result.Add(new() { ["ip"] = Json.List(ips), [field] = tag });
        }
        if (Known(profile.Block).Count > 0) outbounds.Add(new JsonObject { ["tag"] = Block, ["protocol"] = "blackhole" });
        Add(profile.Block, "outboundTag", Block);
        Add(profile.Proxy, key, server);
        if (Known(profile.Direct).Where(a => !Address.IsIp(a)).ToList() is { Count: > 0 } near)
            // Адреса прямых сайтов узнаём у ближнего DNS: через VPN они указали бы на зарубежные серверы.
            ((JsonArray)dns["servers"]!).Insert(0, new JsonObject { ["address"] = NearDns, ["domains"] = Json.List(near), ["skipFallback"] = true });
        Add(profile.Direct, "outboundTag", Direct);
        if (profile.RestDirect)
        {
            // Сам DNS остаётся за VPN: зарубежные DNS напрямую часто закрыты.
            result.Add(new() { ["inboundTag"] = Json.List([dns.Text("tag")]), [key] = server });
            result.Add(new() { ["network"] = "tcp,udp", ["outboundTag"] = Direct });
        }
        else if (!profile.IsBuiltIn) result.Add(new() { ["network"] = "tcp,udp", [key] = server });
        return result;
    }

    public static JsonObject Socks(string tag, int port, Gate gate, bool sniff)
    {
        var entry = new JsonObject
        {
            ["tag"] = tag, ["listen"] = "127.0.0.1", ["port"] = port, ["protocol"] = "socks",
            ["settings"] = new JsonObject { ["auth"] = "password", ["users"] = new JsonArray(new JsonObject { ["user"] = gate.User, ["pass"] = gate.Password }), ["udp"] = true },
        };
        if (sniff) entry["sniffing"] = Sniffing();
        return entry;
    }

    private static JsonObject Sniffing() => new() { ["enabled"] = true, ["destOverride"] = Json.List(["http", "tls", "quic"]) };

    private static JsonObject FromLink(string link) => new()
    {
        ["dns"] = new JsonObject { ["servers"] = Json.List(["https://1.1.1.1/dns-query", "8.8.8.8"]), ["queryStrategy"] = "UseIPv4" },
        ["outbounds"] = new JsonArray(ShareLink.ToOutbound(link)),
        ["routing"] = new JsonObject
        {
            ["domainStrategy"] = "AsIs",
            ["rules"] = new JsonArray(new JsonObject { ["network"] = "tcp,udp", ["outboundTag"] = "proxy" }),
        },
    };

    /// <summary>Правила подписки могут ссылаться на свой входящий тег, поэтому наш вход берёт его себе.</summary>
    private static string EntryTag(Source source) =>
        source.Config is { } text && Json.Parse(text) is JsonObject config
        && config.Objects("inbounds").Select(i => i.Text("tag")).FirstOrDefault(t => t.Length > 0) is { } tag ? tag : "tun";

    /// <summary>Готовый конфиг: серверы, балансировка, DNS и правила остаются, входы заменяются своими.</summary>
    private JsonObject FromSubscription(string text)
    {
        var source = Json.Parse(text) as JsonObject ?? throw new Problem(Lang.Tr("Настройки сервера повреждены. Обновите подписку.", "Server settings are damaged. Refresh the subscription."));
        // Ядро работает с правами системы, поэтому берём только нужные разделы, а не всё, что прислали.
        var config = new JsonObject();
        foreach (var key in new[] { "routing", "dns", "observatory", "burstObservatory" }) if (source[key] is JsonObject part) config[key] = part.Copy();

        var routing = config["routing"] as JsonObject ?? [];
        routing["rules"] = new JsonArray(routing.Objects("rules").Select(r => WithKnownGeo(r.Copy())).OfType<JsonNode>().ToArray());
        config["routing"] = routing;
        config["outbounds"] = new JsonArray(source.Objects("outbounds").Select(o => (JsonNode)Clean(o)).ToArray());

        var dns = config["dns"] as JsonObject ?? new JsonObject { ["queryStrategy"] = "UseIPv4" };
        var servers = new JsonArray();
        foreach (var item in dns["servers"] as JsonArray ?? [])
        {
            // «localhost» — это DNS самой Windows, а он при включённом VPN вернётся сюда же по кругу.
            if (item is JsonObject server)
            {
                if (WithKnownGeo(server.Copy()) is not { } known) continue;
                if (IsNear(known.Text("address"))) known["address"] = NearDns;
                servers.Add(known);
            }
            else if (item is JsonValue value) servers.Add(IsNear(value.ToString()) ? NearDns : value.ToString());
        }
        if (servers.Count == 0) servers = Json.List(["https://1.1.1.1/dns-query", "8.8.8.8"]);
        dns["servers"] = servers;
        if (dns["hosts"] is JsonObject hosts)
            foreach (var key in hosts.Select(h => h.Key).ToList()) if (IsGeo(key) && !geo.Has(key)) hosts.Remove(key);
        config["dns"] = dns;
        return config;
    }

    /// <summary>DNS самой Windows и обычный DNS Яндекса: напрямую по порту 53 к ним при включённом VPN не пройти.</summary>
    private static bool IsNear(string server) => server is "localhost" or "77.88.8.8" or "77.88.8.1" or "tcp://77.88.8.8" or "udp://77.88.8.8";

    /// <summary>Чем в этом конфиге ходят через VPN: балансировщиком, если он есть, иначе первым сервером.</summary>
    private static (string Key, string Tag) Target(JsonObject config)
    {
        if (((JsonObject)config["routing"]!).Objects("balancers").FirstOrDefault()?.Text("tag") is { Length: > 0 } balancer) return ("balancerTag", balancer);
        var main = config.Objects("outbounds").FirstOrDefault(SubscriptionReader.IsServer) ?? throw new Problem(Lang.Tr("В настройках нет сервера. Обновите подписку.", "No server in the settings. Refresh the subscription."));
        if (main.Text("tag").Length == 0) main["tag"] = "proxy";
        return ("outboundTag", main.Text("tag"));
    }

    /// <summary>Правило без адресов, которых нет в базах. Если условий не осталось, убираем его: иначе оно поймало бы весь трафик.</summary>
    private JsonObject? WithKnownGeo(JsonObject rule)
    {
        foreach (var key in GeoKeys)
        {
            List<string> items;
            if (rule[key] is JsonArray list) items = list.OfType<JsonValue>().Select(v => v.ToString()).ToList();
            else if (rule[key] is JsonValue value) items = value.ToString().Split(',').Select(i => i.Trim()).ToList();
            else continue;
            var clean = items.Where(i => !IsGeo(i) || geo.Has(i)).ToList();
            if (clean.Count > 0 || items.Count == 0) rule[key] = Json.List(clean);
            else if (key.StartsWith("expect") || key.StartsWith("unexpect")) rule.Remove(key);
            else return null;
        }
        return rule;
    }

    private static bool IsGeo(string value) =>
        new[] { "geosite:", "geoip:", "ext:", "ext-domain:", "ext-ip:" }.Any(p => value.StartsWith(p, StringComparison.OrdinalIgnoreCase));

    /// <summary>
    /// Приводит сервер к записи, которую понимает новое ядро: поля из vnext и servers переезжают прямо в settings.
    /// Заодно убирает то, что заставило бы ядро писать и читать чужие файлы.
    /// </summary>
    public static JsonObject Clean(JsonObject source)
    {
        var outbound = source.Copy();
        if (outbound["settings"] is JsonObject settings)
            foreach (var key in new[] { "vnext", "servers" })
            {
                if (settings.Objects(key).FirstOrDefault() is not { } server) continue;
                settings.Remove(key);
                foreach (var (name, value) in server) if (name != "users") settings[name] = value?.DeepClone();
                foreach (var (name, value) in server.Objects("users").FirstOrDefault() ?? []) settings[name] = value?.DeepClone();
            }
        Strip(outbound);
        // Прямые соединения ищут адреса через DNS самого ядра, а не Windows.
        if (outbound.Text("protocol") == "freedom" && (outbound["settings"] as JsonObject)?.ContainsKey("domainStrategy") != true)
            Socket(outbound).TryAdd("domainStrategy", "UseIPv4");
        return outbound;
    }

    private static void Strip(JsonNode? node)
    {
        if (node is JsonObject item)
        {
            foreach (var key in new[] { "masterKeyLog", "certificateFile", "keyFile", "allowInsecure" }) item.Remove(key);
            foreach (var (_, value) in item) Strip(value);
        }
        else if (node is JsonArray list) foreach (var value in list) Strip(value);
    }

    public static JsonObject Socket(JsonObject outbound)
    {
        if (outbound["streamSettings"] is not JsonObject stream) outbound["streamSettings"] = stream = [];
        if (stream["sockopt"] is not JsonObject socket) stream["sockopt"] = socket = [];
        return socket;
    }

    // MARK: адреса серверов

    /// <summary>Домены серверов: их адреса нужно узнать до включения VPN.</summary>
    public static List<string> Hosts(JsonObject config) => Addresses(config).Where(a => !IPAddress.TryParse(a, out _)).Distinct().ToList();

    /// <summary>Готовые IP серверов: на них трафик должен идти мимо адаптера, иначе он пойдёт по кругу.</summary>
    public static List<string> Ips(JsonObject config) => Addresses(config).Where(a => IPAddress.TryParse(a, out _)).Distinct().ToList();

    /// <summary>Запоминает найденные адреса: ядру не придётся искать сервер через ещё не поднятый VPN.</summary>
    public static void Pin(JsonObject config, IReadOnlyDictionary<string, List<string>> found)
    {
        var dns = (JsonObject)config["dns"]!;
        if (dns["hosts"] is not JsonObject hosts) dns["hosts"] = hosts = [];
        foreach (var (host, ips) in found) if (ips.Count > 0) hosts["full:" + host] = Json.List(ips);
        foreach (var outbound in config.Objects("outbounds"))
            if (HostOf(outbound) is { } address && found.GetValueOrDefault(address) is { Count: > 0 }) Socket(outbound).TryAdd("domainStrategy", "UseIP");
    }

    private static IEnumerable<string> Addresses(JsonObject config) => config.Objects("outbounds").Select(HostOf).OfType<string>();

    private static string? HostOf(JsonObject outbound)
    {
        if (!SubscriptionReader.IsServer(outbound) || outbound["settings"] is not JsonObject settings) return null;
        var address = settings.Text("address");
        if (address.Length == 0 && settings.Objects("peers").FirstOrDefault()?.Text("endpoint") is { Length: > 0 } peer) address = peer[..Math.Max(0, peer.LastIndexOf(':'))];
        return address.Trim('[', ']') is { Length: > 0 } clean ? clean : null;
    }

}

/// <summary>Настройки sing-box: только ловит трафик и DNS компьютера и отдаёт их Xray. Все правила — в Xray.</summary>
public static class SingBoxConfig
{
    /// <param name="core">Имя программы ядра: её собственные соединения идут мимо адаптера.</param>
    public static JsonObject Build(Gate gate, IEnumerable<string> serverIps, bool ipv6, string core, LogLevel level = LogLevel.Warning)
    {
        var skip = Net.HomeV4.Concat(serverIps.Select(ip => ip.Contains(':') ? ip + "/128" : ip + "/32"));
        if (ipv6) skip = skip.Concat(Net.HomeV6);
        else skip = skip.Where(a => !a.Contains(':'));
        return new JsonObject
        {
            ["log"] = new JsonObject { ["level"] = level == LogLevel.Warning ? "warn" : level == LogLevel.None ? "error" : level.ToString().ToLowerInvariant(), ["timestamp"] = true },
            ["dns"] = new JsonObject
            {
                ["servers"] = new JsonArray(new JsonObject { ["type"] = "udp", ["tag"] = "xray", ["server"] = "127.0.0.1", ["server_port"] = gate.Dns }),
                ["final"] = "xray",
            },
            ["inbounds"] = new JsonArray(new JsonObject
            {
                ["type"] = "tun", ["tag"] = "tun", ["interface_name"] = Net.Adapter, ["mtu"] = Net.Mtu, ["stack"] = "gvisor",
                ["address"] = Json.List(ipv6 ? [Net.V4, Net.V6] : [Net.V4]),
                ["auto_route"] = true, ["strict_route"] = true, ["route_exclude_address"] = Json.List(skip.Distinct()),
            }),
            ["outbounds"] = new JsonArray(
                new JsonObject { ["type"] = "socks", ["tag"] = "xray", ["server"] = "127.0.0.1", ["server_port"] = gate.Entry, ["version"] = "5", ["username"] = gate.User, ["password"] = gate.Password },
                new JsonObject { ["type"] = "direct", ["tag"] = "direct" }),
            ["route"] = new JsonObject
            {
                ["auto_detect_interface"] = true,
                ["rules"] = new JsonArray(
                    new JsonObject { ["process_name"] = Json.List([core]), ["outbound"] = "direct" },
                    new JsonObject { ["port"] = 53, ["action"] = "hijack-dns" }),
                ["final"] = "xray",
            },
        };
    }
}
