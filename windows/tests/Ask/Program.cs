// Проверочный клиент службы без окна: Ask.exe <ссылка сервера> <способ 0|1|2> <секунд держать> [russia|ads]. В установщик не входит.
using DealConnect;
Console.OutputEncoding = System.Text.Encoding.UTF8;
long next = 0;
Status s = await Wire.Ask(new("start", "Проверка", new(args[0], null), int.Parse(args[1]), Profile: args.Length > 3 ? RoutingProfile.BuiltIn.First(p => p.Id == args[3]) : null));
var end = DateTime.UtcNow.AddSeconds(110);
void Show(Status x) { foreach (var line in x.Log) Console.WriteLine(line); next = x.LogNext; }
Show(s);
while (DateTime.UtcNow < end && s.Phase is Status.Connecting) { await Task.Delay(300); s = await Wire.Ask(new("state", LogFrom: next)); Show(s); }
Console.WriteLine($"== {s.Phase} | {s.Problem} | способ {s.Method} | {s.Place}");
if (s.Phase == Status.On)
{
    await Task.Delay(1000 * int.Parse(args[2]));
    s = await Wire.Ask(new("state", LogFrom: next)); Show(s);
    Console.WriteLine($"== принято {s.Down}, отправлено {s.Up}");
}
await Wire.Ask(new("stop"));
await Task.Delay(6000);
s = await Wire.Ask(new("state", LogFrom: next)); Show(s);
Console.WriteLine($"== {s.Phase}");
return 0;
