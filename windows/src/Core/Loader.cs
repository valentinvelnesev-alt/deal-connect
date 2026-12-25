using System.Net;

namespace DealConnect;

public sealed record Device(string Id, string Model, string System);

/// <summary>Загружает подписку. Приложение работает только с подписками Deal.</summary>
public static class SubscriptionLoader
{
    private static readonly string[] Ours = ["sub.vpndeal.icu"];
    private const int MaxSize = 12_000_000;

    /// <summary>Находит нашу ссылку в любом тексте, в том числе внутри dealconnect://add/…</summary>
    public static string Link(string text)
    {
        var clean = text.Trim();
        if (!clean.Contains("https://", StringComparison.OrdinalIgnoreCase)) clean = Uri.UnescapeDataString(clean);
        var start = clean.IndexOf("https://", StringComparison.OrdinalIgnoreCase);
        var foreign = new Problem(Lang.Tr("Подходит только подписка Deal VPN. Скопируйте её в личном кабинете.", "Only Deal VPN subscriptions work here. Copy the link from your account."));
        var bad = new Problem(Lang.Tr("Это не похоже на ссылку подписки.", "This does not look like a subscription link."));
        if (start < 0) throw clean.Contains("://") ? foreign : bad;
        var tail = new string(clean[start..].TakeWhile(c => !char.IsWhiteSpace(c) && !"<>\"'".Contains(c)).ToArray());
        if (!Uri.TryCreate(tail, UriKind.Absolute, out var uri)) throw bad;
        if (!Ours.Contains(uri.Host.ToLowerInvariant()) || uri.UserInfo.Length > 0 || !uri.IsDefaultPort) throw foreign;
        if (uri.AbsolutePath.Length < 2) throw bad;
        return uri.ToString();
    }

    public static async Task<Subscription> Load(string link, Device device, string agent)
    {
        // Чужие настройки прокси в Windows не должны мешать загрузке, а переходы проверяем сами:
        // номер устройства не должен уйти на чужой адрес.
        using var http = new HttpClient(new SocketsHttpHandler
        {
            UseProxy = false, AllowAutoRedirect = false, ConnectTimeout = TimeSpan.FromSeconds(12), AutomaticDecompression = DecompressionMethods.All,
        }) { Timeout = TimeSpan.FromSeconds(30), MaxResponseContentBufferSize = MaxSize };
        var address = new Uri(link);
        try
        {
            for (var hop = 0; hop < 4; hop++)
            {
                using var request = new HttpRequestMessage(HttpMethod.Get, address);
                // Панель выбирает формат ответа по имени приложения и знает Happ, поэтому представляемся совместимо.
                request.Headers.TryAddWithoutValidation("User-Agent", agent);
                request.Headers.TryAddWithoutValidation("x-hwid", device.Id);
                request.Headers.TryAddWithoutValidation("x-device-os", "Windows");
                request.Headers.TryAddWithoutValidation("x-ver-os", Plain(device.System));
                request.Headers.TryAddWithoutValidation("x-device-model", Plain(device.Model));
                using var answer = await http.SendAsync(request);
                var code = (int)answer.StatusCode;
                if (code is >= 300 and < 400 && answer.Headers.Location is { } next)
                {
                    address = new Uri(address, next);
                    if (address.Scheme != "https" || !Ours.Contains(address.Host.ToLowerInvariant())) throw new Problem(Lang.Tr("Сервер подписок ответил неожиданно. Попробуйте позже.", "Unexpected answer from the subscription server. Try later."));
                    continue;
                }
                var headers = answer.Headers.Concat(answer.Content.Headers).ToDictionary(h => h.Key.ToLowerInvariant(), h => h.Value.First());
                if (new[] { "x-hwid-max-devices-reached", "x-hwid-limit" }.Any(h => headers.GetValueOrDefault(h, "").Equals("true", StringComparison.OrdinalIgnoreCase)))
                    throw new Problem(Lang.Tr("Занят лимит устройств. Удалите лишнее в личном кабинете.", "Device limit reached. Remove one in your account."));
                if (code == 404) throw new Problem(Lang.Tr("Подписка не найдена. Скопируйте ссылку ещё раз.", "Subscription not found. Copy the link again."));
                if (code != 200) throw new Problem(Lang.Tr($"Сервер подписок не ответил (код {code}). Попробуйте позже.", $"The subscription server did not answer (code {code}). Try later."));
                var body = await answer.Content.ReadAsStringAsync();
                var kept = new System.Text.Json.Nodes.JsonObject { ["body"] = body, ["time"] = DateTimeOffset.UtcNow.ToUnixTimeSeconds() };
                foreach (var name in new[] { "subscription-userinfo", "support-url", "profile-update-interval" }) if (headers.TryGetValue(name, out var value)) kept[name] = value;
                var result = Restore(kept.ToJsonString(Json.Plain))!;
                if (result.Real.Count == 0) throw new Problem(result.IsExpired(DateTimeOffset.UtcNow) ? Lang.Tr("Подписка закончилась. Продлите её в личном кабинете.", "Subscription ended. Renew it in your account.") : result.Notice ?? Lang.Tr("В подписке пока нет серверов.", "No servers in this subscription yet."));
                return result;
            }
            throw new Problem(Lang.Tr("Сервер подписок ответил неожиданно. Попробуйте позже.", "Unexpected answer from the subscription server. Try later."));
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException)
        {
            throw new Problem(Lang.Tr("Нет связи с сервером подписок. Проверьте интернет.", "Can't reach the subscription server. Check your internet."));
        }
    }

    /// <summary>Собирает подписку из сохранённого ответа сервера.</summary>
    public static Subscription? Restore(string raw)
    {
        if (Json.Parse(raw) is not System.Text.Json.Nodes.JsonObject json) return null;
        var headers = json.Where(p => p.Key != "body" && p.Value != null).ToDictionary(p => p.Key, p => p.Value!.ToString());
        return SubscriptionReader.Read(json.Text("body"), headers) with { Raw = raw, Updated = DateTimeOffset.FromUnixTimeSeconds(long.TryParse(json.Text("time"), out var time) ? time : 0) };
    }

    /// <summary>В заголовках разрешены только простые символы.</summary>
    private static string Plain(string text) => new string(text.Where(c => c is >= ' ' and <= '~').ToArray()).Trim() is { Length: > 0 } clean ? clean : "Windows PC";
}
