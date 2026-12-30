using System.Collections.Concurrent;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.Json;

namespace ScMfd.Companion.Core;

public sealed class WssServer : IAsyncDisposable
{
    private const string WsGuid = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private readonly int _port;
    private readonly X509Certificate2 _cert;
    private readonly DeviceStore _devices;
    private readonly PairingManager _pairing;
    private readonly ActionRateLimiter _rateLimiter;
    private readonly Func<IReadOnlyList<ActionInfo>> _actionsProvider;
    private readonly Func<string, uint?, CancellationToken, Task<ActionTriggerResult>> _actionHandler;
    private readonly ConcurrentDictionary<string, ClientSession> _sessions = new();
    private TcpListener? _listener;

    public event Action<int>? ClientCountChanged;
    public event Action<string>? ServerLog;

    public int ConnectedClients => _sessions.Count;

    public WssServer(
        int port,
        X509Certificate2 cert,
        DeviceStore devices,
        PairingManager pairing,
        ActionRateLimiter rateLimiter,
        Func<IReadOnlyList<ActionInfo>> actionsProvider,
        Func<string, uint?, CancellationToken, Task<ActionTriggerResult>> actionHandler)
    {
        _port = port;
        _cert = cert;
        _devices = devices;
        _pairing = pairing;
        _rateLimiter = rateLimiter;
        _actionsProvider = actionsProvider;
        _actionHandler = actionHandler;
    }

