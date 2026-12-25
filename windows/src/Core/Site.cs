using System.Diagnostics;
using System.Net;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace DealConnect;

/// <summary>Устройство в подписке. Id — короткая метка от кабинета, а не настоящий номер устройства.</summary>
public sealed record Slot(string Id, string Name, string System, bool IsThis);
public sealed record DeviceList(IReadOnlyList<Slot> Devices, int Limit);

/// <summary>Устройства подписки через личный кабинет. Войти не нужно: хватает ссылки подписки и номера этого компьютера.</summary>
public static class DevicesApi
{
    private const string Url = "https://lk.dealands.com/api/app/devices";

    /// <param name="remove">Метка устройства, которое нужно удалить. В ответ приходит новый список.</param>
    public static async Task<DeviceList> Ask(string link, string hwid, string? remove)
    {
        var body = new JsonObject { ["subscription"] = Token(link), ["hwid"] = hwid };
        if (remove != null) body["remove"] = remove;
        try
        {
            using var http = Web.Client(30);
            using var answer = await http.PostAsJsonAsync(Url, body);
            if (answer.StatusCode == HttpStatusCode.Forbidden) throw new Problem(Lang.Tr("Обновите подписку и попробуйте ещё раз.", "Refresh the subscription and try again."));
            if (answer.StatusCode != HttpStatusCode.OK || Json.Parse(await answer.Content.ReadAsStringAsync()) is not JsonObject json)
                throw new Problem(Lang.Tr("Кабинет не ответил. Попробуйте позже.", "The account server did not answer. Try again later."));
            return Read(json);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException)
        {
            throw new Problem(Lang.Tr("Нет связи с личным кабинетом. Проверьте интернет.", "Can't reach the account server. Check your internet."));
        }
    }

    public static string Token(string link) => link.Split('?', '#')[0].TrimEnd('/') is var clean ? clean[(clean.LastIndexOf('/') + 1)..] : "";

    public static DeviceList Read(JsonObject json) => new(
        json.Objects("devices").Select(d => new Slot(d.Text("id"), d.Text("name") is { Length: > 0 } name ? name : Lang.Tr("Устройство", "Device"), d.Text("system"), d.Text("current") == "true"))
            .OrderByDescending(d => d.IsThis).ToList(),
        int.TryParse(json.Text("limit"), out var limit) ? limit : 0);
}

/// <summary>Новая версия приложения. Описание лежит в одном файле на сайте.</summary>
public sealed record Update(int Code, string Version, string[] Russian, string[] English, string Url, string Sha256)
{
    private const string Page = "https://dealands.com/app/windows.json", Home = "https://dealands.com/";
    private const long Most = 300_000_000;
    public string[] Notes => Lang.English && English.Length > 0 ? English : Russian;

    /// <summary>Номер сборки из версии: 1.2.3 → 10203.</summary>
    public static int CodeOf(string version) => version.Split('.').Concat(["0", "0"]).Take(3).Aggregate(0, (sum, part) => sum * 100 + (int.TryParse(part, out var n) ? n : 0));

    public static Update? Read(string text)
    {
        // Пока файла на сайте нет, сайт отвечает своей главной страницей: это просто не описание.
        if (Json.Parse(text) is not JsonObject json) return null;
        string[] Lines(string key) => json["notes"] is JsonObject notes && notes[key] is JsonArray list ? list.OfType<JsonValue>().Select(v => v.ToString()).Take(4).ToArray() : [];
        var found = new Update(int.TryParse(json.Text("code"), out var code) ? code : 0, json.Text("version"), Lines("ru"), Lines("en"), json.Text("url"), json.Text("sha256").ToLowerInvariant());
        // Установщик берём только со своего сайта, даже если в описании окажется чужой адрес.
        return found is { Code: > 0, Version.Length: > 0, Sha256.Length: 64 } && found.Url.StartsWith(Home) && found.Url.EndsWith(".exe") ? found : null;
    }

