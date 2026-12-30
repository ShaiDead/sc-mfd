namespace ScMfd.Companion;

internal static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        ApplicationConfiguration.Initialize();
        bool autostart = args.Contains("--autostart", StringComparer.OrdinalIgnoreCase);
        using var mutex = new Mutex(true, @"Local\ScMfdCompanion", out bool first);
        if (!first)
        {
            if (!autostart)
                MessageBox.Show("SC MFD Companion is already running. Open it from the system tray.", "SC MFD Companion", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }
        try
        {
            var form = new MainForm { StartInTray = autostart };
            Application.Run(form);
        }
        finally
        {
            mutex.ReleaseMutex();
        }
    }
}
