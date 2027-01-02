using Grpc.Core;
using Grpc.Net.Client;
using Sc.Game.Telemetry.V1;

namespace ScMfd.Companion.Core;

public sealed record ActionTriggerResult(string Status, string Message);

public interface ITelemetrySource
{
    event Action<TelemetryPayload>? TelemetryReceived;
    event Action<IReadOnlyList<ActionInfo>>? ActionsUpdated;
    event Action<string>? StatusChanged;
    event Action<LogEntryPayload>? LogReceived;

    IReadOnlyList<ActionInfo> CurrentActions { get; }
    bool IsConnected { get; }
    Task RunAsync(CancellationToken ct);
    Task<ActionTriggerResult> TriggerActionAsync(string actionName, uint? holdMs, CancellationToken ct);
}

public sealed class GameGrpcTelemetrySource : ITelemetrySource
{
    private readonly Func<string> _passphraseProvider;
    private readonly string _endpoint;
    private readonly Func<bool>? _waitForGame;
    private readonly TelemetryMapper _mapper = new();
    private volatile string _lastDoorsLocked = "UNSPECIFIED";
    private volatile IReadOnlyList<ActionInfo> _actions = ActionCatalog.DefaultActions;
    private GrpcChannel? _channel;
    private GameTelemetryService.GameTelemetryServiceClient? _client;

    public event Action<TelemetryPayload>? TelemetryReceived;
    public event Action<IReadOnlyList<ActionInfo>>? ActionsUpdated;
    public event Action<string>? StatusChanged;
    public event Action<LogEntryPayload>? LogReceived;

    public IReadOnlyList<ActionInfo> CurrentActions => _actions;
    public bool IsConnected { get; private set; }

    public GameGrpcTelemetrySource(Func<string> passphraseProvider, string endpoint = "http://127.0.0.1:2942", Func<bool>? isGameRunning = null)
    {
        _passphraseProvider = passphraseProvider;
        _endpoint = endpoint;
        _waitForGame = isGameRunning;
    }

    private Metadata BuildHeaders()
    {
        var pass = _passphraseProvider().Trim();
        return new Metadata { { "authorization", $"Bearer {pass}" } };
    }

