namespace ScMfd.Companion.Core;

public enum PcAlertKind
{
    None,
    HpWarning,
    HpCritical,
    CrimeStatChanged,
    ArmisticeEntered,
    ArmisticeLeft,
    QuantumArrival,
    LandingGearUp
}

public sealed class PcAlertSettings
{
    public bool CrimeStatEnabled { get; set; } = true;
    public bool ArmisticeEnabled { get; set; } = true;
    public bool QuantumArrivalEnabled { get; set; } = true;
    public bool LandingEnabled { get; set; } = true;
    public int LandingAltitudeM { get; set; } = 150;
    public int LandingCooldownSeconds { get; set; } = 12;
    public int EventCooldownSeconds { get; set; } = 4;
    public PcAlertSoundMode SoundMode { get; set; } = PcAlertSoundMode.Voice;

    public bool IsValid =>
        LandingAltitudeM is >= 20 and <= 5000 &&
        LandingCooldownSeconds is >= 0 and <= 600 &&
        EventCooldownSeconds is >= 0 and <= 600;

    public PcAlertSettings Copy() => new()
    {
        CrimeStatEnabled = CrimeStatEnabled,
        ArmisticeEnabled = ArmisticeEnabled,
        QuantumArrivalEnabled = QuantumArrivalEnabled,
        LandingEnabled = LandingEnabled,
        LandingAltitudeM = LandingAltitudeM,
        LandingCooldownSeconds = LandingCooldownSeconds,
        EventCooldownSeconds = EventCooldownSeconds,
        SoundMode = SoundMode
    };

    public PcAlertSettings Sanitized()
    {
        var s = Copy();
        if (s.LandingAltitudeM is < 20 or > 5000) s.LandingAltitudeM = 150;
        s.LandingCooldownSeconds = Math.Clamp(s.LandingCooldownSeconds, 0, 600);
        s.EventCooldownSeconds = Math.Clamp(s.EventCooldownSeconds, 0, 600);
        if (!Enum.IsDefined(s.SoundMode)) s.SoundMode = PcAlertSoundMode.Voice;
        return s;
    }
}

/// <summary>
/// Pure detector for CrimeStat, armistice, quantum arrival, and low-altitude gear-up alerts.
/// The caller supplies monotonic time. First valid observation only establishes a baseline.
/// </summary>
public sealed class FlightAlertMachine
{
    public const float ArrivalEtaSeconds = 8f;
    public const float LandingHysteresisM = 40f;

    private PcAlertSettings _settings;
    private uint? _crime;
    private bool? _armistice;
    private string _player = "";
    private string? _qtState;
    private float? _lastTravelEta;
    private bool _sawTravel;
    private bool _landingLatched;
    private bool _landingPending;
    private bool _crimePending;
    private bool _armisticePending;
    private bool _qtEndedEarly;
    private TimeSpan? _lastLanding;
    private TimeSpan? _lastCrime;
    private TimeSpan? _lastArmistice;
    private TimeSpan? _lastArrival;

    public FlightAlertMachine(PcAlertSettings? settings = null)
    {
        _settings = (settings ?? new PcAlertSettings()).Sanitized();
    }

    public void Configure(PcAlertSettings settings) => _settings = settings.Sanitized();

    public void Reset()
    {
        _crime = null;
        _armistice = null;
        _player = "";
        _crimePending = false;
        _armisticePending = false;
        ClearFlight();
    }

    public void NoTelemetry() => Reset();

    private void ClearFlight()
    {
        _qtState = null;
        _lastTravelEta = null;
        _sawTravel = false;
        _landingLatched = false;
        _landingPending = false;
        _qtEndedEarly = false;
    }

