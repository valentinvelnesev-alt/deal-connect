using System.Diagnostics;
using System.Runtime.InteropServices;

namespace DealConnect;

/// <summary>Несколько вызовов Windows, которых нет в .NET.</summary>
public static partial class Native
{
    [LibraryImport("dnsapi.dll")] private static partial int DnsFlushResolverCache();
    [LibraryImport("kernel32.dll", SetLastError = true)] private static partial nint CreateJobObjectW(nint security, nint name);
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool SetInformationJobObject(nint job, int kind, in JobLimits info, int size);
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool AssignProcessToJobObject(nint job, nint process);
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool AttachConsole(int process);
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool FreeConsole();
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool SetConsoleCtrlHandler(nint handler, [MarshalAs(UnmanagedType.Bool)] bool ignore);
    [LibraryImport("kernel32.dll", SetLastError = true)] [return: MarshalAs(UnmanagedType.Bool)] private static partial bool GenerateConsoleCtrlEvent(int kind, int group);

    [StructLayout(LayoutKind.Sequential)]
    private struct JobLimits
    {
        public long ProcessTime, JobTime;
        public uint Flags;
        public nuint MinSet, MaxSet;
        public uint Processes;
        public nuint Affinity;
        public uint Priority, Scheduling;
        public ulong Io0, Io1, Io2, Io3, Io4, Io5;
        public nuint ProcessMemory, JobMemory, PeakProcess, PeakJob;
    }

    private static readonly Lock Console = new();
    private static readonly nint Job = MakeJob();

    /// <summary>Всё, что запустила служба, Windows закроет вместе с ней, даже если служба упала. Иначе остался бы адаптер без хозяина.</summary>
    private static nint MakeJob()
    {
        var job = CreateJobObjectW(0, 0);
        const uint killOnClose = 0x2000;
        SetInformationJobObject(job, 9, new JobLimits { Flags = killOnClose }, Marshal.SizeOf<JobLimits>());
        return job;
    }

    public static bool Adopt(Process process) => AssignProcessToJobObject(Job, process.Handle);

    public static void FlushDns() { try { DnsFlushResolverCache(); } catch (DllNotFoundException) { } catch (EntryPointNotFoundException) { } }

    /// <summary>Просит программу закрыться самой, как Ctrl+C: так она успевает вернуть настройки сети.</summary>
    public static bool AskToClose(Process process)
    {
        lock (Console)
        {
            FreeConsole();
            if (!AttachConsole(process.Id)) return false;
            try { SetConsoleCtrlHandler(0, true); return GenerateConsoleCtrlEvent(0, 0); }
            finally { Thread.Sleep(100); FreeConsole(); SetConsoleCtrlHandler(0, false); }
        }
    }
}
