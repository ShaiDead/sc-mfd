using System.Text;
using System.Text.Json;
using Sc.Game.Telemetry.V1;
using ScMfd.Companion.Core;
using Xunit;

namespace ScMfd.Companion.Tests;

public class HealthSoundAndReconnectTests
{
    private sealed class Harness
    {
        public readonly HealthSoundAlertMachine Machine;
        public double Seconds;
        public Harness(HealthSoundSettings? settings = null) => Machine = new HealthSoundAlertMachine(settings);
        public HealthSoundLevel Hp(float hp, params string[] events) =>
            Machine.Update(new TelemetryPayload
            {
                GameState = "IN_GAME",
                Actor = new ActorPayload { HealthPct = hp },
                Events = events.ToList(),
                Vehicle = new VehiclePayload { ShieldPct = 0 }
            }, TimeSpan.FromSeconds(Seconds));
    }

    [Fact]
    public void PlaysOnceOnlyWhenCrossingBelowEachThreshold()
    {
        var h = new Harness();
        Assert.Equal(HealthSoundLevel.None, h.Hp(100));
        Assert.Equal(HealthSoundLevel.None, h.Hp(50));
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(49.9f));
        h.Seconds = 100;
        Assert.Equal(HealthSoundLevel.None, h.Hp(40));
        Assert.Equal(HealthSoundLevel.None, h.Hp(25));
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(24.9f));
        Assert.Equal(HealthSoundLevel.None, h.Hp(10));
    }

    [Fact]
    public void EscalationIsImmediateAndDoesNotReplayWarningWhileRecovering()
    {
        var h = new Harness();
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(42));
        h.Seconds = 0.1;
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(18));
        h.Seconds = 20;
        Assert.Equal(HealthSoundLevel.None, h.Hp(35));
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(20));

        var direct = new Harness();
        Assert.Equal(HealthSoundLevel.Critical, direct.Hp(10));
        direct.Seconds = 30;
        Assert.Equal(HealthSoundLevel.None, direct.Hp(28));
        Assert.Equal(HealthSoundLevel.None, direct.Hp(20)); // critical still latched until +5
        Assert.Equal(HealthSoundLevel.None, direct.Hp(30));
        Assert.Equal(HealthSoundLevel.Critical, direct.Hp(20));
    }

    [Fact]
    public void RearmsOnlyAfterThresholdPlusHysteresis()
    {
        var h = new Harness();
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(49));
        h.Seconds = 20;
        Assert.Equal(HealthSoundLevel.None, h.Hp(50));
        Assert.Equal(HealthSoundLevel.None, h.Hp(54.9f));
        Assert.Equal(HealthSoundLevel.None, h.Hp(48));
        Assert.Equal(HealthSoundLevel.None, h.Hp(55));
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(48));

        Assert.Equal(HealthSoundLevel.Critical, h.Hp(24));
        h.Seconds = 40;
        Assert.Equal(HealthSoundLevel.None, h.Hp(29.9f));
        Assert.Equal(HealthSoundLevel.None, h.Hp(24));
        Assert.Equal(HealthSoundLevel.None, h.Hp(30));
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(24));
    }

    [Fact]
    public void CooldownDelaysRepeatedLevelAndDroppedPendingAlertIsNotPlayed()
    {
        var h = new Harness(new HealthSoundSettings { CooldownSeconds = 12 });
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(40));
        h.Seconds = 2;
        Assert.Equal(HealthSoundLevel.None, h.Hp(80));
        Assert.Equal(HealthSoundLevel.None, h.Hp(40));
        h.Seconds = 11.9;
        Assert.Equal(HealthSoundLevel.None, h.Hp(40));
        h.Seconds = 12;
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(40));

        h.Seconds = 13;
        h.Hp(80);
        Assert.Equal(HealthSoundLevel.None, h.Hp(40));
        h.Hp(80); // recovered before pending alert could play
        h.Seconds = 30;
        Assert.Equal(HealthSoundLevel.None, h.Hp(80));
    }

    [Fact]
    public void DeathIsSilentAndRespawnResetsAlertsAndCooldowns()
    {
        var h = new Harness();
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(15));
        h.Seconds = 1;
        Assert.Equal(HealthSoundLevel.None, h.Hp(10, "ACTOR_DEAD"));
        Assert.False(h.Machine.IsPlayerValid);
        Assert.Equal(HealthSoundLevel.None, h.Hp(0));
        Assert.Equal(HealthSoundLevel.None, h.Hp(100, "ACTOR_RESPAWN"));
        Assert.Equal(HealthSoundLevel.None, h.Hp(100));
        h.Seconds = 2;
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(15));

        h.Machine.Update(new TelemetryPayload { GameState = "LOADING" }, TimeSpan.FromSeconds(3));
        Assert.Equal(HealthSoundLevel.None, h.Hp(0));
        Assert.Equal(HealthSoundLevel.None, h.Hp(100, "ACTOR_SPAWN"));
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(45));
    }

    [Fact]
    public void MissingOrInvalidTelemetryDoesNotAlert()
    {
        var h = new Harness();
        var now = TimeSpan.Zero;
        Assert.Equal(HealthSoundLevel.None, h.Machine.Update(null, now));
        foreach (var state in new[] { "FRONT_END", "LOADING", "UNSPECIFIED" })
            Assert.Equal(HealthSoundLevel.None, h.Machine.Update(
                new TelemetryPayload { GameState = state, Actor = new ActorPayload { HealthPct = 10 } }, now));
        Assert.Equal(HealthSoundLevel.None, h.Machine.Update(new TelemetryPayload(), now));
        Assert.Equal(HealthSoundLevel.None, h.Hp(float.NaN));
        Assert.Equal(HealthSoundLevel.None, h.Hp(0));

        var mapper = new TelemetryMapper();
        var frame = new TelemetryStreamResponse
        {
            Game = new GameFrame { State = GameState.InGame },
            Actor = new ActorFrame { Vitals = new ActorVitals() }
        };
        var missing = mapper.Map(frame);
        Assert.False(missing.HealthAvailable);
        Assert.DoesNotContain("HealthAvailable", JsonSerializer.Serialize(missing));

        frame.Actor.Vitals.Health = new Gauge { Current = 30, Max = 100 };
        Assert.Equal(HealthSoundLevel.Warning, new HealthSoundAlertMachine().Update(mapper.Map(frame), now));
        frame.Events = new EventsFrame { Events = { new GameEvent { Type = GameEvent.Types.GameEventType.ActorDead } } };
        var dead = mapper.Map(frame);
        Assert.Contains("ACTOR_DEAD", dead.Events!);
        Assert.Equal(HealthSoundLevel.None, new HealthSoundAlertMachine().Update(dead, now));
    }

    [Fact]
    public void CustomThresholdsDisabledAndPersistedSettingsWork()
    {
        var settings = new HealthSoundSettings { WarningPct = 70, CriticalPct = 40, CooldownSeconds = 3, Volume = 25 };
        var restored = JsonSerializer.Deserialize<HealthSoundSettings>(JsonSerializer.Serialize(settings))!;
        Assert.Equal(25, restored.Volume);
        Assert.Equal(3, restored.CooldownSeconds);
        var h = new Harness(restored);
        Assert.Equal(HealthSoundLevel.None, h.Hp(70));
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(69));
        Assert.Equal(HealthSoundLevel.Critical, h.Hp(39));

        restored.Enabled = false;
        h.Machine.Configure(restored);
        h.Seconds = 10;
        h.Hp(100);
        Assert.Equal(HealthSoundLevel.None, h.Hp(20));
        restored.Enabled = true;
        h.Machine.Configure(restored);
        Assert.Equal(HealthSoundLevel.None, h.Hp(20));
        h.Hp(100);
        Assert.Equal(HealthSoundLevel.Warning, h.Hp(60));

        Assert.False(new HealthSoundSettings { WarningPct = 20, CriticalPct = 30 }.IsValid);
        Assert.True(new HealthSoundSettings { WarningPct = 20, CriticalPct = 30 }.Sanitized().IsValid);
    }

    [Fact]
    public void ShieldsDoNotTriggerPlayerHealthSounds()
    {
        var m = new HealthSoundAlertMachine();
        var t = new TelemetryPayload
        {
            Actor = new ActorPayload { HealthPct = 90 },
            Vehicle = new VehiclePayload { ShieldPct = 0, HullPct = 1 }
        };
        Assert.Equal(HealthSoundLevel.None, m.Update(t, TimeSpan.Zero));
    }

    [Fact]
    public void GeneratesDistinctValidPcmWavSoundsWithAdjustableVolume()
    {
        var warning = HealthSoundSynth.CreateWav(HealthSoundLevel.Warning, 100);
        var critical = HealthSoundSynth.CreateWav(HealthSoundLevel.Critical, 100);
        Assert.Equal("RIFF", Encoding.ASCII.GetString(warning, 0, 4));
        Assert.Equal("WAVE", Encoding.ASCII.GetString(warning, 8, 4));
        Assert.Equal(warning.Length - 8, BitConverter.ToInt32(warning, 4));
        Assert.Equal(1, BitConverter.ToInt16(warning, 20));
        Assert.Equal(16, BitConverter.ToInt16(warning, 34));
        Assert.Equal(warning.Length - 44, BitConverter.ToInt32(warning, 40));
        Assert.False(warning.SequenceEqual(critical));

        static int Peak(byte[] wav)
        {
            int peak = 0;
            for (int i = 44; i < wav.Length; i += 2)
                peak = Math.Max(peak, Math.Abs((int)BitConverter.ToInt16(wav, i)));
            return peak;
        }
        Assert.Equal(0, Peak(HealthSoundSynth.CreateWav(HealthSoundLevel.Warning, 0)));
        Assert.InRange(Peak(HealthSoundSynth.CreateWav(HealthSoundLevel.Warning, 50)), Peak(warning) / 2 - 2, Peak(warning) / 2 + 2);
        Assert.True(Peak(critical) > 0);
    }

    [Fact]
    public void ReconnectBackoffGrowsCapsAndResets()
    {
        var b = new ReconnectBackoff();
        Assert.Equal(new[] { 1, 2, 4, 8, 16, 30, 30 },
            Enumerable.Range(0, 7).Select(_ => (int)b.NextDelay().TotalSeconds).ToArray());
        b.Reset();
        Assert.Equal(1, b.NextDelay().TotalSeconds);
    }
}
