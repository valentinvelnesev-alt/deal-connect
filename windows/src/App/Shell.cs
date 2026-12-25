using Avalonia;
using Avalonia.Animation;
using Avalonia.Animation.Easings;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Transformation;
using Avalonia.Platform;
using Avalonia.Threading;
using static DealConnect.App.Ui;

namespace DealConnect.App;

/// <summary>Окно: слева разделы, справа страница. Узкое окно выглядит как телефон: разделы переезжают вниз.</summary>
public sealed class Shell : Window
{
    private readonly AppModel model;
    private readonly Panel root = new();
    private readonly Border notice = new() { VerticalAlignment = VerticalAlignment.Top, HorizontalAlignment = HorizontalAlignment.Center };
    private readonly Panel sheet = new() { IsVisible = false };
    private ContentControl place = new();
    private HomePage? home;
    private SettingsPage? settings;
    private Control? tabs;
    private bool onSettings, narrow;
    public bool Leaving { get; set; }

    public Shell(AppModel model)
    {
        this.model = model;
        Title = "Deal Connect";
        Icon = new WindowIcon(AssetLoader.Open(new Uri("avares://DealConnect/icon.ico")));
        (MinWidth, MinHeight) = (400, 560);
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        (Width, Height) = model.Store is { Width: >= 400 and < 5000, Height: >= 560 and < 4000 } s ? (s.Width, s.Height) : (980, 680);
        if (model.Store.Maximized) WindowState = WindowState.Maximized;
        Content = root;
        Build();
        model.Changed += Refresh;
        // Windows сменила тему, а у нас выбрано «Как в системе».
        ActualThemeVariantChanged += (_, _) => { if (P.Dark != (ActualThemeVariant == Avalonia.Styling.ThemeVariant.Dark)) Build(); };
        Closing += (_, e) =>
        {
            Remember();
            // Крестик прячет окно к часам: VPN продолжает работать. Выйти совсем можно из меню значка.
            if (Leaving || e.CloseReason is WindowCloseReason.OSShutdown or WindowCloseReason.ApplicationShutdown) return;
            e.Cancel = true;
            Hide();
        };
        KeyDown += (_, e) => { if (e.Key == Key.Escape) { if (sheet.IsVisible) CloseSheet(); else if (onSettings) settings?.Back(); else home?.Back(); } };
    }

    public void Remember()
    {
        settings?.Leave();
        model.Store.Maximized = WindowState == WindowState.Maximized;
        if (WindowState == WindowState.Normal) (model.Store.Width, model.Store.Height) = (Bounds.Width, Bounds.Height);
        model.Store.Save();
    }

    protected override void OnPropertyChanged(AvaloniaPropertyChangedEventArgs change)
    {
        base.OnPropertyChanged(change);
        if (change.Property == ClientSizeProperty && root != null && narrow != ClientSize.Width < 640) Frame();
    }

    /// <summary>Собирает всё заново: при запуске и после смены темы, языка или размера букв.</summary>
    private void Build()
    {
        DealApp.Dress(model.Options);
        Background = B(P.Base);
        home = new(model, this);
        settings = new(model, this, settings?.Trail ?? []);
        Frame();
        Notice();
    }

    private void Frame()
    {
        narrow = (ClientSize.Width > 0 ? ClientSize.Width : Width) < 640;
        place.Content = null;
        place = new ContentControl { HorizontalContentAlignment = HorizontalAlignment.Stretch, VerticalContentAlignment = VerticalAlignment.Stretch };
        root.Children.Clear();
        root.Children.Add(new Backdrop());
        var ready = model.Subscription != null;
        tabs = ready ? Tabs() : null;
        var page = new Grid { ColumnDefinitions = new("Auto,*"), RowDefinitions = new("*,Auto") };
        page.Children.Add(place.At(1));
        if (tabs != null) page.Children.Add(narrow ? tabs.At(1, 1) : tabs.At(0));
        if (!narrow && tabs != null) Grid.SetRowSpan(tabs, 2);
        PlaceNotice();
        root.Children.AddRange([page, notice, sheet]);
        Go(onSettings && ready);
    }

    public void Go(bool toSettings)
    {
        onSettings = toSettings;
        place.Content = toSettings ? settings : home;
        Mark();
    }

    /// <summary>Открывает страницу настроек сразу, для снимков.</summary>
    internal void OpenFor(IEnumerable<Spot> trail) { settings!.Trail.Clear(); settings.Trail.AddRange(trail); Go(true); }

    // MARK: разделы

    private readonly List<(Border Drop, Glyph Glyph, TextBlock Word)> marks = [];

