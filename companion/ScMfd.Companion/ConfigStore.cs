using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace ScMfd.Companion;

public sealed class CompanionConfig
{
    public int Port { get; set; } = 29430;
    public bool SimulatorMode { get; set; } = false;
    public bool StartWithWindows { get; set; } = false;
    public bool GameLogEnabled { get; set; } = false;
    public string GameLogPath { get; set; } = @"C:\Program Files\Roberts Space Industries\StarCitizen\LIVE\Game.log";
    public string EncryptedPassphraseBase64 { get; set; } = "";
    public ScMfd.Companion.Core.HealthSoundSettings HealthSounds { get; set; } = new();
    public ScMfd.Companion.Core.PcAlertSettings PcAlerts { get; set; } = new();
}

public static class ConfigStore
{
    public static string DataDir => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "ScMfdCompanion");

    public static string ConfigPath => Path.Combine(DataDir, "config.json");
    public static string DevicesPath => Path.Combine(DataDir, "devices.json");
    public static string CertPath => Path.Combine(DataDir, "server.pfx");

    public static CompanionConfig Load()
    {
        try
        {
            if (!File.Exists(ConfigPath)) return new CompanionConfig();
            var cfg = JsonSerializer.Deserialize<CompanionConfig>(File.ReadAllText(ConfigPath)) ?? new CompanionConfig();
            cfg.HealthSounds = (cfg.HealthSounds ?? new ScMfd.Companion.Core.HealthSoundSettings()).Sanitized();
            cfg.PcAlerts = (cfg.PcAlerts ?? new ScMfd.Companion.Core.PcAlertSettings()).Sanitized();
            return cfg;
        }
        catch { return new CompanionConfig(); }
    }

    public static void Save(CompanionConfig cfg)
    {
        Directory.CreateDirectory(DataDir);
        File.WriteAllText(ConfigPath, JsonSerializer.Serialize(cfg, new JsonSerializerOptions { WriteIndented = true }));
    }

    public static string UnprotectPassphrase(string encryptedBase64)
    {
        if (string.IsNullOrWhiteSpace(encryptedBase64)) return "";
        try
        {
            var raw = Convert.FromBase64String(encryptedBase64);
            var clear = ProtectedData.Unprotect(raw, null, DataProtectionScope.CurrentUser);
            return Encoding.UTF8.GetString(clear);
        }
        catch { return ""; }
    }

    public static string ProtectPassphrase(string plain)
    {
        if (string.IsNullOrWhiteSpace(plain)) return "";
        var bytes = Encoding.UTF8.GetBytes(plain.Trim());
        var enc = ProtectedData.Protect(bytes, null, DataProtectionScope.CurrentUser);
        return Convert.ToBase64String(enc);
    }
}