    public async Task RunAsync(CancellationToken ct)
    {
        var handler = new SocketsHttpHandler
        {
            EnableMultipleHttp2Connections = true,
            KeepAlivePingDelay = TimeSpan.FromSeconds(15),
            KeepAlivePingTimeout = TimeSpan.FromSeconds(5)
        };
        _channel = GrpcChannel.ForAddress(_endpoint, new GrpcChannelOptions { HttpHandler = handler });
        _client = new GameTelemetryService.GameTelemetryServiceClient(_channel);

        var backoff = new ReconnectBackoff();
        bool waitingLogged = false;
        while (!ct.IsCancellationRequested)
        {
            if (_waitForGame is not null && !_waitForGame())
            {
                IsConnected = false;
                if (!waitingLogged)
                {
                    StatusChanged?.Invoke("Waiting for Star Citizen to start...");
                    waitingLogged = true;
                }
                backoff.Reset();
                await Task.Delay(2000, ct);
                continue;
            }
            waitingLogged = false;

            var pass = _passphraseProvider().Trim();
            if (string.IsNullOrEmpty(pass))
            {
                IsConnected = false;
                StatusChanged?.Invoke("Waiting for Star Citizen telemetry passphrase...");
                await Task.Delay(2000, ct);
                continue;
            }

            string reason;
            try
            {
                StatusChanged?.Invoke($"Connecting to Star Citizen gRPC ({_endpoint})...");
                var headers = BuildHeaders();
                var listResp = await _client.ListTriggerableActionsAsync(
                    new ListTriggerableActionsRequest(), headers,
                    deadline: DateTime.UtcNow.AddSeconds(5), cancellationToken: ct);
                var liveActions = listResp.Actions
                    .Select(a => new ActionInfo(a.ActionName, a.Category, a.Holdable))
                    .ToList();
                if (liveActions.Count > 0)
                {
                    _actions = liveActions;
                    ActionsUpdated?.Invoke(liveActions);
                }

                using var call = _client.TelemetryStream(new TelemetryStreamRequest(), headers, cancellationToken: ct);
                IsConnected = true;
                StatusChanged?.Invoke($"Connected to Star Citizen ({_actions.Count} actions)");
                EmitLog("info", $"Connected to Star Citizen Telemetry API ({_actions.Count} live actions).");

                using var streamCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                try
                {
                    while (true)
                    {
                        streamCts.CancelAfter(TimeSpan.FromSeconds(10));
                        bool hasFrame;
                        try
                        {
                            hasFrame = await call.ResponseStream.MoveNext(streamCts.Token);
                        }
                        finally
                        {
                            streamCts.CancelAfter(Timeout.InfiniteTimeSpan);
                        }
                        if (!hasFrame) break;
                        var frame = call.ResponseStream.Current;
                        backoff.Reset();
                        var payload = _mapper.Map(frame, simulatorMode: false);
                        if (payload.Vehicle is not null) _lastDoorsLocked = payload.Vehicle.DoorsLocked;
                        TelemetryReceived?.Invoke(payload);
                        if (payload.Events is { Count: > 0 })
                        {
                            foreach (var ev in payload.Events)
                                EmitLog("info", $"Game event: {ev}");
                        }
                    }
                }
                catch (OperationCanceledException) when (!ct.IsCancellationRequested && streamCts.IsCancellationRequested)
                {
                    throw new TimeoutException("No telemetry received for 10 seconds.");
                }
                catch (RpcException) when (!ct.IsCancellationRequested && streamCts.IsCancellationRequested)
                {
                    throw new TimeoutException("No telemetry received for 10 seconds.");
                }
                reason = "Star Citizen telemetry stream ended.";
            }
            catch (RpcException ex) when (ex.StatusCode == StatusCode.Unauthenticated)
            {
                reason = "Passphrase rejected (UNAUTHENTICATED). Update passphrase in Settings.";
                EmitLog("warn", "Star Citizen rejected the telemetry passphrase (UNAUTHENTICATED).");
            }
            catch (RpcException ex) when (ex.StatusCode == StatusCode.ResourceExhausted)
            {
                reason = "Rate limited by game (RESOURCE_EXHAUSTED).";
            }
            catch (RpcException ex) when (ex.StatusCode == StatusCode.Unavailable)
            {
                reason = "Star Citizen telemetry unavailable (127.0.0.1:2942).";
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                reason = $"gRPC error: {ex.Message}";
            }

            IsConnected = false;
            var delay = backoff.NextDelay();
            StatusChanged?.Invoke($"{reason} Retrying in {delay.TotalSeconds:0} s...");
            await Task.Delay(delay, ct);
        }
        IsConnected = false;
    }

    public async Task<ActionTriggerResult> TriggerActionAsync(string actionName, uint? holdMs, CancellationToken ct)
    {
        if (_client is null || !IsConnected)
            return new ActionTriggerResult("UNAVAILABLE", "Not connected to Star Citizen.");

        try
        {
            var result = await SendSingleActionAsync(actionName, holdMs, ct);
            if (DoorLockFallback.ShouldTryFallback(result.Status))
            {
                var fallback = DoorLockFallback.Resolve(actionName, _lastDoorsLocked);
                if (fallback is not null && _actions.Any(a => a.Name == fallback))
                {
                    var fbResult = await SendSingleActionAsync(fallback, null, ct);
                    if (fbResult.Status == "OK")
                    {
                        EmitLog("info", $"Action {actionName} returned {result.Status}; fallback {fallback} succeeded.");
                        return new ActionTriggerResult("OK", $"Used {fallback} fallback");
                    }
                    EmitLog("warn", $"Action {actionName} ({result.Status}) and fallback {fallback} ({fbResult.Status}) were rejected by the game.");
                    return fbResult;
                }
            }
            if (result.Status != "OK")
                EmitLog("warn", $"Action {actionName} returned {result.Status}{(string.IsNullOrWhiteSpace(result.Message) ? "" : ": " + result.Message)}");
            return result;
        }
        catch (RpcException ex)
        {
            return new ActionTriggerResult(ex.StatusCode.ToString().ToUpperInvariant(), ex.Status.Detail);
        }
    }

    private async Task<ActionTriggerResult> SendSingleActionAsync(string actionName, uint? holdMs, CancellationToken ct)
    {
        var req = new TriggerGameActionRequest { ActionName = actionName };
        if (holdMs is > 0) req.HoldMs = Math.Min(holdMs.Value, 10000u);
        var resp = await _client!.TriggerGameActionAsync(req, BuildHeaders(), cancellationToken: ct);
        var status = TelemetryMapper.FormatEnum(resp.Status.ToString(), "TriggerGameActionStatus");
        return new ActionTriggerResult(status, resp.Message ?? "");
    }


