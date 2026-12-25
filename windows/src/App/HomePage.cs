using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Input.Platform;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using static DealConnect.App.Ui;

namespace DealConnect.App;

/// <summary>Главная: слева орбита и кнопка, справа список серверов. В узком окне список открывается отдельно.</summary>
public sealed class HomePage : Panel
{
    private readonly AppModel model;
    private readonly Shell shell;
    private readonly Orbit orbit;
    private readonly Border status = new(), controls = new();
    private readonly OrbitStack main;
    private readonly Border side = new();
    private readonly ServerList? servers;
    private readonly DispatcherTimer second = new() { Interval = TimeSpan.FromSeconds(1) };
    private TextBlock? clock, down, up;
    private bool wide, listing;
    private string typed = "";

    public HomePage(AppModel model, Shell shell)
    {
        (this.model, this.shell) = (model, shell);
        orbit = new(model.Subscription == null ? Pose.Wave : Pose.Sleep, model.Select);
        main = new(orbit, status, controls);
        if (model.Subscription != null) servers = new(model, () => { if (!wide) Back(); }, Back);
        second.Tick += (_, _) => Tick();
        AttachedToVisualTree += (_, _) => second.Start();
        DetachedFromVisualTree += (_, _) => second.Stop();
        Refresh(What.All);
        Arrange();
    }

    public void Back() { if (listing) { listing = false; Arrange(); } }

    protected override Size MeasureOverride(Size room)
    {
        var now = room.Width >= 740;
        if (now != wide) { wide = now; if (wide) listing = false; Dispatcher.UIThread.Post(() => { Arrange(); Controls(); }); }
        return base.MeasureOverride(room);
    }

    private void Arrange()
    {
        Children.Clear();
        (side.Child, main.Margin) = (null, new(20, 14));
        foreach (var old in new Control?[] { main, servers }) if (old?.Parent is Panel p) p.Children.Remove(old);
        if (servers == null || !wide && !listing) { Children.Add(main); return; }
        if (!wide) { servers.Wide = false; Children.Add(servers); return; }
        servers.Wide = true;
        var grid = new Grid { ColumnDefinitions = new("*,Auto") };
        servers.Width = 372;
        grid.Children.Add(main.At(0));
        grid.Children.Add(servers.At(1));
        Children.Add(grid);
    }

    public void Refresh(What what)
    {
        if ((what & (What.Phase | What.Subscription | What.Options)) != 0)
        {
            Orbit();
            Words();
            Controls();
        }
        if ((what & What.Speed) != 0) Tick();
        if ((what & What.Pings) != 0 && !wide) Controls();
        servers?.Refresh(what);
    }

    private void Orbit()
    {
        var phase = model.Phase;
        if (model.Subscription == null) { orbit.Show(model.IsLoading ? Pose.Loading : Pose.Wave, [], null, 0, false, model.IsLoading); return; }
        var pose = model.IsExpired ? Pose.Expired : phase == Status.Connecting ? Pose.Loading : phase == Status.On ? Pose.Flight : Pose.Sleep;
        orbit.Show(pose, model.Servers, model.Selected?.Id, Term(model.Subscription), phase == Status.On, phase == Status.Connecting);
    }

    /// <summary>Полное кольцо — 30 дней, у длинных подписок шкала больше, как в кабинете.</summary>
    private static double Term(Subscription subscription)
    {
        if (subscription.Expires is not { } end) return 1;
        var days = Math.Max(0, (end - DateTimeOffset.UtcNow).TotalDays);
        return days / (new[] { 30.0, 90, 180, 365 }.FirstOrDefault(d => days <= d) is > 0 and var scale ? scale : days);
    }

