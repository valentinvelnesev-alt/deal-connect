using Avalonia;
using Avalonia.Animation;
using Avalonia.Automation;
using Avalonia.Controls;
using Avalonia.Controls.Presenters;
using Avalonia.Controls.Shapes;
using Avalonia.Controls.Templates;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Media.Transformation;
using Avalonia.Platform;

namespace DealConnect.App;

/// <summary>Цвета личного кабинета: «Графит» в тёмной теме, «Жемчуг» в светлой.</summary>
public sealed record Palette(bool Dark, Color Base, Color Card, Color Ink, Color Ink2, Color Ink3, Color Chip, Color Line, Color Orbit, Color OrbitEnd, Color Accent, Color Mint, Color Amber, Color Danger, Color GlassTop, Color GlassLow, Color Drop)
{
    private static Color C(string hex) => Color.Parse(hex);
    public static readonly Palette Graphite = new(true, C("#101217"), C("#1B1E25"), C("#F3F5F9"), C("#B4BDCE"), C("#929CAF"), C("#1AA4B7DF"), C("#26B6C4DF"),
        C("#8FB4FF"), C("#82DCFF"), C("#A2C2FF"), C("#5CE0A0"), C("#F2C15A"), C("#FF8A94"), C("#262B36"), C("#1D212A"), C("#2EA9C2F5"));
    public static readonly Palette Pearl = new(false, C("#EEF2FB"), C("#FBFCFF"), C("#182235"), C("#39485E"), C("#516078"), C("#122A4A8A"), C("#292C4778"),
        C("#335BA1"), C("#237BCE"), C("#1E4697"), C("#0B7D5E"), C("#8A520A"), C("#AF2941"), C("#FFFFFF"), C("#F5F8FF"), C("#1F2C5FE8"));
}

/// <summary>Общие кирпичики окна. Цвета и размер букв берутся в момент создания, при смене вида окно собирается заново.</summary>
public static class Ui
{
    public static Palette P { get; set; } = Palette.Graphite;
    public static double TextScale { get; set; } = 1;
    public static readonly Color High = Color.Parse("#4479FF"), Low = Color.Parse("#1B46D6"), Blue = Color.Parse("#2C5FE8");
    public static readonly IBrush Helmet = Down(High, Low);
    private static readonly IBrush Shine = Down(Color.Parse("#80FFFFFF"), Color.Parse("#1EFFFFFF"));
    private static readonly FontFamily Unbounded = new("avares://DealConnect/fonts#Unbounded");
    public static readonly FontFamily Plain = new("Segoe UI Variable Text, Segoe UI, Helvetica Neue, Arial");
    public const double Pill = 100;

    public static string Tr(string russian, string english) => Lang.Tr(russian, english);
    public static IBrush B(Color color) => new Avalonia.Media.Immutable.ImmutableSolidColorBrush(color);
    public static Color Fade(Color color, double alpha) => new((byte)(color.A * alpha), color.R, color.G, color.B);
    public static IBrush Down(Color top, Color low) => new LinearGradientBrush { StartPoint = RelativePoint.TopLeft, EndPoint = new(0, 1, RelativeUnit.Relative), GradientStops = { new(top, 0), new(low, 1) } };
    public static IBrush Glass => Down(P.GlassTop, P.GlassLow);

    // MARK: текст

    public static TextBlock Text(string text, double size, Color color, FontWeight weight = FontWeight.SemiBold, bool wrap = true) => new()
    {
        Text = text, FontSize = size * TextScale, Foreground = B(color), FontWeight = weight, FontFamily = Plain, LineHeight = Math.Round(size * TextScale * 1.36),
        TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap, TextTrimming = wrap ? TextTrimming.None : TextTrimming.CharacterEllipsis, VerticalAlignment = VerticalAlignment.Center,
    };

    public static TextBlock Display(string text, double size, Color color, FontWeight weight = FontWeight.ExtraBold) => new()
    {
        Text = text, FontSize = size * TextScale, Foreground = B(color), FontWeight = weight, FontFamily = Unbounded, LetterSpacing = -0.03 * size, VerticalAlignment = VerticalAlignment.Center,
    };

