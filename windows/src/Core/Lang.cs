using System.Globalization;

namespace DealConnect;

/// <summary>Русский и английский текст стоят рядом: перевод нельзя забыть или потерять.</summary>
public static class Lang
{
    public static bool English { get; set; }
    public static string Tr(string russian, string english) => English ? english : russian;
    public static CultureInfo Culture => CultureInfo.GetCultureInfo(English ? "en-GB" : "ru-RU");

    private static string Many(long count, string one, string few, string many) =>
        count % 100 is >= 11 and <= 14 ? many : (count % 10) switch { 1 => one, >= 2 and <= 4 => few, _ => many };

    public static string Days(long count) => English ? count == 1 ? "day" : "days" : Many(count, "день", "дня", "дней");
    public static string Servers(long count) => English ? count == 1 ? "server" : "servers" : Many(count, "сервер", "сервера", "серверов");

    public static string Size(long bytes)
    {
        var value = bytes / 1000.0;
        string[] units = English ? ["KB", "MB", "GB", "TB"] : ["КБ", "МБ", "ГБ", "ТБ"];
        var unit = 0;
        while (value >= 999.5 && unit < 3) { value /= 1000; unit++; }
        var whole = Math.Round(value * 10) % 10 == 0;
        return value.ToString(unit == 0 || value >= 100 || whole ? "F0" : "F1", Culture) + " " + units[unit];
    }

    public static string Speed(double bytesPerSecond)
    {
        var mbit = bytesPerSecond * 8 / 1e6;
        return mbit.ToString(mbit < 9.95 ? "F1" : "F0", Culture) + Tr(" Мбит/с", " Mbps");
    }

    public static string Date(DateTimeOffset time) => time.LocalDateTime.ToString("d MMMM yyyy", Culture);
    public static string Clock(TimeSpan time) => $"{(int)time.TotalHours:00}:{time.Minutes:00}:{time.Seconds:00}";
    public static string Duration(long seconds) => seconds >= 3600
        ? Tr($"{seconds / 3600} ч {seconds / 60 % 60} мин", $"{seconds / 3600} h {seconds / 60 % 60} min") : Tr($"{seconds / 60} мин", $"{seconds / 60} min");
}
