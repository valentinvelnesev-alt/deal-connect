using System.Globalization;
using System.Net;
using System.Text;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace DealConnect;

/// <summary>
/// Профиль маршрутизации: какие адреса идут мимо VPN, какие через него, какие закрыты.
/// Адреса хранятся так, как их видит человек: vk.com, 10.0.0.0/8, geosite:category-ru.
/// </summary>
public sealed partial record RoutingProfile(string Id, string Name, bool RestDirect, string[] Direct, string[] Proxy, string[] Block)
{
    public const string Russia = "russia", Ads = "ads", LinkStart = "dealconnect://routing/add/";

    public static readonly RoutingProfile[] BuiltIn =
    [
        new(Russia, "", false, ["domain:ru", "domain:su", "domain:xn--p1ai", "geosite:category-ru"], [], []),
        new(Ads, "", false, [], [], ["geosite:category-ads-all"]),
    ];

    public bool IsBuiltIn => Id is Russia or Ads;
    public string Title => Id switch
    {
        Russia => Lang.Tr("Россия без VPN", "Russia without VPN"),
        Ads => Lang.Tr("Без рекламы", "No ads"),
        _ => Name.Trim().Length > 0 ? Name : Lang.Tr("Без названия", "Untitled"),
    };

    public static RoutingProfile Fresh(string name = "") => new(Guid.NewGuid().ToString("N"), name, false, [], [], []);

    /// <summary>Ссылка для обмена. Поля называются так же, как в других клиентах, поэтому профиль можно перенести и туда.</summary>
    public string ToLink()
    {
        var json = new JsonObject { ["Name"] = Name, ["GlobalProxy"] = RestDirect ? "false" : "true" };
        foreach (var (key, list) in new[] { ("Direct", Direct), ("Proxy", Proxy), ("Block", Block) })
        {
            json[key + "Sites"] = Json.List(list.Where(a => !Address.IsIp(a)).Select(Address.Core));
            json[key + "Ip"] = Json.List(list.Where(Address.IsIp));
        }
        return LinkStart + Convert.ToBase64String(Encoding.UTF8.GetBytes(json.ToJsonString(Json.Plain))).TrimEnd('=').Replace('+', '-').Replace('/', '_');
    }

    public static bool IsLink(string text) => LinkShape().IsMatch(text.Trim());
    [GeneratedRegex("^[a-z0-9]+://routing/", RegexOptions.IgnoreCase)] private static partial Regex LinkShape();

    /// <summary>Понимает нашу ссылку, такую же ссылку другого клиента и просто JSON профиля.</summary>
    public static RoutingProfile? Import(string text)
    {
        var body = text.Trim();
        if (body.Length > 400_000) return null;
        if (!body.StartsWith('{'))
        {
            if (!IsLink(body)) return null;
            var code = body.Split('?', '#')[0];
            var add = code.IndexOf("add/", StringComparison.OrdinalIgnoreCase);
            code = add >= 0 ? code[(add + 4)..] : code[(code.LastIndexOf('/') + 1)..];
            if (SubscriptionReader.Base64(Uri.UnescapeDataString(code)) is not { } plain) return null;
            body = plain;
        }
        if (Json.Parse(body) is not JsonObject json) return null;
        string[] List(params string[] keys) => keys.SelectMany(k => json[k] is JsonArray a ? a.OfType<JsonValue>().Select(v => v.ToString()) : []).Select(Address.Clean).OfType<string>().Distinct().ToArray();
        var name = json.Text("Name") is { Length: > 0 } n ? n : json.Text("name");
        var profile = Fresh(name[..Math.Min(60, name.Length)]) with
        {
            RestDirect = json.Text("GlobalProxy").Equals("false", StringComparison.OrdinalIgnoreCase),
            Direct = List("DirectSites", "DirectIp"), Proxy = List("ProxySites", "ProxyIp"), Block = List("BlockSites", "BlockIp"),
        };
        return json.ContainsKey("GlobalProxy") || profile.Direct.Length + profile.Proxy.Length + profile.Block.Length > 0 ? profile : null;
    }
}

