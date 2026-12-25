using System.Text.Json.Nodes;

namespace DealConnect;

/// <summary>
/// Превращает ссылку сервера в настройки ядра. Поля названы так, как их принимает Xray 26.12:
/// адрес и ключ лежат прямо в settings, старую запись vnext/servers ядро отвергает.
/// </summary>
public static class ShareLink
{
    /// <summary>Адрес и порт. Логин может содержать любые символы, поэтому адрес берём после последней @.</summary>
    public static (string Host, int Port)? Place(string scheme, string rest)
    {
        var place = rest.Split('#')[0].Split('?')[0].Split('/')[0];
        // В старых ссылках ss всё закодировано целиком, и base64 сам может содержать «/».
        if (scheme == "ss" && !place.Contains('@')) place = SubscriptionReader.Base64(rest.Split('#')[0].Split('?')[0]) ?? "";
        place = place[(place.LastIndexOf('@') + 1)..];
        var colon = place.EndsWith(']') ? -1 : place.LastIndexOf(':');
        var host = (colon < 0 ? place : place[..colon]).Trim('[', ']');
        var digits = colon < 0 ? "" : new string(place[(colon + 1)..].TakeWhile(char.IsAsciiDigit).ToArray());
        if (!int.TryParse(digits, out var port))
        {
            if (scheme is not ("hysteria2" or "hy2")) return null;
            port = 443;
        }
        return host.Length == 0 || port is < 0 or > 65535 ? null : (host, port);
    }

    public static JsonObject ToOutbound(string link)
    {
        var line = link.Trim();
        var split = line.IndexOf("://", StringComparison.Ordinal);
        if (split < 0) throw Unsupported();
        var scheme = line[..split].ToLowerInvariant();
        var rest = line[(split + 3)..].Split('#')[0];
        if (scheme == "vmess" && SubscriptionReader.Base64(rest) is { } plain && Json.Parse(plain) is JsonObject old) return OldVmess(old);
        if (Place(scheme, rest) is not var (host, port)) throw Unsupported();

        var question = rest.IndexOf('?');
        var query = Query(question < 0 ? "" : rest[(question + 1)..]);
        var head = (question < 0 ? rest : rest[..question]).TrimEnd('/');
        if (scheme == "ss" && !head.Contains('@')) head = SubscriptionReader.Base64(head) ?? "";
        var at = head.LastIndexOf('@');
        var user = at < 0 ? "" : head[..at];
        var settings = new JsonObject { ["address"] = host, ["port"] = port };

        switch (scheme)
        {
            case "vless":
                settings["id"] = Uri.UnescapeDataString(user);
                settings["encryption"] = query("encryption") is { Length: > 0 } encryption ? encryption : "none";
                if (query("flow") is { Length: > 0 } flow) settings["flow"] = flow;
                break;
            case "vmess":
                settings["id"] = Uri.UnescapeDataString(user);
                settings["security"] = query("encryption") is { Length: > 0 } cipher ? cipher : "auto";
                break;
            case "trojan":
                settings["password"] = Uri.UnescapeDataString(user);
                break;
            case "ss":
                var pair = user.Contains(':') ? user : SubscriptionReader.Base64(Uri.UnescapeDataString(user)) ?? "";
                var colon = pair.IndexOf(':');
                if (colon <= 0) throw Unsupported();
                var encoded = user.Contains(':') && rest.Contains('@');
                settings["method"] = encoded ? Uri.UnescapeDataString(pair[..colon]) : pair[..colon];
                settings["password"] = encoded ? Uri.UnescapeDataString(pair[(colon + 1)..]) : pair[(colon + 1)..];
                break;
            case "hysteria2" or "hy2":
                settings["version"] = 2;
                return Outbound("hysteria", settings, Hysteria(Uri.UnescapeDataString(user), query));
            default: throw Unsupported();
        }
        return Outbound(scheme == "ss" ? "shadowsocks" : scheme, settings, Stream(query));
    }

    private static Problem Unsupported() => new("Этот сервер не поддерживается. Выберите другой.");

    private static JsonObject Outbound(string protocol, JsonObject settings, JsonObject stream) =>
        new() { ["tag"] = "proxy", ["protocol"] = protocol, ["settings"] = settings, ["streamSettings"] = stream };

    private static Func<string, string> Query(string text)
    {
        var values = new Dictionary<string, string>();
        foreach (var part in text.Split('&'))
        {
            var pair = part.Split('=', 2);
            if (pair.Length == 2) values.TryAdd(pair[0], Uri.UnescapeDataString(pair[1].Replace('+', ' ')));
        }
        return key => values.GetValueOrDefault(key, "");
    }