    private void Words()
    {
        (clock, down, up) = (null, null, null);
        var phase = model.Phase;
        string title;
        Control line;
        Control Line(string text, Color? color = null) { var t = Text(text, 14, color ?? P.Ink2); (t.TextAlignment, t.HorizontalAlignment, t.MaxWidth) = (TextAlignment.Center, HorizontalAlignment.Center, 430); return t; }
        if (model.Subscription == null)
        {
            title = model.IsLoading ? Tr("Загружаем серверы", "Loading servers") : Tr("Вставьте подписку", "Add your subscription");
            line = model.Problem is { } wrong ? Line(wrong, P.Danger) : Line(Tr("Скопируйте ссылку в личном кабинете или в\u00A0боте и вставьте\u00A0её\u00A0сюда", "Copy the link from your account or the bot and paste it here"));
        }
        else if (model.IsExpired) (title, line) = (Tr("Подписка закончилась", "Subscription ended"), Line(Tr("Продлите её в личном кабинете", "Renew it in your account")));
        else
        {
            title = phase switch { Status.On => Tr("Подключено", "Connected"), Status.Connecting => Tr("Подключаемся", "Connecting"), Status.Stopping => Tr("Отключаемся", "Disconnecting"), _ => Tr("Не подключено", "Not connected") };
            if (phase == Status.On)
            {
                clock = Text("", 15, P.Ink, wrap: false).Steady();
                var row = Ui.Line(16, clock);
                if (model.Options.Statistics)
                {
                    (down, up) = (Text("", 14, P.Ink2, wrap: false).Steady(), Text("", 14, P.Ink2, wrap: false).Steady());
                    row.Children.Add(Ui.Line(5, new Glyph(Icons.Down, B(P.Orbit), 14, 3), down));
                    row.Children.Add(Ui.Line(5, new Glyph(Icons.Up, B(P.Orbit), 14, 3), up));
                }
                row.HorizontalAlignment = HorizontalAlignment.Center;
                // Чужой прокси, забытый в Windows, ломает браузер даже при работающем VPN.
                line = model.Store.ForeignProxy() is { } proxy ? Column(6, row, Line(Tr($"В Windows включён прокси {proxy}, его оставила другая программа. Если сайты не открываются, выключите его в параметрах сети.", $"Windows uses the proxy {proxy} left by another app. If sites don't open, turn it off in network settings."), P.Amber)) : row;
            }
            else line = model.Problem is { } problem ? Line(problem, P.Danger)
                : phase == Status.Connecting && model.Status!.Step.Length > 0 ? Line(model.Status.Step)
                : phase == "" && model.Status == null ? Line(Tr("Запускаем службу", "Starting the service"))
                : model.Subscription.Expires is { } end ? Line($"{Tr("Подписка до", "Valid until")} {Lang.Date(end)}") : Line("");
        }
        // Место под две строки занято всегда, поэтому орбита не прыгает при смене текста.
        status.Child = Column(6, Fit(Display(title, 24, P.Ink), HorizontalAlignment.Center), new Border { Child = line, MinHeight = 42 * TextScale });
        Tick();
    }

    private void Tick()
    {
        if (clock != null && model.Status?.Since is { } since) clock.Text = Lang.Clock(DateTimeOffset.UtcNow - since is { Ticks: > 0 } t ? t : TimeSpan.Zero);
        if (down != null && up != null) (down.Text, up.Text) = (Lang.Speed(model.Speed?.Down ?? 0), Lang.Speed(model.Speed?.Up ?? 0));
    }

    private void Controls()
    {
        if (model.Subscription == null) { if (controls.Child == null || (controls.IsEnabled = !model.IsLoading) && model.Problem == null) controls.Child ??= Entry(); return; }
        var active = model.IsActive && !model.IsExpired;
        Control button = model.IsExpired ? Wide(Tr("Продлить", "Renew"), () => Links.Open(Links.Cabinet), main: true, icon: Icons.Outside, display: true)
            : Wide(model.Phase switch { Status.On => Tr("Отключиться", "Disconnect"), Status.Connecting => Tr("Отменить", "Cancel"), _ => Tr("Подключиться", "Connect") },
                () => _ = model.Toggle(), main: !active, icon: Icons.Power, display: true);
        button.MinHeight = 54;
        button.IsEnabled = model.IsExpired || model.Phase is Status.On or Status.Connecting or Status.Off;
        controls.Child = Column(10, wide || model.IsExpired || model.Selected is not { } server ? null : ServerButton(server), button);
    }

    private Control ServerButton(Server server)
    {
        var row = Cells("Auto,*,Auto,Auto", 12, FlagCircle(server, 38), ServerList.Names(server, P.Ink), ServerList.PingLabel(model.Pings.TryGetValue(server.Id, out var ping) ? ping : null), Forward());
        return new Tap(row, () => { listing = true; Arrange(); }) { Fill = Glass, Rim = B(P.Line), Radius = Pill, MinHeight = 60, Padding = new(12, 6, 20, 6), Label = Tr("Открыть список серверов", "Open the server list") };
    }

