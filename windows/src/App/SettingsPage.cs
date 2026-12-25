using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input.Platform;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using static DealConnect.App.Ui;

namespace DealConnect.App;

public enum Spot { Subscription, Routing, Profile, Ping, Look, Startup, Other, Stats, Logs, Method, Agent, About }

/// <summary>Настройки: в широком окне список слева и открытая страница справа, в узком страницы сменяют друг друга.</summary>
public sealed class SettingsPage : Panel
{
    private readonly AppModel model;
    private readonly Shell shell;
    private readonly ScrollViewer list = Scroller(), page = Scroller();
    private readonly DispatcherTimer copied = new() { Interval = TimeSpan.FromSeconds(1.5) };
    /// <summary>Путь внутри настроек: с каждой страницы можно вернуться на шаг назад.</summary>
    public List<Spot> Trail { get; }
    private bool wide = true, shown;
    private string? copy, problem;
    private RoutingProfile draft = RoutingProfile.Fresh();
    private string direct = "", proxy = "", block = "", name = "";
    private int journal;
    private TextBox? lines;
    private Action? leave;

    public SettingsPage(AppModel model, Shell shell, List<Spot> trail)
    {
        (this.model, this.shell, Trail) = (model, shell, trail);
        Trail.Remove(Spot.Profile);
        copied.Tick += (_, _) => { copied.Stop(); copy = null; Render(); };
        // Страницы собираем, только когда их открыли.
        AttachedToVisualTree += (_, _) => { shown = true; if (Here == Spot.Subscription && wide) Enter(); Render(); };
        DetachedFromVisualTree += (_, _) => { Leave(); shown = false; };
    }

