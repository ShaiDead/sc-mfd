using Sc.Game.Telemetry.V1;
using ScMfd.Companion.Core;
using Xunit;

namespace ScMfd.Companion.Tests;

public class ProtocolAndSecurityTests
{
    [Fact]
    public void ActionCatalog_HasOfficialActionsAndEmotes()
    {
        Assert.Equal(193, ActionCatalog.DefaultActions.Count);
        Assert.True(ActionCatalog.IsKnown("v_deploy_landing_system"));
        Assert.True(ActionCatalog.IsKnown("emote_salute"));
        var ping = ActionCatalog.Find("v_invoke_ping");
        Assert.NotNull(ping);
        Assert.True(ping!.Holdable);
        var emotes = ActionCatalog.DefaultActions.Where(a => a.Category == "player_emotes").ToList();
        Assert.Equal(34, emotes.Count);
    }

    [Fact]
    public void TelemetryMapper_MapsProtoAndCachesTrackedContractByRevision()
    {
        var mapper = new TelemetryMapper();
        var frame1 = new TelemetryStreamResponse
        {
            Header = new FrameHeader { Sequence = 10, GameTimeUnixMs = 1700000000000 },
            Game = new GameFrame { State = GameState.InGame },
            Actor = new ActorFrame
            {
                Vitals = new ActorVitals
                {
                    Health = new Gauge { Current = 45, Max = 100 },
                    Oxygen = new Gauge { Current = 92, Max = 100 },
                    Hunger = new Gauge { Current = 70, Max = 100 },
                    Thirst = new Gauge { Current = 60, Max = 100 },
                    BodyTemperature = new Gauge { Current = 37.2f, Max = 42f },
                    HeartRate = 95
                },
                State = new ActorState
                {
                    PlayerName = "ShaiDead",
                    Locomotion = ActorLocomotionState.Seated,
                    UecBalance = 123456,
                    CrimeStat = 0,
                    TrackedContract = new ActorContract
                    {
                        Revision = 3,
                        Details = new ContractDetails
                        {
                            Title = "Vanduul-Tech Smugglers",
                            GiverName = "InterSec",
                            CurrentObjective = new ContractObjective { Text = "Eliminate targets" },
                            ObjectivesCompleted = 1,
                            ObjectivesTotal = 3
                        }
                    }
                }
            },
            Vehicle = new VehicleFrame
            {
                State = new VehicleState
                {
                    Name = "Anvil F8C Lightning",
                    Health = 0.875f,
                    Shields = new VehicleShields { Level = 0.8f, Faces = { 0.9f, 0.8f, 0.7f, 0.8f } }
                }
            }
        };

        var mapped1 = mapper.Map(frame1);
        Assert.Equal(45f, mapped1.Actor!.HealthPct);
        Assert.Equal("Vanduul-Tech Smugglers", mapped1.Actor.Contract!.Title);
        Assert.Equal(87.5f, mapped1.Vehicle!.HullPct);
        Assert.Equal(new float[] { 90f, 80f, 70f, 80f }, mapped1.Vehicle.ShieldFaces);

        // Second frame with same revision and no Details should retain cached contract
        var frame2 = frame1.Clone();
        frame2.Header.Sequence = 11;
        frame2.Actor.State.TrackedContract.Details = null;
        var mapped2 = mapper.Map(frame2);
        Assert.NotNull(mapped2.Actor!.Contract);
        Assert.Equal("Vanduul-Tech Smugglers", mapped2.Actor.Contract!.Title);
    }

    [Fact]
    public void DeviceStore_And_PairingManager_EnforceOneTimeSecretAndRevocation()
    {
        var tmp = Path.Combine(Path.GetTempPath(), $"scmfd-dev-{Guid.NewGuid():N}.json");
        try
        {
            var store = new DeviceStore(tmp);
            var pairing = new PairingManager();
            var secret = pairing.RegenerateSecret();

            Assert.False(pairing.ConsumeSecret("wrong"));
            Assert.True(pairing.ConsumeSecret(secret));
            // One-time secret must not work twice
            Assert.False(pairing.ConsumeSecret(secret));

            var (dev, token) = store.RegisterDevice("ROG Phone 5");
            Assert.True(store.Validate(dev.DeviceId, token));
            Assert.False(store.Validate(dev.DeviceId, token + "x"));

            Assert.True(store.Revoke(dev.DeviceId));
            Assert.False(store.Validate(dev.DeviceId, token));
        }
        finally
        {
            if (File.Exists(tmp)) File.Delete(tmp);
        }
    }

