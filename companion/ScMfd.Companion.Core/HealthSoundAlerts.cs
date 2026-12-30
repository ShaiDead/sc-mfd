using System.Text;

namespace ScMfd.Companion.Core;

public enum HealthSoundLevel { None, Warning, Critical }

public sealed class HealthSoundSettings
{
    public const float HysteresisPct = 5f;
    public bool Enabled { get; set; } = true;
    public int Volume { get; set; } = 70;
    public int WarningPct { get; set; } = 50;
    public int CriticalPct { get; set; } = 25;
    public int CooldownSeconds { get; set; } = 10;

    public bool IsValid =>
        Volume is >= 0 and <= 100 &&
        CriticalPct >= 1 && WarningPct <= 100 &&
        CriticalPct < WarningPct &&
        CooldownSeconds is >= 0 and <= 3600;

    public HealthSoundSettings Copy() => new()
    {
        Enabled = Enabled, Volume = Volume, WarningPct = WarningPct,
        CriticalPct = CriticalPct, CooldownSeconds = CooldownSeconds
    };

    public HealthSoundSettings Sanitized()
    {
        var s = Copy();
        s.Volume = Math.Clamp(s.Volume, 0, 100);
        s.CooldownSeconds = Math.Clamp(s.CooldownSeconds, 0, 3600);
        if (s.CriticalPct < 1 || s.WarningPct > 100 || s.CriticalPct >= s.WarningPct)
        {
            s.WarningPct = 50;
            s.CriticalPct = 25;
        }
        return s;
    }
}

/// <summary>Pure alert state machine. The caller supplies monotonic time.</summary>
public sealed class HealthSoundAlertMachine
{
    private sealed class LevelState
    {
        public bool Latched;
        public bool Pending;
        public TimeSpan? LastPlayed;

        public void ClearLatch() { Latched = false; Pending = false; }
        public void Reset() { ClearLatch(); LastPlayed = null; }
    }

    private readonly LevelState _warning = new();
    private readonly LevelState _critical = new();
    private bool _dead;
    private bool _deadCharacterGone;
    private bool _explicitDeath;
    private HealthSoundSettings _settings;

    public HealthSoundAlertMachine(HealthSoundSettings? settings = null)
    {
        _settings = (settings ?? new HealthSoundSettings()).Sanitized();
    }

    public bool IsPlayerValid { get; private set; }
    public bool IsDead => _dead;

    public void Configure(HealthSoundSettings settings)
    {
        var next = settings.Sanitized();
        bool thresholdsChanged = next.WarningPct != _settings.WarningPct || next.CriticalPct != _settings.CriticalPct;
        _settings = next;
        if (thresholdsChanged)
        {
            // Re-evaluate against the new thresholds on the next frame, retaining cooldowns.
            _warning.ClearLatch();
            _critical.ClearLatch();
        }
        if (!next.Enabled)
        {
            _warning.Pending = false;
            _critical.Pending = false;
        }
    }

    /// <summary>Starts a completely new player life.</summary>
    public void Reset()
    {
        _warning.Reset();
        _critical.Reset();
        _dead = false;
        _deadCharacterGone = false;
        _explicitDeath = false;
        IsPlayerValid = false;
    }

    /// <summary>Telemetry is unavailable. Rearm alerts but retain cooldowns to avoid reconnect spam.</summary>
    public void NoTelemetry()
    {
        _warning.ClearLatch();
        _critical.ClearLatch();
        IsPlayerValid = false;
    }