    /// <summary>Строка, которая уменьшается, если не помещается по ширине.</summary>
    public static Control Fit(Control line, HorizontalAlignment side = HorizontalAlignment.Left) =>
        new Viewbox { Child = line, StretchDirection = StretchDirection.DownOnly, HorizontalAlignment = side, VerticalAlignment = VerticalAlignment.Center };

    /// <summary>Цифры одной ширины: строка не дрожит, когда они меняются.</summary>
    public static TextBlock Steady(this TextBlock line) { line.FontFeatures = [FontFeature.Parse("tnum")]; return line; }

    // MARK: раскладка

    public static T At<T>(this T item, int column = 0, int row = 0) where T : Control { Grid.SetColumn(item, column); Grid.SetRow(item, row); return item; }
    public static T Pad<T>(this T item, double left = 0, double top = 0, double right = 0, double bottom = 0) where T : Control { item.Margin = new(left, top, right, bottom); return item; }
    public static StackPanel Column(double space, params Control?[] items) => Fill(new StackPanel { Spacing = space }, items);
    public static StackPanel Line(double space, params Control?[] items) => Fill(new StackPanel { Spacing = space, Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center }, items);
    private static StackPanel Fill(StackPanel panel, Control?[] items) { foreach (var item in items) if (item != null) panel.Children.Add(item); return panel; }

    public static Grid Cells(string columns, double space, params Control?[] items)
    {
        var grid = new Grid { ColumnDefinitions = new(columns), ColumnSpacing = space };
        for (var i = 0; i < items.Length; i++) if (items[i] is { } item) grid.Children.Add(item.At(i));
        return grid;
    }

    /// <summary>Плотная карточка: закрывает маскота, который выглядывает из-за её края.</summary>
    public static Border Card(Control child, Thickness? padding = null) => new()
    {
        Child = child, Background = B(P.Card), BorderBrush = B(P.Line), BorderThickness = new(1), CornerRadius = new(24), Padding = padding ?? new(16, 4),
        BoxShadow = P.Dark ? default : BoxShadows.Parse("0 6 20 0 #12203A70"),
    };

    public static Control Hairline() => new Border { Height = 1, Background = B(P.Line) };

    /// <summary>Карточка со строками и подписью над ней.</summary>
    public static Control Group(string? title, string? note, params Control?[] rows)
    {
        var list = new StackPanel();
        foreach (var row in rows.OfType<Control>()) { if (list.Children.Count > 0) list.Children.Add(Hairline()); list.Children.Add(row); }
        return Column(8, title == null ? null : Text(title, 13, P.Ink3).Pad(18), Card(list), note == null ? null : Text(note, 13, P.Ink3, FontWeight.Medium).Pad(18, 0, 18));
    }

    // MARK: строки и кнопки

    public static Control Tile(string icon, Color? color = null) => new Border
        { Width = 36, Height = 36, CornerRadius = new(11), Background = B(P.Chip), Child = new Glyph(icon, B(color ?? P.Accent), 19), VerticalAlignment = VerticalAlignment.Center };

    public static Glyph Outside() => new(Icons.Outside, B(P.Ink3), 16, 2.4);
    public static Glyph Forward() => new(Icons.Forward, B(P.Ink3), 14, 2.8);

    public static Control Item(string title, string? icon = null, string? detail = null, string? value = null, Color? color = null, bool active = false, Control? trail = null, Action? click = null)
    {
        var words = Column(1, Text(title, 15, active ? P.Accent : color ?? P.Ink), detail == null ? null : Text(detail, 13, P.Ink2, FontWeight.Medium));
        words.VerticalAlignment = VerticalAlignment.Center;
        var side = value == null ? null : Text(value, 14, P.Ink3, FontWeight.Medium, wrap: false);
        if (side != null) side.MaxWidth = 210;
        var row = Cells("Auto,*,Auto,Auto", 12, icon == null ? null : Tile(icon, color), words, side, trail);
        row.MinHeight = 54;
        if (click == null) { row.Margin = new(0, 5); return row; }
        return new Tap(row, click) { Radius = 16, Padding = new(8, 5), Margin = new(-8, 0), Label = title, IsMarked = active };
    }

