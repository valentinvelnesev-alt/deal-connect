using System.Text.Json;
using System.Text.Json.Serialization;

namespace DealConnect;

public enum ThemeChoice { System, Light, Dark }
public enum TextSize { Small, Normal, Large }
public enum PingMethod { Tcp, Get, Head }
public enum LogLevel { None, Error, Warning, Info, Debug }
public enum AgentChoice { Deal, Happ, V2rayNG, Own }

/// <summary>Все настройки приложения. Незнакомые и пропавшие поля получают обычные значения, поэтому настройки переживают обновления.</summary>
public sealed record Options
{
    public const string UsualUrl = "https://www.gstatic.com/generate_204";
    public const int MaxTimeout = 15;

    public bool English { get; init; }
    public ThemeChoice Theme { get; init; }
    public TextSize TextSize { get; init; } = TextSize.Normal;
    public PingMethod PingMethod { get; init; }
    /// <summary>Секунды.</summary>
    public int PingTimeout { get; init; } = 5;
    public string TestUrl { get; init; } = UsualUrl;
    public bool Routing { get; init; }
    public string ProfileId { get; init; } = RoutingProfile.Russia;
    public RoutingProfile[] Profiles { get; init; } = [];
    public bool Statistics { get; init; } = true;
    public LogLevel LogLevel { get; init; } = LogLevel.Warning;
    /// <summary>Записывать адреса, которые открывают программы.</summary>
    public bool LogAccess { get; init; }
    public AgentChoice Agent { get; init; }
    public string OwnAgent { get; init; } = "";
    /// <summary>0 — приложение само пробует оба способа.</summary>
    public int Method { get; init; }
    public bool ConnectOnStart { get; init; }

    [JsonIgnore] public IEnumerable<RoutingProfile> AllProfiles => RoutingProfile.BuiltIn.Concat(Profiles);
    [JsonIgnore] public RoutingProfile? Profile => Routing ? AllProfiles.FirstOrDefault(p => p.Id == ProfileId) : null;
    /// <summary>То, от чего зависит туннель: если изменилось, подключение нужно собрать заново.</summary>
    [JsonIgnore] public string TunnelPart => JsonSerializer.Serialize(new { Profile, LogLevel, LogAccess, Method });

    public string UserAgent(string version) => Agent switch
    {
        AgentChoice.Happ => "Happ/3.0",
        AgentChoice.V2rayNG => "v2rayNG/1.10.0",
        AgentChoice.Own when OwnAgent.Length > 0 => OwnAgent,
        _ => "Happ/3.0 DealConnect/" + version,
    };

    private static readonly JsonSerializerOptions Shape = new() { Converters = { new JsonStringEnumConverter() }, Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping };
    public string ToJson() => JsonSerializer.Serialize(this, Shape);

    public static Options FromJson(string text)
    {
        try
        {
            var read = JsonSerializer.Deserialize<Options>(text, Shape) ?? new();
            return read with
            {
                PingTimeout = Math.Clamp(read.PingTimeout, 1, MaxTimeout), TestUrl = CleanUrl(read.TestUrl ?? "") ?? UsualUrl,
                Profiles = (read.Profiles ?? []).Where(p => p is { Id: not null, Name: not null, Direct: not null, Proxy: not null, Block: not null }).ToArray(),
                OwnAgent = read.OwnAgent ?? "", ProfileId = read.ProfileId ?? RoutingProfile.Russia, Method = Math.Clamp(read.Method, 0, 2),
            };
        }
        catch (JsonException) { return new(); }
    }

    /// <summary>Адрес проверки: обычная страница http или https.</summary>
    public static string? CleanUrl(string text)
    {
        var value = text.Trim();
        if (!value.Contains("://")) value = "https://" + value;
        return Uri.TryCreate(value, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https" && uri.Host.Contains('.') && uri.UserInfo.Length == 0 && !value.Any(char.IsWhiteSpace) ? value : null;
    }
}
