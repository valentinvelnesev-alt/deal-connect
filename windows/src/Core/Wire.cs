using System.IO.Pipes;
using System.Text;
using System.Text.Json;

namespace DealConnect;

/// <summary>Что окно просит у службы: state, start или stop. Method 0 — выбрать способ самой.</summary>
public sealed record Order(string Do, string Name = "", Source? Source = null, int Method = 0, long LogFrom = 0, RoutingProfile? Profile = null, LogLevel Level = LogLevel.Warning, bool Visits = false, string? TestUrl = null, bool English = false);

/// <summary>Ответ службы. Log — новые строки журнала, LogNext — с какой спрашивать в следующий раз.</summary>
public sealed record Status(string Phase, string? Problem, string Step, int Method, DateTimeOffset? Since, long Down, long Up, string? Place, string Version, long LogNext, List<string> Log)
{
    public const string Off = "off", Connecting = "connecting", On = "on", Stopping = "stopping";
}

/// <summary>Связь окна со службой: одна строка JSON туда, одна обратно.</summary>
public static class Wire
{
    public const string Pipe = "DealConnect.Service";
    public const int MaxLine = 16_000_000;

    public static async Task<Status> Ask(Order order, CancellationToken stop = default)
    {
        await using var pipe = new NamedPipeClientStream(".", Pipe, PipeDirection.InOut, PipeOptions.Asynchronous);
        await pipe.ConnectAsync(2000, stop);
        await Write(pipe, order, stop);
        return await Read<Status>(pipe, stop) ?? throw new IOException("empty answer");
    }

    public static async Task Write<T>(Stream pipe, T value, CancellationToken stop)
    {
        await pipe.WriteAsync(Encoding.UTF8.GetBytes(JsonSerializer.Serialize(value, Json.Plain) + "\n"), stop);
        await pipe.FlushAsync(stop);
    }

    public static async Task<T?> Read<T>(Stream pipe, CancellationToken stop)
    {
        using var line = new MemoryStream();
        var part = new byte[16384];
        while (true)
        {
            var size = await pipe.ReadAsync(part, stop);
            if (size == 0) break;
            var end = Array.IndexOf(part, (byte)'\n', 0, size);
            line.Write(part, 0, end < 0 ? size : end);
            if (end >= 0) break;
            if (line.Length > MaxLine) throw new IOException("too big");
        }
        return line.Length == 0 ? default : JsonSerializer.Deserialize<T>(line.ToArray());
    }
}
