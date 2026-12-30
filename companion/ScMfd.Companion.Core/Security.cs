using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.Json;

namespace ScMfd.Companion.Core;

public sealed class PairedDevice
{
    public string DeviceId { get; init; } = "";
    public string Name { get; init; } = "";
    public string TokenHashHex { get; init; } = "";
    public DateTimeOffset PairedAtUtc { get; init; } = DateTimeOffset.UtcNow;
    public DateTimeOffset LastSeenUtc { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class DeviceStore
{
    private readonly string _filePath;
    private readonly object _lock = new();
    private List<PairedDevice> _devices = new();

    public event Action? DevicesChanged;

    public DeviceStore(string filePath)
    {
        _filePath = filePath;
        Load();
    }

    public IReadOnlyList<PairedDevice> GetAll()
    {
        lock (_lock) return _devices.ToList();
    }

    public (PairedDevice Device, string PlainToken) RegisterDevice(string deviceName)
    {
        var id = Guid.NewGuid().ToString("N")[..12];
        var rawToken = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32));
        var dev = new PairedDevice
        {
            DeviceId = id,
            Name = string.IsNullOrWhiteSpace(deviceName) ? "Android Device" : deviceName.Trim(),
            TokenHashHex = HashToken(rawToken),
            PairedAtUtc = DateTimeOffset.UtcNow,
            LastSeenUtc = DateTimeOffset.UtcNow
        };
        lock (_lock)
        {
            _devices.Add(dev);
            SaveLocked();
        }
        DevicesChanged?.Invoke();
        return (dev, rawToken);
    }

    public bool Validate(string deviceId, string plainToken)
    {
        var hash = HashToken(plainToken);
        lock (_lock)
        {
            var dev = _devices.FirstOrDefault(d => d.DeviceId == deviceId);
            if (dev is null) return false;
            var ok = CryptographicOperations.FixedTimeEquals(
                Encoding.ASCII.GetBytes(dev.TokenHashHex),
                Encoding.ASCII.GetBytes(hash));
            if (ok)
            {
                dev.LastSeenUtc = DateTimeOffset.UtcNow;
                SaveLocked();
            }
            return ok;
        }
    }

    public bool Revoke(string deviceId)
    {
        bool removed;
        lock (_lock)
        {
            removed = _devices.RemoveAll(d => d.DeviceId == deviceId) > 0;
            if (removed) SaveLocked();
        }
        if (removed) DevicesChanged?.Invoke();
        return removed;
    }

    public static string HashToken(string token)
    {
        var bytes = SHA256.HashData(Encoding.UTF8.GetBytes(token));
        return Convert.ToHexString(bytes);
    }

    private void Load()
    {
        try
        {
            if (!File.Exists(_filePath)) return;
            var json = File.ReadAllText(_filePath);
            _devices = JsonSerializer.Deserialize<List<PairedDevice>>(json) ?? new();
        }
        catch { _devices = new(); }
    }

    private void SaveLocked()
    {
        var dir = Path.GetDirectoryName(_filePath);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        File.WriteAllText(_filePath, JsonSerializer.Serialize(_devices, new JsonSerializerOptions { WriteIndented = true }));
    }
}

public sealed class PairingManager
{
    private readonly object _lock = new();
    private string _secret = "";
    private DateTimeOffset _expiresAt = DateTimeOffset.MinValue;

    public string CurrentSecret
    {
        get { lock (_lock) return _secret; }
    }

    public string RegenerateSecret(TimeSpan? ttl = null)
    {
        lock (_lock)
        {
            _secret = Convert.ToHexString(RandomNumberGenerator.GetBytes(24));
            _expiresAt = DateTimeOffset.UtcNow + (ttl ?? TimeSpan.FromMinutes(10));
            return _secret;
        }
    }

    public bool ConsumeSecret(string candidate)
    {
        lock (_lock)
        {
            if (string.IsNullOrEmpty(_secret) || DateTimeOffset.UtcNow > _expiresAt) return false;
            var a = Encoding.ASCII.GetBytes(_secret);
            var b = Encoding.ASCII.GetBytes(candidate ?? "");
            if (a.Length != b.Length || !CryptographicOperations.FixedTimeEquals(a, b)) return false;
            // Rotate immediately after successful pairing (one-time secret)
            _secret = Convert.ToHexString(RandomNumberGenerator.GetBytes(24));
            _expiresAt = DateTimeOffset.UtcNow + TimeSpan.FromMinutes(10);
            return true;
        }
    }
}

