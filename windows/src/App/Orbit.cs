using Avalonia;
using Avalonia.Animation;
using Avalonia.Animation.Easings;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Media.Transformation;
using Avalonia.Threading;

namespace DealConnect.App;

public enum Pose { Flight, Sleep, Loading, Wave, Discovery, Shield, Expired }

/// <summary>Маскот, который плавно меняет позу. Поверх него ничего не рисуется.</summary>
public sealed class Mascot : Panel
{
    private Pose? shown;

    public Mascot(Pose pose) { IsHitTestVisible = false; Show(pose); }

    private static Image Picture(Pose pose)
    {
        var image = new Image { Source = Ui.Picture($"mascot/{pose.ToString().ToLowerInvariant()}.webp", 720), Stretch = Stretch.Uniform };
        RenderOptions.SetBitmapInterpolationMode(image, BitmapInterpolationMode.HighQuality);
        return image;
    }

    public void Show(Pose pose)
    {
        if (pose == shown) return;
        var first = shown == null;
        shown = pose;
        var next = Picture(pose);
        if (first) { Children.Add(next); return; }
        foreach (var old in Children.OfType<Image>().ToList())
        {
            old.Transitions = [new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromMilliseconds(220) }];
            old.Opacity = 0;
            DispatcherTimer.RunOnce(() => Children.Remove(old), TimeSpan.FromMilliseconds(260));
        }
        next.Opacity = 0;
        next.RenderTransform = TransformOperations.Parse("scale(0.92)");
        next.Transitions = [new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromMilliseconds(380) },
            new TransformOperationsTransition { Property = RenderTransformProperty, Duration = TimeSpan.FromMilliseconds(380), Easing = new CubicEaseOut() }];
        Children.Add(next);
        Dispatcher.UIThread.Post(() => { next.Opacity = 1; next.RenderTransform = TransformOperations.Parse("scale(1)"); });
    }
}

/// <summary>
/// Орбита из личного кабинета. Внешнее кольцо показывает остаток срока, маскот в центре — состояние VPN,
/// по внутренней орбите летят страны серверов: нажатие выбирает сервер.
/// </summary>
public sealed class Orbit : Panel
{
    private readonly Ground ground = new();
    private readonly Countries countries;
    private readonly Mascot mascot;

    public Orbit(Pose pose, Action<Server>? pick = null)
    {
        mascot = new(pose);
        countries = new(pick);
        Children.AddRange([ground, countries, mascot]);
    }

    public void Show(Pose pose, IReadOnlyList<Server> servers, string? selected, double term, bool on, bool connecting)
    {
        mascot.Show(pose);
        ground.Set(term, on);
        countries.Set(OnOrbit(servers, selected), selected, connecting);
    }

    protected override Size MeasureOverride(Size room)
    {
        var side = Math.Min(room.Width, room.Height);
        if (double.IsInfinity(side)) side = 300;
        base.MeasureOverride(new(side, side));
        return new(side, side);
    }

    protected override Size ArrangeOverride(Size size)
    {
        var all = new Rect(size);
        ground.Arrange(all);
        countries.Arrange(all);
        mascot.Arrange(all.CenterRect(new Rect(0, 0, size.Width * 0.57, size.Height * 0.57)));
        return size;
    }

    /// <summary>По одному серверу на страну, не больше семи; выбранный есть всегда.</summary>
    public static List<Server> OnOrbit(IReadOnlyList<Server> servers, string? selected)
    {
        var chosen = servers.FirstOrDefault(s => s.Id == selected);
        var seen = new HashSet<string>();
        if (chosen?.Country is { } country) seen.Add(country);
        var unique = servers.Where(s => s.Id == selected || seen.Add(s.Country ?? s.Id)).ToList();
        var head = unique.Take(7).ToList();
        if (chosen != null && !head.Contains(chosen)) head[^1] = chosen;
        return head;
    }

    private static Geometry Arc(double side, double from, double sweep)
    {
        var c = new Point(side / 2, side / 2);
        var r = side * 0.47;
        Point On(double angle) => c + new Vector(Math.Sin(angle * Math.PI / 180), -Math.Cos(angle * Math.PI / 180)) * r;
        var shape = new StreamGeometry();
        using var g = shape.Open();
        g.BeginFigure(On(from), false);
        // Полный круг одной дугой не рисуется, поэтому делим пополам.
        g.ArcTo(On(from + sweep / 2), new(r, r), 0, false, SweepDirection.Clockwise);
        g.ArcTo(On(from + sweep), new(r, r), 0, false, SweepDirection.Clockwise);
        return shape;
    }

