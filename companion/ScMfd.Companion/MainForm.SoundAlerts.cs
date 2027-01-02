using System.Diagnostics;
using System.Drawing;
using System.Windows.Forms;
using ScMfd.Companion.Core;

namespace ScMfd.Companion;

public sealed partial class MainForm
{
    private readonly object _soundLock = new();
    private readonly Stopwatch _soundClock = Stopwatch.StartNew();
    private HealthSoundAlertMachine _healthAlerts = null!;
    private FlightAlertMachine _flightAlerts = null!;
    private readonly PcSoundPlayer _soundPlayer = new();
    private readonly Queue<PcAlertKind> _soundQueue = new();
    private System.Threading.Timer? _soundWatchdog;
    private TimeSpan _lastSoundTelemetry;
    private TimeSpan _soundBusyUntil;
    private bool _soundHasTelemetry;
    private bool _soundDisposed;
    private string? _lastSoundError;

    private void InitializeSoundAlerts()
    {
        _healthAlerts = new HealthSoundAlertMachine(_config.HealthSounds);
        _flightAlerts = new FlightAlertMachine(_config.PcAlerts);
        _soundWatchdog = new System.Threading.Timer(_ => CheckSoundWatchdog(), null, 250, 250);
    }

    private void OnSoundTelemetry(TelemetryPayload t, CancellationToken tok)
    {
        lock (_soundLock)
        {
            if (_soundDisposed || tok.IsCancellationRequested) return;
            _lastSoundTelemetry = _soundClock.Elapsed;
            _soundHasTelemetry = true;
            var level = _healthAlerts.Update(t, _soundClock.Elapsed);
            if (!_healthAlerts.IsPlayerValid || t.IsRespawnFrame())
            {
                // Missing health data must not cut off unrelated flight alerts.
                bool endAll = t.GameState != "IN_GAME" || t.Actor is null ||
                    _healthAlerts.IsDead || t.IsRespawnFrame();
                CancelAutomaticSoundsLocked(k => endAll || k is PcAlertKind.HpWarning or PcAlertKind.HpCritical);
            }

            if (level == HealthSoundLevel.Critical && _config.HealthSounds.Enabled)
            {
                // Critical health is urgent: play it now, ahead of lower-priority alerts.
                var rest = _soundQueue.Where(k => k is not (PcAlertKind.HpWarning or PcAlertKind.HpCritical)).ToList();
                if (_soundClock.Elapsed < _soundBusyUntil)
                {
                    _soundPlayer.Stop();
                    _soundBusyUntil = TimeSpan.Zero;
                }
                _soundQueue.Clear();
                _soundQueue.Enqueue(PcAlertKind.HpCritical);
                foreach (var pending in rest) _soundQueue.Enqueue(pending);
            }
            else if (level == HealthSoundLevel.Warning && _config.HealthSounds.Enabled)
                EnqueueSoundLocked(PcAlertKind.HpWarning);

            foreach (var kind in _flightAlerts.Update(t, _soundClock.Elapsed))
                EnqueueSoundLocked(kind);

            PumpSoundLocked();
        }
    }

    private void OnSoundSourceStatus(ITelemetrySource src, CancellationToken tok)
    {
        lock (_soundLock)
        {
            if (_soundDisposed || tok.IsCancellationRequested || src.IsConnected) return;
            SoundTelemetryLostLocked();
        }
    }

    private void CheckSoundWatchdog()
    {
        lock (_soundLock)
        {
            if (_soundDisposed) return;
            if (_soundHasTelemetry)
            {
                var src = _activeSource;
                if (src is null || !src.IsConnected || _soundClock.Elapsed - _lastSoundTelemetry > TimeSpan.FromSeconds(3))
                    SoundTelemetryLostLocked();
            }
            PumpSoundLocked();
        }
    }

    private void SoundTelemetryLostLocked()
    {
        if (!_soundHasTelemetry) return;
        _soundHasTelemetry = false;
        _healthAlerts.NoTelemetry();
        _flightAlerts.NoTelemetry();
        _soundQueue.Clear();
        _soundPlayer.StopAutomatic();
    }