    private static ScrollViewer Scroller() => new() { HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
    private Spot? Here => Trail.Count > 0 ? Trail[^1] : wide ? Spot.Subscription : null;

    protected override Size MeasureOverride(Size room)
    {
        var now = room.Width >= 740;
        if (now != wide) { wide = now; Dispatcher.UIThread.Post(Render); }
        return base.MeasureOverride(room);
    }

    // MARK: переходы

    /// <summary>Сохраняет то, что ещё набирают на странице.</summary>
    public void Leave() { var last = leave; leave = null; last?.Invoke(); }

    private void Open(Spot spot, bool top = false)
    {
        Leave();
        if (top) Trail.Clear();
        Trail.Add(spot);
        problem = null;
        page.Offset = default;
        Enter();
        Render();
    }

    private void Enter() { if (Here == Spot.Subscription) _ = model.LoadDevices(); }
    public void Back() { if (Trail.Count == 0) return; Leave(); Trail.RemoveAt(Trail.Count - 1); problem = null; page.Offset = default; Render(); }
    public void Home() { Leave(); Trail.Clear(); page.Offset = default; Enter(); Render(); }

    public void Edit(RoutingProfile profile)
    {
        draft = profile;
        (name, direct, proxy, block) = (profile.Name, string.Join("\n", profile.Direct), string.Join("\n", profile.Proxy), string.Join("\n", profile.Block));
        if (!Trail.Contains(Spot.Routing)) { Trail.Clear(); Trail.Add(Spot.Routing); }
        if (Here != Spot.Profile) Open(Spot.Profile); else Render();
    }

    public void Refresh(What what)
    {
        if (!shown) return;
        var here = Here;
        if ((what & What.Log) != 0 && here == Spot.Logs) Fill();
        var need = What.Options | What.Subscription;
        if (here == Spot.Subscription) need |= What.Devices;
        if (here is Spot.About) need |= What.Update;
        if (here == Spot.Method) need |= What.Phase;
        // Пока человек печатает, страницу под ним не пересобираем.
        if ((what & need) != 0 && here is not (Spot.Profile or Spot.Logs)) Render();
    }

    private void Render()
    {
        if (!shown || model.Subscription is not { } subscription) return;
        Children.Clear();
        foreach (var old in new[] { list, page }) if (old.Parent is Panel p) p.Children.Remove(old);
        var here = Here;
        if (here is { } spot) page.Content = Frame(spot);
        if (wide || here == null) list.Content = Menu(subscription, here);
        if (!wide) { Children.Add(here == null ? list : page); return; }
        var grid = new Grid { ColumnDefinitions = new("5*,6*") };
        grid.Children.Add(list.At(0));
        grid.Children.Add(page.At(1));
        Children.Add(grid);
    }

    // MARK: список

    private Control Menu(Subscription subscription, Spot? here)
    {
        var options = model.Options;
        var top = wide && Trail.Count > 0 ? Trail[0] : here;
        Control Go(string title, string icon, Spot spot, string? value = null) => Item(title, icon, value: value, active: wide && top == spot, trail: Forward(), click: () => Open(spot, true));

        // Маскот выглядывает из-за верхнего края карточки, ноги закрыты.
        var peek = new Mascot(model.IsExpired ? Pose.Expired : Pose.Shield) { Width = 150, Height = 150, HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Margin = new(0, 0, 14, 0) };
        var days = subscription.DaysLeft;
        var plan = new Tap(Cells("*,Auto", 10, Column(2, Fit(Display(Headline(subscription), 18, P.Ink)), Text(TermLine(subscription), 13, P.Ink2, FontWeight.Medium)), Forward()), () => Open(Spot.Subscription, true))
            { Radius = 23, Padding = new(18, 14), Label = Tr("Открыть подписку", "Open subscription"), IsMarked = wide && top == Spot.Subscription };
        var head = new Panel { Children = { Display(Tr("Настройки", "Settings"), 23, P.Ink).Pad(6, 42), peek, Card(plan, new(0)).Pad(0, 104) } };
        head.Children[0].VerticalAlignment = VerticalAlignment.Top;

        return Limit(Column(16, head,
            Group(Tr("Подключение", "Connection"), null,
                Go(Tr("Маршрутизация", "Routing"), Icons.Route, Spot.Routing, options.Profile?.Title ?? Tr("Выкл.", "Off")),
                Go(Tr("Пинг", "Ping"), Icons.Gauge, Spot.Ping, Named(options.PingMethod))),
            Group(Tr("Приложение", "App"), null,
                Go(Tr("Вид и язык", "Look and language"), Icons.Look, Spot.Look, Named(options.Theme)),
                Go(Tr("Запуск", "Startup"), Icons.Bolt, Spot.Startup),
                Item(Tr("Поддержка", "Support"), Icons.Chat, trail: Outside(), click: () => Links.Open(subscription.Support ?? Links.Support))),
            Group(null, null,
                Go(Tr("Другие настройки", "Other settings"), Icons.Sliders, Spot.Other),
                Go(Tr("О приложении", "About"), Icons.Info, Spot.About, Store.Version))), new(20, 10, 20, 20));
    }

    private static Control Limit(Control body, Thickness margin) { body.MaxWidth = 560; body.Margin = margin; return body; }

    internal static string Headline(Subscription s) => s.IsExpired(DateTimeOffset.UtcNow) ? Tr("Подписка закончилась", "Subscription ended")
        : s.DaysLeft is { } days ? Tr($"Осталось {days} {Lang.Days(days)}", $"{days} {Lang.Days(days)} left") : Tr("Подписка активна", "Subscription active");

    private static string TermLine(Subscription s) => s.Expires is not { } end ? Tr("Действует бессрочно", "Never expires")
        : $"{(s.IsExpired(DateTimeOffset.UtcNow) ? Tr("Действовала до", "Was valid until") : Tr("Действует до", "Valid until"))} {Lang.Date(end)}";

    private static string Named(PingMethod way) => way switch { PingMethod.Tcp => "TCP", PingMethod.Get => Tr("Прокси GET", "Proxy GET"), _ => Tr("Прокси HEAD", "Proxy HEAD") };
    private static string Named(ThemeChoice theme) => theme switch { ThemeChoice.System => Tr("Как в системе", "System"), ThemeChoice.Light => Tr("Светлая", "Light"), _ => Tr("Тёмная", "Dark") };
    private static string Named(LogLevel level) => level == LogLevel.None ? Tr("Выключены", "Off") : level.ToString();
    private static string Named(int way) => way == 0 ? Tr("Сам выберет", "Automatic") : Tr($"Способ {way}", $"Method {way}");
    private static string Named(AgentChoice agent) => agent switch { AgentChoice.Deal => "Deal Connect", AgentChoice.Own => Tr("Свой", "Custom"), _ => agent == AgentChoice.Happ ? "Happ" : "v2rayNG" };

    // MARK: страницы

    private Control Frame(Spot spot)
    {
        var (title, side, body) = spot switch
        {
            Spot.Subscription => (Tr("Подписка", "Subscription"), Round(Icons.Refresh, Tr("Обновить подписку", "Refresh subscription"), () => { _ = model.Refresh(); _ = model.LoadDevices(); }), Plan()),
            Spot.Routing => (Tr("Маршрутизация", "Routing"), null, Routing()),
            Spot.Profile => (model.Options.Profiles.Any(p => p.Id == draft.Id) ? Tr("Профиль", "Profile") : Tr("Новый профиль", "New profile"), null, Profile()),
            Spot.Ping => (Tr("Пинг", "Ping"), null, PingWays()),
            Spot.Look => (Tr("Вид и язык", "Look and language"), null, Look()),
            Spot.Startup => (Tr("Запуск", "Startup"), null, Startup()),
            Spot.Other => (Tr("Другие настройки", "Other settings"), null, Other()),
            Spot.Stats => (Tr("Статистика", "Statistics"), null, Stats()),
            Spot.Logs => (Tr("Журналы", "Logs"), null, Logs()),
            Spot.Method => (Tr("Способ подключения", "Connection method"), null, Methods()),
            Spot.Agent => ("User-Agent", null, Agents()),
            _ => (Tr("О приложении", "About"), (Tap?)null, About()),
        };
        if (side != null && spot == Spot.Subscription) side.IsEnabled = !model.IsLoading;
        var back = wide && Trail.Count < 2 ? null : Round(Icons.Left, Tr("Назад", "Back"), Back);
        var head = Cells("Auto,*,Auto", 12, back, Fit(Display(title, 19, P.Ink)), side);
        head.MinHeight = 46;
        return Limit(Column(14, head, problem == null ? null : Text(problem, 14, P.Danger).Pad(6, 0, 6), body), new(20, 14, 20, 20));
    }

    private Control Plan()
    {
        var s = model.Subscription!;
        var expired = model.IsExpired;
        Control? top = null;
        // В широком окне срок уже написан слева, второй раз его не повторяем.
        if (wide) { }
        else if (s.DaysLeft is { } days && !expired)
        {
            var number = Display($"{days}", 40, P.Ink, FontWeight.Black);
            var word = Display(Lang.Days(days), 16, P.Ink2, FontWeight.Bold);
            (word.VerticalAlignment, word.Margin) = (VerticalAlignment.Bottom, new(0, 0, 0, 7));
            top = Line(9, number, word);
        }
        else top = Fit(Display(Headline(s), 19, P.Ink));
        var used = Lang.Size(s.Used);
        var card = Card(Column(4, top, wide ? null : Text(TermLine(s), 14, P.Ink2, FontWeight.Medium),
            Cells("*,Auto", 12, Text(Tr("Трафик", "Traffic"), 14, P.Ink2, FontWeight.Medium), Text(s.Limit > 0 ? $"{used} {Tr("из", "of")} {Lang.Size(s.Limit)}" : $"{used}, {Tr("без лимита", "unlimited")}", 14, P.Ink)).Pad(0, wide ? 0 : 12),
            s.Limit > 0 ? Shell.Bar((double)s.Used / s.Limit).Pad(0, 6) : null,
            model.Problem is { } wrong ? Text(wrong, 13, P.Danger).Pad(0, 8) : null,
            Wide(expired ? Tr("Продлить", "Renew") : Tr("Личный кабинет", "Your account"), () => Links.Open(Links.Cabinet), main: true).Pad(0, 14)), new(20));
        return Column(16, card, DeviceGroup(), Group(null, null, Item(Tr("Удалить подписку", "Remove subscription"), Icons.Trash, color: P.Danger, click: () =>
            shell.Ask(Tr("Удалить подписку?", "Remove subscription?"), Tr("Серверы исчезнут из приложения, VPN отключится. Сама подписка останется, её можно добавить снова по ссылке.", "Servers disappear from the app and VPN turns off. The subscription itself stays, you can add it again with the link."),
                Tr("Удалить", "Remove"), () => _ = model.RemoveSubscription()))));
    }

    private static bool IsPhone(Slot d) => new[] { "android", "ios", "iphone", "ipad" }.Any(word => $"{d.Name} {d.System}".Contains(word, StringComparison.OrdinalIgnoreCase));

    private Control DeviceGroup()
    {
        var title = Tr("Устройства", "Devices");
        if (model.DevicesProblem is { } wrong) return Group(title, null, Item(wrong, Icons.Pc, trail: new Glyph(Icons.Refresh, B(P.Ink3), 17, 2.4), click: () => _ = model.LoadDevices()));
        if (model.Devices is not { } all) return Group(title, null, Item(Tr("Загружаем список", "Loading"), Icons.Pc));
        if (all.Limit > 0) title += $" · {all.Devices.Count} {Tr("из", "of")} {all.Limit}";
        if (all.Devices.Count == 0) return Group(title, null, Item(Tr("Пока ни одного", "None yet"), Icons.Pc));
        return Group(title, null, all.Devices.Select(d => Item(d.Name, IsPhone(d) ? Icons.Phone : Icons.Pc,
            detail: string.Join(" · ", new[] { d.IsThis ? Tr("Это устройство", "This device") : "", d.System }.Where(t => t.Length > 0)) is { Length: > 0 } about ? about : null,
            // Себя не удаляем: при следующем обновлении компьютер всё равно записался бы снова.
            trail: d.IsThis ? null : Round(Icons.Trash, Tr("Удалить", "Remove"), () => shell.Ask(Tr($"Удалить {d.Name}?", $"Remove {d.Name}?"), Tr("Место освободится для другого устройства.", "This frees a slot for another device."), Tr("Удалить", "Remove"), () => _ = model.LoadDevices(d)), bare: true))).ToArray<Control?>());
    }

    // MARK: маршрутизация

    private Control Routing()
    {
        var options = model.Options;
        string About(RoutingProfile p)
        {
            if (p.Id == RoutingProfile.Russia) return Tr("Яндекс, ВКонтакте, банки и адреса .ru напрямую", "Yandex, VK, banks and .ru sites go directly");
            if (p.Id == RoutingProfile.Ads) return Tr("Рекламные адреса закрыты, остальное через VPN", "Ad addresses blocked, the rest through VPN");
            var parts = new[] { (p.Direct.Length, Tr("напрямую", "direct")), (p.Proxy.Length, Tr("через VPN", "through VPN")), (p.Block.Length, Tr("закрыто", "blocked")) }.Where(x => x.Item1 > 0).Select(x => $"{x.Item2} {x.Item1}")
                .Append(p.RestDirect ? Tr("остальное напрямую", "the rest direct") : Tr("остальное через VPN", "the rest through VPN"));
            var text = string.Join(", ", parts);
            return char.ToUpper(text[0]) + text[1..];
        }
        return Column(16,
            Group(null, options.Routing ? null : Tr("Сейчас все сайты открываются через VPN.", "All sites open through VPN now."),
                Toggle(Tr("Использовать маршрутизацию", "Use routing"), Tr("Часть сайтов пойдёт напрямую или будет закрыта", "Some sites go directly or get blocked"), options.Routing, on => model.Change(o => o with { Routing = on }))),
            Group(Tr("Профили", "Profiles"), null, options.AllProfiles.Select(p => Choice(p.Title, About(p), options.Routing && options.ProfileId == p.Id,
                () => model.Change(o => o with { Routing = true, ProfileId = p.Id }), p.IsBuiltIn ? null : Round(Icons.Edit, Tr("Изменить", "Edit"), () => Edit(p), bare: true))).ToArray<Control?>()),
            Cells("*,*", 10, Chip(Tr("Новый", "New"), Icons.Plus, () => Edit(RoutingProfile.Fresh())), Chip(Tr("Из буфера", "From clipboard"), Icons.Import, async () =>
            {
                var text = TopLevel.GetTopLevel(this)?.Clipboard is { } board ? await board.TryGetTextAsync() : null;
                if (RoutingProfile.Import(text ?? "") is { } profile) { Edit(profile); return; }
                problem = Tr("В буфере нет профиля маршрутизации.", "There is no routing profile in the clipboard.");
                Render();
            })));
    }

    /// <summary>Собирает профиль из полей или объясняет, какая строка непонятна.</summary>
    private RoutingProfile? Collect()
    {
        problem = null;
        string[]? List(string text)
        {
            var result = new List<string>();
            foreach (var raw in text.Split(['\n', '\r', ',', ' '], StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
            {
                var clean = Address.Clean(raw);
                if (clean == null) { problem = Tr($"Непонятный адрес: {raw}", $"Unknown address: {raw}"); return null; }
                if (clean.StartsWith("geo") && !model.Geo.Has(clean)) { problem = Tr($"Такого списка нет: {clean}", $"No such list: {clean}"); return null; }
                result.Add(clean);
            }
            return result.Distinct().ToArray();
        }
        if (List(direct) is { } a && List(proxy) is { } b && List(block) is { } c) return draft with { Name = name.Trim() is { Length: > 0 } n ? n[..Math.Min(60, n.Length)] : Tr("Мой профиль", "My profile"), Direct = a, Proxy = b, Block = c };
        page.Offset = default;
        Render();
        return null;
    }

    private Control Profile()
    {
        var known = model.Options.Profiles.Any(p => p.Id == draft.Id);
        return Column(16,
            Group(Tr("Название", "Name"), null, Input(name, Tr("Мой профиль", "My profile"), t => name = t)),
            Group(Tr("Все остальные сайты", "All other sites"), null, Segments([(false, Tr("Через VPN", "Through VPN")), (true, Tr("Напрямую", "Direct"))], draft.RestDirect, v => { draft = draft with { RestDirect = v }; Render(); }).Pad(0, 10, 0, 10)),
            Group(Tr("Напрямую, без VPN", "Direct, without VPN"), null, Input(direct, "vk.com\ngeosite:category-ru\n192.168.1.0/24", t => direct = t, many: true)),
            Group(Tr("Через VPN", "Through VPN"), null, Input(proxy, "youtube.com\ngeosite:telegram", t => proxy = t, many: true)),
            Group(Tr("Закрыть", "Block"), Tr("Каждый адрес с новой строки.", "One address per line."), Input(block, "geosite:category-ads-all", t => block = t, many: true)),
            Cells("*,*", 10, Wide(Tr("Сохранить", "Save"), () => { if (Collect() is { } done) { Back(); model.SaveProfile(done); } }, main: true),
                Wide(copy == "profile" ? Tr("Скопировано", "Copied") : Tr("Копировать ссылку", "Copy link"), () => { if (Collect() is { } done) Copy("profile", done.ToLink()); }, icon: copy == "profile" ? Icons.Check : Icons.Copy)),
            known ? Wide(Tr("Удалить профиль", "Delete profile"), () => shell.Ask(Tr("Удалить профиль?", "Delete profile?"), draft.Title, Tr("Удалить", "Delete"), () => { Back(); model.RemoveProfile(draft.Id); }), danger: true) : null);
    }

    private async void Copy(string what, string text)
    {
        if (TopLevel.GetTopLevel(this)?.Clipboard is not { } board) return;
        await board.SetTextAsync(text);
        copy = what;
        copied.Stop();
        copied.Start();
        if (Here != Spot.Logs) Render();
    }

    // MARK: пинг

    private Control PingWays()
    {
        var options = model.Options;
        var url = options.TestUrl;
        var seconds = options.PingTimeout;
        void Save() => model.Change(o => o with { PingTimeout = seconds, TestUrl = Options.CleanUrl(url) ?? o.TestUrl });
        leave = Save;
        var time = Text("", 15, P.Accent, wrap: false).Steady();
        void Show() => time.Text = $"{seconds} {Tr("с", "s")}";
        Show();
        var wrong = Text(Tr("Адрес должен начинаться с https://", "The address must start with https://"), 13, P.Danger).Pad(4, 0, 0, 10);
        wrong.IsVisible = false;
        var box = Input(url, Options.UsualUrl, t => { url = t; wrong.IsVisible = Options.CleanUrl(t) == null; });
        box.LostFocus += (_, _) => Dispatcher.UIThread.Post(Save);
        (string, string?) About(PingMethod way) => (Named(way), way switch
        {
            PingMethod.Tcp => Tr("Быстро: время соединения с сервером", "Fast: time to connect to the server"),
            PingMethod.Get => Tr("Открывает страницу через сервер, самый честный", "Opens a page through the server, the most honest"),
            _ => Tr("То же, но без загрузки страницы", "The same without loading the page"),
        });
        return Column(16,
            Group(Tr("Как проверять", "Method"), null, Enum.GetValues<PingMethod>().Select(way => Choice(About(way).Item1, About(way).Item2, options.PingMethod == way, () => { Save(); model.Change(o => o with { PingMethod = way }); })).ToArray<Control?>()),
            Group(null, null, Column(2, Cells("*,Auto", 12, Text(Tr("Ждать ответа", "Timeout"), 15, P.Ink), time).Pad(0, 12), Slider(seconds, 1, Options.MaxTimeout, Tr("Ждать ответа, секунд", "Timeout, seconds"), v => { seconds = v; Show(); }))),
            Group(Tr("Адрес проверки", "Test address"), Tr("Нужен для пинга через прокси и проверки при подключении.", "Used for proxy ping and the check on connect."),
                Column(0, box, wrong), options.TestUrl == Options.UsualUrl ? null : Item(Tr("Вернуть обычный", "Restore default"), color: P.Accent, click: () => { url = Options.UsualUrl; Save(); })));
    }

    // MARK: вид и запуск

    private Control Look()
    {
        var options = model.Options;
        Control Preview(ThemeChoice theme)
        {
            Color light = Color.Parse("#E9EFFC"), dark = Color.Parse("#171A21");
            var active = options.Theme == theme;
            IBrush fill = theme == ThemeChoice.Light ? B(light) : theme == ThemeChoice.Dark ? B(dark)
                : new LinearGradientBrush { StartPoint = RelativePoint.TopLeft, EndPoint = new(1, 0, RelativeUnit.Relative), GradientStops = { new(light, 0), new(light, 0.5), new(dark, 0.5), new(dark, 1) } };
            var small = new Panel { Children = {
                new Border { Width = 30, Height = 30, CornerRadius = new(15), Background = Down(Fade(High, 0.4), Fade(Low, 0.4)), VerticalAlignment = VerticalAlignment.Top, HorizontalAlignment = HorizontalAlignment.Center },
                new Border { Height = 12, CornerRadius = new(6), Background = Helmet, VerticalAlignment = VerticalAlignment.Bottom } } };
            var body = new Border { Height = 84, CornerRadius = new(17), Background = fill, Padding = new(12), Child = small, BorderBrush = active ? Helmet : B(P.Line), BorderThickness = new(active ? 2.5 : 1) };
            var word = Text(Named(theme), 13, active ? P.Accent : P.Ink2, wrap: false);
            return new Tap(Column(7, body, Fit(word, HorizontalAlignment.Center)), () => model.Change(o => o with { Theme = theme })) { Radius = 18, Padding = new(3), Label = Named(theme) };
        }
        return Column(16,
            Group(Tr("Тема", "Theme"), null, Cells("*,*,*", 8, Preview(ThemeChoice.System), Preview(ThemeChoice.Light), Preview(ThemeChoice.Dark)).Pad(0, 10, 0, 10)),
            Group(Tr("Размер текста", "Text size"), null, Segments([(TextSize.Small, Tr("Мелкий", "Small")), (TextSize.Normal, Tr("Обычный", "Normal")), (TextSize.Large, Tr("Крупный", "Large"))], options.TextSize, v => model.Change(o => o with { TextSize = v })).Pad(0, 10, 0, 10)),
            Group("Язык · Language", null, Segments([(false, "Русский"), (true, "English")], options.English, v => model.Change(o => o with { English = v })).Pad(0, 10, 0, 10)));
    }

    private Control Startup() => Group(null, Tr("Крестик убирает окно к часам, VPN продолжает работать. Выйти совсем можно из меню значка у часов.", "Closing the window hides it near the clock and VPN keeps working. To quit, use the icon menu near the clock."),
        Toggle(Tr("Запускать вместе с Windows", "Start with Windows"), Tr("Окно не появится, только значок у часов", "Only the icon near the clock, no window"), model.Store.AutoStart, on => { model.Store.AutoStart = on; Render(); }),
        Toggle(Tr("Подключаться при запуске", "Connect on start"), Tr("VPN включится сам, как только откроется приложение", "VPN turns on as soon as the app opens"), model.Options.ConnectOnStart, on => model.Change(o => o with { ConnectOnStart = on })));

    // MARK: другие настройки

    private Control Other() => Group(null, null,
        Item(Tr("Статистика", "Statistics"), Icons.Chart, value: model.Options.Statistics ? Tr("Включена", "On") : Tr("Выключена", "Off"), trail: Forward(), click: () => Open(Spot.Stats)),
        Item(Tr("Журналы", "Logs"), Icons.Log, value: Named(model.Options.LogLevel), trail: Forward(), click: () => Open(Spot.Logs)),
        Item(Tr("Способ подключения", "Connection method"), Icons.Link, value: Named(model.Options.Method), trail: Forward(), click: () => Open(Spot.Method)),
        Item("User-Agent", Icons.Badge, value: Named(model.Options.Agent), trail: Forward(), click: () => Open(Spot.Agent)));

    private Control Methods()
    {
        var now = model.Phase == Status.On && model.Status!.Method > 0 ? Tr($"Сейчас работает способ {model.Status.Method}.", $"Method {model.Status.Method} is in use now.") : null;
        Control Way(int way, string title, string about) => Choice(title, about, model.Options.Method == way, () => model.Change(o => o with { Method = way }));
        return Group(null, now,
            Way(0, Named(0), Tr("Пробует первый, а если не вышло, второй", "Tries the first one, then the second")),
            Way(1, Named(1), Tr("Подходит почти всем компьютерам", "Suits almost any computer")),
            Way(2, Named(2), Tr("Если первый мешает другой программе", "If the first one conflicts with another app")));
    }

    private Control Agents()
    {
        var own = model.Options.OwnAgent;
        void Save() => model.Change(o => o with { OwnAgent = new string(own.Where(c => c is >= ' ' and <= '~').Take(200).ToArray()).Trim() });
        leave = Save;
        var box = Input(own, "MyClient/1.0", t => own = t);
        return Group(null, Tr("Так приложение представляется серверу подписок. Если серверы загружаются, менять ничего не нужно.", "This is how the app introduces itself to the subscription server. If servers load fine, leave it as is."),
            [.. Enum.GetValues<AgentChoice>().Select(a => Choice(Named(a), a == AgentChoice.Own ? null : new Options { Agent = a }.UserAgent(Store.Version), model.Options.Agent == a, () => { Save(); model.Change(o => o with { Agent = a }); })), model.Options.Agent == AgentChoice.Own ? box : null]);
    }

    // MARK: статистика

    internal static Func<List<Statistics.Day>>? Pretend { get; set; }

    private Control Stats()
    {
        var days = Pretend?.Invoke() ?? model.Statistics.Last(30);
        var toggle = Group(null, null, Toggle(Tr("Считать трафик", "Count traffic"), Tr("И показывать скорость на главном экране", "And show speed on the home screen"), model.Options.Statistics, on => model.Change(o => o with { Statistics = on })));
        if (days.All(d => d.Total == 0 && d.Seconds == 0)) return Column(16, toggle, Text(Tr("Здесь появится трафик за последние 30 дней.", "Traffic for the last 30 days will appear here."), 14, P.Ink3, FontWeight.Medium).Pad(18, 0, 18));
        Control Figure(string title, long bytes) => Column(2, Text(title, 13, P.Ink3), Fit(Display(Lang.Size(bytes), 18, P.Ink)));
        Control Pair(string title, string value) { var row = Cells("*,Auto", 12, Text(title, 15, P.Ink), Text(value, 15, P.Ink2, FontWeight.Medium)); row.Margin = new(0, 13); return row; }
        var week = days.TakeLast(7).ToList();
        var most = Math.Max(1, week.Max(d => d.Total));
        var bars = new Grid { ColumnDefinitions = new("*,*,*,*,*,*,*"), ColumnSpacing = 8, Height = 116 };
        for (var i = 0; i < 7; i++)
        {
            var last = i == 6;
            var bar = new Border { Height = Math.Max(4, 90.0 * week[i].Total / most), CornerRadius = new(8), VerticalAlignment = VerticalAlignment.Bottom, Background = last ? Helmet : Down(Fade(High, 0.45), Fade(High, 0.3)) };
            var word = Text(week[i].Date.ToString("ddd", Lang.Culture), 12, last ? P.Accent : P.Ink3, wrap: false);
            word.HorizontalAlignment = HorizontalAlignment.Center;
            var cell = new Grid { RowDefinitions = new("*,Auto"), RowSpacing = 6, Background = Brushes.Transparent, Children = { bar.At(0), word.At(0, 1) } };
            ToolTip.SetTip(cell, Lang.Size(week[i].Total));
            bars.Children.Add(cell.At(i));
        }
        return Column(16, toggle, Card(Column(16, Cells("*,*", 12, Figure(Tr("Сегодня", "Today"), days[^1].Total), Figure(Tr("За 30 дней", "30 days"), days.Sum(d => d.Total))), bars), new(20)),
            Group(null, null, Pair(Tr("Скачано", "Downloaded"), Lang.Size(days.Sum(d => d.Down))), Pair(Tr("Отправлено", "Uploaded"), Lang.Size(days.Sum(d => d.Up))), Pair(Tr("Время под VPN", "Time on VPN"), Lang.Duration(days.Sum(d => d.Seconds)))),
            Group(null, null, Item(Tr("Сбросить статистику", "Reset statistics"), Icons.Trash, color: P.Danger, click: () => shell.Ask(Tr("Сбросить статистику?", "Reset statistics?"), Tr("Все накопленные цифры исчезнут.", "All collected numbers will be erased."), Tr("Сбросить", "Reset"), () => { model.Statistics.Clear(); Render(); }))));
    }

    // MARK: журналы

    private static bool IsCore(string line) => line.Length > 9 && (line.AsSpan(9).StartsWith("Xray: ") || line.AsSpan(9).StartsWith("sing-box: "));
    private static bool Is(string line, string start) => line.Length > 9 && line.AsSpan(9).StartsWith(start);

    private IEnumerable<string> Picked() => model.Log.Where(l => journal switch
    {
        1 => IsCore(l), 2 => Is(l, CoreProcess.Sites), 3 => Is(l, AppModel.Mine), _ => !IsCore(l) && !Is(l, CoreProcess.Sites) && !Is(l, AppModel.Mine),
    });

    private void Fill()
    {
        if (lines == null) return;
        var text = string.Join("\n", Picked().TakeLast(600));
        if (text.Length == 0) text = journal == 2 && !model.Options.LogAccess ? Tr("Адреса сайтов не записываются. Это можно включить ниже.", "Site addresses are not recorded. You can turn this on below.") : Tr("Пока пусто", "Nothing yet");
        if (lines.Text == text) return;
        lines.Text = text;
        lines.CaretIndex = text.Length;
    }

    private Control Logs()
    {
        var options = model.Options;
        lines = Input("", Tr("Журнал", "Log"), _ => { }, many: true);
        (lines.IsReadOnly, lines.FontFamily, lines.FontSize, lines.Height, lines.MaxHeight, lines.Margin) = (true, new("Cascadia Mono, Consolas, Menlo, monospace"), 12, 320, 320, default);
        Fill();
        var button = Chip(copy == "log" ? Tr("Скопировано", "Copied") : Tr("Скопировать для поддержки", "Copy for support"), copy == "log" ? Icons.Check : Icons.Copy, () => { });
        button.Click += (_, _) => { Copy("log", Report()); Render(); };
        return Column(16,
            Segments([(0, Tr("Связь", "Link")), (1, Tr("Ядро", "Core")), (2, Tr("Сайты", "Sites")), (3, Tr("Подписка", "Sub"))], journal, v => { journal = v; Render(); }),
            lines, Cells("*,Auto", 10, button, Round(Icons.Trash, Tr("Очистить", "Clear"), () => { model.Log.Clear(); Fill(); })),
            Group(Tr("Что записывать", "What to record"), Tr("Журнал остаётся на этом компьютере. Ссылки и ключей в нём нет.", "The log stays on this computer. It has no links or keys."),
                [.. Enum.GetValues<LogLevel>().Select(level => Choice(level == LogLevel.None ? Tr("Ничего", "Nothing") : level.ToString(), level switch
                {
                    LogLevel.Error => Tr("Только ошибки", "Errors only"), LogLevel.Warning => Tr("Ошибки и предупреждения", "Errors and warnings"),
                    LogLevel.Info => Tr("Подробно", "Detailed"), LogLevel.Debug => Tr("Всё, для поиска неполадок", "Everything, for troubleshooting"), _ => null,
                }, options.LogLevel == level, () => { model.Change(o => o with { LogLevel = level }); Render(); })),
                Toggle(Tr("Адреса сайтов", "Site addresses"), Tr("Видны только в этом окне, на диск не пишутся", "Shown only in this window, never saved to disk"), options.LogAccess, on => { model.Change(o => o with { LogAccess = on }); Render(); }, options.LogLevel != LogLevel.None)]));
    }

    /// <summary>Для поддержки: всё, кроме адресов открытых сайтов.</summary>
    private string Report() => $"Deal Connect {Store.Version}, Windows {Environment.OSVersion.Version}, {Named(model.Options.Method)}, {model.Options.Profile?.Title ?? "—"}\n{model.Phase} {model.Status?.Problem}\n\n"
        + string.Join("\n", model.Log.Where(l => !Is(l, CoreProcess.Sites)).TakeLast(1500));

    // MARK: о приложении

    private Control About()
    {
        var logo = Column(10, Logo(72), Display("Deal Connect", 18, P.Ink));
        logo.Margin = new(0, 4);
        foreach (var part in logo.Children) part.HorizontalAlignment = HorizontalAlignment.Center;
        var device = model.Store.Device();
        Control Site(string title, string icon, string address) => Item(title, icon, trail: Outside(), click: () => Links.Open(address));
        return Column(16, logo,
            Group(null, null,
                Item(Tr("Версия приложения", "App version"), detail: model.UpToDate switch { true => Tr("Новее пока нет", "You have the latest"), false => Tr("Не получилось проверить", "Could not check"), _ => null }, value: Store.Version, trail: new Glyph(Icons.Refresh, B(P.Ink3), 16, 2.4), click: () => _ = model.CheckUpdate(true)),
                Item(Tr("Версия Xray", "Xray version"), value: Versions.Xray), Item(Tr("Версия sing-box", "sing-box version"), value: Versions.SingBox)),
            Group(null, null, Site(Tr("Условия использования", "Terms of use"), Icons.Log, Links.Terms), Site(Tr("Политика конфиденциальности", "Privacy policy"), Icons.Shield, Links.Privacy),
                Site(Tr("Telegram-канал", "Telegram channel"), Icons.Channel, Links.Channel), Site(Links.Mail, Icons.Mail, "mailto:" + Links.Mail)),
            Group(Tr("Устройство", "Device"), null, Item(Tr("Модель", "Model"), value: device.Model), Item(Tr("Система", "System"), value: "Windows " + device.System),
                Item("HWID", detail: device.Id, trail: new Glyph(copy == "hwid" ? Icons.Check : Icons.Copy, B(copy == "hwid" ? P.Mint : P.Ink3), 17), click: () => Copy("hwid", device.Id))));
    }
}
