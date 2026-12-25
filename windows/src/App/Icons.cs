using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;

namespace DealConnect.App;

/// <summary>Значки одной толщины на сетке 24×24.</summary>
public static class Icons
{
    public const string Power = "M12 3.5v8M7.2 6.6a7.6 7.6 0 1 0 9.6 0";
    public const string Planet = "M12 5.2a6.8 6.8 0 1 1 0 13.6a6.8 6.8 0 1 1 0-13.6M5.6 9.9C3 12.6 1.7 15 2.5 16.2c1.2 1.8 6.4.3 11.700-3.400S22.700 9.500 21.500 7.700c-.7-1.100-3-.9-5.900.2";
    public const string Servers = "M5.500 4h13a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2M5.500 13h13a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2M7.500 7.500h.01M7.500 16.500h.01M11.500 7.500h5M11.500 16.500h5";
    public const string Forward = "M9.500 5.500l6.500 6.500l-6.500 6.500";
    public const string Outside = "M7.500 16.500l9-9M9 7.500h7.500V15";
    public const string Next = "M5 12h14M13 6l6 6l-6 6";
    public const string Down = "M12 5v14M6 13l6 6l6-6";
    public const string Up = "M12 19V5M6 11l6-6l6 6";
    public const string Check = "M5.500 12.500l4.300 4.300l8.700-9.300";
    public const string Refresh = "M19.500 12a7.500 7.500 0 1 1-2.300-5.400M19.500 3.500v4.200h-4.200";
    public const string Gauge = "M4.600 17.500a9 9 0 1 1 14.800 0M12 14l4-5";
    public const string Link = "M10 14.200a4 4 0 0 0 5.700 0l3.100-3.100a4 4 0 0 0-5.700-5.700l-1.200 1.200M14 9.800a4 4 0 0 0-5.700 0l-3.100 3.100a4 4 0 0 0 5.700 5.700l1.200-1.200";
    public const string Back = "M9 6L4.500 10.500L9 15M5 10.500h9a5 5 0 0 1 0 10h-3";
    public const string Left = "M14.500 5.500L8 12l6.500 6.500";
    public const string Close = "M6.500 6.500l11 11M17.500 6.500l-11 11";
    public const string Plus = "M12 5v14M5 12h14";
    public const string Sliders = "M4 7h8.800M17.200 7H20M4 17h2.800M11.200 17H20M15 4.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M9 14.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400";
    public const string Route = "M6 15.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M18 3.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M8.200 18H15a3 3 0 0 0 0-6H9a3 3 0 0 1 0-6h6.800";
    public const string Look = "M3.500 18.500L8.500 6l5 12.500M5.300 14h6.400M15 18.500l2.800-7l2.700 7M16 16h3.600";
    public const string Chart = "M5 20v-6M12 20V5M19 20v-10";
    public const string Log = "M6.500 3.500H14L19 8.500v10.500a1.500 1.500 0 0 1-1.500 1.500h-11a1.500 1.500 0 0 1-1.500-1.500V5a1.500 1.500 0 0 1 1.500-1.500M8.500 12h7M8.500 16h5";
    public const string Badge = "M5.500 6h13a1.500 1.500 0 0 1 1.500 1.500v9a1.500 1.500 0 0 1-1.500 1.500h-13a1.500 1.500 0 0 1-1.500-1.500v-9a1.500 1.500 0 0 1 1.500-1.500M8 12h.01M11.500 10.500h5M11.500 13.500h3";
    public const string Info = "M12 3.500a8.500 8.500 0 1 1 0 17a8.500 8.500 0 1 1 0-17M12 11.500v4.500M12 8h.01";
    public const string Trash = "M5 7h14M9.500 7V4.500h5V7M7 7l.8 12.500h8.400L17 7M10.500 11v5M13.500 11v5";
    public const string Copy = "M10 9h8.500a1 1 0 0 1 1 1v9.500a1 1 0 0 1-1 1H10a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1M15 9V4.500a1 1 0 0 0-1-1H5.500a1 1 0 0 0-1 1V14a1 1 0 0 0 1 1H9";
    public const string Share = "M12 15V4M8 7.500l4-4l4 4M7 11.500H5.500v9h13v-9H17";
    public const string Search = "M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14M16.200 16.200L20.500 20.500";
    public const string Mail = "M5 6h14a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1M4.500 7L12 13l7.500-6";
    public const string Channel = "M20.500 4.500L3.500 11l5.500 2.500L18 18.500zM9 13.500v5.500l3-3.700M9 13.500l11.500-9";
    public const string Chat = "M5.500 5h13a1.500 1.500 0 0 1 1.500 1.500v8a1.500 1.500 0 0 1-1.500 1.500H12l-4.500 4v-4h-2a1.500 1.500 0 0 1-1.500-1.500v-8a1.500 1.500 0 0 1 1.500-1.500";
    public const string Shield = "M12 3.500l7 2.500v5.500c0 4.500-3 7.500-7 9c-4-1.500-7-4.500-7-9V6z";
    public const string Import = "M12 4v11M8 11.500l4 4l4-4M5 20h14";
    public const string Edit = "M4.500 19.500l1-4L16 5l3 3L8.500 18.500z";
    public const string Bolt = "M13.500 2.500L5 13.500h6L10 21.500L19 10h-6.200z";
    public const string Phone = "M8.500 3h7a1.500 1.500 0 0 1 1.500 1.500v15a1.500 1.500 0 0 1-1.500 1.500h-7a1.500 1.500 0 0 1-1.500-1.500v-15a1.500 1.500 0 0 1 1.500-1.500M11 18h2";
    public const string Pc = "M5 4.500h14a1.500 1.500 0 0 1 1.500 1.500v9a1.500 1.500 0 0 1-1.500 1.500H5a1.500 1.500 0 0 1-1.500-1.500V6a1.500 1.500 0 0 1 1.500-1.500M12 16.500v3.500M8 20h8";
}

public sealed class Glyph : Control
{
    private static readonly Dictionary<string, Geometry> Ready = [];
    private readonly Geometry shape;
    private readonly bool filled;
    private readonly double weight;
    private IBrush brush;
    public IBrush Brush { get => brush; set { brush = value; InvalidateVisual(); } }

    public Glyph(string data, IBrush brush, double size = 21, double weight = 2.1)
    {
        if (!Ready.TryGetValue(data, out var found)) Ready[data] = found = Geometry.Parse(data);
        (shape, this.brush, this.weight, Width, Height, filled) = (found, brush, weight, size, size, data == Icons.Bolt);
        (HorizontalAlignment, VerticalAlignment) = (Avalonia.Layout.HorizontalAlignment.Center, Avalonia.Layout.VerticalAlignment.Center);
    }

    public override void Render(DrawingContext g)
    {
        using var _ = g.PushTransform(Matrix.CreateScale(Bounds.Width / 24, Bounds.Height / 24));
        g.DrawGeometry(filled ? brush : null, filled ? null : new Pen(brush, weight, lineCap: PenLineCap.Round, lineJoin: PenLineJoin.Round), shape);
    }
}
