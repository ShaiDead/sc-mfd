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
}
