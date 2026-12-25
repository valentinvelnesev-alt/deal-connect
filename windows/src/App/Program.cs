using System.IO.Pipes;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Platform;
using Avalonia.Styling;
using Avalonia.Themes.Fluent;
using Avalonia.Threading;

namespace DealConnect.App;

internal static class Program
{
    private static readonly string Pipe = $"DealConnect.Window.{System.Diagnostics.Process.GetCurrentProcess().SessionId}";

    [STAThread]
    public static void Main(string[] args)
    {
        using var single = new Mutex(true, @"Local\DealConnect.Window", out var first);
        if (!first) { Forward(args.FirstOrDefault(a => a.StartsWith("dealconnect:", StringComparison.OrdinalIgnoreCase)) ?? "show"); return; }
        try { Build().StartWithClassicDesktopLifetime(args, ShutdownMode.OnExplicitShutdown); }
        catch (Exception e)
        {
            File.WriteAllText(Path.Combine(Path.GetTempPath(), "DealConnect-error.txt"), e.ToString());
            throw;
        }
    }

    public static AppBuilder Build() => AppBuilder.Configure<DealApp>().UsePlatformDetect();

    /// <summary>Приложение уже работает, возможно, только значком у часов: просим его показать окно.</summary>
    private static void Forward(string word)
    {
        try
        {
            using var pipe = new NamedPipeClientStream(".", Pipe, PipeDirection.Out, PipeOptions.CurrentUserOnly);
            pipe.Connect(2000);
            pipe.Write(System.Text.Encoding.UTF8.GetBytes(word[..Math.Min(word.Length, 8000)]));
        }
        catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException) { }
    }

    public static async Task Listen(Action<string> hear)
    {
        while (true)
        {
            try
            {
                await using var pipe = new NamedPipeServerStream(Pipe, PipeDirection.In, 1, PipeTransmissionMode.Byte, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
                await pipe.WaitForConnectionAsync();
                using var reader = new StreamReader(pipe);
                using var limit = new CancellationTokenSource(3000);
                var word = await reader.ReadToEndAsync(limit.Token);
                Dispatcher.UIThread.Post(() => hear(word));
            }
            catch (Exception e) when (e is IOException or OperationCanceledException or UnauthorizedAccessException) { await Task.Delay(1000); }
        }
    }
}

public sealed class DealApp : Application
{
    private AppModel? model;
    private Shell? shell;
    private TrayIcon? tray;
    private readonly NativeMenuItem toggle = new(), open = new(), exit = new();
    private string shown = "";

    public override void Initialize() { Styles.Add(new FluentTheme()); Fields(); }

    /// <summary>Поля ввода и ползунок берут форму из общей темы, а цвета наши.</summary>
    private void Fields()
    {
        foreach (var state in new[] { "", "PointerOver", "Focused", "Disabled" })
        {
            Resources["TextControlBorderBrush" + state] = Ui.B(state == "Focused" ? Ui.High : Avalonia.Media.Colors.Transparent);
        }
        Resources["TextControlBorderThemeThicknessFocused"] = Resources["TextControlBorderThemeThickness"] = new Thickness(1.5);
        Resources["SystemAccentColor"] = Ui.High;
        foreach (var state in new[] { "", "PointerOver", "Pressed" })
        {
            Resources["SliderTrackValueFill" + state] = Ui.B(Ui.Blue);
            Resources["SliderThumbBackground" + state] = Ui.B(Ui.High);
        }
    }