    public async Task RunAsync(CancellationToken ct)
    {
        _listener = new TcpListener(IPAddress.Any, _port);
        _listener.Start();
        ServerLog?.Invoke($"WSS server listening on wss://0.0.0.0:{_port}/ws");

        try
        {
            while (!ct.IsCancellationRequested)
            {
                var tcp = await _listener.AcceptTcpClientAsync(ct);
                _ = Task.Run(() => HandleTcpClientAsync(tcp, ct), ct);
            }
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
        finally
        {
            _listener.Stop();
        }
    }

    public void DisconnectDevice(string deviceId)
    {
        foreach (var kv in _sessions)
        {
            if (kv.Value.DeviceId == deviceId)
            {
                kv.Value.Abort();
            }
        }
    }

    public void BroadcastTelemetry(TelemetryPayload payload)
    {
        if (_sessions.IsEmpty) return;
        var bytes = JsonSerializer.SerializeToUtf8Bytes(payload);
        BroadcastRaw(bytes);
    }

    public void BroadcastLog(LogEntryPayload entry)
    {
        if (_sessions.IsEmpty) return;
        var bytes = JsonSerializer.SerializeToUtf8Bytes(entry);
        BroadcastRaw(bytes);
    }

    public void BroadcastActions(IReadOnlyList<ActionInfo> actions)
    {
        if (_sessions.IsEmpty) return;
        var msg = new { type = "actions", actions = actions.Select(a => new { name = a.Name, category = a.Category, holdable = a.Holdable }) };
        BroadcastRaw(JsonSerializer.SerializeToUtf8Bytes(msg));
    }

    private void BroadcastRaw(byte[] utf8)
    {
        foreach (var kv in _sessions)
        {
            if (kv.Value.IsAuthenticated)
                kv.Value.TryEnqueue(utf8);
        }
    }

    private async Task HandleTcpClientAsync(TcpClient tcp, CancellationToken ct)
    {
        string sessionId = Guid.NewGuid().ToString("N")[..8];
        ClientSession? session = null;
        try
        {
            using (tcp)
            {
                tcp.NoDelay = true;
                await using var ssl = new SslStream(tcp.GetStream(), false);
                await ssl.AuthenticateAsServerAsync(new SslServerAuthenticationOptions
                {
                    ServerCertificate = _cert,
                    ClientCertificateRequired = false,
                    EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13
                }, ct);

                var wsKey = await ReadHttpUpgradeAndGetKeyAsync(ssl, ct);
                if (wsKey is null) return;

                var accept = Convert.ToBase64String(SHA1.HashData(Encoding.ASCII.GetBytes(wsKey + WsGuid)));
                var resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n";
                await ssl.WriteAsync(Encoding.ASCII.GetBytes(resp), ct);
                await ssl.FlushAsync(ct);

                using var ws = WebSocket.CreateFromStream(ssl, isServer: true, subProtocol: null, keepAliveInterval: TimeSpan.FromSeconds(20));
                session = new ClientSession(ws);
                _sessions[sessionId] = session;
                ClientCountChanged?.Invoke(_sessions.Count);

                using var sendCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                var sendLoop = session.RunSendLoopAsync(sendCts.Token);

                var buf = new byte[16 * 1024];
                while (ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
                {
                    var res = await ws.ReceiveAsync(buf, ct);
                    if (res.MessageType == WebSocketMessageType.Close) break;
                    if (res.MessageType != WebSocketMessageType.Text) continue;

                    var text = Encoding.UTF8.GetString(buf, 0, res.Count);
                    await HandleMessageAsync(session, text, ct);
                }

                sendCts.Cancel();
                try { await sendLoop; } catch { }
            }
        }
        catch { /* normal disconnect */ }
        finally
        {
            if (session is not null)
            {
                _sessions.TryRemove(sessionId, out _);
                ClientCountChanged?.Invoke(_sessions.Count);
            }
        }
    }

    private async Task HandleMessageAsync(ClientSession session, string json, CancellationToken ct)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            var type = root.TryGetProperty("type", out var tProp) ? tProp.GetString() : null;

            if (type == "pair")
            {
                var secret = root.TryGetProperty("pairSecret", out var sp) ? sp.GetString() ?? "" : "";
                var devName = root.TryGetProperty("deviceName", out var dn) ? dn.GetString() ?? "Android" : "Android";
                if (!_pairing.ConsumeSecret(secret))
                {
                    session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "error", code = "PAIR_INVALID", message = "Invalid or expired pairing code." }));
                    return;
                }
                var (dev, token) = _devices.RegisterDevice(devName);
                session.Authenticate(dev.DeviceId);
                ServerLog?.Invoke($"Paired new device: {dev.Name} ({dev.DeviceId})");
                session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "paired", deviceId = dev.DeviceId, token }));
                SendActionsSnapshot(session);
                return;
            }

            if (type == "auth")
            {
                var devId = root.TryGetProperty("deviceId", out var di) ? di.GetString() ?? "" : "";
                var token = root.TryGetProperty("token", out var tk) ? tk.GetString() ?? "" : "";
                if (!_devices.Validate(devId, token))
                {
                    session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "error", code = "AUTH_FAILED", message = "Device token rejected or revoked." }));
                    return;
                }
                session.Authenticate(devId);
                ServerLog?.Invoke($"Authenticated device: {devId}");
                session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "auth_ok", deviceId = devId }));
                SendActionsSnapshot(session);
                return;
            }

            if (!session.IsAuthenticated)
            {
                session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "error", code = "UNAUTHENTICATED", message = "Authenticate first." }));
                return;
            }

            if (type == "trigger_action")
            {
                var reqId = root.TryGetProperty("requestId", out var ri) ? ri.GetString() ?? "" : "";
                var actionName = root.TryGetProperty("actionName", out var an) ? an.GetString() ?? "" : "";
                uint? holdMs = root.TryGetProperty("holdMs", out var hm) && hm.ValueKind == JsonValueKind.Number ? hm.GetUInt32() : null;

                var liveActions = _actionsProvider();
                var allowed = liveActions.FirstOrDefault(a => a.Name == actionName);
                if (allowed is null)
                {
                    session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "action_result", requestId = reqId, actionName, status = "UNKNOWN_ACTION", message = "Action not in allow-list." }));
                    return;
                }
                if (holdMs is > 0 && !allowed.Holdable)
                {
                    session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "action_result", requestId = reqId, actionName, status = "HOLD_NOT_ALLOWED", message = "Action is not holdable." }));
                    return;
                }
                if (!_rateLimiter.TryAcquire(session.DeviceId!, actionName))
                {
                    session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "action_result", requestId = reqId, actionName, status = "RATE_LIMITED", message = "Too fast — wait a moment." }));
                    return;
                }

                var result = await _actionHandler(actionName, holdMs, ct);
                session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "action_result", requestId = reqId, actionName, status = result.Status, message = result.Message }));
            }
        }
        catch (Exception ex)
        {
            session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(new { type = "error", code = "BAD_REQUEST", message = ex.Message }));
        }
    }

    private void SendActionsSnapshot(ClientSession session)
    {
        var actions = _actionsProvider();
        var msg = new { type = "actions", actions = actions.Select(a => new { name = a.Name, category = a.Category, holdable = a.Holdable }) };
        session.TryEnqueue(JsonSerializer.SerializeToUtf8Bytes(msg));
    }

    private static async Task<string?> ReadHttpUpgradeAndGetKeyAsync(Stream stream, CancellationToken ct)
    {
        var headerBytes = new List<byte>(1024);
        var b = new byte[1];
        while (headerBytes.Count < 8192)
        {
            var n = await stream.ReadAsync(b, ct);
            if (n == 0) return null;
            headerBytes.Add(b[0]);
            var c = headerBytes.Count;
            if (c >= 4 && headerBytes[c - 4] == 13 && headerBytes[c - 3] == 10 && headerBytes[c - 2] == 13 && headerBytes[c - 1] == 10)
                break;
        }
        var req = Encoding.ASCII.GetString(headerBytes.ToArray());
        foreach (var line in req.Split("\r\n"))
        {
            if (line.StartsWith("Sec-WebSocket-Key:", StringComparison.OrdinalIgnoreCase))
                return line["Sec-WebSocket-Key:".Length..].Trim();
        }
        return null;
    }

    public ValueTask DisposeAsync()
    {
        _listener?.Stop();
        foreach (var s in _sessions.Values) s.Abort();
        return ValueTask.CompletedTask;
    }

    private sealed class ClientSession
    {
        private readonly WebSocket _ws;
        private readonly ConcurrentQueue<byte[]> _queue = new();
        private readonly SemaphoreSlim _signal = new(0);

        public string? DeviceId { get; private set; }
        public bool IsAuthenticated => DeviceId is not null;

        public ClientSession(WebSocket ws) => _ws = ws;

        public void Authenticate(string deviceId) => DeviceId = deviceId;

        public void TryEnqueue(byte[] payload)
        {
            if (_queue.Count > 30) _queue.TryDequeue(out _); // drop oldest frame if slow client
            _queue.Enqueue(payload);
            _signal.Release();
        }

        public void Abort()
        {
            try { _ws.Abort(); } catch { }
        }

        public async Task RunSendLoopAsync(CancellationToken ct)
        {
            while (!ct.IsCancellationRequested && _ws.State == WebSocketState.Open)
            {
                await _signal.WaitAsync(ct);
                while (_queue.TryDequeue(out var msg) && _ws.State == WebSocketState.Open)
                {
                    await _ws.SendAsync(msg, WebSocketMessageType.Text, true, ct);
                }
            }
        }
    }
}