    [Fact]
    public void ActionRateLimiter_EnforcesPerActionCooldownAndBurst()
    {
        var limiter = new ActionRateLimiter(TimeSpan.FromMilliseconds(250), maxPerSecond: 3);
        var t0 = DateTimeOffset.UtcNow;

        Assert.True(limiter.TryAcquire("dev1", "v_lights", t0));
        Assert.False(limiter.TryAcquire("dev1", "v_lights", t0.AddMilliseconds(100)));
        Assert.True(limiter.TryAcquire("dev1", "v_lights", t0.AddMilliseconds(300)));
        Assert.True(limiter.TryAcquire("dev1", "v_vtol_toggle", t0.AddMilliseconds(310)));
        // 4th within 1 second exceeds maxPerSecond=3
        Assert.False(limiter.TryAcquire("dev1", "emote_wave", t0.AddMilliseconds(320)));
        Assert.True(limiter.TryAcquire("dev1", "emote_wave", t0.AddMilliseconds(1100)));
    }

    [Fact]
    public void GameLogTailer_ParsesActorDeathAndVehicleDestruction()
    {
        var tailer = new GameLogTailer();
        var death = tailer.ParseLine("<Actor Death> CActor::Kill: 'Pirate_01' [123] killed by 'ShaiDead' [456] using 'FS-9 LMG'");
        Assert.NotNull(death);
        Assert.Contains("Pirate_01", death!.Message);
        Assert.Contains("ShaiDead", death.Message);

        var vdest = tailer.ParseLine("<Vehicle Destruction> CVehicle 'Cutlass_Black' [99] destroyed by 'ShaiDead'");
        Assert.NotNull(vdest);
        Assert.Equal("crit", vdest!.Level);
    }

    [Fact]
    public void CertificateManager_GeneratesValidSelfSignedCertWithSha256Fingerprint()
    {
        var pfx = Path.Combine(Path.GetTempPath(), $"scmfd-cert-{Guid.NewGuid():N}.pfx");
        try
        {
            var (cert, fp) = CertificateManager.LoadOrCreate(pfx);
            Assert.Equal(64, fp.Length);
            Assert.True(cert.HasPrivateKey);
            var (cert2, fp2) = CertificateManager.LoadOrCreate(pfx);
            Assert.Equal(fp, fp2);
        }
        finally
        {
            if (File.Exists(pfx)) File.Delete(pfx);
        }
    }

    [Fact]
    public void TelemetryMapper_FormatsMultiWordProtobufEnumsAsScreamingSnakeCase()
    {
        var mapper = new TelemetryMapper();
        var frame = new TelemetryStreamResponse
        {
            Header = new FrameHeader { Sequence = 1, GameTimeUnixMs = 1700000000000 },
            Game = new GameFrame { State = GameState.InGame },
            Actor = new ActorFrame
            {
                State = new ActorState
                {
                    Locomotion = ActorLocomotionState.OnFoot,
                    CrewRole = ActorCrewRole.Pilot
                }
            },
            Events = new EventsFrame
            {
                Events =
                {
                    new GameEvent { Type = GameEvent.Types.GameEventType.ActorEnterSeat },
                    new GameEvent { Type = GameEvent.Types.GameEventType.ActorLeaveSeat }
                }
            }
        };

        var mapped = mapper.Map(frame);
        Assert.Equal("IN_GAME", mapped.GameState);
        Assert.Equal("ON_FOOT", mapped.Actor!.Locomotion);
        Assert.Equal("PILOT", mapped.Actor.CrewRole);
        Assert.Equal(new[] { "ACTOR_ENTER_SEAT", "ACTOR_LEAVE_SEAT" }, mapped.Events);
        Assert.Equal("RATE_LIMITED", TelemetryMapper.FormatEnum(TriggerGameActionStatus.RateLimited.ToString(), "TriggerGameActionStatus"));
        Assert.Equal("UNKNOWN_ACTION", TelemetryMapper.FormatEnum(TriggerGameActionStatus.UnknownAction.ToString(), "TriggerGameActionStatus"));
    }
}