    private void EmitLog(string level, string msg) =>
        LogReceived?.Invoke(new LogEntryPayload
        {
            TimestampMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            Source = "telemetry",
            Level = level,
            Message = msg
        });
}

public sealed class SimulatorTelemetrySource : ITelemetrySource
{
    private ulong _seq;
    private bool _inSeat = true;
    private float _health = 86f;
    private float _oxygen = 98f;
    private float _hunger = 74f;
    private float _thirst = 68f;
    private float _speed = 215f;
    private float _altitude = 4280f;
    private float _heading = 142f;
    private float _h2 = 84f;
    private float _qtFuel = 71f;
    private float _hull = 94f;
    private readonly float[] _shields = { 92f, 88f, 76f, 84f };
    private bool _gearDown;
    private bool _vtol;
    private bool _lights = true;
    private bool _doorsOpen;
    private bool _doorsLocked = true;
    private bool _power = true;
    private bool _engines = true;
    private bool _shieldsOn = true;
    private bool _weaponsOn = true;
    private bool _coupled = true;
    private bool _gSafe = true;
    private bool _speedLim = true;
    private bool _cruise;
    private string _masterMode = "SCM";
    private string _qtState = "IDLE";
    private float _qtSpool;
    private float _qtCal;
    private readonly Queue<string> _pendingEvents = new();
    private readonly object _lock = new();

    public event Action<TelemetryPayload>? TelemetryReceived;
    public event Action<IReadOnlyList<ActionInfo>>? ActionsUpdated;
    public event Action<string>? StatusChanged;
    public event Action<LogEntryPayload>? LogReceived;

    public IReadOnlyList<ActionInfo> CurrentActions => ActionCatalog.DefaultActions;
    public bool IsConnected { get; private set; }

    public void ToggleSeat()
    {
        lock (_lock)
        {
            _inSeat = !_inSeat;
            _pendingEvents.Enqueue(_inSeat ? "ACTOR_ENTER_SEAT" : "ACTOR_LEAVE_SEAT");
        }
    }

    public void SetSimulatedHealth(float hp)
    {
        lock (_lock) _health = Math.Clamp(hp, 5f, 100f);
    }

