using System;
using System.Diagnostics;
using System.IO;
using System.Threading;

// Compiled with Setup.cs and /main:SetupExitTest. Never points at a registered installation.
static class SetupExitTest
{
    static Process Worker(string dir)
    {
        Directory.CreateDirectory(dir);
        string exe = Path.Combine(dir, "交大自由行 KMP.exe");
        if (!File.Exists(exe)) File.Copy(typeof(SetupExitTest).Assembly.Location, exe);
        return Process.Start(new ProcessStartInfo(exe, "worker") { UseShellExecute = false, CreateNoWindow = true });
    }

    static int Main(string[] args)
    {
        if (args.Length != 0) { Thread.Sleep(30000); return 0; }
        var root = Directory.CreateDirectory(Path.Combine(Path.GetTempPath(), "bjtu-test-" + Guid.NewGuid().ToString("N")));
        string dir = Path.Combine(root.FullName, "target");
        try
        {
            using (var first = Worker(dir))
            using (var second = Worker(dir))
            using (var other = Worker(Path.Combine(root.FullName, "other")))
            {
                try
                {
                    Thread.Sleep(500);
                    try { Setup.CloseApp(dir, () => false); return 1; }
                    catch (OperationCanceledException) {}
                    if (first.HasExited || second.HasExited || other.HasExited) return 2;
                    int prompts = 0;
                    Setup.CloseApp(dir, () => ++prompts == 1);
                    if (prompts != 1 || !first.HasExited || !second.HasExited || other.HasExited) return 3;
                    Setup.CloseApp(dir, () => false);
                    return 0;
                }
                finally
                {
                    foreach (var worker in new[] { first, second, other })
                    {
                        if (!worker.HasExited) worker.Kill();
                        worker.WaitForExit();
                    }
                }
            }
        }
        finally { root.Delete(true); }
    }
}