public sealed class ActionRateLimiter
{
    private readonly TimeSpan _perActionCooldown;
    private readonly int _maxPerSecond;
    private readonly object _lock = new();
    private readonly Dictionary<string, DateTimeOffset> _lastAction = new();
    private readonly Queue<DateTimeOffset> _recent = new();

    public ActionRateLimiter(TimeSpan? perActionCooldown = null, int maxPerSecond = 8)
    {
        _perActionCooldown = perActionCooldown ?? TimeSpan.FromMilliseconds(250);
        _maxPerSecond = maxPerSecond;
    }

    public bool TryAcquire(string deviceId, string actionName, DateTimeOffset? nowOverride = null)
    {
        var now = nowOverride ?? DateTimeOffset.UtcNow;
        var key = $"{deviceId}:{actionName}";
        lock (_lock)
        {
            if (_lastAction.TryGetValue(key, out var last) && (now - last) < _perActionCooldown)
                return false;

            while (_recent.Count > 0 && (now - _recent.Peek()) > TimeSpan.FromSeconds(1))
                _recent.Dequeue();

            if (_recent.Count >= _maxPerSecond)
                return false;

            _lastAction[key] = now;
            _recent.Enqueue(now);
            return true;
        }
    }
}

public static class CertificateManager
{
    public static (X509Certificate2 Cert, string Sha256Fingerprint) LoadOrCreate(string pfxPath)
    {
        if (File.Exists(pfxPath))
        {
            try
            {
                var existing = new X509Certificate2(pfxPath, "", X509KeyStorageFlags.Exportable);
                if (existing.NotAfter > DateTime.UtcNow.AddDays(30))
                    return (existing, GetFingerprint(existing));
            }
            catch { /* regenerate */ }
        }

        using var rsa = RSA.Create(2048);
        var req = new CertificateRequest("CN=SC MFD Companion", rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        var san = new SubjectAlternativeNameBuilder();
        san.AddDnsName("localhost");
        san.AddIpAddress(IPAddress.Loopback);
        foreach (var ip in GetLanIps()) san.AddIpAddress(ip);
        req.CertificateExtensions.Add(san.Build());
        req.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, false));
        req.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, false));

        var created = req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(5));
        var pfxBytes = created.Export(X509ContentType.Pfx, "");
        var dir = Path.GetDirectoryName(pfxPath);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        File.WriteAllBytes(pfxPath, pfxBytes);

        var loaded = new X509Certificate2(pfxBytes, "", X509KeyStorageFlags.Exportable);
        return (loaded, GetFingerprint(loaded));
    }

    public static string GetFingerprint(X509Certificate2 cert) =>
        Convert.ToHexString(SHA256.HashData(cert.RawData));

    public static List<IPAddress> GetLanIps()
    {
        var result = new List<IPAddress>();
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel) continue;
                foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ua.Address))
                        result.Add(ua.Address);
                }
            }
        }
        catch { }
        return result;
    }

    public static string GetPrimaryLanIp()
    {
        try
        {
            var candidates = new List<(int Score, IPAddress Ip)>();
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel) continue;

                var props = ni.GetIPProperties();
                bool hasGateway = props.GatewayAddresses.Any(g =>
                    g.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.Any.Equals(g.Address));
                var desc = $"{ni.Name} {ni.Description}";
                bool isVirtual = desc.Contains("vEthernet", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("WSL", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("Hyper-V", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("Virtual", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("VMware", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("Docker", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("ZeroTier", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("Tailscale", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("WireGuard", StringComparison.OrdinalIgnoreCase)
                    || desc.Contains("TAP-", StringComparison.OrdinalIgnoreCase);

                foreach (var ua in props.UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork || IPAddress.IsLoopback(ua.Address)) continue;
                    var b = ua.Address.GetAddressBytes();
                    if (b[0] == 169 && b[1] == 254) continue; // skip APIPA link-local
                    int score = 0;
                    if (hasGateway) score += 100;
                    if (!isVirtual) score += 50;
                    if (b[0] == 192 && b[1] == 168) score += 20;
                    else if (b[0] == 10) score += 15;
                    else if (b[0] == 172 && b[1] >= 16 && b[1] <= 31) score += 10;
                    candidates.Add((score, ua.Address));
                }
            }
            if (candidates.Count > 0)
                return candidates.OrderByDescending(c => c.Score).First().Ip.ToString();
        }
        catch { }
        return GetLanIps().FirstOrDefault()?.ToString() ?? "127.0.0.1";
    }
}