    /// <summary>Неподвижная часть: сияние, деления, звёзды и кольцо срока.</summary>
    private sealed class Ground : Control
    {
        private static readonly (double X, double Y, double R)[] Dots = [(0.20, 0.35, 1.3), (0.35, 0.14, 0.8), (0.68, 0.20, 0.8), (0.57, 0.86, 1.3), (0.23, 0.74, 0.8), (0.84, 0.38, 0.9)];
        private double term = 1;
        private bool on;

        public Ground() => IsHitTestVisible = false;
        public void Set(double term, bool on) { if ((term, on) == (this.term, this.on)) return; (this.term, this.on) = (term, on); InvalidateVisual(); }

        public override void Render(DrawingContext g)
        {
            var p = Ui.P;
            var side = Bounds.Width;
            var c = new Point(side / 2, side / 2);
            var glow = new RadialGradientBrush { GradientStops = { new(Color.Parse("#6B3265E2"), 0), new(Color.Parse("#1F446FE4"), 0.5), new(Color.Parse("#00446FE4"), 1) } };
            using (g.PushOpacity((on ? 1 : 0.45) * (p.Dark ? 1 : 0.55))) g.DrawEllipse(glow, null, c, side * 0.47, side * 0.47);
            for (var i = 0; i < 60; i++)
            {
                var major = i % 5 == 0;
                var way = new Vector(Math.Sin(i * Math.PI / 30), -Math.Cos(i * Math.PI / 30));
                g.DrawLine(new Pen(Ui.B(Ui.Fade(p.Orbit, major ? 0.62 : 0.3)), major ? 1.2 : 0.7, lineCap: PenLineCap.Round), c + way * side * (major ? 0.45 : 0.448), c + way * side * (major ? 0.433 : 0.4405));
            }
            foreach (var (x, y, r) in Dots) g.DrawEllipse(Ui.B(Ui.Fade(p.Orbit, 0.55)), null, new Point(x * side, y * side), r, r);
            foreach (var (x, y) in new[] { (0.24, 0.26), (0.77, 0.70) }) Sparkle(g, new(x * side, y * side), side * 0.02, Ui.B(Ui.Fade(p.Orbit, 0.8)));
            using (g.PushTransform(Matrix.CreateTranslation(-c.X, -c.Y) * Matrix.CreateRotation(-25 * Math.PI / 180) * Matrix.CreateTranslation(c.X, c.Y)))
                g.DrawEllipse(null, new Pen(Ui.Down(Ui.Fade(p.Orbit, 0.24), Ui.Fade(p.Orbit, 0.85)), 1), c, side * 0.37, side * 0.29);

            var width = side * 0.0105;
            g.DrawEllipse(null, new Pen(Ui.B(p.Line), width), c, side * 0.47, side * 0.47);
            if (term <= 0) return;
            var sweep = Math.Min(term, 1) * 359.9;
            var arc = Arc(side, 0, sweep);
            var line = new LinearGradientBrush { StartPoint = new(0, side / 2, RelativeUnit.Absolute), EndPoint = new(side, side, RelativeUnit.Absolute), GradientStops = { new(Color.Parse("#5068ED"), 0), new(Color.Parse("#488CFF"), 0.5), new(p.OrbitEnd, 1) } };
            using (g.PushOpacity(0.16)) g.DrawGeometry(null, new Pen(line, width * 2.6, lineCap: PenLineCap.Round), arc);
            g.DrawGeometry(null, new Pen(line, width, lineCap: PenLineCap.Round), arc);
            var tip = c + new Vector(Math.Sin(sweep * Math.PI / 180), -Math.Cos(sweep * Math.PI / 180)) * side * 0.47;
            g.DrawEllipse(Ui.B(Ui.Fade(p.OrbitEnd, 0.22)), null, tip, side * 0.0325, side * 0.0325);
            g.DrawEllipse(Ui.B(p.OrbitEnd), null, tip, side * 0.017, side * 0.017);
            g.DrawEllipse(Brushes.White, null, tip, Math.Max(1, side * 0.017 - 2), Math.Max(1, side * 0.017 - 2));
        }

        private static void Sparkle(DrawingContext g, Point p, double r, IBrush brush)
        {
            var shape = new StreamGeometry();
            using (var s = shape.Open())
            {
                s.BeginFigure(p + new Vector(0, -r), true);
                foreach (var way in new Vector[] { new(1, 0), new(0, 1), new(-1, 0), new(0, -1) }) s.QuadraticBezierTo(p, p + way * r);
                s.EndFigure(true);
            }
            g.DrawGeometry(brush, null, shape);
        }
    }

