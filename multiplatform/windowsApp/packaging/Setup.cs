using System;
using System.Diagnostics;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

// Only the legacy uninstall needs elevation. The embedded MSI is always per-user.
internal static class Setup
{
    const string Legacy = "{8F3A1C2E-7B64-4D91-A5E0-2C9B6F4D8A17}";
    const string Current = "{C7CCF72F-9A7B-4FAA-A5CF-43A1FFE0F2B1}";
    static readonly string Msiexec = Path.Combine(Environment.SystemDirectory, "msiexec.exe");
    static readonly string Local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);

    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    static extern uint MsiEnumRelatedProducts(string upgrade, uint reserved, uint index, StringBuilder product);

    static string Location(string upgrade)
    {
        var code = new StringBuilder(39);
        uint result = MsiEnumRelatedProducts(upgrade, 0, 0, code);
        if (result == 259) return null;
        if (result != 0 || MsiEnumRelatedProducts(upgrade, 0, 1, new StringBuilder(39)) != 259)
            throw new InvalidOperationException("安装记录不唯一，请先检查已安装的版本。");
        string key = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\" + code;
        foreach (var hive in new[] { Registry.CurrentUser, Registry.LocalMachine })
        using (var entry = hive.OpenSubKey(key))
        {
            if (entry == null) continue;
            string dir = entry.GetValue("InstallLocation") as string;
            if (!String.IsNullOrWhiteSpace(dir) && Path.IsPathRooted(dir))
                return Path.GetFullPath(dir).TrimEnd('\\');
        }
        throw new InvalidOperationException("无法确认旧版安装目录，已停止安装。");
    }

    static int Run(string exe, string args, bool echoStderr = false)
    {
        var psi = new ProcessStartInfo(exe, args) {
            UseShellExecute = false,
            CreateNoWindow = true,
            WorkingDirectory = Path.GetDirectoryName(exe),
            RedirectStandardError = echoStderr
        };
        using (var process = Process.Start(psi)) {
            string stderr = echoStderr ? process.StandardError.ReadToEnd() : null;
            process.WaitForExit();
            if (echoStderr && process.ExitCode != 0 && !String.IsNullOrWhiteSpace(stderr))
                Console.Error.WriteLine(stderr);
            return process.ExitCode;
        }
    }

    static string Extract(string dir, string name)
    {
        string path = Path.Combine(dir, name);
        using (var source = Assembly.GetExecutingAssembly().GetManifestResourceStream(name))
        using (var output = new FileStream(path, FileMode.CreateNew, FileAccess.Write))
            source.CopyTo(output);
        return path;
    }

    const string AppExe = "交大自由行 KMP.exe";

    static List<Process> FindAppProcesses(string dir)
    {
        var matches = new List<Process>();
        string exe = Path.GetFullPath(Path.Combine(dir, AppExe));
        int session;
        using (var self = Process.GetCurrentProcess()) session = self.SessionId;
        foreach (var process in Process.GetProcessesByName(Path.GetFileNameWithoutExtension(AppExe)))
        {
            bool keep = false;
            try
            {
                if (process.SessionId != session || process.HasExited) continue;
                // Keep the process handle open so an exited PID cannot be reused between checks and termination.
                if (process.Handle != IntPtr.Zero &&
                    String.Equals(process.MainModule.FileName, exe, StringComparison.OrdinalIgnoreCase))
                {
                    matches.Add(process);
                    keep = true;
                }
            }
            catch (InvalidOperationException) { /* Exited during enumeration. */ }
            catch (System.ComponentModel.Win32Exception) { if (!process.HasExited) throw; }
            finally { if (!keep) process.Dispose(); }
        }
        return matches;
    }

    internal static void CloseApp(string dir, Func<bool> confirm)
    {
        if (dir == null) return;
        var targets = FindAppProcesses(dir);
        try
        {
            if (targets.Count == 0) return;
            if (!confirm()) throw new OperationCanceledException();
            bool requested = false;
            foreach (var process in targets)
            {
                try { if (!process.HasExited) requested |= process.CloseMainWindow(); }
                catch (InvalidOperationException) { if (!process.HasExited) throw; }
            }
            // The launcher and tray worker can both have no window. Give visible windows
            // one shared grace period, then terminate only this confirmed set of processes.
            var timer = Stopwatch.StartNew();
            if (requested)
                foreach (var process in targets)
                    process.WaitForExit(Math.Max(0, 2500 - (int)timer.ElapsedMilliseconds));
            foreach (var process in targets)
            {
                try { if (!process.HasExited) process.Kill(); }
                catch (InvalidOperationException) { if (!process.HasExited) throw; }
                catch (System.ComponentModel.Win32Exception) { if (!process.HasExited) throw; }
            }
            foreach (var process in targets)
                if (!process.WaitForExit(5000)) throw new InvalidOperationException("应用尚未退出，已暂停安装。");
        }
        finally { foreach (var process in targets) process.Dispose(); }

        var remaining = FindAppProcesses(dir);
        foreach (var process in remaining) process.Dispose();
        if (remaining.Count != 0) throw new InvalidOperationException("应用已重新启动，请退出后重试。");
    }

    static bool ConfirmExit()
    {
        return MessageBox.Show("请先保存正在编辑的内容。确定后将关闭交大自由行，并强制结束仍在运行的托盘和后台进程。未保存的内容可能丢失。",
            "交大自由行", MessageBoxButtons.OKCancel, MessageBoxIcon.Warning) == DialogResult.OK;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool CreateDirectory(string path, IntPtr securityAttributes);

    static void Cleanup(string path)
    {
        if (path == null) return;
        try { Directory.Delete(path, true); }
        catch (IOException) {}
        catch (UnauthorizedAccessException) {}
    }

    static string PreparePayload()
    {
        // A redirected or restricted TEMP can exist but reject directory creation.
        // Use only a fresh directory we actually created, and finish writing before closing the app.
        string tempRoot = null;
        try { tempRoot = Path.GetTempPath(); }
        catch (IOException) {}
        catch (UnauthorizedAccessException) {}
        var profile = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        var besideSetup = AppDomain.CurrentDomain.BaseDirectory;
        var roots = new List<string> { Local, tempRoot };
        if (!String.IsNullOrEmpty(profile) && besideSetup.StartsWith(profile + Path.DirectorySeparatorChar,
                StringComparison.OrdinalIgnoreCase)) roots.Add(besideSetup);
        foreach (string root in roots)
        {
            if (String.IsNullOrEmpty(root) || !Directory.Exists(root)) continue;
            string dir = Path.Combine(root, "bjtu-" + Guid.NewGuid().ToString("N"));
            if (!CreateDirectory(dir, IntPtr.Zero)) continue;
            try
            {
                Extract(dir, "payload.msi");
                return dir;
            }
            catch (UnauthorizedAccessException) { Cleanup(dir); }
            catch (IOException ex)
            {
                Cleanup(dir);
                if ((ex.HResult & 0xffff) == 112) throw;
            }
        }
        throw new IOException("无法写入安装临时目录。请将安装程序复制到当前用户可写的本地文件夹后重试。");
    }

    static int Install(string temp, bool verify)
    {
        string old = verify ? null : Location(Legacy), current = verify ? null : Location(Current);
        bool pending = Directory.Exists(Path.Combine(Local, "BJTUselfServiceKMP-install-migration", "backup"));
        if (old != null && current != null && !pending)
            throw new InvalidOperationException("同时检测到整机版和用户版。为保护现有数据，已停止自动迁移。");
        CloseApp(old, ConfirmExit);
        if (!String.Equals(old, current, StringComparison.OrdinalIgnoreCase)) CloseApp(current, ConfirmExit);
        string payload = Path.Combine(temp, "payload.msi");
        if (!verify && old == null && !pending)
        {
            string location = current == null ? "" : " INSTALLDIR=\"" + current + "\" /passive";
            return Run(Msiexec, "/i \"" + payload + "\" /norestart" + location);
        }

        string stage = Path.Combine(temp, "stage");
        StageImage(payload, stage);
        var manifests = Directory.GetFiles(stage, "base-manifest.txt", SearchOption.AllDirectories);
        if (manifests.Length != 1) throw new InvalidOperationException("安装文件不完整。");
        string image = Directory.GetParent(manifests[0]).Parent.FullName;
        var launchers = Directory.GetFiles(image, "*.exe");
        if (launchers.Length != 1) throw new InvalidOperationException("无法确定迁移程序。");
        if (verify) return Run(launchers[0], "--bjtu-migrate-install --verify-stage \"" + payload + "\"", echoStderr: true);
        return Run(launchers[0], "--bjtu-migrate-install \"" + payload + "\"");
    }

    // Read the cabinet as data. An administrative installation (/a) would start a
    // separate Windows Installer transaction before we even know if we can migrate.
    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    static extern uint MsiOpenDatabase(string path, IntPtr mode, out uint database);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    static extern uint MsiDatabaseOpenView(uint database, string sql, out uint view);
    [DllImport("msi.dll")] static extern uint MsiViewExecute(uint view, uint record);
    [DllImport("msi.dll")] static extern uint MsiViewFetch(uint view, out uint record);
    [DllImport("msi.dll")] static extern uint MsiCloseHandle(uint handle);
    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    static extern uint MsiRecordGetString(uint record, uint column, StringBuilder output, ref uint length);
    [DllImport("msi.dll")]
    static extern uint MsiRecordReadStream(uint record, uint column, [Out] byte[] data, ref uint length);

    static void Check(uint result)
    {
        if (result != 0) throw new InvalidDataException("安装文件读取失败（" + result + "）。");
    }

    static void Query(uint database, string sql, Action<uint> read)
    {
        uint view;
        Check(MsiDatabaseOpenView(database, sql, out view));
        try
        {
            Check(MsiViewExecute(view, 0));
            uint row, status;
            while ((status = MsiViewFetch(view, out row)) != 259)
            {
                Check(status);
                try { read(row); }
                finally { MsiCloseHandle(row); }
            }
        }
        finally { MsiCloseHandle(view); }
    }

    static string Field(uint row, uint column)
    {
        uint size = 1024;
        var value = new StringBuilder((int)size);
        Check(MsiRecordGetString(row, column, value, ref size));
        return value.ToString();
    }

    static string FileName(string name)
    {
        name = name.Substring(name.LastIndexOf('|') + 1);
        if (name.Length == 0 || name == "." || name == ".." || name.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0)
            throw new InvalidDataException("安装文件路径无效。");
        return name;
    }

    static void StageImage(string payload, string stage)
    {
        var temp = Path.GetDirectoryName(payload);
        var cab = Path.Combine(temp, "Data.cab");
        var unpacked = Directory.CreateDirectory(Path.Combine(temp, "files")).FullName;
        uint db;
        Check(MsiOpenDatabase(payload, IntPtr.Zero, out db));
        try
        {
            Query(db, "SELECT `Data` FROM `_Streams` WHERE `Name`='Data.cab'", row => {
                using (var output = new FileStream(cab, FileMode.CreateNew, FileAccess.Write))
                {
                    byte[] buffer = new byte[65536];
                    while (true)
                    {
                        uint size = (uint)buffer.Length;
                        Check(MsiRecordReadStream(row, 1, buffer, ref size));
                        if (size == 0) break;
                        output.Write(buffer, 0, (int)size);
                    }
                }
            });
            Check((uint)Run(Path.Combine(Environment.SystemDirectory, "expand.exe"),
                "-F:* \"" + cab + "\" \"" + unpacked + "\""));
            var dirs = new Dictionary<string, string[]>();
            Query(db, "SELECT `Directory`, `Directory_Parent`, `DefaultDir` FROM `Directory`", row =>
                dirs.Add(Field(row, 1), new[] { Field(row, 2), Field(row, 3) }));
            Query(db, "SELECT `File`.`File`, `File`.`FileName`, `Component`.`Directory_` FROM `File`, `Component` WHERE `File`.`Component_`=`Component`.`Component`", row => {
                string dir = Field(row, 3), relative = FileName(Field(row, 2));
                for (int depth = 0; dir != "INSTALLDIR"; depth++)
                {
                    if (depth >= dirs.Count) throw new InvalidDataException("安装目录无效。");
                    var parent = dirs[dir];
                    relative = Path.Combine(FileName(parent[1].Split(':')[0]), relative);
                    dir = parent[0];
                }
                var target = Path.Combine(stage, relative);
                Directory.CreateDirectory(Path.GetDirectoryName(target));
                File.Move(Path.Combine(unpacked, FileName(Field(row, 1))), target);
                // expand preserves the launcher's read-only flag, which blocks temporary tree cleanup.
                File.SetAttributes(target, File.GetAttributes(target) & ~FileAttributes.ReadOnly);
            });
        }
        finally { MsiCloseHandle(db); }
    }

    [DllImport("advapi32.dll", SetLastError = true)]
    static extern bool GetTokenInformation(IntPtr token, int infoClass, IntPtr buffer, int length, out int needed);

    static bool LowIntegrity()
    {
        const int TokenIntegrityLevel = 25;
        using (var identity = System.Security.Principal.WindowsIdentity.GetCurrent())
        {
            int length;
            GetTokenInformation(identity.Token, TokenIntegrityLevel, IntPtr.Zero, 0, out length);
            if (length <= 0) return false;
            IntPtr buffer = Marshal.AllocHGlobal(length);
            try
            {
                if (!GetTokenInformation(identity.Token, TokenIntegrityLevel, buffer, length, out length)) return false;
                var sid = new System.Security.Principal.SecurityIdentifier(Marshal.ReadIntPtr(buffer));
                return sid.Value == "S-1-16-4096" || sid.Value == "S-1-16-0";
            }
            finally { Marshal.FreeHGlobal(buffer); }
        }
    }

    // Diagnostic only. Administrative extraction exercises Windows Installer
    // without registering, upgrading or uninstalling an application.
    static int VerifyInstaller(string temp)
    {
        string image = Path.Combine(temp, "admin");
        int code = Run(Msiexec, "/a \"" + Path.Combine(temp, "payload.msi") +
            "\" /qn /norestart TARGETDIR=\"" + image + "\"");
        if (code != 0) return code;
        foreach (string file in Directory.GetFiles(image, "*", SearchOption.AllDirectories))
            File.SetAttributes(file, File.GetAttributes(file) & ~FileAttributes.ReadOnly);
        return Directory.GetFiles(image, "base-manifest.txt", SearchOption.AllDirectories).Length == 1 ? 0 : 1;
    }

    [STAThread]
    static int Main(string[] args)
    {
        bool verify = args.Length == 1 && args[0] == "--verify-stage";
        bool serviceProbe = args.Length == 1 && args[0] == "--verify-installer";
        if (args.Length != 0 && !verify && !serviceProbe) return 87;
        string temp = null;
        try
        {
            if (!verify && LowIntegrity())
            {
                if (serviceProbe) return 5;
                throw new InvalidOperationException("安装程序在低完整性环境中运行，无法连接 Windows Installer。请从正常的用户下载目录运行安装包。当前应用和数据未改动。");
            }
            using (var mutex = new Mutex(false, @"Local\BJTUselfServiceKMP-Setup"))
            {
                if (!mutex.WaitOne(0)) throw new InvalidOperationException("另一个安装程序正在运行。");
                temp = PreparePayload();
                if (serviceProbe) return VerifyInstaller(temp);
                int code = Install(temp, verify);
                if (verify) return code;
                if (code == 1223 || code == 1602) return code;
                if (code == 3010) MessageBox.Show("请重启电脑以完成安装。", "交大自由行");
                else if (code == 1601) throw new InvalidOperationException("无法连接 Windows Installer 服务。请检查系统安装权限后重试。");
                else if (code == 20) throw new InvalidOperationException("原安装目录或其上级目录不可写，已保留旧版和个人数据。");
                else if (code == 21) throw new InvalidOperationException("其他 Windows 用户可能仍在使用旧版，已保留整机安装。");
                else if (code == 22) throw new InvalidOperationException("交大自由行仍在运行，请退出后重试。");
                else if (code != 0) throw new InvalidOperationException("安装未完成（" + code + "）。请退出应用后重新运行安装程序。请勿删除迁移备份或手动卸载旧版。");
                return code;
            }
        }
        catch (OperationCanceledException) { return 1223; }
        catch (Exception ex) { if (verify || serviceProbe) { Console.Error.WriteLine(ex.ToString()); return 1; } MessageBox.Show(ex.Message, "交大自由行", MessageBoxButtons.OK, MessageBoxIcon.Warning); return 1; }
        finally { Cleanup(temp); }
    }
}