    /// <summary>Выбирает краски по настройкам и теме Windows.</summary>
    public static void Dress(Options options)
    {
        var app = Current!;
        app.RequestedThemeVariant = options.Theme switch { ThemeChoice.Light => ThemeVariant.Light, ThemeChoice.Dark => ThemeVariant.Dark, _ => ThemeVariant.Default };
        Ui.P = app.ActualThemeVariant == ThemeVariant.Dark ? Palette.Graphite : Palette.Pearl;
        Ui.TextScale = options.TextSize switch { TextSize.Small => 0.92, TextSize.Large => 1.14, _ => 1 };
        foreach (var state in new[] { "", "PointerOver", "Focused", "Disabled" })
        {
            app.Resources["TextControlBackground" + state] = Ui.B(Ui.P.Chip);
            app.Resources["TextControlForeground" + state] = Ui.B(Ui.P.Ink);
            app.Resources["TextControlPlaceholderForeground" + state] = Ui.B(Ui.P.Ink3);
        }
        foreach (var state in new[] { "", "PointerOver", "Pressed" }) app.Resources["SliderTrackFill" + state] = Ui.B(Ui.P.Chip);
        var thumb = Ui.Fade(Ui.P.Ink3, 0.35);
        app.Resources["ScrollBarPanningThumbBackground"] = app.Resources["ScrollBarThumbBackground"] = Ui.B(thumb);
        app.Resources["ScrollBarPanningThumbBackgroundColor"] = app.Resources["ScrollBarThumbBackgroundColor"] = thumb;
        foreach (var state in new[] { "", "PointerOver", "Pressed" }) app.Resources["ScrollBarThumbFill" + state] = Ui.B(state == "" ? thumb : Ui.Fade(Ui.P.Ink3, 0.7));
    }

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            model = new(new Store(), order => Wire.Ask(order));
            Dress(model.Options);
            shell = new(model);
            tray = new TrayIcon { Icon = Icon("icon-off.ico"), ToolTipText = "Deal Connect", Menu = new NativeMenu { Items = { toggle, open, new NativeMenuItemSeparator(), exit } } };
            tray.Clicked += (_, _) => Show();
            toggle.Click += async (_, _) => { if (model.Selected == null) Show(); else await model.Toggle(); };
            open.Click += (_, _) => Show();
            exit.Click += async (_, _) => await Quit(desktop);
            TrayIcon.SetIcons(this, [tray]);
            model.Changed += what => { if ((what & (What.Phase | What.Look | What.Subscription)) != 0) Paint(); };
            Paint();
            if (!(desktop.Args ?? []).Contains("--hidden")) Show();
            if ((desktop.Args ?? []).FirstOrDefault(a => a.StartsWith("dealconnect:", StringComparison.OrdinalIgnoreCase)) is { } link) shell.Accept(link);
            _ = Program.Listen(word => { Show(); if (word != "show") shell.Accept(word); });
            _ = model.Start();
        }
        base.OnFrameworkInitializationCompleted();
    }

    private async Task Quit(IClassicDesktopStyleApplicationLifetime desktop)
    {
        shell!.Leaving = true;
        shell.Remember();
        shell.Hide();
        tray!.IsVisible = false;
        await model!.Quit();
        desktop.Shutdown();
    }

    private void Show()
    {
        shell!.Show();
        if (shell.WindowState == WindowState.Minimized) shell.WindowState = WindowState.Normal;
        shell.Activate();
    }

    private static WindowIcon Icon(string name) => new(AssetLoader.Open(new Uri("avares://DealConnect/" + name)));

    private void Paint()
    {
        var phase = model!.Phase;
        var words = phase switch
        {
            Status.On => Lang.Tr("Подключено", "Connected"), Status.Connecting => Lang.Tr("Подключаемся", "Connecting"), Status.Stopping => Lang.Tr("Отключаемся", "Disconnecting"),
            _ => Lang.Tr("Не подключено", "Not connected"),
        };
        tray!.ToolTipText = "Deal Connect: " + words + (phase == Status.On && model.Selected is { } server ? $", {server.Title}" : "");
        toggle.Header = model.IsActive ? Lang.Tr("Отключиться", "Disconnect") : Lang.Tr("Подключиться", "Connect");
        toggle.IsEnabled = phase != Status.Stopping;
        open.Header = Lang.Tr("Открыть Deal Connect", "Open Deal Connect");
        exit.Header = Lang.Tr("Выйти", "Exit");
        var icon = phase == Status.On ? "icon.ico" : "icon-off.ico";
        if (icon == shown) return;
        shown = icon;
        tray.Icon = Icon(icon);
    }
}