    public IReadOnlyList<PcAlertKind> Update(TelemetryPayload? telemetry, TimeSpan now)
    {
        if (telemetry is null || telemetry.GameState != "IN_GAME")
        {
            Reset();
            return Array.Empty<PcAlertKind>();
        }

        var result = new List<PcAlertKind>();
        var actor = telemetry.Actor;
        if (actor is null || !actor.StateAvailable)
        {
            _crime = null;
            _armistice = null;
            _crimePending = false;
            _armisticePending = false;
        }
        else
        {
            if (_player.Length > 0 && actor.PlayerName.Length > 0 && actor.PlayerName != _player)
            {
                _crime = null;
                _armistice = null;
                _crimePending = false;
                _armisticePending = false;
            }
            if (actor.PlayerName.Length > 0) _player = actor.PlayerName;

            // Keep the latest change and announce its final state once the cooldown ends.
            if (_crime is uint oldCrime && oldCrime != actor.CrimeStat) _crimePending = true;
            _crime = actor.CrimeStat;
            if (!_settings.CrimeStatEnabled) _crimePending = false;
            if (_crimePending && Ready(_lastCrime, _settings.EventCooldownSeconds, now))
            {
                result.Add(PcAlertKind.CrimeStatChanged);
                _lastCrime = now;
                _crimePending = false;
            }

            if (_armistice is bool oldArm && oldArm != actor.ArmisticeZone) _armisticePending = true;
            _armistice = actor.ArmisticeZone;
            if (!_settings.ArmisticeEnabled) _armisticePending = false;
            if (_armisticePending && Ready(_lastArmistice, _settings.EventCooldownSeconds, now))
            {
                result.Add(actor.ArmisticeZone ? PcAlertKind.ArmisticeEntered : PcAlertKind.ArmisticeLeft);
                _lastArmistice = now;
                _armisticePending = false;
            }
        }

        var vehicle = telemetry.Vehicle;
        if (vehicle is null)
        {
            ClearFlight();
            return result;
        }

        UpdateQuantum(vehicle, now, result);
        UpdateLanding(vehicle, now, result);
        return result;
    }

    private void UpdateQuantum(VehiclePayload vehicle, TimeSpan now, List<PcAlertKind> result)
    {
        var state = vehicle.QtState ?? "";
        if (state == "TRAVELING")
        {
            _sawTravel = true;
            if (vehicle.QtEtaSeconds is float eta && float.IsFinite(eta) && eta >= 0)
            {
                _lastTravelEta = eta;
                _qtEndedEarly = false;
            }
            else if (vehicle.QtEtaSeconds is null && _lastTravelEta is not null)
            {
                // The telemetry protocol clears ETA while traveling if the travel ends early.
                _qtEndedEarly = true;
            }
        }
        else if (_sawTravel && _qtState == "TRAVELING")
        {
            bool arrived = !_qtEndedEarly &&
                (state == "COOLDOWN" || (state == "IDLE" && _lastTravelEta is float eta && eta <= ArrivalEtaSeconds));
            _sawTravel = false;
            _lastTravelEta = null;
            _qtEndedEarly = false;
            if (arrived && _settings.QuantumArrivalEnabled && Ready(_lastArrival, _settings.EventCooldownSeconds, now))
            {
                result.Add(PcAlertKind.QuantumArrival);
                _lastArrival = now;
            }
        }
        else if (state != "TRAVELING" && state != "ALIGNING")
        {
            _qtEndedEarly = false;
            _sawTravel = false;
            if (state is "IDLE" or "OFF" or "COOLDOWN") _lastTravelEta = null;
        }
        _qtState = state;
    }

    private void UpdateLanding(VehiclePayload vehicle, TimeSpan now, List<PcAlertKind> result)
    {
        if (!TryAltitude(vehicle, out float altitude))
        {
            _landingLatched = false;
            _landingPending = false;
            return;
        }

        bool gearUp = vehicle.Gear is "RETRACTED" or "RETRACTING";
        bool danger = !vehicle.IsLanded && gearUp && altitude < _settings.LandingAltitudeM;
        bool recovered = vehicle.IsLanded || !gearUp || altitude >= _settings.LandingAltitudeM + LandingHysteresisM;

        if (_landingLatched && recovered)
        {
            _landingLatched = false;
            _landingPending = false;
        }

        if (danger && !_landingLatched)
        {
            _landingLatched = true;
            _landingPending = _settings.LandingEnabled;
        }
        if (!_settings.LandingEnabled) _landingPending = false;
        if (_landingPending && danger && Ready(_lastLanding, _settings.LandingCooldownSeconds, now))
        {
            _landingPending = false;
            result.Add(PcAlertKind.LandingGearUp);
            _lastLanding = now;
        }
    }