    /// <summary>null, если новее ничего нет. Когда проверить не вышло, бросает ошибку.</summary>
    public static async Task<Update?> Check(string version)
    {
        using var http = Web.Client(20);
        using var answer = await http.GetAsync(Page);
        if (answer.StatusCode == HttpStatusCode.NotFound) return null;
        answer.EnsureSuccessStatusCode();
        return Read(await answer.Content.ReadAsStringAsync()) is { } found && found.Code > CodeOf(version) ? found : null;
    }

    /// <summary>Скачивает установщик и сверяет его с описанием.</summary>
    public async Task Install(Action<double> progress)
    {
        var folder = Directory.CreateDirectory(Path.Combine(Path.GetTempPath(), "DealConnect-" + Guid.NewGuid().ToString("N"))).FullName;
        var file = Path.Combine(folder, $"DealConnect-{Version}-setup.exe");
        using (var http = Web.Client(600))
        using (var answer = await http.GetAsync(Url, HttpCompletionOption.ResponseHeadersRead))
        {
            answer.EnsureSuccessStatusCode();
            var size = answer.Content.Headers.ContentLength ?? 0;
            await using var from = await answer.Content.ReadAsStreamAsync();
            await using var to = File.Create(file);
            var part = new byte[81920];
            long done = 0;
            for (int read; (read = await from.ReadAsync(part)) > 0;)
            {
                await to.WriteAsync(part.AsMemory(0, read));
                if ((done += read) > Most) throw new IOException("too big");
                if (size > 0) progress((double)done / size);
            }
        }
        // Файл держим открытым до запуска, чтобы после проверки его не подменили.
        await using var held = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.Read);
        if (Convert.ToHexStringLower(await SHA256.HashDataAsync(held)) != Sha256) throw new IOException("wrong file");
        using var _ = Process.Start(new ProcessStartInfo(file, "/S /UPDATE") { UseShellExecute = true });
        await Task.Delay(1500);
    }
}

internal static class Web
{
    /// <summary>Чужой прокси, оставленный в Windows, не должен мешать приложению.</summary>
    public static HttpClient Client(int seconds) => new(new SocketsHttpHandler { UseProxy = false, AllowAutoRedirect = false, ConnectTimeout = TimeSpan.FromSeconds(12), AutomaticDecompression = DecompressionMethods.All })
        { Timeout = TimeSpan.FromSeconds(seconds) };
}

/// <summary>Трафик и время под VPN по дням.</summary>
public sealed class Statistics(string file)
{
    public sealed record Day(DateTime Date, long Down, long Up, long Seconds) { public long Total => Down + Up; }
    private const int Keep = 62;
    private readonly SortedDictionary<string, long[]> days = Load(file);

    private static SortedDictionary<string, long[]> Load(string file)
    {
        try { return new((JsonSerializer.Deserialize<Dictionary<string, long[]>>(File.ReadAllText(file)) ?? []).Where(d => d.Value is { Length: 3 }).ToDictionary()); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or JsonException) { return []; }
    }

    private static string Key(DateTime day) => day.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);

    public void Add(long down, long up, long seconds)
    {
        if (down <= 0 && up <= 0 && seconds <= 0) return;
        var key = Key(DateTime.Now);
        if (!days.TryGetValue(key, out var today)) days[key] = today = new long[3];
        today[0] += Math.Max(0, down); today[1] += Math.Max(0, up); today[2] += Math.Max(0, seconds);
        while (days.Count > Keep) days.Remove(days.Keys.First());
    }

    public void Save() { try { Safe.Write(file, JsonSerializer.Serialize(days)); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { } }
    public void Clear() { days.Clear(); Save(); }

    /// <summary>Последние дни подряд, сегодняшний — последний. Дни без VPN идут с нулями.</summary>
    public List<Day> Last(int count) => Enumerable.Range(0, count).Select(i => DateTime.Today.AddDays(i + 1 - count))
        .Select(d => days.TryGetValue(Key(d), out var v) ? new Day(d, v[0], v[1], v[2]) : new Day(d, 0, 0, 0)).ToList();
}

public static class Safe
{
    /// <summary>Пишет через соседний файл: выключенный посреди записи компьютер не оставит половину настроек.</summary>
    public static void Write(string file, string text)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(file)!);
        File.WriteAllText(file + ".new", text);
        File.Move(file + ".new", file, true);
    }
}