    private void ResetSoundForSourceSwitch()
    {
        lock (_soundLock)
        {
            _soundHasTelemetry = false;
            _healthAlerts.Reset();
            _flightAlerts.Reset();
            _soundQueue.Clear();
            _soundPlayer.StopAutomatic();
        }
    }

    private void EnqueueSoundLocked(PcAlertKind kind)
    {
        if (kind == PcAlertKind.None || _soundQueue.Contains(kind)) return;
        if (_soundQueue.Count >= 6) return;
        _soundQueue.Enqueue(kind);
    }

    private bool IsAlertEnabledLocked(PcAlertKind kind) => kind switch
    {
        PcAlertKind.HpWarning or PcAlertKind.HpCritical => _config.HealthSounds.Enabled,
        PcAlertKind.CrimeStatChanged => _config.PcAlerts.CrimeStatEnabled,
        PcAlertKind.ArmisticeEntered or PcAlertKind.ArmisticeLeft => _config.PcAlerts.ArmisticeEnabled,
        PcAlertKind.QuantumArrival => _config.PcAlerts.QuantumArrivalEnabled,
        PcAlertKind.LandingGearUp => _config.PcAlerts.LandingEnabled,
        _ => false
    };

    private void CancelAutomaticSoundsLocked(Func<PcAlertKind, bool> cancel)
    {
        if (_soundQueue.Any(cancel))
        {
            var keep = _soundQueue.Where(k => !cancel(k)).ToList();
            _soundQueue.Clear();
            foreach (var k in keep) _soundQueue.Enqueue(k);
        }
        var current = _soundPlayer.CurrentAutomatic;
        if (current != PcAlertKind.None)
        {
            if (cancel(current))
            {
                _soundPlayer.StopAutomatic();
                _soundBusyUntil = TimeSpan.Zero;
            }
        }
    }

    private void PumpSoundLocked()
    {
        if (_soundQueue.Count == 0) return;
        if (_soundClock.Elapsed < _soundBusyUntil) return;
        var kind = _soundQueue.Dequeue();
        if (!IsAlertEnabledLocked(kind)) return;
        var mode = _config.PcAlerts.SoundMode;
        if (PlaySoundLocked(kind, _config.HealthSounds.Volume, mode, test: false))
            _soundBusyUntil = _soundClock.Elapsed + PcAlertVoiceAudio.GetDuration(kind, mode);
    }

    private bool PlaySoundLocked(PcAlertKind kind, int volume, PcAlertSoundMode mode, bool test)
    {
        try
        {
            _soundPlayer.Play(kind, volume, mode, test);
            _lastSoundError = null;
            if (test) _soundBusyUntil = _soundClock.Elapsed + PcAlertVoiceAudio.GetDuration(kind, mode);
            return true;
        }
        catch (Exception ex)
        {
            if (_lastSoundError != ex.Message)
            {
                _lastSoundError = ex.Message;
                AppendLog($"PC sound alert could not be played: {ex.Message}");
            }
            return false;
        }
    }