    public static bool TryAltitude(VehiclePayload vehicle, out float altitude)
    {
        if (float.IsFinite(vehicle.RadarAltitude) && vehicle.RadarAltitude > 0f)
        {
            altitude = vehicle.RadarAltitude;
            return true;
        }
        if (vehicle.Altitude is float sea && float.IsFinite(sea) && sea >= 0f)
        {
            altitude = sea;
            return true;
        }
        altitude = 0;
        return false;
    }

    private static bool Ready(TimeSpan? last, int cooldownSeconds, TimeSpan now) =>
        last is not { } t || now - t >= TimeSpan.FromSeconds(cooldownSeconds);
}

public static class PcAlertSynth
{
    private readonly record struct Note(double Frequency, int DurationMs);

    public static byte[] CreateWav(PcAlertKind kind, int volume)
    {
        if (kind is PcAlertKind.HpWarning or PcAlertKind.HpCritical)
            return HealthSoundSynth.CreateWav(kind == PcAlertKind.HpWarning ? HealthSoundLevel.Warning : HealthSoundLevel.Critical, volume);

        Note[] notes = kind switch
        {
            // Two short high ticks.
            PcAlertKind.CrimeStatChanged => new[] { new Note(1400, 90), new Note(0, 50), new Note(1400, 90), new Note(0, 50), new Note(980, 140) },
            // Rising pair: entering safety.
            PcAlertKind.ArmisticeEntered => new[] { new Note(523, 140), new Note(659, 140), new Note(784, 220) },
            // Falling pair: leaving safety.
            PcAlertKind.ArmisticeLeft => new[] { new Note(784, 140), new Note(659, 140), new Note(494, 240) },
            // Bright arrival chime.
            PcAlertKind.QuantumArrival => new[] { new Note(784, 120), new Note(988, 120), new Note(1175, 280) },
            // Low repeated pulses.
            PcAlertKind.LandingGearUp => new[] { new Note(220, 160), new Note(0, 70), new Note(220, 160), new Note(0, 70), new Note(185, 260) },
            _ => throw new ArgumentOutOfRangeException(nameof(kind))
        };
        return WriteWav(notes, volume);
    }

    private static byte[] WriteWav(Note[] notes, int volume)
    {
        const int sampleRate = HealthSoundSynth.SampleRate;
        double gain = Math.Clamp(volume, 0, 100) / 100.0 * 0.65;
        using var stream = new MemoryStream();
        using var w = new BinaryWriter(stream, System.Text.Encoding.ASCII, leaveOpen: true);
        int totalSamples = notes.Sum(n => sampleRate * n.DurationMs / 1000);
        int dataBytes = totalSamples * 2;
        w.Write(System.Text.Encoding.ASCII.GetBytes("RIFF"));
        w.Write(36 + dataBytes);
        w.Write(System.Text.Encoding.ASCII.GetBytes("WAVE"));
        w.Write(System.Text.Encoding.ASCII.GetBytes("fmt "));
        w.Write(16);
        w.Write((short)1);
        w.Write((short)1);
        w.Write(sampleRate);
        w.Write(sampleRate * 2);
        w.Write((short)2);
        w.Write((short)16);
        w.Write(System.Text.Encoding.ASCII.GetBytes("data"));
        w.Write(dataBytes);
        foreach (var n in notes)
        {
            int count = sampleRate * n.DurationMs / 1000;
            int fade = Math.Min(sampleRate / 100, count / 2);
            for (int i = 0; i < count; i++)
            {
                double envelope = Math.Min(1.0, Math.Min((i + 1) / (double)fade, (count - i) / (double)fade));
                double sample = n.Frequency == 0 ? 0 : Math.Sin(2 * Math.PI * n.Frequency * i / sampleRate);
                w.Write((short)Math.Round(sample * envelope * gain * short.MaxValue));
            }
        }
        w.Flush();
        return stream.ToArray();
    }
}