    /// <summary>Выбор одного из нескольких: у выбранного синяя галочка.</summary>
    public static Control Choice(string title, string? detail, bool chosen, Action click, Control? extra = null)
    {
        var words = Column(1, Text(title, 15, P.Ink), detail == null ? null : Text(detail, 13, P.Ink2, FontWeight.Medium));
        words.VerticalAlignment = VerticalAlignment.Center;
        var mark = new Border { Width = 24, Height = 24, CornerRadius = new(12), Background = chosen ? Helmet : B(P.Chip), VerticalAlignment = VerticalAlignment.Center, Child = chosen ? new Glyph(Icons.Check, Brushes.White, 15, 3.4) : null };
        var row = Cells("*,Auto,Auto", 10, words, extra, mark);
        row.MinHeight = 48;
        return new Tap(row, click) { Radius = 16, Padding = new(8, 6), Margin = new(-8, 0), Label = title };
    }

    private static readonly Dictionary<string, bool> Switches = [];

    public static Control Toggle(string title, string? detail, bool on, Action<bool> change, bool enabled = true)
    {
        var words = Column(1, Text(title, 15, P.Ink), detail == null ? null : Text(detail, 13, P.Ink2, FontWeight.Medium));
        words.VerticalAlignment = VerticalAlignment.Center;
        // Страница после нажатия собирается заново, поэтому переключатель начинает с прежнего места и доезжает до нового.
        var before = Switches.TryGetValue(title, out var was) ? was : on;
        Switches[title] = on;
        var knob = new Border { Width = 22, Height = 22, CornerRadius = new(11), Background = Brushes.White, HorizontalAlignment = HorizontalAlignment.Left, Margin = new(before ? 24 : 4, 0, 0, 0) };
        var blue = new Border { CornerRadius = new(15), Background = Helmet, Opacity = before ? 1 : 0 };
        knob.AttachedToVisualTree += (_, _) => Avalonia.Threading.Dispatcher.UIThread.Post(() =>
        {
            knob.Transitions = [new ThicknessTransition { Property = Layoutable.MarginProperty, Duration = TimeSpan.FromMilliseconds(180) }];
            blue.Transitions = [new DoubleTransition { Property = Visual.OpacityProperty, Duration = TimeSpan.FromMilliseconds(180) }];
            knob.Margin = new(on ? 24 : 4, 0, 0, 0);
            blue.Opacity = on ? 1 : 0;
        });
        var body = new Panel { Width = 50, Height = 30, VerticalAlignment = VerticalAlignment.Center, Children = { new Border { CornerRadius = new(15), Background = B(Fade(P.Ink3, 0.35)) }, blue, knob } };
        var row = Cells("*,Auto", 12, words, body);
        row.MinHeight = 48;
        return new Tap(row, () => change(!on)) { Radius = 16, Padding = new(8, 6), Margin = new(-8, 0), Label = title, IsEnabled = enabled };
    }

    /// <summary>Переключатель из нескольких положений.</summary>
    public static Control Segments<T>(IReadOnlyList<(T Value, string Title)> items, T current, Action<T> pick)
    {
        var row = new Grid { ColumnSpacing = 2 };
        foreach (var (value, title) in items)
        {
            var active = Equals(value, current);
            row.ColumnDefinitions.Add(new(Math.Clamp(title.Length, 7, 14), GridUnitType.Star));
            row.Children.Add(new Tap(Fit(Text(title, 14, active ? Colors.White : P.Ink2, wrap: false), HorizontalAlignment.Center), () => pick(value))
                { Fill = active ? Helmet : null, Radius = Pill, MinHeight = 38, Padding = new(10, 0), Label = title }.At(row.Children.Count));
        }
        return new Border { Child = row, Background = B(P.Chip), CornerRadius = new(Pill), Padding = new(4) };
    }