    private Control BuildSoundSettings()
    {
        var s = _config.HealthSounds.Copy();
        var extra = _config.PcAlerts.Copy();
        var grp = MakeGroup("PC Sound Alerts — played on this PC only", 480, 550);

        var enabled = new CheckBox
        {
            Text = "Low player HP",
            Checked = s.Enabled, AutoSize = true, ForeColor = TextFg,
            Location = new Point(12, 24)
        };
        var volumeLabel = new Label { Text = $"Shared volume: {s.Volume}%", ForeColor = TextFg, AutoSize = true, Location = new Point(12, 52) };
        var volume = new TrackBar
        {
            Minimum = 0, Maximum = 100, Value = Math.Clamp(s.Volume, 0, 100),
            TickStyle = TickStyle.None, BackColor = PanelBg,
            Location = new Point(150, 44), Size = new Size(314, 36)
        };
        volume.ValueChanged += (_, _) => volumeLabel.Text = $"Shared volume: {volume.Value}%";

        Label Lbl(string text, int x, int y) => new() { Text = text, ForeColor = TextFg, AutoSize = true, Location = new Point(x, y) };
        NumericUpDown Num(int min, int max, int val, int x, int y, int w = 64) => new()
        {
            Minimum = min, Maximum = max, Value = Math.Clamp(val, min, max),
            Location = new Point(x, y), Width = w,
            BackColor = Bg, ForeColor = TextFg, BorderStyle = BorderStyle.FixedSingle
        };

        var warning = Num(2, 100, s.WarningPct, 150, 84);
        var critical = Num(1, 99, s.CriticalPct, 400, 84);
        var cooldown = Num(0, 3600, s.CooldownSeconds, 150, 116);

        CheckBox Flag(string text, bool on, int x, int y) => new()
        {
            Text = text, Checked = on, AutoSize = true, ForeColor = TextFg, Location = new Point(x, y)
        };
        var crime = Flag("CrimeStat change", extra.CrimeStatEnabled, 12, 150);
        var armistice = Flag("Armistice enter / leave", extra.ArmisticeEnabled, 230, 150);
        var quantum = Flag("Quantum arrival", extra.QuantumArrivalEnabled, 12, 178);
        var landing = Flag("Low altitude, gear up", extra.LandingEnabled, 230, 178);
        var landingAlt = Num(20, 5000, extra.LandingAltitudeM, 190, 208, 70);
        var landingCd = Num(0, 600, extra.LandingCooldownSeconds, 400, 208, 64);
        var eventCd = Num(0, 600, extra.EventCooldownSeconds, 250, 240, 64);
        var modeVoice = new RadioButton
        {
            Text = "Voice (ship computer)",
            Checked = extra.SoundMode == PcAlertSoundMode.Voice,
            AutoSize = true, ForeColor = TextFg,
            Location = new Point(120, 272)
        };
        var modeTones = new RadioButton
        {
            Text = "Classic tones",
            Checked = extra.SoundMode == PcAlertSoundMode.ClassicTones,
            AutoSize = true, ForeColor = TextFg,
            Location = new Point(288, 272)
        };

        var message = new Label
        {
            Text = "HP alerts re-arm after HP recovers 5 points above the threshold. The phone only vibrates or flashes.",
            ForeColor = DimFg, Location = new Point(12, 300), Size = new Size(454, 36)
        };

        Button TestBtn(string text, int x, int y, int w = 110)
        {
            var b = MakeButton(text, w, 28);
            b.Location = new Point(x, y);
            return b;
        }
        var testWarning = TestBtn("Test HP Warn", 12, 342, 108);
        var testCritical = TestBtn("Test HP Crit", 126, 342, 108);
        var testCrime = TestBtn("Test CrimeStat", 240, 342, 112);
        var testArmIn = TestBtn("Test Armistice In", 12, 376, 130);
        var testArmOut = TestBtn("Test Armistice Out", 148, 376, 140);
        var testQt = TestBtn("Test QT Arrival", 294, 376, 120);
        var testLand = TestBtn("Test Gear Up", 12, 410, 120);
        var save = MakeButton("Save Sound Settings", 160, 30);
        save.Location = new Point(304, 408);

        var hint = new Label
        {
            Text = "Test buttons use the current mode and volume slider, even when that alert is off.",
            ForeColor = DimFg, Font = new Font("Segoe UI", 8f),
            Location = new Point(12, 448), Size = new Size(454, 22)
        };
        var note = new Label
        {
            Text = "Voice callouts and classic tones play on this PC only. Nothing is played on the phone.",
            ForeColor = DimFg, Font = new Font("Segoe UI", 8f),
            Location = new Point(12, 472), Size = new Size(454, 22)
        };

        void Test(PcAlertKind kind, string name)
        {
            var selectedMode = modeTones.Checked ? PcAlertSoundMode.ClassicTones : PcAlertSoundMode.Voice;
            bool ok;
            lock (_soundLock)
                ok = PlaySoundLocked(kind, volume.Value, selectedMode, test: true);
            message.ForeColor = ok ? DimFg : Color.FromArgb(255, 120, 120);
            message.Text = !ok ? "Could not play sound. Check the Windows audio output device."
                : volume.Value == 0 ? "Volume is 0%; increase it to hear the test sound."
                : $"Played test {name} at {volume.Value}% volume.";
        }
        testWarning.Click += (_, _) => Test(PcAlertKind.HpWarning, "HP warning");
        testCritical.Click += (_, _) => Test(PcAlertKind.HpCritical, "HP critical");
        testCrime.Click += (_, _) => Test(PcAlertKind.CrimeStatChanged, "CrimeStat");
        testArmIn.Click += (_, _) => Test(PcAlertKind.ArmisticeEntered, "armistice entered");
        testArmOut.Click += (_, _) => Test(PcAlertKind.ArmisticeLeft, "armistice left");
        testQt.Click += (_, _) => Test(PcAlertKind.QuantumArrival, "quantum arrival");
        testLand.Click += (_, _) => Test(PcAlertKind.LandingGearUp, "landing gear up");

        save.Click += (_, _) =>
        {
            var next = new HealthSoundSettings
            {
                Enabled = enabled.Checked,
                Volume = volume.Value,
                WarningPct = (int)warning.Value,
                CriticalPct = (int)critical.Value,
                CooldownSeconds = (int)cooldown.Value
            };
            var nextExtra = new PcAlertSettings
            {
                CrimeStatEnabled = crime.Checked,
                ArmisticeEnabled = armistice.Checked,
                QuantumArrivalEnabled = quantum.Checked,
                LandingEnabled = landing.Checked,
                LandingAltitudeM = (int)landingAlt.Value,
                LandingCooldownSeconds = (int)landingCd.Value,
                EventCooldownSeconds = (int)eventCd.Value,
                SoundMode = modeTones.Checked ? PcAlertSoundMode.ClassicTones : PcAlertSoundMode.Voice
            };
            if (!next.IsValid)
            {
                message.ForeColor = Color.FromArgb(255, 120, 120);
                message.Text = "Critical threshold must be lower than the warning threshold.";
                return;
            }
            if (!nextExtra.IsValid)
            {
                message.ForeColor = Color.FromArgb(255, 120, 120);
                message.Text = "Landing altitude or cooldown is out of range.";
                return;
            }
            lock (_soundLock)
            {
                var previous = _config.HealthSounds;
                var previousExtra = _config.PcAlerts;
                _config.HealthSounds = next;
                _config.PcAlerts = nextExtra;
                try
                {
                    ConfigStore.Save(_config);
                }
                catch (Exception ex)
                {
                    _config.HealthSounds = previous;
                    _config.PcAlerts = previousExtra;
                    message.ForeColor = Color.FromArgb(255, 120, 120);
                    message.Text = "Could not save sound settings. See the event log.";
                    AppendLog($"Sound settings save failed: {ex.Message}");
                    return;
                }
                _healthAlerts.Configure(next);
                _flightAlerts.Configure(nextExtra);
                if (next.Volume == 0) CancelAutomaticSoundsLocked(_ => true);
                else CancelAutomaticSoundsLocked(k => !IsAlertEnabledLocked(k));
            }
            message.ForeColor = Accent;
            message.Text = "PC sound alert settings saved.";
        };

        grp.Controls.AddRange(new Control[]
        {
            enabled, volumeLabel, volume,
            Lbl("Warning HP below (%)", 12, 88), warning,
            Lbl("Critical HP below (%)", 250, 88), critical,
            Lbl("HP cooldown (seconds)", 12, 120), cooldown,
            crime, armistice, quantum, landing,
            Lbl("Gear-up altitude (m)", 12, 212), landingAlt,
            Lbl("Gear cooldown (s)", 280, 212), landingCd,
            Lbl("Other alert cooldown (seconds)", 12, 244), eventCd,
            Lbl("Alert audio:", 12, 274), modeVoice, modeTones,
            message, testWarning, testCritical, testCrime, testArmIn, testArmOut, testQt, testLand, save, hint, note
        });
        return grp;
    }

    private void DisposeSoundAlerts()
    {
        lock (_soundLock)
        {
            if (_soundDisposed) return;
            _soundDisposed = true;
            _soundWatchdog?.Dispose();
            _soundWatchdog = null;
            _soundQueue.Clear();
            _soundPlayer.Dispose();
        }
    }
}

internal static class HealthTelemetryExtensions
{
    public static bool IsRespawnFrame(this TelemetryPayload t) =>
        t.Events is { } e && (e.Contains("ACTOR_SPAWN") || e.Contains("ACTOR_RESPAWN"));
}