    /// <summary>Поле для ссылки подписки.</summary>
    private Control Entry()
    {
        var box = Input(typed, Tr("Ссылка подписки", "Subscription link"), _ => { });
        var paste = Wide(Tr("Вставить", "Paste"), () => { }, main: true);
        var add = Wide(Tr("Добавить", "Add"), () => _ = model.Add(box.Text ?? ""), main: true);
        add.IsVisible = false;
        paste.Click += async (_, _) => { if (TopLevel.GetTopLevel(this)?.Clipboard is { } board && await board.TryGetTextAsync() is { Length: > 0 } text) { box.Text = text.Trim()[..Math.Min(2000, text.Trim().Length)]; await model.Add(text); } };
        box.TextChanged += (_, _) => { typed = box.Text ?? ""; add.IsVisible = typed.Length > 0; paste.IsVisible = typed.Length == 0; };
        box.KeyDown += (_, e) => { if (e.Key == Avalonia.Input.Key.Enter) _ = model.Add(box.Text ?? ""); };
        var cabinet = new Tap(Text(Tr("Открыть личный кабинет", "Open your account"), 14, P.Accent, wrap: false), () => Links.Open(Links.Cabinet)) { Radius = Pill, Padding = new(18, 10), HorizontalAlignment = HorizontalAlignment.Center };
        return Column(4, Cells("*,Auto", 10, box, new Panel { VerticalAlignment = VerticalAlignment.Center, Children = { paste, add } }), cabinet);
    }
}

public static class Links
{
    public const string Cabinet = "https://lk.dealands.com", Support = "https://t.me/dealsupbot", Channel = "https://t.me/dealvpnews", Mail = "info@dealands.com",
        Terms = "https://telegra.ph/Polzovatelskoe-soglashenie-11-04-48", Privacy = "https://telegra.ph/Politika-konfidencialnosti-11-04-92";

    public static void Open(string address)
    {
        try { using var _ = System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(address) { UseShellExecute = true }); }
        catch (Exception e) when (e is System.ComponentModel.Win32Exception or IOException) { }
    }
}

/// <summary>Орбита занимает всё место, которое осталось от текста и кнопок. Если окно низкое, она уменьшается.</summary>
public sealed class OrbitStack : Panel
{
    private readonly Control orbit, words, buttons;
    private const double Gap = 14, Widest = 460;

    public OrbitStack(Control orbit, Control words, Control buttons)
    {
        (this.orbit, this.words, this.buttons) = (orbit, words, buttons);
        Children.AddRange([orbit, words, buttons]);
    }

    private double Side(Size room) => Math.Max(0, Math.Min(Math.Min(room.Width, 600), room.Height - words.DesiredSize.Height - buttons.DesiredSize.Height - Gap * 2));

    protected override Size MeasureOverride(Size room)
    {
        var line = new Size(Math.Min(room.Width, Widest), double.PositiveInfinity);
        words.Measure(line);
        buttons.Measure(line);
        var side = Side(room);
        orbit.Measure(new(side, side));
        return new(double.IsInfinity(room.Width) ? Widest : room.Width, double.IsInfinity(room.Height) ? 600 : room.Height);
    }

    protected override Size ArrangeOverride(Size size)
    {
        var side = Side(size);
        var slack = Math.Max(0, size.Height - side - words.DesiredSize.Height - buttons.DesiredSize.Height - Gap * 2);
        var width = Math.Min(size.Width, Widest);
        var left = (size.Width - width) / 2;
        var y = slack / 2;
        orbit.IsVisible = side > 90;
        orbit.Arrange(new((size.Width - side) / 2, y, side, side));
        y += side + Gap;
        words.Arrange(new(left, y, width, words.DesiredSize.Height));
        y += words.DesiredSize.Height + Gap;
        buttons.Arrange(new(left, y, width, buttons.DesiredSize.Height));
        return size;
    }
}

