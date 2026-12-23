using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Text;

internal static class JpackageShim
{
    // Launcher-defining options must not be passed together with --app-image: the
    // bootstrapped createDistributable image already contains the rewritten .cfg,
    // windows-bootstrap.jar, base-manifest.txt, app/libs and runtime.
    private static readonly HashSet<string> RemovedForAppImage = new HashSet<string>(StringComparer.Ordinal)
    {
        "--input", "-i",
        "--runtime-image",
        "--main-jar",
        "--main-class",
        "--java-options",
        "--icon",
        "--module", "-m",
        "--module-path", "-p",
        "--add-modules",
        "--jlink-options",
        "--app-content",
        "--add-launcher",
        "--arguments",
    };

    private static int Main(string[] args)
    {
        var binDir = AppDomain.CurrentDomain.BaseDirectory;
        var configPath = Path.Combine(binDir, "shim.config");
        if (!File.Exists(configPath))
        {
            Console.Error.WriteLine("jpackage shim: missing shim.config next to jpackage.exe");
            return 2;
        }

        string realJpackage = null;
        string overrideDir = null;
        string appImage = null;
        foreach (var line in File.ReadAllLines(configPath, Encoding.UTF8))
        {
            var trimmed = line.Trim();
            if (trimmed.StartsWith("real=", StringComparison.OrdinalIgnoreCase))
            {
                realJpackage = trimmed.Substring(5).Trim();
            }
            else if (trimmed.StartsWith("override=", StringComparison.OrdinalIgnoreCase))
            {
                overrideDir = trimmed.Substring(9).Trim();
            }
            else if (trimmed.StartsWith("app-image=", StringComparison.OrdinalIgnoreCase))
            {
                appImage = trimmed.Substring("app-image=".Length).Trim();
            }
        }

        if (string.IsNullOrEmpty(realJpackage) || !File.Exists(realJpackage))
        {
            Console.Error.WriteLine("jpackage shim: real jpackage not found: " + realJpackage);
            return 2;
        }

        var expanded = ExpandArgs(args);
        var effectiveArgs = expanded;
        var rewritten = false;
        var type = OptionValue(expanded, "--type");
        if (string.Equals(type, "msi", StringComparison.Ordinal)
            || string.Equals(type, "exe", StringComparison.Ordinal))
        {
            if (string.IsNullOrEmpty(appImage) || !Directory.Exists(appImage))
            {
                Console.Error.WriteLine("jpackage shim: bootstrapped app-image is missing: " + appImage);
                return 2;
            }
            effectiveArgs = RewriteForAppImage(expanded, appImage);
            rewritten = true;
        }

        var overrideWxs = string.IsNullOrEmpty(overrideDir)
            ? null
            : Path.Combine(overrideDir, "main.wxs");
        var copied = 0;
        if (!string.IsNullOrEmpty(overrideWxs) && File.Exists(overrideWxs))
        {
            for (var i = 0; i < effectiveArgs.Length - 1; i++)
            {
                if (!string.Equals(effectiveArgs[i], "--resource-dir", StringComparison.Ordinal))
                {
                    continue;
                }

                var resourceDir = TrimQuotes(effectiveArgs[i + 1]);
                Directory.CreateDirectory(resourceDir);
                File.Copy(overrideWxs, Path.Combine(resourceDir, "main.wxs"), true);
                copied++;
            }
        }
        var rewrittenArgsPath = Path.Combine(binDir, "shim-jpackage.args.txt");
        string launchArguments;
        if (rewritten)
        {
            WriteArgFile(rewrittenArgsPath, effectiveArgs);
            launchArguments = QuoteArgs(new[] { "@" + rewrittenArgsPath });
        }
        else
        {
            launchArguments = QuoteArgs(args);
        }

        File.WriteAllText(
            Path.Combine(binDir, "shim-last-run.log"),
            "real=" + realJpackage + "\noverride=" + overrideWxs + "\nappImage=" + appImage
                + "\nrewritten=" + (rewritten ? "true" : "false")
                + "\ncopied=" + copied + "\noriginalArgs=" + QuoteArgs(args)
                + "\nlaunchArgs=" + launchArguments
                + "\nargs=" + QuoteArgs(effectiveArgs) + "\n",
            new UTF8Encoding(false));

        // Do not access ProcessStartInfo.EnvironmentVariables on .NET Framework 4.x:
        // Windows CI runners can carry both "Path" and "PATH" in the inherited environment block,
        // causing StringDictionary's case-insensitive Hashtable to throw ArgumentException.
        // Updating the current process environment via Win32 SetEnvironmentVariable lets the child
        // inherit BJTU_LEGACY_NOTICE_DLL directly without rebuilding the environment dictionary.
        Environment.SetEnvironmentVariable("BJTU_LEGACY_NOTICE_DLL", Path.Combine(binDir, "LegacyInstallNotice.dll"));
        var start = new ProcessStartInfo
        {
            FileName = realJpackage,
            UseShellExecute = false,
            Arguments = launchArguments,
        };
        using (var process = Process.Start(start))
        {
            if (process == null)
            {
                Console.Error.WriteLine("jpackage shim: failed to start " + realJpackage);
                return 2;
            }

            process.WaitForExit();
            return process.ExitCode;
        }
    }