    public static Tap Wide(string title, Action click, bool main = false, bool danger = false, string? icon = null, bool display = false)
    {
        var color = main ? Colors.White : danger ? P.Danger : P.Ink;
        var words = display ? Display(title, 15, color) : Text(title, 15, color, wrap: false);
        var row = Line(9, icon == null ? null : new Glyph(icon, B(color), 19, 2.5), words);
        row.HorizontalAlignment = HorizontalAlignment.Center;
        return new Tap(Fit(row, HorizontalAlignment.Center), click) { Fill = main ? Helmet : B(P.Chip), Rim = main ? Shine : null, Radius = Pill, MinHeight = 48, Padding = new(18, 0), Label = title };
    }

    public static Tap Chip(string title, string icon, Action click)
    {
        var row = Line(8, new Glyph(icon, B(P.Ink), 18), Text(title, 14, P.Ink, wrap: false));
        row.HorizontalAlignment = HorizontalAlignment.Center;
        return new Tap(row, click) { Fill = Glass, Rim = B(P.Line), Radius = Pill, MinHeight = 42, Padding = new(16, 0), Label = title };
    }

    public static Tap Round(string icon, string label, Action click, bool bare = false) => new(new Glyph(icon, B(bare ? P.Ink3 : P.Ink), 19), click)
        { Fill = bare ? null : Glass, Rim = bare ? null : B(P.Line), Radius = Pill, Width = bare ? 38 : 42, Height = bare ? 38 : 42, Label = label, Tip = label, VerticalAlignment = VerticalAlignment.Center };

    public static TextBox Input(string value, string hint, Action<string> change, bool many = false)
    {
        var box = new TextBox
        {
            Text = value, PlaceholderText = hint, FontSize = 14 * TextScale, FontFamily = Plain, FontWeight = FontWeight.Medium, Foreground = B(P.Ink), CaretBrush = B(High),
            AcceptsReturn = many, TextWrapping = many ? TextWrapping.Wrap : TextWrapping.NoWrap, MinHeight = many ? 92 : 46, MaxHeight = many ? 220 : 46, Padding = new(14, many ? 12 : 0),
            VerticalContentAlignment = many ? VerticalAlignment.Top : VerticalAlignment.Center, CornerRadius = new(16), Margin = new(0, 10),
        };
        box.TextChanged += (_, _) => change(box.Text ?? "");
        AutomationProperties.SetName(box, hint.Split('\n')[0]);
        return box;
    }

    /// <summary>Ползунок с целыми значениями.</summary>
    public static Control Slider(int value, int from, int to, string label, Action<int> change)
    {
        var slider = new Avalonia.Controls.Slider { Minimum = from, Maximum = to, Value = value, TickFrequency = 1, IsSnapToTickEnabled = true, SmallChange = 1, LargeChange = 1 };
        AutomationProperties.SetName(slider, label);
        slider.ValueChanged += (_, e) => change((int)Math.Round(e.NewValue));
        return slider;
    }

    // MARK: картинки

    private static readonly Dictionary<string, Bitmap?> Pictures = [];

    public static Bitmap? Picture(string path, int width)
    {
        var key = path + width;
        if (Pictures.TryGetValue(key, out var ready)) return ready;
        var address = new Uri("avares://DealConnect/" + path);
        if (!AssetLoader.Exists(address)) return Pictures[key] = null;
        using var stream = AssetLoader.Open(address);
        return Pictures[key] = Bitmap.DecodeToWidth(stream, width, BitmapInterpolationMode.HighQuality);
    }

    public static Bitmap? Flag(string? country) => country == null ? null : Picture($"flags/{(country == "UK" ? "gb" : country.ToLowerInvariant())}.webp", 128);

