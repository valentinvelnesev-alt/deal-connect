using System.Diagnostics;
using System.Net.Sockets;

namespace DealConnect;

/// <summary>Одна запущенная программа: Xray или sing-box. Настройки получает через ввод, поэтому ключи не попадают на диск.</summary>
public sealed class CoreProcess : IAsyncDisposable
{
    /// <summary>Строки, которые ядро пишет при каждом запуске и которые ничего не объясняют.</summary>
    private static readonly string[] Noise = ["A unified platform", "Reading config:", "is deprecated, will be removed"];
    /// <summary>Начало строк об открытых сайтах: их храним отдельно и на диск не пишем.</summary>
    public const string Sites = "Сайты: ";
    private static bool Visit(string line) => line.Contains(" accepted ") && line.Contains(" from ");
    private readonly Process process;
    private bool closing;
    public string Name { get; }
    /// <summary>Дать программе закрыться самой: нужно тем, кто менял настройки сети.</summary>
    public bool Gently { get; init; }
    public bool IsAlive => !process.HasExited;
    /// <summary>Программа закрылась сама, без нашей просьбы.</summary>
    public event Action<CoreProcess>? Died;

    public CoreProcess(string name, string file, string arguments, string config, string geo, Action<string> note)
    {
        Name = name;
        var info = new ProcessStartInfo(file, arguments)
        {
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            StandardOutputEncoding = System.Text.Encoding.UTF8, StandardErrorEncoding = System.Text.Encoding.UTF8,
            CreateNoWindow = true, UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(file)!,
        };
        // Настройки, оставленные в системе другими программами на том же ядре, не должны влиять на наше.
        foreach (var key in info.Environment.Keys.Where(k => k.StartsWith("XRAY", StringComparison.OrdinalIgnoreCase) || k.StartsWith("ENABLE_DEPRECATED", StringComparison.OrdinalIgnoreCase)).ToList()) info.Environment.Remove(key);
        info.Environment["XRAY_LOCATION_ASSET"] = geo;
        process = new Process { StartInfo = info, EnableRaisingEvents = true };
        void Keep(object _, DataReceivedEventArgs e) { if (!string.IsNullOrWhiteSpace(e.Data) && !Noise.Any(e.Data.Contains)) note((Visit(e.Data) ? Sites : name + ": ") + e.Data.Trim()); }
        process.OutputDataReceived += Keep;
        process.ErrorDataReceived += Keep;
        process.Exited += (_, _) => { if (!closing) { note($"{name}: программа закрылась, код {process.ExitCode}"); Died?.Invoke(this); } };
        try { process.Start(); }
        catch (System.ComponentModel.Win32Exception e) { throw new Problem(Lang.Tr($"Не запускается {Path.GetFileName(file)}: {e.Message}. Возможно, файл удалил антивирус.", $"Can't start {Path.GetFileName(file)}: {e.Message}. Your antivirus may have removed it.")); }
        if (OperatingSystem.IsWindows() && !Native.Adopt(process)) note($"{name}: не удалось привязать к приложению");
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        try
        {
            // Без метки порядка байтов: ядро не поймёт её в начале настроек.
            process.StandardInput.BaseStream.Write(System.Text.Encoding.UTF8.GetBytes(config));
            process.StandardInput.Close();
        }
        catch (IOException) { }
    }

    /// <summary>Ждёт, пока программа откроет местный порт.</summary>
    public async Task Listening(int port, CancellationToken stop)
    {
        for (var i = 0; i < 100; i++)
        {
            if (!IsAlive) throw new Problem(Lang.Tr($"{Name} не запустился. Причина в журнале.", $"{Name} did not start. See the log."));
            try { using var c = new TcpClient(); await c.ConnectAsync("127.0.0.1", port, stop); return; }
            catch (SocketException) { await Task.Delay(100, stop); }
        }
        throw new Problem(Lang.Tr($"{Name} запустился, но не отвечает.", $"{Name} started but does not respond."));
    }

    public async ValueTask DisposeAsync()
    {
        closing = true;
        try
        {
            if (Gently && IsAlive && Native.AskToClose(process))
            {
                using var limit = new CancellationTokenSource(5000);
                try { await process.WaitForExitAsync(limit.Token); } catch (OperationCanceledException) { }
            }
            if (IsAlive) { process.Kill(true); await process.WaitForExitAsync(); }
        }
        catch (InvalidOperationException) { }
        process.Dispose();
    }
}