    private static string OptionValue(string[] args, string option)
    {
        for (var i = 0; i + 1 < args.Length; i++)
        {
            if (string.Equals(args[i], option, StringComparison.Ordinal))
            {
                return TrimQuotes(args[i + 1]);
            }
        }

        return null;
    }

    private static string[] RewriteForAppImage(string[] args, string appImage)
    {
        var result = new List<string>();
        for (var i = 0; i < args.Length; i++)
        {
            var arg = args[i];
            if (RemovedForAppImage.Contains(arg))
            {
                // Every option in RemovedForAppImage takes exactly one value.
                if (i + 1 < args.Length)
                {
                    i++;
                }

                continue;
            }

            result.Add(arg);
        }

        result.Add("--app-image");
        result.Add(appImage);
        return result.ToArray();
    }

    private static string[] ExpandArgs(string[] args)
    {
        var list = new List<string>();
        foreach (var arg in args)
        {
            if (arg.Length > 1 && arg[0] == '@' && File.Exists(arg.Substring(1)))
            {
                foreach (var line in File.ReadAllLines(arg.Substring(1), Encoding.UTF8))
                {
                    var trimmed = line.Trim();
                    if (trimmed.Length > 0)
                    {
                        list.Add(UnescapeArgFileToken(TrimQuotes(trimmed)));
                    }
                }
            }
            else
            {
                list.Add(arg);
            }
        }

        return list.ToArray();
    }

    private static string UnescapeArgFileToken(string value)
    {
        var builder = new StringBuilder(value.Length);
        for (var i = 0; i < value.Length; i++)
        {
            var c = value[i];
            if (c == '\\' && i + 1 < value.Length)
            {
                var next = value[i + 1];
                if (next == '\\' || next == '"')
                {
                    builder.Append(next);
                    i++;
                    continue;
                }
            }

            builder.Append(c);
        }

        return builder.ToString();
    }

    private static void WriteArgFile(string path, string[] args)
    {
        // Write UTF-8 without BOM using jpackage @argfile escaping so non-ASCII
        // characters (e.g. Chinese app name/path) never pass through English CP1252 argv.
        var lines = new List<string>(args.Length);
        foreach (var arg in args)
        {
            if (arg.Length > 0 && arg.IndexOfAny(new[] { ' ', '\t', '"', '\\' }) < 0)
            {
                lines.Add(arg);
            }
            else
            {
                var escaped = arg.Replace("\\", "\\\\").Replace("\"", "\\\"");
                lines.Add("\"" + escaped + "\"");
            }
        }

        File.WriteAllLines(path, lines.ToArray(), new UTF8Encoding(false));
    }

    private static string TrimQuotes(string value)
    {
        if (value.Length >= 2 && value[0] == '"' && value[value.Length - 1] == '"')
        {
            return value.Substring(1, value.Length - 2);
        }

        return value;
    }

    private static string QuoteArgs(string[] args)
    {
        var builder = new StringBuilder();
        foreach (var arg in args)
        {
            if (builder.Length > 0)
            {
                builder.Append(' ');
            }

            if (arg.Length > 0 && arg.IndexOfAny(new[] { ' ', '\t', '"' }) < 0)
            {
                builder.Append(arg);
            }
            else
            {
                builder.Append('"');
                builder.Append(arg.Replace("\"", "\\\""));
                builder.Append('"');
            }
        }

        return builder.ToString();
    }
}
