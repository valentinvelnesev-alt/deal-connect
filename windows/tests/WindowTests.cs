using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Avalonia.VisualTree;
using DealConnect.App;
using Xunit;

namespace DealConnect.Tests;

public static class Shots
{
    public static AppBuilder BuildAvaloniaApp() => AppBuilder.Configure<DealApp>().UseSkia().UseHarfBuzz().UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false });
}

/// <summary>Рисует окно без Windows и кладёт снимки в out/shots.</summary>
public class WindowTests
{
    private sealed class Memory : Store
    {
        public Subscription? Ready;
        public string? Proxy;
        private bool auto;
        public override void Load() { }
        public override void Save() { }
        public override Subscription? LoadCache() => Ready;
        public override void SaveCache(string? raw) { }
        public override bool AutoStart { get => auto; set => auto = value; }
        public override string StatisticsFile => Path.Combine(Path.GetTempPath(), "deal-no-such-file.json");
        public override Device Device() => new("9f2c4be17a0d4c58b1e6", "ASUS TUF Gaming F15", "10");
        public override string? ForeignProxy() => Proxy;
    }

    private static Subscription Sample(double days = 18.4, long limit = 0)
    {
        string[] names = ["🇪🇺 Автовыбор|4", "🇩🇪 Германия|0", "🇳🇱 Нидерланды|0", "🇷🇺 Россия -> Германия|0", "🇫🇮 Финляндия|0", "🇷🇺 Россия, YouTube без рекламы и Telegram|0", "🇺🇸 США|2", "Вкл. при белых списках 👇🏼|0", "🇷🇺 LTE-ДОСТУП|4"];
        return new(names.Select((n, i) => n.Split('|') is var p ? new Server(p[0], int.Parse(p[1]), $"s{i}.example.com", 443, new("x", null)) : null!).ToList(), null, DateTimeOffset.UtcNow.AddDays(days), 36_700_000_000, limit);
    }

    private static Status Make(string phase, string step = "") => new(phase, null, step, 1, DateTimeOffset.UtcNow.AddSeconds(-754), 48_300_000, 2_100_000, "DE", "0.2.0", 0,
        ["12:00:01 ▸ Проверяю сервер", "12:00:02 Сервер ответил за 184 мс", "12:00:02 Xray: [Warning] core started", "12:00:04 Адаптер включён за 1650 мс", "12:00:05 ✓ Интернет работает через VPN, страна выхода DE"]);

    private static readonly int[] Pings = [31, 42, 48, 55, 39, 88, 134, 234];
    private static readonly DeviceList Slots = new([new("a", "ASUS TUF Gaming F15", "Windows 10", true), new("b", "iPhone 15 Pro", "iOS 18.1", false), new("c", "Samsung Galaxy S24", "Android 15", false)], 7);

    /// <summary>Настоящее нажатие мышью в середину кнопки.</summary>
    private static void Press(Window window, string label)
    {
        Dispatcher.UIThread.RunJobs();
        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        var tap = window.GetVisualDescendants().OfType<Tap>().FirstOrDefault(t => t.Label == label && t.IsEffectivelyVisible);
        Assert.True(tap != null, $"Нет кнопки «{label}», есть: " + string.Join(", ", window.GetVisualDescendants().OfType<Tap>().Select(t => t.Label)));
        tap!.BringIntoView();
        Dispatcher.UIThread.RunJobs();
        var at = tap.TranslatePoint(new(tap.Bounds.Width / 2, tap.Bounds.Height / 2), window)!.Value;
        window.MouseMove(at);
        window.MouseDown(at, Avalonia.Input.MouseButton.Left);
        window.MouseUp(at, Avalonia.Input.MouseButton.Left);
        Dispatcher.UIThread.RunJobs();
    }

