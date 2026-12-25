using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace DealConnect;

/// <summary>Ошибка, текст которой показываем прямо на экране.</summary>
public class Problem(string message) : Exception(message);

/// <summary>Откуда ядро берёт настройки сервера: ссылка (vless://…) или готовый конфиг Xray из подписки.</summary>
public sealed record Source(string? Link, string? Config);

public sealed partial record Server(string Name, int Choices, string Host, int Port, Source Source)
{
    /// <summary>Двухбуквенный код страны из флага в начале названия.</summary>
    public string? Country => Split(Name).Country;
    public string Title => Split(Name).Tail.Replace("->", "→") is { Length: > 0 } title ? title : Host;
    /// <summary>Пояснение под названием.</summary>
    public string? Detail => Choices < 2 ? null
        // Название уже говорит про автовыбор: второй раз не повторяем.
        : Title.Contains("автовыбор", StringComparison.OrdinalIgnoreCase) || Title.Contains("auto", StringComparison.OrdinalIgnoreCase) ? $"{Choices} {Lang.Servers(Choices)}"
        : Lang.Tr($"Автовыбор из {Choices}", $"Best of {Choices}");
    /// <summary>Не меняется при обновлении подписки, поэтому выбранный сервер не сбивается.</summary>
    public string Id => $"{Name}|{Host}|{Port}";

    /// <summary>Подпись среди серверов, например «Вкл. при белых списках 👇»: подключиться к ней нельзя.</summary>
    public bool IsLabel => Country == null && (Pointer().IsMatch(Title) || SwitchOn().IsMatch(Title));

    /// <summary>Панель присылает такие строки вместо серверов, когда подписка закончилась или занят лимит устройств.</summary>
    public bool IsNotice => Host is "" or "0.0.0.0" or "127.0.0.1" || Port <= 1;

    [GeneratedRegex("(👇|⬇|🔽|↓)\uFE0F?(🏻|🏼|🏽|🏾|🏿)?\\s*$")] private static partial Regex Pointer();
    [GeneratedRegex("^вкл\\S*\\s+при\\s", RegexOptions.IgnoreCase)] private static partial Regex SwitchOn();

    private static (string? Country, string Tail) Split(string name)
    {
        var clean = name.Trim();
        if (clean.Length < 4 || !char.IsSurrogatePair(clean, 0) || !char.IsSurrogatePair(clean, 2)) return (null, clean);
        int first = char.ConvertToUtf32(clean, 0), second = char.ConvertToUtf32(clean, 2);
        if (first is < 0x1F1E6 or > 0x1F1FF || second is < 0x1F1E6 or > 0x1F1FF) return (null, clean);
        var code = $"{(char)(first - 127397)}{(char)(second - 127397)}";
        return (code, clean[4..].Trim(' ', '|', '-', '–', '—', '·', '\t', '\u00A0'));
    }
}

public sealed record Subscription(IReadOnlyList<Server> Servers, string? Notice, DateTimeOffset? Expires, long Used, long Limit, string? Support = null, int RefreshHours = 12)
{
    public IReadOnlyList<Server> Real { get; } = Servers.Where(s => !s.IsLabel).ToList();
    public bool IsExpired(DateTimeOffset now) => Expires is { } end && end <= now;
    /// <summary>Ответ сервера как есть: из него подписка восстанавливается без интернета.</summary>
    public string? Raw { get; init; }
    public DateTimeOffset Updated { get; init; }
    public bool IsStale => DateTimeOffset.UtcNow - Updated > TimeSpan.FromHours(RefreshHours);
    public int? DaysLeft => Expires is { } end ? Math.Max(0, (int)Math.Ceiling((end - DateTimeOffset.UtcNow).TotalDays)) : null;
}

/// <summary>Читает ответ панели: список ссылок, его же в base64 или готовые конфиги Xray в JSON.</summary>
public static class SubscriptionReader
{
    private static readonly HashSet<string> Kinds =
        ["vless", "vmess", "trojan", "ss", "shadowsocks", "hysteria2", "hy2", "hysteria", "wireguard"];

    /// <summary>Ключи headers — в нижнем регистре.</summary>
    public static Subscription Read(string body, IReadOnlyDictionary<string, string> headers)
    {
        var all = Servers(body);
        var real = all.Where(s => !s.IsNotice).ToList();
        var info = UserInfo(headers.GetValueOrDefault("subscription-userinfo"));
        var expire = info.GetValueOrDefault("expire");
        var notice = real.Count == 0 ? string.Join("\n", all.Select(s => s.Title)) : "";
        return new(real, notice.Length > 0 ? notice : null,
            expire > 0 ? DateTimeOffset.FromUnixTimeSeconds(expire) : null,
            info.GetValueOrDefault("upload") + info.GetValueOrDefault("download"), info.GetValueOrDefault("total"),
            // Поддержку открываем только в Telegram: ссылка приходит с сервера.
            headers.GetValueOrDefault("support-url") is { } help && help.StartsWith("https://t.me/") ? help : null,
            int.TryParse(headers.GetValueOrDefault("profile-update-interval"), out var hours) ? Math.Clamp(hours, 1, 48) : 12);
    }