    private static JsonObject Stream(Func<string, string> query)
    {
        var network = query("type") is { Length: > 0 } type ? type : "raw";
        var stream = new JsonObject { ["network"] = network };
        string path = query("path"), host = query("host");
        switch (network)
        {
            case "raw" or "tcp":
                if (query("headerType") == "http")
                {
                    var request = new JsonObject();
                    if (path.Length > 0) request["path"] = Json.List(path.Split(','));
                    if (host.Length > 0) request["headers"] = new JsonObject { ["Host"] = Json.List(host.Split(',')) };
                    stream["rawSettings"] = new JsonObject { ["header"] = new JsonObject { ["type"] = "http", ["request"] = request } };
                }
                break;
            case "ws" or "websocket": stream["wsSettings"] = new JsonObject { ["path"] = path, ["host"] = host }; break;
            case "httpupgrade": stream["httpupgradeSettings"] = new JsonObject { ["path"] = path, ["host"] = host }; break;
            case "grpc" or "gun":
                stream["network"] = "grpc";
                stream["grpcSettings"] = new JsonObject { ["serviceName"] = query("serviceName"), ["authority"] = query("authority"), ["multiMode"] = query("mode") == "multi" };
                break;
            case "xhttp" or "splithttp":
                stream["network"] = "xhttp";
                var xhttp = new JsonObject { ["path"] = path, ["host"] = host };
                if (query("mode") is { Length: > 0 } mode) xhttp["mode"] = mode;
                if (Json.Parse(query("extra") is { Length: > 0 } extra ? extra : "null") is JsonObject more) xhttp["extra"] = more;
                stream["xhttpSettings"] = xhttp;
                break;
            case "kcp" or "mkcp": break;
            default: throw Unsupported();
        }
        if (query("fm") is { Length: > 0 } mask && Json.Parse(mask) is JsonObject final) stream["finalmask"] = final;
        Security(stream, query, query("security"));
        return stream;
    }

    private static void Security(JsonObject stream, Func<string, string> query, string kind)
    {
        void Put(JsonObject to, string field, string key) { if (query(key) is { Length: > 0 } value) to[field] = value; }
        var items = new JsonObject();
        Put(items, "serverName", "sni");
        Put(items, "fingerprint", "fp");
        if (kind == "tls")
        {
            // Пропуск проверки сертификата (allowInsecure) новое ядро не принимает, поэтому не передаём его вовсе.
            if (query("alpn") is { Length: > 0 } alpn) items["alpn"] = Json.List(alpn.Split(','));
            Put(items, "echConfigList", "ech");
            Put(items, "pinnedPeerCertSha256", "pcs");
            Put(items, "verifyPeerCertByName", "vcn");
            stream["security"] = "tls";
            stream["tlsSettings"] = items;
        }
        else if (kind == "reality")
        {
            if (!items.ContainsKey("fingerprint")) items["fingerprint"] = "chrome";
            Put(items, "publicKey", "pbk");
            Put(items, "shortId", "sid");
            Put(items, "spiderX", "spx");
            Put(items, "mldsa65Verify", "pqv");
            stream["security"] = "reality";
            stream["realitySettings"] = items;
        }
    }

    private static JsonObject Hysteria(string auth, Func<string, string> query)
    {
        var stream = new JsonObject { ["network"] = "hysteria", ["hysteriaSettings"] = new JsonObject { ["version"] = 2, ["auth"] = auth } };
        Security(stream, query, "tls");
        if (query("obfs") == "salamander")
            stream["finalmask"] = new JsonObject { ["udp"] = new JsonArray(new JsonObject { ["type"] = "salamander", ["settings"] = new JsonObject { ["password"] = query("obfs-password") } }) };
        return stream;
    }

    private static JsonObject OldVmess(JsonObject item)
    {
        var tls = item.Text("tls");
        var query = new Dictionary<string, string>
        {
            ["type"] = item.Text("net") is { Length: > 0 } net ? net : "tcp", ["headerType"] = item.Text("type"), ["path"] = item.Text("path"),
            ["serviceName"] = item.Text("path"), ["mode"] = item.Text("type"), ["host"] = item.Text("host"), ["sni"] = item.Text("sni"),
            ["fp"] = item.Text("fp"), ["alpn"] = item.Text("alpn"), ["security"] = tls,
        };
        if (!int.TryParse(item.Text("port"), out var port)) throw Unsupported();
        return Outbound("vmess", new JsonObject
        {
            ["address"] = item.Text("add"), ["port"] = port, ["id"] = item.Text("id"), ["security"] = item.Text("scy") is { Length: > 0 } scy ? scy : "auto",
        }, Stream(key => query.GetValueOrDefault(key, "")));
    }
}