/// <summary>Один адрес в списке профиля.</summary>
public static partial class Address
{
    private static readonly string[] Kinds = ["domain:", "full:", "keyword:", "regexp:", "geosite:"];

    public static bool IsIp(string value) => value.StartsWith("geoip:") || !Kinds.Any(value.StartsWith) && (IsV4(value) || value.Contains(':'));

    /// <summary>Запись для ядра. Просто vk.com для него — любое совпадение в середине адреса, поэтому уточняем.</summary>
    public static string Core(string value) => IsIp(value) || Kinds.Any(value.StartsWith) ? value : "domain:" + value;

    /// <summary>Приводит введённое к одному виду или возвращает null, если это не адрес.</summary>
    public static string? Clean(string raw)
    {
        var text = raw.Trim().TrimEnd(',', ';');
        if (text.Length is 0 or > 500) return null;
        if (Kinds.Append("geoip:").FirstOrDefault(k => text.StartsWith(k, StringComparison.OrdinalIgnoreCase)) is { } kind)
        {
            var value = text[kind.Length..].Trim();
            switch (kind)
            {
                case "regexp:":
                    try { _ = new Regex(value); return value.Length > 0 ? kind + value : null; } catch (ArgumentException) { return null; }
                case "keyword:": return value.Length > 0 && !value.Any(char.IsWhiteSpace) ? kind + value.ToLowerInvariant() : null;
                case "geosite:" or "geoip:": return GeoName().IsMatch(value.ToLowerInvariant()) ? kind + value.ToLowerInvariant() : null;
                default: return Site(value) is { } site ? kind + site : null;
            }
        }
        if (IsV4(text) || IsV6(text)) return text.ToLowerInvariant();
        var start = text.IndexOf("://", StringComparison.Ordinal);
        if (start >= 0) text = text[(start + 3)..];
        text = text.Split('/', '?')[0];
        if (text.Count(c => c == ':') == 1) text = text.Split(':')[0];
        if (text.StartsWith("*.")) text = text[2..];
        // «.ru» означает всю зону.
        if (text.StartsWith('.')) return Site(text[1..]) is { } zone ? "domain:" + zone : null;
        // Зон из одних цифр не бывает: 300.1.1.1 или 10.0.0.0/40 — это IP с ошибкой.
        return Site(text) is { } name && name.Contains('.') && !name[(name.LastIndexOf('.') + 1)..].All(char.IsAsciiDigit) ? name : null;
    }

    private static string? Site(string value)
    {
        try { return new IdnMapping().GetAscii(value.ToLowerInvariant()) is { Length: <= 253 } name && Domain().IsMatch(name) ? name : null; }
        catch (ArgumentException) { return Domain().IsMatch(value) && value.Length <= 253 ? value.ToLowerInvariant() : null; }
    }

    private static bool IsV4(string value)
    {
        var pair = value.Split('/');
        var parts = pair[0].Split('.');
        return pair.Length <= 2 && parts.Length == 4 && parts.All(p => p.Length is >= 1 and <= 3 && p.All(char.IsAsciiDigit) && int.Parse(p) <= 255)
            && (pair.Length == 1 || int.TryParse(pair[1], NumberStyles.None, null, out var size) && size <= 32);
    }

    private static bool IsV6(string value)
    {
        var pair = value.Split('/');
        return pair.Length <= 2 && pair[0].Count(c => c == ':') >= 2 && !pair[0].Contains('%') && IPAddress.TryParse(pair[0], out _)
            && (pair.Length == 1 || int.TryParse(pair[1], NumberStyles.None, null, out var size) && size <= 128);
    }

    [GeneratedRegex("^!?[a-z0-9_@!.-]+$")] private static partial Regex GeoName();
    [GeneratedRegex("^[a-z0-9_-]+(\\.[a-z0-9_-]+)*$")] private static partial Regex Domain();
}
