using System.Text;
using ScMfd.Companion.Core;
using Xunit;

namespace ScMfd.Companion.Tests;

public class FlightAlertTests
{
    private static TelemetryPayload Frame(
        string qt = "IDLE",
        float? eta = null,
        string gear = "RETRACTED",
        float radar = 800,
        bool landed = false,
        int crime = 0,
        bool armistice = false,
        bool vehicle = true,
        string game = "IN_GAME")
    {
        return new TelemetryPayload
        {
            GameState = game,
            Actor = new ActorPayload { PlayerName = "Pilot", CrimeStat = (uint)crime, ArmisticeZone = armistice },
            Vehicle = vehicle ? new VehiclePayload
            {
                QtState = qt,
                QtEtaSeconds = eta,
                QtDestination = "Port Tressler",
                Gear = gear,
                RadarAltitude = radar,
                IsLanded = landed
            } : null
        };
    }

    [Fact]
    public void CrimeStatAndArmisticeAlertOnlyOnChangeAfterBaseline()
    {
        var m = new FlightAlertMachine();
        Assert.Empty(m.Update(Frame(crime: 0, armistice: false), TimeSpan.Zero));
        Assert.Empty(m.Update(Frame(crime: 0, armistice: false), TimeSpan.FromSeconds(1)));
        var changed = m.Update(Frame(crime: 2, armistice: true), TimeSpan.FromSeconds(2));
        Assert.Equal(new[] { PcAlertKind.CrimeStatChanged, PcAlertKind.ArmisticeEntered }, changed);
        var left = m.Update(Frame(crime: 1, armistice: false), TimeSpan.FromSeconds(8));
        Assert.Equal(new[] { PcAlertKind.CrimeStatChanged, PcAlertKind.ArmisticeLeft }, left);
    }

    [Fact]
    public void EventCooldownSuppressesRapidRepeats()
    {
        var m = new FlightAlertMachine(new PcAlertSettings { EventCooldownSeconds = 4 });
        m.Update(Frame(crime: 0), TimeSpan.Zero);
        Assert.Contains(PcAlertKind.CrimeStatChanged, m.Update(Frame(crime: 1), TimeSpan.FromSeconds(1)));
        Assert.DoesNotContain(PcAlertKind.CrimeStatChanged, m.Update(Frame(crime: 2), TimeSpan.FromSeconds(2)));
        Assert.Contains(PcAlertKind.CrimeStatChanged, m.Update(Frame(crime: 3), TimeSpan.FromSeconds(6)));
    }

    [Fact]
    public void QuantumArrivalPlaysOnCooldownAfterTravelAndIgnoresEarlyAbort()
    {
        var m = new FlightAlertMachine();
        m.Update(Frame("ALIGNING"), TimeSpan.Zero);
        m.Update(Frame("TRAVELING", eta: 40), TimeSpan.FromSeconds(1));
        m.Update(Frame("TRAVELING", eta: 2), TimeSpan.FromSeconds(20));
        Assert.Contains(PcAlertKind.QuantumArrival, m.Update(Frame("COOLDOWN"), TimeSpan.FromSeconds(22)));

        var abort = new FlightAlertMachine();
        abort.Update(Frame("TRAVELING", eta: 40), TimeSpan.Zero);
        Assert.DoesNotContain(PcAlertKind.QuantumArrival, abort.Update(Frame("IDLE"), TimeSpan.FromSeconds(1)));

        var near = new FlightAlertMachine();
        near.Update(Frame("TRAVELING", eta: 3), TimeSpan.Zero);
        Assert.Contains(PcAlertKind.QuantumArrival, near.Update(Frame("IDLE"), TimeSpan.FromSeconds(1)));
    }