    public async Task RunAsync(CancellationToken ct)
    {
        IsConnected = true;
        StatusChanged?.Invoke("Simulator Mode active (20 Hz)");
        ActionsUpdated?.Invoke(ActionCatalog.DefaultActions);
        EmitLog("info", "Simulator Mode started — streaming synthetic Star Citizen 5.0 telemetry.");

        double t = 0;
        while (!ct.IsCancellationRequested)
        {
            t += 0.1;
            TelemetryPayload payload;
            lock (_lock)
            {
                _seq++;
                _heading = (_heading + 0.35f) % 360f;
                if (_inSeat && _engines && _power)
                {
                    _speed = _masterMode == "NAVIGATION"
                        ? 940f + MathF.Sin((float)t * 0.5f) * 35f
                        : 185f + MathF.Sin((float)t * 0.8f) * 28f;
                    _altitude = MathF.Max(120f, _altitude + MathF.Sin((float)t * 0.4f) * 4.5f);
                }
                else
                {
                    _speed = MathF.Max(0f, _speed - 12f);
                }

                for (int i = 0; i < 4; i++)
                {
                    if (_shieldsOn && _power && _masterMode == "SCM")
                        _shields[i] = Math.Clamp(_shields[i] + 0.15f, 0f, 100f);
                    else
                        _shields[i] = Math.Clamp(_shields[i] - 0.8f, 0f, 100f);
                }

                if (_qtState == "ALIGNING")
                {
                    _qtSpool = Math.Min(100f, _qtSpool + 4f);
                    _qtCal = Math.Min(100f, _qtCal + 3f);
                    if (_qtSpool >= 100f && _qtCal >= 100f) _qtState = "TRAVELING";
                }
                else if (_qtState == "TRAVELING")
                {
                    _qtFuel = Math.Max(5f, _qtFuel - 0.05f);
                }

                List<string>? evs = null;
                if (_pendingEvents.Count > 0)
                {
                    evs = new List<string>();
                    while (_pendingEvents.Count > 0) evs.Add(_pendingEvents.Dequeue());
                }

                payload = new TelemetryPayload
                {
                    Sequence = _seq,
                    GameTimeMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
                    GameState = "IN_GAME",
                    MenuOpen = false,
                    SimulatorMode = true,
                    Fps = 96.4f + MathF.Sin((float)t) * 3.2f,
                    PingMs = 24f,
                    ShardName = "eu_west_sim_01",
                    Actor = new ActorPayload
                    {
                        PlayerName = "ShaiDead",
                        Locomotion = _inSeat ? "SEATED" : "ON_FOOT",
                        CrewRole = _inSeat ? "PILOT" : "UNSPECIFIED",
                        SeatName = _inSeat ? "Pilot Seat" : "",
                        OperatorMode = _inSeat ? (_masterMode == "NAVIGATION" ? "QUANTUM_NAVIGATION" : "FLIGHT") : null,
                        UecBalance = 4_825_400,
                        CrimeStat = 0,
                        Location = "Stanton / Crusader / Orison",
                        Jurisdiction = "Crusader",
                        ArmisticeZone = !_inSeat,
                        HealthPct = MathF.Round(_health, 1),
                        OxygenPct = MathF.Round(_oxygen, 1),
                        HungerPct = MathF.Round(_hunger, 1),
                        ThirstPct = MathF.Round(_thirst, 1),
                        BodyTempC = 37.1f,
                        HeartRate = _health < 30 ? 128f : (_health < 55 ? 98f : 74f),
                        Gravity = _inSeat ? 1.0f : 0.92f,
                        Pressure = 1.0f,
                        Intoxication = 0,
                        ExternalTempC = _inSeat ? -185.0f : 18.4f,
                        Radiation = 0.02f,
                        Breathable = true,
                        Contract = new ContractPayload
                        {
                            Title = "Vanduul-Tech Smugglers",
                            Giver = "InterSec Defense Solutions",
                            Objective = "Neutralize smuggler escort and secure cargo manifest",
                            Completed = 2,
                            Total = 3
                        }
                    },
                    Vehicle = _inSeat ? new VehiclePayload
                    {
                        Name = "Anvil F8C Lightning PYAM Exec",
                        Manufacturer = "Anvil Aerospace",
                        Type = "SPACESHIP",
                        HullPct = _hull,
                        ShieldPct = MathF.Round(_shields.Average(), 1),
                        ShieldFaces = _shields.Select(s => MathF.Round(s, 1)).ToList(),
                        Speed = MathF.Round(_speed, 1),
                        Altitude = MathF.Round(_altitude, 0),
                        RadarAltitude = MathF.Round(_altitude * 0.85f, 0),
                        VerticalSpeed = MathF.Round(MathF.Sin((float)t * 0.4f) * 14f, 1),
                        Heading = MathF.Round(_heading, 0),
                        HydrogenPct = MathF.Round(_h2, 1),
                        QuantumFuelPct = MathF.Round(_qtFuel, 1),
                        BoostPct = 88f,
                        BoostEngaged = false,
                        GForce = MathF.Round(1.0f + MathF.Abs(MathF.Sin((float)t * 0.7f)) * 1.4f, 2),
                        MasterMode = _masterMode,
                        MasterModeSpooled = true,
                        QtState = _qtState,
                        QtSpoolPct = _qtSpool,
                        QtCalibrationPct = _qtCal,
                        QtDestination = _qtState is "ALIGNING" or "TRAVELING" ? "Port Tressler" : null,
                        QtEtaSeconds = _qtState == "TRAVELING" ? 42f : null,
                        QtRemainingDistM = _qtState == "TRAVELING" ? 18_400_000_000 : null,
                        Gear = _gearDown ? "DEPLOYED" : "RETRACTED",
                        Vtol = _vtol ? "DEPLOYED" : "RETRACTED",
                        IsLanded = false,
                        LightsOn = _lights,
                        DoorsOpen = _doorsOpen ? "OPENED" : "CLOSED",
                        DoorsLocked = _doorsLocked ? "LOCKED" : "UNLOCKED",
                        PowerOn = _power,
                        EnginesOn = _engines,
                        ShieldsOn = _shieldsOn,
                        WeaponsOn = _weaponsOn,
                        Coupled = _coupled,
                        GSafe = _gSafe,
                        SpeedLimiter = _speedLim,
                        Cruise = _cruise,
                        Warnings = _shields.Any(s => s < 35f) ? new List<string> { "SHLD" } : new List<string>()
                    } : null,
                    Events = evs
                };
            }

            TelemetryReceived?.Invoke(payload);
            await Task.Delay(100, ct); // 10 Hz in simulator
        }
        IsConnected = false;
    }