    /// <summary>Движение: страны и огонёк подключения. Страны пролетают за маскотом и никогда его не закрывают.</summary>
    private sealed class Countries : Control
    {
        private const double Lap = 84, Tilt = -25 * Math.PI / 180;
        private readonly Action<Server>? pick;
        // Полёт медленный, тридцати кадров в секунду хватает. Когда окна не видно, кадров нет вовсе.
        private readonly DispatcherTimer timer = new(DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(33) };
        private List<Server> items = [];
        private string? selected;
        private bool connecting;
        private double Now => Environment.TickCount64 / 1000.0;

        public Countries(Action<Server>? pick) { this.pick = pick; timer.Tick += (_, _) => { if (IsEffectivelyVisible && TopLevel.GetTopLevel(this) is Window { WindowState: not WindowState.Minimized, IsVisible: true }) InvalidateVisual(); }; }

        public void Set(List<Server> items, string? selected, bool connecting) { (this.items, this.selected, this.connecting) = (items, selected, connecting); InvalidateVisual(); }
        protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e) { base.OnAttachedToVisualTree(e); timer.Start(); }
        protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e) { base.OnDetachedFromVisualTree(e); timer.Stop(); }

        private Point Place(int index)
        {
            var side = Bounds.Width;
            var angle = (Now % Lap / Lap - (double)index / items.Count) * 2 * Math.PI;
            double x = 0.37 * Math.Cos(angle), y = 0.29 * Math.Sin(angle);
            return new(side / 2 + (x * Math.Cos(Tilt) - y * Math.Sin(Tilt)) * side, side / 2 + (x * Math.Sin(Tilt) + y * Math.Cos(Tilt)) * side);
        }

        private int Near(Point at)
        {
            var side = Bounds.Width;
            // Середину занимает маскот: флаг за ним не виден, значит и выбрать его случайно нельзя.
            if (items.Count == 0 || Point.Distance(at, new(side / 2, side / 2)) < side * 0.2) return -1;
            var near = Enumerable.Range(0, items.Count).MinBy(i => Point.Distance(Place(i), at));
            return Point.Distance(Place(near), at) < Math.Max(20, side * 0.07) ? near : -1;
        }

        protected override void OnPointerMoved(PointerEventArgs e)
        {
            Cursor = Near(e.GetPosition(this)) >= 0 ? new Cursor(StandardCursorType.Hand) : Cursor.Default;
        }

        protected override void OnPointerPressed(PointerPressedEventArgs e)
        {
            if (Near(e.GetPosition(this)) is >= 0 and var i) pick?.Invoke(items[i]);
        }

        public override void Render(DrawingContext g)
        {
            g.FillRectangle(Brushes.Transparent, new(Bounds.Size));
            var p = Ui.P;
            var side = Bounds.Width;
            if (connecting)
            {
                var from = Now % 1.5 / 1.5 * 360;
                // Хвост огонька: короткие дуги, каждая чуть ярче предыдущей.
                for (var i = 0; i < 14; i++) g.DrawGeometry(null, new Pen(Ui.B(Ui.Fade(p.OrbitEnd, (i + 1) / 14.0)), side * 0.016, lineCap: i == 13 ? PenLineCap.Round : PenLineCap.Flat), Arc(side, from + i * 5, 5.4));
            }
            for (var i = 0; i < items.Count; i++)
            {
                var at = Place(i);
                var chosen = items[i].Id == selected;
                var r = side * (chosen ? 0.115 : 0.085) / 2;
                if (chosen)
                {
                    g.DrawEllipse(Ui.B(Ui.Fade(Ui.High, 0.22)), null, at, r + 9, r + 9);
                    g.DrawEllipse(Ui.B(Ui.High), null, at, r + 4.6, r + 4.6);
                    g.DrawEllipse(Ui.B(p.Base), null, at, r + 2, r + 2);
                }
                var box = new Rect(at.X - r, at.Y - r, r * 2, r * 2);
                if (Ui.Flag(items[i].Country) is { } flag)
                {
                    using (g.PushRenderOptions(new RenderOptions { BitmapInterpolationMode = BitmapInterpolationMode.HighQuality }))
                    using (g.PushGeometryClip(new EllipseGeometry(box))) g.DrawImage(flag, box);
                }
                else g.DrawEllipse(Ui.B(Ui.Blue), null, at, r, r);
                g.DrawEllipse(null, new Pen(Ui.B(Ui.Fade(p.Ink, p.Dark ? 0.16 : 0.34)), 1), at, r, r);
            }
        }
    }
}
