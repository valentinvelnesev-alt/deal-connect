using System.Diagnostics;
using Avalonia.Threading;

namespace DealConnect.App;

/// <summary>Что изменилось: окно обновляет только эту часть.</summary>
[Flags]
public enum What { Look = 1, Options = 2, Subscription = 4, Phase = 8, Speed = 16, Pings = 32, Devices = 64, Update = 128, Log = 256, All = 511 }

/// <summary>Замер: null — ещё идёт, 0 — сервер не ответил.</summary>
public readonly record struct Ping(int? Time);

/// <summary>Всё состояние приложения. Меняется только в потоке окна.</summary>
public sealed class AppModel
{
    private readonly Store store;
    private readonly Func<Order, Task<Status>> ask;
    private readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(1) };
    private readonly string core = Path.Combine(AppContext.BaseDirectory, "core", "deal-xray.exe"), geo = Path.Combine(AppContext.BaseDirectory, "geo");

    public event Action<What>? Changed;
    public Store Store => store;
    public Options Options => store.Options;
    public Subscription? Subscription { get; private set; }
    public Status? Status { get; private set; }
    public string Phase => Status?.Phase ?? "";
    public bool IsActive => Phase is Status.On or Status.Connecting;
    /// <summary>Одна строка об ошибке, показывается прямо на экране.</summary>
    public string? Problem { get; private set; }
    public (double Down, double Up)? Speed { get; private set; }
    public bool IsLoading { get; private set; }
    public Dictionary<string, Ping> Pings { get; } = [];
    public bool IsMeasuring { get; private set; }
    public DeviceList? Devices { get; private set; }
    public string? DevicesProblem { get; private set; }
    public Statistics Statistics { get; }
    public GeoData Geo { get; }

    public Update? Update { get; private set; }
    public double? UpdateProgress { get; private set; }
    public string? UpdateProblem { get; private set; }
    /// <summary>Ответ на «проверить обновления»: true — новее нет, false — проверить не вышло.</summary>
    public bool? UpToDate { get; private set; }

    /// <summary>Строки службы и приложения, новые в конце.</summary>
    public List<string> Log { get; } = [];
    private long next;
    private bool polling, sample;
    private int silent, epoch;
    private DateTime ticked = DateTime.MinValue, checkedUpdate = DateTime.MinValue, saved = DateTime.Now, triedLoad = DateTime.MinValue;
    private CancellationTokenSource? restarting, measuring;
    private (DateTimeOffset? Since, long Down, long Up, long Time) counted;

    public AppModel(Store store, Func<Order, Task<Status>> ask)
    {
        this.store = store;
        this.ask = ask;
        store.Load();
        Lang.English = Options.English;
        Statistics = new(store.StatisticsFile);
        Geo = File.Exists(Path.Combine(geo, "index.txt")) ? GeoData.Load(geo) : new([]);
        if (store.Link.Length > 0) Subscription = store.LoadCache();
        timer.Tick += async (_, _) => await Tick();
    }

    private void Tell(What what) => Changed?.Invoke(what);

    public IReadOnlyList<Server> Servers => Subscription?.Real ?? [];
    public Server? Selected => Servers.FirstOrDefault(s => s.Id == store.Server) ?? Servers.FirstOrDefault();
    public bool IsExpired => Subscription is { } s && (s.Real.Count == 0 || s.IsExpired(DateTimeOffset.UtcNow));

    // MARK: ход времени

    public async Task Start()
    {
        timer.Start();
        await Tick();
        if (store.Link.Length > 0 && Subscription?.IsStale != false) await Load(store.Link);
        var resume = DateTimeOffset.UtcNow < store.ResumeUntil;
        if (resume) { store.ResumeUntil = default; store.Save(); }
        if ((Options.ConnectOnStart || resume) && Phase == Status.Off && Selected != null && !IsExpired) await Connect();
        MeasurePings();
    }

    private async Task Tick()
    {
        if (sample) return;
        await Poll();
        if (DateTime.Now - ticked < TimeSpan.FromMinutes(1)) return;
        ticked = DateTime.Now;
        if (DateTime.Now - checkedUpdate > TimeSpan.FromHours(12)) _ = CheckUpdate(false);
        if (Subscription?.IsStale == true && store.Link.Length > 0 && DateTime.Now - triedLoad > TimeSpan.FromMinutes(20)) _ = Load(store.Link, quiet: true);
    }

    private async Task Poll()
    {
        if (polling) return;
        polling = true;
        try { Accept(await ask(new("state", LogFrom: next))); }
        catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException)
        {
            // Служба могла перезапускаться: одна пропущенная секунда ещё ничего не значит.
            if (++silent < 4) return;
            if (silent == 4) Note(Lang.Tr("Служба не отвечает: ", "The service is not responding: ") + e.Message);
            (Status, next, Speed) = (null, 0, null);
            Tell(What.Phase);
        }
        finally { polling = false; }
    }

    internal void Accept(Status status)
    {
        silent = 0;
        var before = Status;
        Status = status;
        if (status.LogNext < next) next = 0;
        if (status.Log.Count > 0) { Log.AddRange(status.Log); Trim(); }
        next = status.LogNext;
        if (status.Phase == Status.On) Problem = null;
        // Ошибку показываем, когда она только что случилась: старая могла быть про другой сервер.
        else if (status.Phase == Status.Off && status.Problem != null && before != null && before.Phase != Status.Off) Problem = status.Problem;
        Count(status);
        var what = What.Speed;
        if (before?.Phase != status.Phase || before?.Step != status.Step || before?.Problem != status.Problem || before?.Place != status.Place) what |= What.Phase;
        if (status.Log.Count > 0) what |= What.Log;
        Tell(what);
    }

    /// <summary>Скорость и статистика — по разнице счётчиков между двумя ответами службы.</summary>
    private void Count(Status status)
    {
        if (status.Phase != Status.On) { Speed = null; if (counted.Since != null) { counted = default; Statistics.Save(); } return; }
        var now = Stopwatch.GetTimestamp();
        if (counted.Since == status.Since)
        {
            var time = Stopwatch.GetElapsedTime(counted.Time, now).TotalSeconds;
            long down = Math.Max(0, status.Down - counted.Down), up = Math.Max(0, status.Up - counted.Up);
            if (time < 0.3) return;
            Speed = (down / time, up / time);
            // После сна между ответами проходят часы, но VPN это время не работал.
            if (Options.Statistics) Statistics.Add(down, up, time < 30 ? (long)Math.Round(time) : 0);
            if (DateTime.Now - saved > TimeSpan.FromMinutes(1)) { saved = DateTime.Now; Statistics.Save(); }
        }
        counted = (status.Since, status.Down, status.Up, now);
    }

    private void Trim() { if (Log.Count > 4000) Log.RemoveRange(0, 1500); }
    public const string Mine = "Подписка: ";
    private void Note(string text) { Log.Add($"{DateTime.Now:HH:mm:ss} {Mine}{text}"); Trim(); Tell(What.Log); }

    // MARK: настройки

    /// <summary>Меняет настройки и сохраняет. Если они касаются туннеля, включённый VPN сам переподключится.</summary>
    public void Change(Func<Options, Options> edit)
    {
        var old = Options;
        var fresh = edit(old);
        if (fresh.ToJson() == old.ToJson()) return;
        store.Options = fresh;
        Lang.English = fresh.English;
        if (!sample) store.Save();
        if (fresh.PingMethod != old.PingMethod || fresh.TestUrl != old.TestUrl && fresh.PingMethod != PingMethod.Tcp) { ForgetPings(); MeasurePings(); }
        if (fresh.TunnelPart != old.TunnelPart) Reconnect(900);
        Tell(fresh.Theme != old.Theme || fresh.TextSize != old.TextSize || fresh.English != old.English ? What.All : What.Options);
    }

    public void SaveProfile(RoutingProfile profile) => Change(o => o.Profiles.Any(p => p.Id == profile.Id)
        ? o with { Profiles = o.Profiles.Select(p => p.Id == profile.Id ? profile : p).ToArray() }
        : o with { Profiles = [.. o.Profiles, profile], ProfileId = profile.Id, Routing = true });

    public void RemoveProfile(string id) => Change(o => o with
    {
        Profiles = o.Profiles.Where(p => p.Id != id).ToArray(), ProfileId = o.ProfileId == id ? RoutingProfile.Russia : o.ProfileId, Routing = o.Routing && o.ProfileId != id,
    });

    // MARK: подписка

    public async Task Add(string text)
    {
        string link;
        try { link = SubscriptionLoader.Link(text); }
        catch (Problem e) { Problem = e.Message; Tell(What.Subscription); return; }
        if (!await Load(link)) return;
        store.Link = link;
        store.Save();
        Devices = null;
        ForgetPings();
        MeasurePings();
        Tell(What.All);
    }

    public async Task Refresh() { if (await Load(store.Link) && Servers.Any(s => !Pings.ContainsKey(s.Id))) MeasurePings(); }

    public async Task RemoveSubscription()
    {
        epoch++;
        restarting?.Cancel();
        if (IsActive) await Send(new("stop", LogFrom: next));
        (store.Link, store.Server, Subscription, Devices, Problem) = ("", "", null, null, null);
        store.Save();
        store.SaveCache(null);
        ForgetPings();
        Tell(What.All);
    }

    private async Task<bool> Load(string link, bool quiet = false)
    {
        if (link.Length == 0 || IsLoading || sample) return false;
        triedLoad = DateTime.Now;
        IsLoading = true;
        if (!quiet) Problem = null;
        Tell(What.Subscription);
        var mine = epoch;
        try
        {
            var fresh = await SubscriptionLoader.Load(link, store.Device(), Options.UserAgent(Store.Version));
            if (mine != epoch) return false;
            store.SaveCache(fresh.Raw);
            var before = Selected?.Id;
            Subscription = fresh;
            // Сервер убрали из подписки: переходим на тот, который показан на экране.
            if (before != null && Selected?.Id != before) Reconnect(0);
            Note(Lang.Tr("обновлена, серверов: ", "refreshed, servers: ") + fresh.Real.Count);
            return true;
        }
        catch (Problem e)
        {
            if (mine != epoch) return false;
            // Обновляли сами, без просьбы: прежние серверы остаются, тревожить незачем.
            if (!quiet) Problem = e.Message;
            Note(e.Message);
            return false;
        }
        finally { IsLoading = false; Tell(What.Subscription); }
    }

    // MARK: устройства

    /// <param name="remove">Устройство, которое нужно удалить, или null, чтобы просто загрузить список.</param>
    public async Task LoadDevices(Slot? remove = null)
    {
        // Строка исчезает сразу; если кабинет откажет, список загрузится заново.
        if (remove != null && Devices is { } shown) Devices = shown with { Devices = shown.Devices.Where(d => d != remove).ToList() };
        DevicesProblem = null;
        Tell(What.Devices);
        if (sample || store.Link.Length == 0) return;
        try { Devices = await DevicesApi.Ask(store.Link, store.Device().Id, remove?.Id); }
        catch (Problem e) { Devices = null; DevicesProblem = e.Message; }
        Tell(What.Devices);
    }

    // MARK: подключение

    public async Task Toggle()
    {
        restarting?.Cancel();
        if (IsActive) await Send(new("stop", LogFrom: next));
        else if (Phase != Status.Stopping) await Connect();
    }

    public void Select(Server server)
    {
        if (server.Id == Selected?.Id) return;
        store.Server = server.Id;
        // Ошибка была про прежний сервер.
        Problem = null;
        Tell(What.Phase | What.Subscription);
        if (sample) return;
        store.Save();
        Reconnect(0);
    }

    private async void Reconnect(int wait)
    {
        if (!IsActive || sample) return;
        // Несколько переключателей подряд дают одно переподключение, а не пять.
        restarting?.Cancel();
        var mine = restarting = new();
        await Task.Delay(wait);
        if (!mine.IsCancellationRequested && IsActive) await Connect();
    }

    private async Task Connect()
    {
        if (Selected is not { } server) return;
        Problem = null;
        await Send(new("start", server.Title, server.Source, Options.Method, next, Options.Profile, Options.LogLevel, Options.LogAccess, Options.TestUrl, Options.English));
    }

    private async Task Send(Order order)
    {
        try { Accept(await ask(order)); }
        catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException)
        {
            Problem = Lang.Tr("Служба Deal Connect не отвечает. Перезагрузите компьютер или установите приложение заново.", "The Deal Connect service is not responding. Restart the computer or install the app again.");
            Tell(What.Phase);
        }
    }

    /// <summary>Выход из приложения: VPN без значка у часов остался бы работать незаметно.</summary>
    public async Task Quit()
    {
        timer.Stop();
        restarting?.Cancel();
        measuring?.Cancel();
        Statistics.Save();
        if (Phase is Status.On or Status.Connecting or Status.Stopping) try { await ask(new("stop")); } catch (Exception e) when (e is IOException or TimeoutException or UnauthorizedAccessException) { }
    }

    // MARK: пинг

    private void ForgetPings() { measuring?.Cancel(); measuring = null; IsMeasuring = false; Pings.Clear(); Tell(What.Pings); }

    public async void MeasurePings()
    {
        var list = Servers;
        if (sample || IsMeasuring || list.Count == 0) return;
        var mine = measuring = new();
        var stop = mine.Token;
        IsMeasuring = true;
        foreach (var server in list) Pings[server.Id] = new(null);
        Tell(What.Pings);
        void Show(Server server, int? time) => Dispatcher.UIThread.Post(() => { if (stop.IsCancellationRequested) return; Pings[server.Id] = new(time ?? 0); Tell(What.Pings); });
        // При включённом VPN замер идёт через настоящую сетевую карту, иначе он показал бы путь через уже включённый сервер.
        var card = IsActive ? Card.Real() : null;
        var (way, timeout, url) = (Options.PingMethod, Options.PingTimeout * 1000, Options.TestUrl);
        try
        {
            await Task.Run(async () =>
            {
                var rest = list;
                if (way == PingMethod.Tcp)
                {
                    var fake = Pinger.IsIntercepted(card);
                    using var pool = new SemaphoreSlim(8);
                    var times = await Task.WhenAll(list.Select(async server =>
                    {
                        await pool.WaitAsync(stop);
                        try { var time = await Pinger.Tcp(server.Host, server.Port, timeout, card, stop); if (!await fake) Show(server, time); }
                        finally { pool.Release(); }
                        return true;
                    }));
                    // Вместо сервера отвечает сама сеть: честное время даёт только запрос через сервер.
                    if (!await fake) return;
                }
                await Pinger.Through(rest, core, geo, url, way != PingMethod.Get, Math.Max(timeout, 3000), card, Show, stop);
            }, stop);
        }
        catch (OperationCanceledException) { }
        if (measuring != mine) return;
        // Последние ответы ещё стоят в очереди окна: завершаем после них.
        Dispatcher.UIThread.Post(() => { IsMeasuring = false; Tell(What.Pings); });
    }

    // MARK: обновление приложения

    public async Task CheckUpdate(bool byHand)
    {
        checkedUpdate = DateTime.Now;
        if (sample) return;
        UpToDate = null;
        try
        {
            var found = await Update.Check(Store.Version);
            if (byHand && found == null) UpToDate = true;
            if (found != null && (byHand || store.LaterCode != found.Code || DateTimeOffset.UtcNow > store.LaterUntil)) Update = found;
        }
        catch (Exception e) when (e is System.Net.Http.HttpRequestException or TaskCanceledException or IOException) { if (byHand) UpToDate = false; }
        Tell(What.Update);
    }

    public void PostponeUpdate()
    {
        if (Update is not { } found) return;
        (store.LaterCode, store.LaterUntil) = (found.Code, DateTimeOffset.UtcNow.AddDays(3));
        store.Save();
        (Update, UpdateProblem) = (null, null);
        Tell(What.Update);
    }

    public async Task InstallUpdate()
    {
        if (Update is not { } found || UpdateProgress != null) return;
        (UpdateProgress, UpdateProblem) = (0, null);
        Tell(What.Update);
        try
        {
            var shown = 0L;
            Statistics.Save();
            store.ResumeUntil = IsActive ? DateTimeOffset.UtcNow.AddMinutes(15) : default;
            store.Save();
            await Task.Run(() => found.Install(part =>
            {
                if (Environment.TickCount64 - shown < 80) return;
                shown = Environment.TickCount64;
                Dispatcher.UIThread.Post(() => { if (UpdateProgress != null) { UpdateProgress = part; Tell(What.Update); } });
            }));
        }
        catch (Exception e) when (e is System.Net.Http.HttpRequestException or TaskCanceledException or IOException or UnauthorizedAccessException) { UpdateProblem = Lang.Tr("Не получилось скачать. Попробуйте позже.", "Download failed. Try again later."); }
        // Человек закрыл окно Windows с разрешением на установку.
        catch (System.ComponentModel.Win32Exception) { UpdateProblem = Lang.Tr("Установка отменена.", "Installation was cancelled."); }
        UpdateProgress = null;
        Tell(What.Update);
    }

    // MARK: проверка вида

    /// <summary>Придуманное состояние для снимков экрана.</summary>
    internal void Sample(Subscription? subscription, Status status, IReadOnlyList<int> pings, DeviceList devices, string? problem = null, Update? update = null, What tell = What.All)
    {
        sample = true;
        (Subscription, Status, Devices, Problem, Update) = (subscription, status, devices, problem, update);
        Speed = status.Phase == Status.On ? (5_900_000, 310_000) : null;
        Pings.Clear();
        for (var i = 0; i < Math.Min(pings.Count, Servers.Count); i++) Pings[Servers[i].Id] = new(pings[i]);
        Log.AddRange(status.Log);
        Tell(tell);
    }
}
