using System.IO.Pipes;
using System.Reflection;
using System.Security.AccessControl;
using System.Security.Principal;
using System.ServiceProcess;
using DealConnect;
using DealConnect.Service;

var folder = AppContext.BaseDirectory;
var logs = Directory.CreateDirectory(Path.Combine(folder, "logs")).FullName;
var journal = Path.Combine(logs, "service.log");
if (new FileInfo(journal) is { Exists: true, Length: > 2_000_000 }) File.Delete(journal);
AppDomain.CurrentDomain.UnhandledException += (_, e) => File.AppendAllText(journal, $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {e.ExceptionObject}\n");

var engine = new Engine(folder, Assembly.GetExecutingAssembly().GetName().Version!.ToString(3));
if (args.Contains("--console"))
{
    using var end = new CancellationTokenSource();
    Console.CancelKeyPress += (_, e) => { e.Cancel = true; end.Cancel(); };
    await Host.Listen(engine, end.Token);
    await engine.Stop();
}
else ServiceBase.Run(new Host(engine));

/// <summary>Служба Windows. Работает с правами системы, поэтому окну администратор не нужен.</summary>
internal sealed class Host : ServiceBase
{
    private readonly Engine engine;
    private readonly CancellationTokenSource end = new();

    public Host(Engine engine)
    {
        this.engine = engine;
        ServiceName = "DealConnect";
        CanShutdown = CanHandlePowerEvent = true;
    }

    private void OnNetwork(object? _, EventArgs e) => Task.Delay(3000).ContinueWith(_ => engine.NetworkChanged(), TaskScheduler.Default);

    protected override void OnStart(string[] args)
    {
        System.Net.NetworkInformation.NetworkChange.NetworkAddressChanged += OnNetwork;
        _ = Task.Run(() => Listen(engine, end.Token));
    }

    protected override void OnStop()
    {
        end.Cancel();
        RequestAdditionalTime(15000);
        engine.Stop().Wait(TimeSpan.FromSeconds(14));
    }

    protected override void OnShutdown() => OnStop();

    protected override bool OnPowerEvent(PowerBroadcastStatus status)
    {
        if (status == PowerBroadcastStatus.ResumeAutomatic)
            _ = Task.Delay(4000).ContinueWith(_ => engine.Refresh(Lang.Tr("Компьютер проснулся", "The computer woke up")), TaskScheduler.Default);
        return true;
    }

    /// <summary>Принимает команды окна. Доступ только у того, кто сидит за этим компьютером, по сети — нет.</summary>
    public static async Task Listen(Engine engine, CancellationToken stop)
    {
        var access = new PipeSecurity();
        access.AddAccessRule(new(new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null), PipeAccessRights.FullControl, AccessControlType.Allow));
        access.AddAccessRule(new(new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null), PipeAccessRights.FullControl, AccessControlType.Allow));
        access.AddAccessRule(new(new SecurityIdentifier(WellKnownSidType.InteractiveSid, null), PipeAccessRights.ReadWrite, AccessControlType.Allow));
        await Task.WhenAll(Enumerable.Range(0, 4).Select(async line =>
        {
            while (!stop.IsCancellationRequested)
            {
                try
                {
                    await using var pipe = NamedPipeServerStreamAcl.Create(Wire.Pipe, PipeDirection.InOut, 4, PipeTransmissionMode.Byte, PipeOptions.Asynchronous, 65536, 65536, access);
                    await pipe.WaitForConnectionAsync(stop);
                    using var limit = CancellationTokenSource.CreateLinkedTokenSource(stop);
                    limit.CancelAfter(10_000);
                    if (await Wire.Read<Order>(pipe, limit.Token) is not { } order) continue;
                    if (order.Do == "start") engine.Start(order);
                    if (order.Do == "stop") _ = engine.Stop();
                    await Wire.Write(pipe, engine.State(order.LogFrom), limit.Token);
                    pipe.WaitForPipeDrain();
                }
                catch (OperationCanceledException) { }
                catch (Exception e) when (e is IOException or System.Text.Json.JsonException) { await Task.Delay(200, CancellationToken.None); }
            }
        }));
    }
}
