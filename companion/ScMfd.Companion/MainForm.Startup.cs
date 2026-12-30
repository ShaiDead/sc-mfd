using System.Diagnostics;
using System.Drawing;
using System.Windows.Forms;
using Microsoft.Win32;

namespace ScMfd.Companion;

public sealed partial class MainForm
{
    private const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string RunValue = "ScMfdCompanion";
    internal bool StartInTray { get; set; }

    protected override void OnShown(EventArgs e)
    {
        base.OnShown(e);
        if (StartInTray)
        {
            StartInTray = false;
            Hide();
        }
    }

    private static bool IsStarCitizenRunning()
    {
        try
        {
            var processes = Process.GetProcessesByName("StarCitizen");
            try { return processes.Length > 0; }
            finally { foreach (var p in processes) p.Dispose(); }
        }
        catch
        {
            // If process enumeration is unavailable, let the telemetry endpoint determine availability.
            return true;
        }
    }

    private static string StartupCommand()
    {
        var exe = Environment.ProcessPath ?? Application.ExecutablePath;
        return $"\"{exe}\" --autostart";
    }

    private static bool ReadWindowsStartup()
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(RunKey, writable: false);
            return key?.GetValue(RunValue) is string value && !string.IsNullOrWhiteSpace(value);
        }
        catch { return false; }
    }

    private static void WriteWindowsStartup(bool enable)
    {
        if (enable)
        {
            using var key = Registry.CurrentUser.CreateSubKey(RunKey, writable: true)
                ?? throw new InvalidOperationException("Cannot open the Windows startup registry key.");
            key.SetValue(RunValue, StartupCommand(), RegistryValueKind.String);
        }
        else
        {
            using var key = Registry.CurrentUser.OpenSubKey(RunKey, writable: true);
            key?.DeleteValue(RunValue, throwOnMissingValue: false);
        }
    }

    private Control BuildStartupSettings()
    {
        var grp = MakeGroup("Windows Startup && Connection", 480, 104);
        bool registered = ReadWindowsStartup();
        if (registered)
        {
            try { WriteWindowsStartup(true); } // Keep the entry current if the executable was moved.
            catch (Exception ex) { AppendLog($"Could not update Windows startup entry: {ex.Message}"); }
        }
        _config.StartWithWindows = registered;

        var chk = new CheckBox
        {
            Text = "Start SC MFD Companion with Windows (in system tray)",
            Checked = registered,
            AutoSize = true,
            ForeColor = TextFg,
            Location = new Point(12, 25)
        };
        var note = new Label
        {
            Text = "Waits for Star Citizen, connects automatically, and retries\nwith backoff if telemetry disconnects (up to every 30 seconds).",
            ForeColor = DimFg,
            Location = new Point(12, 54),
            Size = new Size(454, 42)
        };
        bool reverting = false;
        chk.CheckedChanged += (_, _) =>
        {
            if (reverting) return;
            bool previous = _config.StartWithWindows;
            try
            {
                WriteWindowsStartup(chk.Checked);
                _config.StartWithWindows = chk.Checked;
                try { ConfigStore.Save(_config); }
                catch
                {
                    _config.StartWithWindows = previous;
                    WriteWindowsStartup(previous);
                    throw;
                }
                AppendLog(chk.Checked ? "Windows autostart enabled." : "Windows autostart disabled.");
            }
            catch (Exception ex)
            {
                reverting = true;
                chk.Checked = previous;
                reverting = false;
                AppendLog($"Could not change Windows autostart: {ex.Message}");
            }
        };
        grp.Controls.AddRange(new Control[] { chk, note });
        return grp;
    }
}