    [Fact] public async Task Behaviour()
    {
        await using var session = HeadlessUnitTestSession.StartNew(typeof(Shots));
        await session.Dispatch(async () =>
        {
            Lang.English = false;
            var orders = new List<Order>();
            var phase = Status.Off;
            var store = new Memory { Link = "https://sub.vpndeal.icu/abc", Ready = Sample(), Options = new() { Theme = ThemeChoice.Dark } };
            var model = new AppModel(store, order =>
            {
                if (order.Do != "state") orders.Add(order);
                if (order.Do == "start") phase = Status.On;
                if (order.Do == "stop") phase = Status.Off;
                return Task.FromResult(new Status(phase, null, "", 1, phase == Status.On ? DateTimeOffset.UtcNow : null, 0, 0, "DE", "0.2.0", 0, []));
            });
            var window = new Shell(model) { Width = 980, Height = 680 };
            window.Show();
            await model.Toggle();
            await model.Toggle();
            Assert.Equal(["start", "stop"], orders.Select(o => o.Do));
            orders.Clear();

            Press(window, "Подключиться");
            Assert.Equal(("start", "Автовыбор"), (orders.Single().Do, orders[0].Name));
            Assert.Null(orders[0].Profile);

            // Другой сервер: одно переподключение, уже к нему.
            Press(window, "Финляндия");
            await Task.Delay(100, TestContext.Current.CancellationToken);
            Assert.Equal(("start", "Финляндия", 2), (orders[^1].Do, orders[^1].Name, orders.Count));

            // Несколько переключателей подряд: тоже одно переподключение, с выбранным профилем.
            Press(window, "Настройки");
            Press(window, "Маршрутизация");
            Press(window, "Использовать маршрутизацию");
            Press(window, "Без рекламы");
            await Task.Delay(1300, TestContext.Current.CancellationToken);
            Assert.Equal((3, RoutingProfile.Ads), (orders.Count, orders[^1].Profile?.Id));

            // Смена темы не рвёт подключение, но окно пересобирает, не теряя страницу.
            Press(window, "Вид и язык");
            Press(window, "Светлая");
            Assert.Equal((3, ThemeChoice.Light), (orders.Count, model.Options.Theme));
            Press(window, "Тёмная");

            // Чужую ссылку без вопроса не принимаем.
            window.Accept("dealconnect://add/https://sub.vpndeal.icu/other");
            Press(window, "Отмена");
            Assert.Equal("https://sub.vpndeal.icu/abc", store.Link);
            // Профиль из ссылки открывается для просмотра, но сам не включается.
            window.Accept(new RoutingProfile("1", "Дом", false, ["vk.com"], [], []).ToLink());
            Assert.Empty(model.Options.Profiles);
            Press(window, "Сохранить");
            Assert.Equal(("Дом", "domain:vk.com"), (model.Options.Profile?.Title, model.Options.Profile?.Direct.Single()));

            // Крестик только прячет окно.
            window.Close();
            Assert.False(window.IsVisible);
            window.Show();
            Press(window, "Главная");
            Press(window, "Отключиться");
            Assert.Equal("stop", orders[^1].Do);
            await model.RemoveSubscription();
            Dispatcher.UIThread.RunJobs();
            Assert.Null(model.Subscription);
            // Серверы пришли сами, без кнопки (первый запуск после обновления приложения): окно уходит с приветствия.
            model.Sample(Sample(), Make(Status.Off), Pings, Slots, tell: What.Subscription);
            Press(window, "Настройки");
            Press(window, "О приложении");
            window.Leaving = true;
            window.Close();
            return true;
        }, CancellationToken.None);
    }