    public Task<ActionTriggerResult> TriggerActionAsync(string actionName, uint? holdMs, CancellationToken ct)
    {
        lock (_lock)
        {
            switch (actionName)
            {
                case "v_toggle_landing_system": _gearDown = !_gearDown; break;
                case "v_deploy_landing_system": _gearDown = true; break;
                case "v_retract_landing_system": _gearDown = false; break;
                case "v_vtol_toggle": _vtol = !_vtol; break;
                case "v_lights": _lights = !_lights; break;
                case "v_lights_on": _lights = true; break;
                case "v_lights_off": _lights = false; break;
                case "v_toggle_all_doors": _doorsOpen = !_doorsOpen; break;
                case "v_open_all_doors": _doorsOpen = true; break;
                case "v_close_all_doors": _doorsOpen = false; break;
                case "v_toggle_all_doorlocks": _doorsLocked = !_doorsLocked; break;
                case "v_lock_all_doors": _doorsLocked = true; break;
                case "v_unlock_all_doors": _doorsLocked = false; break;
                case "v_power_toggle": _power = !_power; break;
                case "v_power_set_on": _power = true; break;
                case "v_power_set_off": _power = false; break;
                case "v_power_toggle_thrusters": _engines = !_engines; break;
                case "v_power_toggle_shields": _shieldsOn = !_shieldsOn; break;
                case "v_power_toggle_weapons": _weaponsOn = !_weaponsOn; break;
                case "v_flightready": _power = _engines = _shieldsOn = _weaponsOn = true; break;
                case "v_master_mode_cycle": _masterMode = _masterMode == "SCM" ? "NAVIGATION" : "SCM"; break;
                case "v_master_mode_set_nav": _masterMode = "NAVIGATION"; break;
                case "v_master_mode_set_scm": _masterMode = "SCM"; break;
                case "v_toggle_qdrive_engagement":
                    if (_qtState == "IDLE") { _qtState = "ALIGNING"; _qtSpool = 20; _qtCal = 15; }
                    else { _qtState = "IDLE"; _qtSpool = 0; _qtCal = 0; }
                    break;
                case "v_ifcs_vector_decoupling_toggle": _coupled = !_coupled; break;
                case "v_ifcs_toggle_gforce_safety": _gSafe = !_gSafe; break;
                case "v_ifcs_speed_limiter_toggle": _speedLim = !_speedLim; break;
            }
        }
        var holdNote = holdMs is > 0 ? $" (hold {holdMs}ms)" : "";
        EmitLog("info", $"[SIM] Executed action: {actionName}{holdNote}");
        return Task.FromResult(new ActionTriggerResult("OK", $"Simulated {actionName}"));
    }

    private void EmitLog(string level, string msg) =>
        LogReceived?.Invoke(new LogEntryPayload
        {
            TimestampMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            Source = "action",
            Level = level,
            Message = msg
        });
}

/// <summary>
/// Chooses an alternative door-lock action when the game rejects one.
/// Never guesses a direction: if the lock state is unknown, a rejected toggle is reported as-is.
/// </summary>
public static class DoorLockFallback
{
    /// <summary>
    /// Only a rejected action (FAILED) or an action the game does not list (UNKNOWN_ACTION) may use a fallback.
    /// MAP_INACTIVE means the action is not available right now (on foot, menu, cutscene), so no fallback is sent.
    /// </summary>
    public static bool ShouldTryFallback(string status) => status is "FAILED" or "UNKNOWN_ACTION";

    public static string? Resolve(string actionName, string lastDoorsLocked)
    {
        if (actionName == "v_toggle_all_doorlocks")
        {
            if (lastDoorsLocked == "LOCKED") return "v_unlock_all_doors";
            if (lastDoorsLocked == "UNLOCKED") return "v_lock_all_doors";
            return null;
        }
        if (actionName is "v_lock_all_doors" or "v_unlock_all_doors")
            return "v_toggle_all_doorlocks";
        return null;
    }
}