    [Fact]
    public void LandingWarnsOnceUntilAltitudeOrGearRecovers()
    {
        var m = new FlightAlertMachine(new PcAlertSettings { LandingAltitudeM = 150, LandingCooldownSeconds = 12 });
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 400), TimeSpan.Zero));
        Assert.Contains(PcAlertKind.LandingGearUp, m.Update(Frame(gear: "RETRACTED", radar: 120), TimeSpan.FromSeconds(1)));
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 100), TimeSpan.FromSeconds(2)));
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 170), TimeSpan.FromSeconds(3)));
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 140), TimeSpan.FromSeconds(4)));
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 200), TimeSpan.FromSeconds(5)));
        Assert.Contains(PcAlertKind.LandingGearUp, m.Update(Frame(gear: "RETRACTED", radar: 120), TimeSpan.FromSeconds(20)));

        var deployed = new FlightAlertMachine();
        Assert.Empty(deployed.Update(Frame(gear: "DEPLOYED", radar: 80), TimeSpan.Zero));
        Assert.Empty(deployed.Update(Frame(gear: "RETRACTED", radar: 80, landed: true), TimeSpan.FromSeconds(1)));
    }

    [Fact]
    public void DisabledAlertsAndMissingVehicleStaySilent()
    {
        var m = new FlightAlertMachine(new PcAlertSettings
        {
            CrimeStatEnabled = false,
            ArmisticeEnabled = false,
            QuantumArrivalEnabled = false,
            LandingEnabled = false
        });
        m.Update(Frame(), TimeSpan.Zero);
        Assert.Empty(m.Update(Frame(crime: 3, armistice: true, gear: "RETRACTED", radar: 40), TimeSpan.FromSeconds(1)));
        m.Update(Frame("TRAVELING", eta: 1), TimeSpan.FromSeconds(2));
        Assert.Empty(m.Update(Frame("COOLDOWN"), TimeSpan.FromSeconds(3)));
        Assert.Empty(m.Update(Frame(vehicle: false), TimeSpan.FromSeconds(4)));
        Assert.Empty(m.Update(Frame(game: "FRONT_END"), TimeSpan.FromSeconds(5)));
    }

    [Fact]
    public void SynthesizedAlertSoundsAreDistinctValidWav()
    {
        var kinds = new[]
        {
            PcAlertKind.HpWarning, PcAlertKind.HpCritical, PcAlertKind.CrimeStatChanged,
            PcAlertKind.ArmisticeEntered, PcAlertKind.ArmisticeLeft, PcAlertKind.QuantumArrival,
            PcAlertKind.LandingGearUp
        };
        var wavs = kinds.Select(k => PcAlertSynth.CreateWav(k, 80)).ToList();
        foreach (var wav in wavs)
        {
            Assert.Equal("RIFF", Encoding.ASCII.GetString(wav, 0, 4));
            Assert.Equal("WAVE", Encoding.ASCII.GetString(wav, 8, 4));
            Assert.True(wav.Length > 44);
        }
        for (int i = 0; i < wavs.Count; i++)
            for (int j = i + 1; j < wavs.Count; j++)
                Assert.False(wavs[i].SequenceEqual(wavs[j]));
    }

    [Theory]
    [InlineData("COOLDOWN")]
    [InlineData("IDLE")]
    public void QuantumAbortThatClearsEtaDuringTravelDoesNotAnnounceArrival(string end)
    {
        var m = new FlightAlertMachine();
        m.Update(Frame("TRAVELING", eta: 3), TimeSpan.Zero);
        Assert.Empty(m.Update(Frame("TRAVELING", eta: null), TimeSpan.FromSeconds(0.1)));
        Assert.Empty(m.Update(Frame(end), TimeSpan.FromSeconds(0.2)));

        // A subsequent completed trip still announces arrival.
        m.Update(Frame("TRAVELING", eta: 2), TimeSpan.FromSeconds(5));
        Assert.Contains(PcAlertKind.QuantumArrival, m.Update(Frame("COOLDOWN"), TimeSpan.FromSeconds(7)));
    }

    [Theory]
    [InlineData("OFF")]
    [InlineData("UNSPECIFIED")]
    [InlineData("ALIGNING")]
    public void QuantumTravelEndingWithDriveOffOrRealigningIsNotArrival(string end)
    {
        var m = new FlightAlertMachine();
        m.Update(Frame("TRAVELING", eta: 3), TimeSpan.Zero);
        Assert.DoesNotContain(PcAlertKind.QuantumArrival, m.Update(Frame(end), TimeSpan.FromSeconds(1)));
    }

    [Fact]
    public void LandingWarningIsDelayedByCooldownInsteadOfLost()
    {
        var m = new FlightAlertMachine();
        Assert.Contains(PcAlertKind.LandingGearUp, m.Update(Frame(radar: 100), TimeSpan.Zero));
        Assert.Empty(m.Update(Frame(gear: "DEPLOYED", radar: 100), TimeSpan.FromSeconds(1)));
        Assert.Empty(m.Update(Frame(gear: "RETRACTED", radar: 100), TimeSpan.FromSeconds(2)));
        Assert.Empty(m.Update(Frame(radar: 100), TimeSpan.FromSeconds(11.9)));
        Assert.Equal(new[] { PcAlertKind.LandingGearUp }, m.Update(Frame(radar: 100), TimeSpan.FromSeconds(12)));
        Assert.Empty(m.Update(Frame(radar: 100), TimeSpan.FromSeconds(30)));

        m.Update(Frame(gear: "DEPLOYED", radar: 100), TimeSpan.FromSeconds(31));
        Assert.Contains(PcAlertKind.LandingGearUp, m.Update(Frame(radar: 100), TimeSpan.FromSeconds(32)));
        m.Update(Frame(gear: "DEPLOYED", radar: 100), TimeSpan.FromSeconds(33));
        m.Update(Frame(radar: 100), TimeSpan.FromSeconds(34));
        m.Update(Frame(gear: "DEPLOYED", radar: 100), TimeSpan.FromSeconds(35));
        Assert.Empty(m.Update(Frame(gear: "DEPLOYED", radar: 100), TimeSpan.FromSeconds(50)));
    }

    [Fact]
    public void ZoneChangesDuringCooldownAnnounceTheFinalStateOnce()
    {
        var m = new FlightAlertMachine();
        m.Update(Frame(), TimeSpan.Zero);
        Assert.Equal(2, m.Update(Frame(crime: 1, armistice: true), TimeSpan.FromSeconds(1)).Count);
        Assert.Empty(m.Update(Frame(crime: 2, armistice: false), TimeSpan.FromSeconds(2)));
        Assert.Equal(new[] { PcAlertKind.CrimeStatChanged, PcAlertKind.ArmisticeLeft },
            m.Update(Frame(crime: 2, armistice: false), TimeSpan.FromSeconds(5)));
        Assert.Empty(m.Update(Frame(crime: 2, armistice: false), TimeSpan.FromSeconds(10)));
    }

    [Fact]
    public void OlderAlertSettingsJsonGetsDefaultFlightAlerts()
    {
        var old = System.Text.Json.JsonSerializer.Deserialize<PcAlertSettings>("{}")!.Sanitized();
        Assert.True(old.CrimeStatEnabled && old.ArmisticeEnabled && old.QuantumArrivalEnabled && old.LandingEnabled);
        Assert.Equal(150, old.LandingAltitudeM);
    }

    [Fact]
    public void VoiceAudio_LoadsAllSevenAlerts_WithValidWavAndVolumeScaling()
    {
        var kinds = new[]
        {
            PcAlertKind.HpWarning,
            PcAlertKind.HpCritical,
            PcAlertKind.CrimeStatChanged,
            PcAlertKind.ArmisticeEntered,
            PcAlertKind.ArmisticeLeft,
            PcAlertKind.QuantumArrival,
            PcAlertKind.LandingGearUp
        };

        foreach (var kind in kinds)
        {
            var full = PcAlertVoiceAudio.CreateWav(kind, 100, PcAlertSoundMode.Voice);
            Assert.True(full.Length > 10000, $"Voice WAV for {kind} should be substantial");
            Assert.Equal((byte)'R', full[0]);
            Assert.Equal((byte)'I', full[1]);
            Assert.Equal((byte)'F', full[2]);
            Assert.Equal((byte)'F', full[3]);

            var duration = PcAlertVoiceAudio.GetDuration(kind, PcAlertSoundMode.Voice);
            Assert.InRange(duration.TotalSeconds, 0.9, 3.5);

            var half = PcAlertVoiceAudio.CreateWav(kind, 50, PcAlertSoundMode.Voice);
            Assert.Equal(full.Length, half.Length);

            var muted = PcAlertVoiceAudio.CreateWav(kind, 0, PcAlertSoundMode.Voice);
            // Locate the WAV data chunk (ffmpeg may include a LIST metadata chunk before data)
            int pos = 12;
            int dataOffset = -1;
            int dataSize = 0;
            while (pos + 8 <= muted.Length)
            {
                string id = System.Text.Encoding.ASCII.GetString(muted, pos, 4);
                int sz = BitConverter.ToInt32(muted, pos + 4);
                if (id == "data") { dataOffset = pos + 8; dataSize = sz; break; }
                pos += 8 + sz + (sz & 1);
            }
            Assert.True(dataOffset > 0 && dataSize > 10000);
            int nonZeroSamples = 0;
            for (int i = dataOffset; i < dataOffset + dataSize; i++)
                if (muted[i] != 0) nonZeroSamples++;
            Assert.Equal(0, nonZeroSamples);

            var classic = PcAlertVoiceAudio.CreateWav(kind, 80, PcAlertSoundMode.ClassicTones);
            Assert.True(classic.Length > 1000);
            Assert.NotEqual(full.Length, classic.Length);
        }
    }

    [Fact]
    public void PcAlertSettings_DefaultsToVoice_AndSanitizesUnknownMode()
    {
        var settings = new PcAlertSettings();
        Assert.Equal(PcAlertSoundMode.Voice, settings.SoundMode);

        settings.SoundMode = (PcAlertSoundMode)99;
        Assert.Equal(PcAlertSoundMode.Voice, settings.Sanitized().SoundMode);

        settings.SoundMode = PcAlertSoundMode.ClassicTones;
        Assert.Equal(PcAlertSoundMode.ClassicTones, settings.Copy().SoundMode);
    }

    [Fact]
    public void TelemetryMapper_MapsVtolGearDoorsLightsCoupledIndicators()
    {
        var mapper = new TelemetryMapper();
        var frame = new Sc.Game.Telemetry.V1.TelemetryStreamResponse
        {
            Vehicle = new Sc.Game.Telemetry.V1.VehicleFrame
            {
                State = new Sc.Game.Telemetry.V1.VehicleState
                {
                    Name = "RSI Zeus Mk II CL",
                    LightsEnabled = true,
                    Doors = new Sc.Game.Telemetry.V1.VehicleDoorState
                    {
                        OpenState = Sc.Game.Telemetry.V1.VehicleDoorState.Types.DoorOpenState.Opened,
                        LockState = Sc.Game.Telemetry.V1.VehicleDoorState.Types.DoorLockState.Locked
                    },
                    Flight = new Sc.Game.Telemetry.V1.VehicleFlight
                    {
                        State = new Sc.Game.Telemetry.V1.VehicleFlightState
                        {
                            Gear = Sc.Game.Telemetry.V1.VehicleComponentDeploymentState.Deployed,
                            Vtol = Sc.Game.Telemetry.V1.VehicleComponentDeploymentState.Deploying
                        },
                        Settings = new Sc.Game.Telemetry.V1.VehicleFlightSettings
                        {
                            IfcsCoupled = new Sc.Game.Telemetry.V1.Availability { Enabled = true, Active = false },
                            IfcsGSafe = new Sc.Game.Telemetry.V1.Availability { Enabled = true, Active = true },
                            IfcsSpeedLimiter = new Sc.Game.Telemetry.V1.Availability { Enabled = true, Active = true }
                        }
                    },
                    Power = new Sc.Game.Telemetry.V1.VehiclePowerState
                    {
                        Powerplants = true,
                        Engines = true,
                        ShieldGenerators = true,
                        Weapons = false
                    }
                }
            }
        };

        var payload = mapper.Map(frame);
        Assert.NotNull(payload.Vehicle);
        Assert.Equal("DEPLOYED", payload.Vehicle!.Gear);
        Assert.Equal("DEPLOYING", payload.Vehicle.Vtol);
        Assert.Equal("OPENED", payload.Vehicle.DoorsOpen);
        Assert.Equal("LOCKED", payload.Vehicle.DoorsLocked);
        Assert.True(payload.Vehicle.LightsOn);
        Assert.False(payload.Vehicle.Coupled);
        Assert.True(payload.Vehicle.GSafe);
        Assert.True(payload.Vehicle.SpeedLimiter);
        Assert.True(payload.Vehicle.PowerOn);
        Assert.True(payload.Vehicle.EnginesOn);
        Assert.True(payload.Vehicle.ShieldsOn);
        Assert.False(payload.Vehicle.WeaponsOn);

        // When optional VTOL/doors fields are absent, mapper reports UNSPECIFIED
        var noVtol = new Sc.Game.Telemetry.V1.TelemetryStreamResponse
        {
            Vehicle = new Sc.Game.Telemetry.V1.VehicleFrame
            {
                State = new Sc.Game.Telemetry.V1.VehicleState
                {
                    Name = "RSI Zeus Mk II CL",
                    Flight = new Sc.Game.Telemetry.V1.VehicleFlight
                    {
                        State = new Sc.Game.Telemetry.V1.VehicleFlightState()
                    }
                }
            }
        };
        var p2 = mapper.Map(noVtol);
        Assert.Equal("UNSPECIFIED", p2.Vehicle!.Vtol);
        Assert.Equal("UNSPECIFIED", p2.Vehicle.Gear);
        Assert.Equal("UNSPECIFIED", p2.Vehicle.DoorsOpen);
        Assert.Equal("UNSPECIFIED", p2.Vehicle.DoorsLocked);
    }

    [Fact]
    public void ActionCatalog_HasAll34EmotesAndPingHoldable()
    {
        var emotes = ActionCatalog.DefaultActions.Where(a => a.Category == "player_emotes").ToList();
        Assert.Equal(34, emotes.Count);
        Assert.All(emotes, e => Assert.False(e.Holdable));
        Assert.Contains(emotes, e => e.Name == "emote_dance");

        var ping = ActionCatalog.Find("v_invoke_ping");
        Assert.NotNull(ping);
        Assert.True(ping!.Holdable);
        Assert.Equal("spaceship_radar", ping.Category);
    }

    [Theory]
    [InlineData("FAILED", true)]
    [InlineData("UNKNOWN_ACTION", true)]
    [InlineData("MAP_INACTIVE", false)]
    [InlineData("RATE_LIMITED", false)]
    [InlineData("FILTERED", false)]
    [InlineData("OK", false)]
    public void DoorLockFallback_NotTriedOnMapInactive(string status, bool expected)
    {
        Assert.Equal(expected, DoorLockFallback.ShouldTryFallback(status));
    }

    [Fact]
    public void DoorLockFallback_UsesKnownState_AndNeverGuessesWhenUnknown()
    {
        Assert.Equal("v_unlock_all_doors", DoorLockFallback.Resolve("v_toggle_all_doorlocks", "LOCKED"));
        Assert.Equal("v_lock_all_doors", DoorLockFallback.Resolve("v_toggle_all_doorlocks", "UNLOCKED"));
        // Unknown state: no alternating guess that could unlock the ship.
        Assert.Null(DoorLockFallback.Resolve("v_toggle_all_doorlocks", "UNSPECIFIED"));
        Assert.Null(DoorLockFallback.Resolve("v_toggle_all_doorlocks", ""));
        for (int i = 0; i < 4; i++)
            Assert.Null(DoorLockFallback.Resolve("v_toggle_all_doorlocks", "UNSPECIFIED"));

        Assert.Equal("v_toggle_all_doorlocks", DoorLockFallback.Resolve("v_lock_all_doors", "UNSPECIFIED"));
        Assert.Equal("v_toggle_all_doorlocks", DoorLockFallback.Resolve("v_unlock_all_doors", "LOCKED"));
        Assert.Null(DoorLockFallback.Resolve("v_toggle_all_doors", "LOCKED"));
    }
}