    [Fact] public async Task Pictures()
    {
        var folder = AppContext.BaseDirectory;
        while (!File.Exists(Path.Combine(folder, "NuGet.config"))) folder = Path.GetDirectoryName(folder)!;
        folder = Path.Combine(folder, "out/shots");
        if (Directory.Exists(folder)) Directory.Delete(folder, true);
        Directory.CreateDirectory(folder);
        SettingsPage.Pretend = () => Enumerable.Range(0, 30).Select(i => { var part = i * 7919 % 100 / 100.0 + 0.15; return new Statistics.Day(DateTime.Today.AddDays(i - 29), (long)(part * 4.2e9), (long)(part * 3.9e8), (long)(part * 30000)); }).ToList();
        // DEAL_SHOTS=2 рисует вдвое чётче, для страницы проекта.
        var sharp = double.TryParse(Environment.GetEnvironmentVariable("DEAL_SHOTS"), out var asked) ? asked : 1;
        await using var session = HeadlessUnitTestSession.StartNew(typeof(Shots));
        await session.Dispatch(async () =>
        {
            async Task Shoot(string name, Options options, Action<AppModel> set, Spot[]? trail = null, int width = 980, int height = 680, string? proxy = null, Action<Shell>? then = null, double scale = 0)
            {
                Lang.English = options.English;
                var model = new AppModel(new Memory { Options = options, Server = "🇩🇪 Германия|s1.example.com|443", Proxy = proxy }, _ => throw new IOException());
                var window = new Shell(model) { Width = width, Height = height };
                window.SetRenderScaling(scale > 0 ? scale : sharp);
                window.Show();
                set(model);
                if (trail != null) window.OpenFor(trail);
                then?.Invoke(window);
                for (var i = 0; i < 12; i++) { Dispatcher.UIThread.RunJobs(); AvaloniaHeadlessPlatform.ForceRenderTimerTick(); await Task.Delay(45, TestContext.Current.CancellationToken); }
                using var picture = window.CaptureRenderedFrame()!;
                picture.Save(Path.Combine(folder, name + ".png"), PngBitmapEncoderOptions.Default);
                window.Leaving = true;
                window.Close();
            }
            Options dark = new() { Theme = ThemeChoice.Dark }, light = new() { Theme = ThemeChoice.Light };
            void On(AppModel m) => m.Sample(Sample(), Make(Status.On), Pings, Slots);
            void Off(AppModel m) => m.Sample(Sample(), Make(Status.Off), Pings, Slots);

            await Shoot("home-on-dark", dark, On);
            await Shoot("home-off-light", light, Off);
            await Shoot("home-connecting-dark", dark, m => m.Sample(Sample(), Make(Status.Connecting, "Включаю сетевой адаптер"), Pings, Slots));
            await Shoot("home-problem-light", light, m => m.Sample(Sample(), Make(Status.Off), Pings, Slots, "Сервер не отвечает. Выберите другой или попробуйте позже."));
            await Shoot("home-proxy-dark", dark, On, proxy: "127.0.0.1:10809");
            await Shoot("home-expired-dark", dark, m => m.Sample(Sample(-1), Make(Status.Off), Pings, Slots));
            await Shoot("home-small-dark", dark, On, width: 420, height: 720);
            await Shoot("home-least-light", light, Off, width: 400, height: 560);
            await Shoot("home-big-light", light with { TextSize = TextSize.Large, English = true }, On, width: 1500, height: 940);
            await Shoot("home-200-dark", dark, Off, width: 800, height: 580, scale: 2);
            await Shoot("welcome-dark", dark, _ => { });
            await Shoot("welcome-light-small", light, _ => { }, width: 420, height: 640);
            await Shoot("update-dark", dark, m => m.Sample(Sample(), Make(Status.On), Pings, Slots, update: new Update(300, "0.3", ["Быстрее подключение", "Новые страны на орбите"], [], "", "")));
            await Shoot("question-light", light, Off, [Spot.Subscription], then: w => w.Ask("Удалить iPhone 15 Pro?", "Место освободится для другого устройства.", "Удалить", () => { }));
            foreach (var spot in Enum.GetValues<Spot>()) await Shoot($"settings-{spot}-{((int)spot % 2 == 0 ? "dark" : "light")}".ToLowerInvariant(), (int)spot % 2 == 0 ? dark : light, On, spot switch
            {
                Spot.Profile => [Spot.Routing, spot], Spot.Stats or Spot.Logs or Spot.Method or Spot.Agent => [Spot.Other, spot], _ => [spot],
            });
            await Shoot("servers-small-dark", dark, On, width: 420, height: 720, then: w => Press(w, "Открыть список серверов"));
            await Shoot("settings-small-plan-light", light, m => m.Sample(Sample(limit: 100_000_000_000), Make(Status.On), Pings, Slots), [Spot.Subscription], width: 420, height: 720);
            await Shoot("settings-small-dark", dark, On, [], width: 420, height: 720);
            await Shoot("settings-small-routing-light", light with { Routing = true }, On, [Spot.Routing], width: 420, height: 720);
            return true;
        }, CancellationToken.None);
        Assert.True(Directory.GetFiles(folder).Length > 25);
    }
}
