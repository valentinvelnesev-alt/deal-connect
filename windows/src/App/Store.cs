using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using Microsoft.Win32;

namespace DealConnect.App;

/// <summary>То, что приложение помнит между запусками. Ссылка и серверы зашифрованы средствами Windows для этого пользователя.</summary>
public class Store
{
    private static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "DealConnect");
    private static readonly string File = Path.Combine(Folder, "settings.json"), Cache = Path.Combine(Folder, "subscription.bin");
    private const string Run = @"Software\Microsoft\Windows\CurrentVersion\Run";
    public static string Version { get; } = Assembly.GetExecutingAssembly().GetName().Version!.ToString(3);

    public string Link { get; set; } = "";
    public string Server { get; set; } = "";
    public Options Options { get; set; } = new();
    public double Width { get; set; }
    public double Height { get; set; }
    public bool Maximized { get; set; }
    /// <summary>«Позже» откладывает эту версию на три дня.</summary>
    public int LaterCode { get; set; }
    public DateTimeOffset LaterUntil { get; set; }
    /// <summary>VPN был включён, когда началось обновление: новая версия включит его сама, если откроется до этого времени.</summary>
    public DateTimeOffset ResumeUntil { get; set; }
    public virtual string StatisticsFile => Path.Combine(Folder, "statistics.json");

    public virtual void Load()
    {
        try
        {
            if (Json.Parse(System.IO.File.ReadAllText(File)) is not JsonObject json) return;
            Server = json.Text("server");
            if (json["options"] is JsonObject options) Options = Options.FromJson(options.ToJsonString());
            double Number(string key) => double.TryParse(json.Text(key), System.Globalization.CultureInfo.InvariantCulture, out var n) ? n : 0;
            (Width, Height, Maximized) = (Number("width"), Number("height"), json.Text("maximized") == "true");
            (LaterCode, LaterUntil) = ((int)Number("laterCode"), DateTimeOffset.FromUnixTimeSeconds((long)Number("laterUntil")));
            ResumeUntil = DateTimeOffset.FromUnixTimeSeconds((long)Number("resumeUntil"));
            if (json.Text("link") is { Length: > 0 } link) Link = Encoding.UTF8.GetString(ProtectedData.Unprotect(Convert.FromBase64String(link), null, DataProtectionScope.CurrentUser));
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException or FormatException or ArgumentOutOfRangeException) { }
    }

    public virtual void Save()
    {
        try
        {
            var link = Link.Length == 0 ? "" : Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(Link), null, DataProtectionScope.CurrentUser));
            Safe.Write(File, new JsonObject
            {
                ["link"] = link, ["server"] = Server, ["options"] = JsonNode.Parse(Options.ToJson()), ["width"] = Width, ["height"] = Height, ["maximized"] = Maximized,
                ["laterCode"] = LaterCode, ["laterUntil"] = LaterUntil.ToUnixTimeSeconds(), ["resumeUntil"] = ResumeUntil.ToUnixTimeSeconds(),
            }.ToJsonString());
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException) { }
    }

    public virtual Subscription? LoadCache()
    {
        try { return SubscriptionLoader.Restore(Encoding.UTF8.GetString(ProtectedData.Unprotect(System.IO.File.ReadAllBytes(Cache), null, DataProtectionScope.CurrentUser))); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException) { return null; }
    }

    public virtual void SaveCache(string? raw)
    {
        try
        {
            if (raw == null) System.IO.File.Delete(Cache);
            else { Directory.CreateDirectory(Folder); System.IO.File.WriteAllBytes(Cache, ProtectedData.Protect(Encoding.UTF8.GetBytes(raw), null, DataProtectionScope.CurrentUser)); }
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException) { }
    }

    /// <summary>Запуск вместе с Windows, сразу в значок у часов.</summary>
    public virtual bool AutoStart
    {
        get { using var key = Registry.CurrentUser.OpenSubKey(Run); return key?.GetValue("DealConnect") is string; }
        set
        {
            using var key = Registry.CurrentUser.CreateSubKey(Run);
            if (value) key.SetValue("DealConnect", $"\"{Environment.ProcessPath}\" --hidden"); else key.DeleteValue("DealConnect", false);
        }
    }

    /// <summary>Как этот компьютер виден в списке устройств подписки. Номер не меняется после переустановки приложения и не раскрывает настоящий номер Windows.</summary>
    public virtual Device Device()
    {
        var machine = Registry.GetValue(@"HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Cryptography", "MachineGuid", null) as string ?? Environment.MachineName;
        var id = Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes("DealConnect|" + machine)))[..32];
        var model = Registry.GetValue(@"HKEY_LOCAL_MACHINE\HARDWARE\DESCRIPTION\System\BIOS", "SystemProductName", null) as string;
        var build = Environment.OSVersion.Version.Build;
        return new(id, string.IsNullOrWhiteSpace(model) || model.StartsWith("System Product", StringComparison.OrdinalIgnoreCase) || model.StartsWith("To Be", StringComparison.OrdinalIgnoreCase) ? "Windows PC" : model, build >= 22000 ? "11" : "10");
    }

    /// <summary>Прокси, который включила в Windows другая программа. С ним браузер может не открывать сайты и при работающем VPN.</summary>
    public virtual string? ForeignProxy()
    {
        const string key = @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Internet Settings";
        return Registry.GetValue(key, "ProxyEnable", 0) is 1 ? Registry.GetValue(key, "ProxyServer", "") as string : null;
    }
}