    public static List<Server> Servers(string body)
    {
        var text = body.Trim().TrimStart('\uFEFF');
        if (!text.Contains("://") && !IsJson(text) && Base64(text) is { } plain) text = plain.Trim();
        var found = IsJson(text) ? FromJson(text) : text.Split('\n').Select(FromLink).OfType<Server>();
        return found.DistinctBy(s => s.Id).ToList();
    }

    public static bool IsServer(JsonObject outbound) => Kinds.Contains(outbound.Text("protocol"));

    private static bool IsJson(string text) => text.StartsWith('[') || text.StartsWith('{');

    private static Server? FromLink(string raw)
    {
        var line = raw.Trim();
        var split = line.IndexOf("://", StringComparison.Ordinal);
        if (split < 0) return null;
        var scheme = line[..split].ToLowerInvariant();
        if (!Kinds.Contains(scheme)) return null;
        var rest = line[(split + 3)..];

        if (scheme == "vmess" && Base64(rest) is { } plain)
        {
            if (Json.Parse(plain) is not JsonObject item) return null;
            var add = item.Text("add");
            if (add.Length == 0 || !int.TryParse(item.Text("port"), out var place)) return null;
            return new(item.Text("ps") is { Length: > 0 } ps ? ps : add, 0, add, place, new(line, null));
        }
        if (ShareLink.Place(scheme, rest) is not var (host, port)) return null;
        var hash = rest.IndexOf('#');
        var name = hash < 0 ? "" : Uri.UnescapeDataString(rest[(hash + 1)..]);
        return new(name.Length > 0 ? name : host, 0, host, port, new(line, null));
    }

    private static IEnumerable<Server> FromJson(string text)
    {
        var root = Json.Parse(text);
        var items = root is JsonArray list ? list.OfType<JsonObject>().ToList() : root is JsonObject one ? [one] : [];
        for (var i = 0; i < items.Count; i++)
        {
            var item = items[i];
            var servers = item.Objects("outbounds").Where(IsServer).ToList();
            if (servers.Count == 0) continue;
            var settings = servers[0]["settings"] as JsonObject ?? [];
            var place = settings.Objects("vnext").Concat(settings.Objects("servers")).FirstOrDefault() ?? settings;
            var balanced = item["routing"] is JsonObject routing && routing.Objects("balancers").Any();
            yield return new(item.Text("remarks") is { Length: > 0 } name ? name : $"Сервер {i + 1}",
                balanced && servers.Count > 1 ? servers.Count : 0,
                place.Text("address"), int.TryParse(place.Text("port"), out var port) ? port : 0, new(null, item.ToJsonString()));
        }
    }

    private static Dictionary<string, long> UserInfo(string? header)
    {
        var result = new Dictionary<string, long>();
        foreach (var part in (header ?? "").Split(';'))
        {
            var pair = part.Split('=', 2);
            // Панель может прислать дробное число, поэтому лишнее отбрасываем.
            if (pair.Length == 2 && long.TryParse(pair[1].Trim().Split('.')[0], out var value)) result[pair[0].Trim().ToLowerInvariant()] = value;
        }
        return result;
    }

    /// <summary>Любая запись base64: обычная, для ссылок, без дополнения, с переносами строк.</summary>
    public static string? Base64(string value)
    {
        var clean = new StringBuilder(value.Length + 3);
        foreach (var c in value)
        {
            if (char.IsWhiteSpace(c) || c == '=') continue;
            clean.Append(c switch { '-' => '+', '_' => '/', _ => c });
        }
        if (clean.Length % 4 == 1) clean.Length--;
        clean.Append('=', (4 - clean.Length % 4) % 4);
        try
        {
            var text = new UTF8Encoding(false, true).GetString(Convert.FromBase64String(clean.ToString()));
            return text.Length > 0 ? text : null;
        }
        catch (Exception e) when (e is FormatException or ArgumentException) { return null; }
    }
}

/// <summary>Короткие помощники для чтения чужого JSON: неподходящие значения просто пропускаются.</summary>
public static class Json
{
    public static readonly JsonSerializerOptions Plain = new() { Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    public static JsonNode? Parse(string text)
    {
        try { return JsonNode.Parse(text, null, new JsonDocumentOptions { AllowTrailingCommas = true, CommentHandling = JsonCommentHandling.Skip }); }
        catch (JsonException) { return null; }
    }

    public static string Text(this JsonObject node, string key) =>
        node[key] is JsonValue value ? value.GetValueKind() == JsonValueKind.String ? value.GetValue<string>() : value.ToJsonString() : "";

    public static IEnumerable<JsonObject> Objects(this JsonObject node, string key) =>
        node[key] is JsonArray list ? list.OfType<JsonObject>() : [];

    public static JsonArray List(IEnumerable<string> items) => new(items.Select(i => (JsonNode)i).ToArray());

    public static T Copy<T>(this T node) where T : JsonNode => (T)node.DeepClone();
}