    public HealthSoundLevel Update(TelemetryPayload? telemetry, TimeSpan now)
    {
        if (telemetry is null)
        {
            NoTelemetry();
            return HealthSoundLevel.None;
        }

        bool spawnEvent = false;
        // Process discrete events in order; the last lifecycle event wins.
        if (telemetry.Events is { } events)
        {
            foreach (var ev in events)
            {
                switch (ev)
                {
                    case "ACTOR_DEAD":
                    case "ACTOR_DEATH":
                        _warning.ClearLatch();
                        _critical.ClearLatch();
                        _dead = true;
                        _explicitDeath = true;
                        _deadCharacterGone = false;
                        spawnEvent = false;
                        break;
                    case "ACTOR_SPAWN":
                    case "ACTOR_RESPAWN":
                        Reset();
                        spawnEvent = true;
                        break;
                }
            }
        }

        if (telemetry.GameState != "IN_GAME" || telemetry.Actor is null)
        {
            NoTelemetry();
            if (_dead) _deadCharacterGone = true;
            return HealthSoundLevel.None;
        }

        float hp = telemetry.Actor.HealthPct;
        if (!telemetry.HealthAvailable || !float.IsFinite(hp) || hp > 100f)
        {
            NoTelemetry();
            return HealthSoundLevel.None;
        }

        if (_dead && hp > 0f && (_deadCharacterGone || !_explicitDeath))
        {
            // Fallback: a new character appeared, or health returned from zero,
            // without an explicit respawn event.
            Reset();
            IsPlayerValid = true;
            return HealthSoundLevel.None;
        }

        if (hp <= 0f || _dead)
        {
            _warning.ClearLatch();
            _critical.ClearLatch();
            _dead = true;
            IsPlayerValid = false;
            return HealthSoundLevel.None;
        }

        IsPlayerValid = true;
        if (spawnEvent)
        {
            // The spawn/respawn frame itself is silent. The next live frame is evaluated
            // as a new life, so a character that spawned with low HP still gets an alert.
            return HealthSoundLevel.None;
        }

        if (_warning.Latched && hp >= Recovery(_settings.WarningPct)) _warning.ClearLatch();
        if (_critical.Latched && hp >= Recovery(_settings.CriticalPct)) _critical.ClearLatch();

        if (hp < _settings.CriticalPct)
        {
            if (!_critical.Latched)
            {
                _critical.Latched = true;
                _critical.Pending = true;
            }
            // Escalation supersedes the warning, including when recovering back into the warning band.
            _warning.Latched = true;
            _warning.Pending = false;
        }
        else if (hp < _settings.WarningPct)
        {
            if (!_warning.Latched)
            {
                _warning.Latched = true;
                _warning.Pending = true;
            }
        }

        // A pending alert is cancelled if health has already risen back to or above its threshold.
        if (hp >= _settings.WarningPct) _warning.Pending = false;
        if (hp >= _settings.CriticalPct) _critical.Pending = false;

        if (!_settings.Enabled)
        {
            _warning.Pending = false;
            _critical.Pending = false;
            return HealthSoundLevel.None;
        }

        if (_critical.Pending && Ready(_critical, now))
        {
            _critical.Pending = false;
            _critical.LastPlayed = now;
            return HealthSoundLevel.Critical;
        }
        if (_warning.Pending && hp >= _settings.CriticalPct && Ready(_warning, now))
        {
            _warning.Pending = false;
            _warning.LastPlayed = now;
            return HealthSoundLevel.Warning;
        }
        return HealthSoundLevel.None;
    }

    private bool Ready(LevelState s, TimeSpan now) =>
        s.LastPlayed is not { } last || now - last >= TimeSpan.FromSeconds(_settings.CooldownSeconds);

    private static float Recovery(int threshold) =>
        Math.Min(100f, threshold + HealthSoundSettings.HysteresisPct);
}

public static class HealthSoundSynth
{
    public const int SampleRate = 44100;

    private readonly record struct Note(double Frequency, int DurationMs);

    public static byte[] CreateWav(HealthSoundLevel level, int volume)
    {
        Note[] notes = level switch
        {
            // Two gentle descending tones.
            HealthSoundLevel.Warning => new[] { new Note(660, 180), new Note(0, 90), new Note(520, 260) },
            // Three rapid alternating urgent pairs.
            HealthSoundLevel.Critical => new[]
            {
                new Note(880, 120), new Note(1175, 120), new Note(0, 70),
                new Note(880, 120), new Note(1175, 120), new Note(0, 70),
                new Note(880, 120), new Note(1175, 180)
            },
            _ => throw new ArgumentOutOfRangeException(nameof(level))
        };

        double gain = Math.Clamp(volume, 0, 100) / 100.0 * 0.65;
        using var stream = new MemoryStream();
        using var w = new BinaryWriter(stream, Encoding.ASCII, leaveOpen: true);
        int totalSamples = notes.Sum(n => SampleRate * n.DurationMs / 1000);
        int dataBytes = totalSamples * 2;

        w.Write(Encoding.ASCII.GetBytes("RIFF"));
        w.Write(36 + dataBytes);
        w.Write(Encoding.ASCII.GetBytes("WAVE"));
        w.Write(Encoding.ASCII.GetBytes("fmt "));
        w.Write(16);
        w.Write((short)1); // PCM
        w.Write((short)1); // mono
        w.Write(SampleRate);
        w.Write(SampleRate * 2);
        w.Write((short)2);
        w.Write((short)16);
        w.Write(Encoding.ASCII.GetBytes("data"));
        w.Write(dataBytes);

        foreach (var n in notes)
        {
            int count = SampleRate * n.DurationMs / 1000;
            int fade = Math.Min(SampleRate / 100, count / 2); // 10 ms fades prevent clicks
            for (int i = 0; i < count; i++)
            {
                double envelope = Math.Min(1.0, Math.Min((i + 1) / (double)fade, (count - i) / (double)fade));
                double sample = n.Frequency == 0 ? 0 : Math.Sin(2 * Math.PI * n.Frequency * i / SampleRate);
                w.Write((short)Math.Round(sample * envelope * gain * short.MaxValue));
            }
        }
        w.Flush();
        return stream.ToArray();
    }
}