    private Control Tabs()
    {
        marks.Clear();
        Control Tab(string title, string icon, bool target)
        {
            var glyph = new Glyph(icon, B(P.Ink2), 21, 2);
            var word = Text(title, 11, P.Ink2, wrap: false);
            var drop = new Border { CornerRadius = new(narrow ? Pill : 20) };
            marks.Add((drop, glyph, word));
            var body = Column(1, glyph, word);
            (body.HorizontalAlignment, body.VerticalAlignment, word.HorizontalAlignment) = (HorizontalAlignment.Center, VerticalAlignment.Center, HorizontalAlignment.Center);
            return new Tap(new Panel { Children = { drop, body } }, () =>
            {
                // Повторное нажатие возвращает раздел к началу.
                if (onSettings == target) { if (target) settings?.Home(); else home?.Back(); }
                Go(target);
            }) { Radius = narrow ? Pill : 20, Label = title, Width = narrow ? 116 : 78, Height = narrow ? 48 : 60, VerticalContentAlignment = VerticalAlignment.Stretch };
        }
        var first = Tab(Tr("Главная", "Home"), Icons.Planet, false);
        var second = Tab(Tr("Настройки", "Settings"), Icons.Sliders, true);
        if (narrow) return new Border
        {
            Child = Line(2, first, second), Background = Glass, BorderBrush = B(P.Line), BorderThickness = new(1), CornerRadius = new(Pill), Padding = new(4),
            HorizontalAlignment = HorizontalAlignment.Center, Margin = new(0, 2, 0, 12),
        };
        var logo = Logo(42);
        logo.HorizontalAlignment = HorizontalAlignment.Center;
        return new Border { Child = Column(6, logo.Pad(0, 0, 0, 14), first, second), Padding = new(8, 18, 8, 18), BorderBrush = B(P.Line), BorderThickness = new(0, 0, 1, 0), Background = B(Fade(P.Card, 0.55)) };
    }

    private void Mark()
    {
        for (var i = 0; i < marks.Count; i++)
        {
            var on = i == 1 == onSettings;
            marks[i].Drop.Background = on ? B(P.Drop) : null;
            marks[i].Word.Foreground = marks[i].Glyph.Brush = B(on ? P.Accent : P.Ink2);
        }
    }

    // MARK: обновления вида

    private void Refresh(What what)
    {
        // Подписка появилась или пропала: меняется всё окно, а не часть.
        if ((what & What.Look) != 0 || tabs != null != (model.Subscription != null)) { if (model.Subscription == null) onSettings = false; Build(); return; }
        home!.Refresh(what);
        settings!.Refresh(what);
        if ((what & What.Update) != 0) Notice();
    }

    /// <summary>Из ссылки dealconnect:// может прийти и подписка, и профиль маршрутизации.</summary>
    public void Accept(string text)
    {
        if (RoutingProfile.Import(text) is { } profile)
        {
            if (model.Subscription == null) return;
            settings!.Edit(profile);
            Go(true);
            return;
        }
        if (model.Subscription == null) { _ = model.Add(text); return; }
        // Ссылку мог открыть любой сайт, поэтому рабочую подписку без спроса не меняем.
        string link;
        try { link = SubscriptionLoader.Link(text); } catch (Problem) { return; }
        if (link == model.Store.Link) { _ = model.Refresh(); return; }
        Ask(Tr("Заменить подписку?", "Replace the subscription?"), Tr("Открыта ссылка с другой подпиской Deal VPN.", "A link with another Deal VPN subscription was opened."), Tr("Заменить", "Replace"), () => _ = model.Add(link), danger: false);
    }

    // MARK: вопрос перед удалением

    public void Ask(string title, string detail, string action, Action yes, bool danger = true)
    {
        var cancel = Wide(Tr("Отмена", "Cancel"), CloseSheet);
        var card = Card(Column(10, Text(title, 18, P.Ink, FontWeight.Bold), Text(detail, 14, P.Ink2, FontWeight.Medium),
            Cells("*,*", 10, cancel, Wide(action, () => { CloseSheet(); yes(); }, main: !danger, danger: danger)).Pad(0, 8)), new(20));
        (card.MaxWidth, card.Margin, card.VerticalAlignment) = (420, new(20), VerticalAlignment.Center);
        var shade = new Border { Background = B(Color.Parse("#99060A14")) };
        shade.PointerPressed += (_, _) => CloseSheet();
        sheet.Children.Clear();
        sheet.Children.AddRange([shade, card]);
        KeyboardNavigation.SetTabNavigation(sheet, KeyboardNavigationMode.Cycle);
        sheet.IsVisible = true;
        Dispatcher.UIThread.Post(() => cancel.Focus());
    }

    private void CloseSheet() { sheet.IsVisible = false; sheet.Children.Clear(); }

    // MARK: вышла новая версия