/// <summary>Список серверов. Подписи вроде «Вкл. при белых списках» видны, но не выбираются.</summary>
public sealed class ServerList : Panel
{
    private readonly AppModel model;
    private readonly Action picked, back;
    private readonly List<(Server Server, Border Drop, TextBlock Name, ContentControl Ping)> rows = [];
    private readonly StackPanel list = new() { Spacing = 10 };
    private readonly ScrollViewer scroll = new() { HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
    private readonly ContentControl head = new();
    private bool wide = true;
    private Subscription? drawn;

    public ServerList(AppModel model, Action picked, Action back)
    {
        (this.model, this.picked, this.back) = (model, picked, back);
        list.Margin = new(20, 0, 20, 20);
        scroll.Content = list;
        Fill();
        Head();
        var grid = new Grid { RowDefinitions = new("Auto,*"), MaxWidth = 620 };
        grid.Children.Add(head.At(0));
        grid.Children.Add(scroll.At(0, 1));
        Children.Add(grid);
    }

    public bool Wide { set { if (wide == value) return; wide = value; if (!wide) Width = double.NaN; Head(); } }

    private void Head()
    {
        var ping = Round(Icons.Gauge, Tr("Проверить пинг", "Test ping"), model.MeasurePings);
        ping.IsEnabled = !model.IsMeasuring;
        var refresh = Round(Icons.Refresh, Tr("Обновить подписку", "Refresh subscription"), () => _ = model.Refresh());
        refresh.IsEnabled = !model.IsLoading;
        head.Content = Cells("Auto,*,Auto,Auto", 8, wide ? null : Round(Icons.Left, Tr("Назад", "Back"), back), Fit(Display(Tr("Серверы", "Servers"), 19, P.Ink)), ping, refresh).Pad(24, 18, 20, 12);
        head.HorizontalContentAlignment = HorizontalAlignment.Stretch;
    }

    public void Refresh(What what)
    {
        if ((what & What.Subscription) != 0 && drawn != model.Subscription) Fill();
        if ((what & (What.Pings | What.Subscription)) != 0) Head();
        if ((what & (What.Pings | What.Subscription | What.Phase)) != 0) Paint();
    }

    private void Fill()
    {
        drawn = model.Subscription;
        rows.Clear();
        list.Children.Clear();
        StackPanel? group = null;
        foreach (var server in drawn?.Servers ?? [])
        {
            if (server.IsLabel) { list.Children.Add(Text(server.Title, 13, P.Ink2).Pad(16, 6, 16)); group = null; continue; }
            if (group == null) list.Children.Add(Card(group = new StackPanel { Spacing = 2 }, new(5)));
            var drop = new Border { CornerRadius = new(19) };
            var names = Names(server, P.Ink);
            var ping = new ContentControl { VerticalAlignment = VerticalAlignment.Center };
            rows.Add((server, drop, names.Children.OfType<TextBlock>().First(), ping));
            group.Children.Add(new Tap(new Panel { Children = { drop, Cells("Auto,*,Auto", 12, FlagCircle(server, 34), names, ping).Pad(9, 0, 13) } }, () => { model.Select(server); picked(); })
                { Radius = 19, MinHeight = 52, Label = server.Title, VerticalContentAlignment = VerticalAlignment.Stretch });
        }
        Paint();
    }

    private void Paint()
    {
        var current = model.Selected?.Id;
        foreach (var (server, drop, name, ping) in rows)
        {
            // Выбранный сервер подсвечен целиком: отдельный значок не нужен, и пинг у всех стоит у самого края.
            var active = server.Id == current;
            drop.Background = active ? B(P.Drop) : null;
            name.Foreground = B(active ? P.Accent : P.Ink);
            ping.Content = PingLabel(model.Pings.TryGetValue(server.Id, out var time) ? time : null);
        }
    }

    public static StackPanel Names(Server server, Color color)
    {
        var name = Text(server.Title, 15, color, wrap: false);
        ToolTip.SetTip(name, server.Title.Length > 26 ? server.Title : null);
        var words = Column(0, name, server.Detail is { } detail ? Text(detail, 12, P.Ink2, FontWeight.Medium, wrap: false) : null);
        words.VerticalAlignment = VerticalAlignment.Center;
        return words;
    }

    public static Control? PingLabel(Ping? ping) => ping switch
    {
        null => null,
        { Time: null } => Line(4, Enumerable.Range(0, 3).Select(i => (Control)new Ellipse { Width = 4.5, Height = 4.5, Fill = B(Fade(P.Ink3, 0.35 + i * 0.2)) }).ToArray()),
        { Time: 0 } => Text("—", 14, P.Ink3, wrap: false),
        { Time: { } ms } => Line(6, new Ellipse { Width = 6.5, Height = 6.5, Fill = B(ms < 80 ? P.Mint : ms < 180 ? P.Amber : P.Danger), VerticalAlignment = VerticalAlignment.Center }, Text($"{ms} {Tr("мс", "ms")}", 14, P.Ink2, wrap: false).Steady()),
    };
}