    public static Control FlagCircle(Server server, double size)
    {
        var circle = new Panel { Width = size, Height = size, VerticalAlignment = VerticalAlignment.Center };
        if (Flag(server.Country) is { } flag)
        {
            var body = new Ellipse { Fill = new ImageBrush(flag) { Stretch = Stretch.UniformToFill } };
            RenderOptions.SetBitmapInterpolationMode(body, BitmapInterpolationMode.HighQuality);
            circle.Children.Add(body);
        }
        else { circle.Children.Add(new Ellipse { Fill = Helmet }); circle.Children.Add(new Glyph(Icons.Bolt, Brushes.White, size * 0.5)); }
        circle.Children.Add(new Ellipse { Stroke = B(Fade(P.Ink, P.Dark ? 0.18 : 0.3)), StrokeThickness = 1 });
        return circle;
    }

    public static Control Logo(double size)
    {
        var picture = new Border { Width = size, Height = size, CornerRadius = new(size * 0.29), Background = new ImageBrush(Picture("logo.webp", 192)) };
        RenderOptions.SetBitmapInterpolationMode(picture, BitmapInterpolationMode.HighQuality);
        return picture;
    }
}

/// <summary>Всё, на что можно нажать: мышью, с клавиатуры и из программ для незрячих. Подсвечивается под мышью и чуть уменьшается при нажатии.</summary>
public sealed class Tap : Button
{
    private readonly Border fill = new(), glow = new() { Opacity = 0 };
    private readonly Action act;
    protected override Type StyleKeyOverride => typeof(Tap);

    public IBrush? Fill { set => fill.Background = value; }
    public IBrush? Rim { set { fill.BorderBrush = value; fill.BorderThickness = new(value == null ? 0 : 1); } }
    public double Radius { set => glow.CornerRadius = fill.CornerRadius = new(value); }
    public string? Label { get => AutomationProperties.GetName(this); set => AutomationProperties.SetName(this, value); }
    public string Tip { set => ToolTip.SetTip(this, value); }
    /// <summary>Строка, чья страница сейчас открыта.</summary>
    public bool IsMarked { set { if (value) fill.Background = Ui.B(Ui.P.Drop); } }

    public Tap(Control content, Action act)
    {
        this.act = act;
        Content = content;
        Background = Brushes.Transparent;
        Cursor = new Cursor(StandardCursorType.Hand);
        HorizontalContentAlignment = HorizontalAlignment.Stretch;
        VerticalContentAlignment = VerticalAlignment.Center;
        glow.Background = Ui.B(Ui.Fade(Ui.P.Ink, 0.07));
        glow.Transitions = [new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromMilliseconds(120) }];
        Transitions = [new TransformOperationsTransition { Property = RenderTransformProperty, Duration = TimeSpan.FromMilliseconds(120) }];
        RenderTransform = TransformOperations.Parse("scale(1)");
        FocusAdorner = new FuncTemplate<Control>(() => new Border { BorderBrush = Ui.B(Ui.High), BorderThickness = new(2), CornerRadius = fill.CornerRadius, Margin = new(-2) });
        Template = new FuncControlTemplate<Tap>((tap, _) => new Panel
        {
            Background = Brushes.Transparent,
            Children =
            {
                tap.fill, tap.glow,
                new ContentPresenter
                {
                    Name = "PART_ContentPresenter", [!ContentPresenter.ContentProperty] = tap[!ContentProperty], [!ContentPresenter.PaddingProperty] = tap[!PaddingProperty],
                    [!ContentPresenter.HorizontalContentAlignmentProperty] = tap[!HorizontalContentAlignmentProperty], [!ContentPresenter.VerticalContentAlignmentProperty] = tap[!VerticalContentAlignmentProperty],
                },
            },
        });
    }

    protected override void OnClick() { base.OnClick(); act(); }

    protected override void OnPropertyChanged(AvaloniaPropertyChangedEventArgs change)
    {
        base.OnPropertyChanged(change);
        if (change.Property == IsPointerOverProperty) glow.Opacity = IsPointerOver ? 1 : 0;
        if (change.Property == IsPressedProperty) RenderTransform = TransformOperations.Parse(IsPressed ? "scale(0.975)" : "scale(1)");
        if (change.Property == IsEffectivelyEnabledProperty) Opacity = IsEffectivelyEnabled ? 1 : 0.5;
    }
}