    /// <summary>Маленькое окошко сверху: что нового, «Обновить» или «Позже».</summary>
    private void Notice()
    {
        if (model.Update is not { } update) { notice.Child = null; return; }
        var first = notice.Child == null;
        var words = Column(9, Text(Tr($"Вышла версия {update.Version}", $"Version {update.Version} is out"), 15, P.Ink, FontWeight.Bold));
        if (update.Notes.Length > 0) words.Children.Add(Text(string.Join("\n", update.Notes.Select(n => "• " + n)), 13, P.Ink2, FontWeight.Medium));
        if (model.UpdateProblem is { } problem) words.Children.Add(Text(problem, 13, P.Danger));
        if (model.UpdateProgress is { } part) words.Children.Add(Bar(part).Pad(0, 14, 0, 14));
        else words.Children.Add(Cells("*,*", 8, Wide(Tr("Обновить", "Update"), () => _ = model.InstallUpdate(), main: true), Wide(Tr("Позже", "Later"), model.PostponeUpdate)));
        var card = Card(words, new(16));
        (card.Width, card.Margin, card.BoxShadow) = (332, new(20), BoxShadows.Parse("0 10 34 0 #66081028"));
        if (first)
        {
            card.RenderTransform = TransformOperations.Parse("translateY(24px)");
            card.Opacity = 0;
            card.Transitions = [new TransformOperationsTransition { Property = RenderTransformProperty, Duration = TimeSpan.FromMilliseconds(320), Easing = new CubicEaseOut() }, new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromMilliseconds(220) }];
            Dispatcher.UIThread.Post(() => { card.RenderTransform = TransformOperations.Parse("translateY(0px)"); card.Opacity = 1; });
        }
        notice.Child = card;
        PlaceNotice();
    }

    /// <summary>В широком окне справа внизу, чтобы не закрывать маскота, в узком сверху.</summary>
    private void PlaceNotice() => (notice.HorizontalAlignment, notice.VerticalAlignment) = narrow ? (HorizontalAlignment.Center, VerticalAlignment.Top) : (HorizontalAlignment.Right, VerticalAlignment.Bottom);

    public static Control Bar(double part)
    {
        var share = Math.Clamp(part, 0.02, 1);
        return new Border
        {
            Height = 7, CornerRadius = new(4), Background = B(P.Chip),
            Child = new Grid { ColumnDefinitions = new() { new(share, GridUnitType.Star), new(1 - share, GridUnitType.Star) }, Children = { new Border { Background = Helmet, CornerRadius = new(4) } } },
        };
    }
}

/// <summary>Фон кабинета: мягкое сияние шлема справа сверху, в тёмной теме ещё и звёзды.</summary>
public sealed class Backdrop : Control
{
    private static readonly (double X, double Y, double R, double A)[] Stars =
    [
        (0.12, 0.18, 1.6, 0.8), (0.72, 0.12, 2.2, 0.7), (0.42, 0.66, 1.5, 0.6), (0.88, 0.78, 1.6, 0.6), (0.24, 0.88, 1.5, 0.6), (0.58, 0.09, 1.4, 0.6), (0.06, 0.52, 1.7, 0.6),
        (0.94, 0.34, 1.6, 0.7), (0.34, 0.08, 1.5, 0.6), (0.64, 0.92, 1.5, 0.6), (0.80, 0.56, 1.5, 0.5), (0.05, 0.30, 2.0, 0.5), (0.50, 0.75, 1.3, 0.4), (0.97, 0.62, 1.4, 0.5), (0.17, 0.70, 1.3, 0.5),
    ];

    public Backdrop() => IsHitTestVisible = false;

    private static IBrush Glow(string color, double x, double y, double radius)
    {
        var bright = Color.Parse(color);
        return new RadialGradientBrush { Center = new(x, y, RelativeUnit.Relative), GradientOrigin = new(x, y, RelativeUnit.Relative), RadiusX = new(radius, RelativeUnit.Relative), RadiusY = new(radius, RelativeUnit.Relative), GradientStops = { new(bright, 0), new(Fade(bright, 0), 1) } };
    }

    public override void Render(DrawingContext g)
    {
        var all = new Rect(Bounds.Size);
        g.FillRectangle(B(P.Base), all);
        if (!P.Dark)
        {
            g.FillRectangle(new LinearGradientBrush { StartPoint = RelativePoint.TopLeft, EndPoint = RelativePoint.BottomRight, GradientStops = { new(Color.Parse("#F7F9FE"), 0), new(Color.Parse("#E6ECF8"), 1) } }, all);
            g.FillRectangle(Glow("#C4D5FB", 0.88, 0, 0.7), all);
            g.FillRectangle(Glow("#DCD9FA", 0, 1, 0.6), all);
            return;
        }
        g.FillRectangle(Glow("#232B40", 0.75, 0, 0.75), all);
        foreach (var (x, y, r, a) in Stars) g.DrawEllipse(B(Fade(Colors.White, a)), null, new Point(x * all.Width, y * all.Height), r / 2, r / 2);
    }
}
