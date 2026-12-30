using Sc.Game.Telemetry.V1;

namespace ScMfd.Companion.Core;

public sealed class TelemetryMapper
{
    private uint _lastContractRevision;
    private ContractPayload? _cachedContract;

    public TelemetryPayload Map(TelemetryStreamResponse frame, bool simulatorMode = false)
    {
        ActorPayload? actor = null;
        if (frame.Actor is { } a)
        {
            ContractPayload? contract = null;
            if (a.State?.TrackedContract is { } tc)
            {
                if (tc.Details is { } d)
                {
                    _lastContractRevision = tc.Revision;
                    _cachedContract = new ContractPayload
                    {
                        Title = d.Title,
                        Giver = d.GiverName,
                        Objective = d.CurrentObjective?.Text ?? "",
                        Completed = d.ObjectivesCompleted,
                        Total = d.ObjectivesTotal
                    };
                }
                else if (tc.Revision == _lastContractRevision)
                {
                    // keep cached details per official API spec
                }
                contract = _cachedContract;
            }
            else
            {
                _cachedContract = null;
                _lastContractRevision = 0;
            }

            var locParts = a.State?.Location?.Hierarchy.Select(h => h.DisplayName).Where(s => !string.IsNullOrWhiteSpace(s)).ToList();
            actor = new ActorPayload
            {
                PlayerName = a.State?.PlayerName ?? "",
                Locomotion = StripPrefix(a.State?.Locomotion.ToString(), "ActorLocomotionState"),
                CrewRole = StripPrefix(a.State?.CrewRole.ToString(), "ActorCrewRole"),
                SeatName = a.State?.SeatName ?? "",
                OperatorMode = a.State?.HasOperatorMode == true ? StripPrefix(a.State.OperatorMode.ToString(), "ActorOperatorMode") : null,
                UecBalance = a.State?.UecBalance ?? 0,
                CrimeStat = a.State?.CrimeStat ?? 0,
                Location = locParts is { Count: > 0 } ? string.Join(" / ", locParts) : "",
                Jurisdiction = a.State?.Location?.Jurisdiction?.DisplayName,
                ArmisticeZone = a.State?.Location?.ArmisticeZone ?? false,
                HealthPct = GaugePct(a.Vitals?.Health),
                OxygenPct = GaugePct(a.Vitals?.Oxygen),
                HungerPct = GaugePct(a.Vitals?.Hunger),
                ThirstPct = GaugePct(a.Vitals?.Thirst),
                BodyTempC = a.Vitals?.BodyTemperature?.Current ?? 37.0f,
                HeartRate = a.Vitals?.HeartRate ?? 70f,
                Gravity = a.Vitals?.Gravity ?? 1.0f,
                Pressure = a.Vitals?.Pressure ?? 1.0f,
                Intoxication = a.Vitals?.IntoxicationLevel ?? 0,
                ExternalTempC = a.Environment?.ExternalTemperature ?? 20f,
                Radiation = a.Environment?.AmbientRadiationRate ?? 0f,
                Breathable = a.Environment?.BreathableAtmosphere ?? true,
                Contract = contract,
                StateAvailable = a.State != null
            };
        }

        VehiclePayload? vehicle = null;
        if (frame.Vehicle?.State is { } v)
        {
            var inst = v.Flight?.Instruments;
            var fState = v.Flight?.State;
            var fSet = v.Flight?.Settings;
            var pwr = v.Power;
            var qt = v.QuantumTravel;
            var warnings = new List<string>();
            if (v.Annunciators is { } ann)
            {
                AddWarn(warnings, "PWR", ann.Pwr);
                AddWarn(warnings, "WPN", ann.Wpn);
                AddWarn(warnings, "THR", ann.Thr);
                AddWarn(warnings, "SHLD", ann.Shld);
                AddWarn(warnings, "COOL", ann.Cool);
                AddWarn(warnings, "QDRV", ann.Qdrv);
                AddWarn(warnings, "PROX", ann.Prox);
                AddWarn(warnings, "HIT", ann.Hit);
                AddWarn(warnings, "MISL", ann.Misl);
            }

            vehicle = new VehiclePayload
            {
                Name = string.IsNullOrWhiteSpace(v.Name) ? v.ClassName : v.Name,
                Manufacturer = v.Manufacturer ?? "",
                Type = StripPrefix(v.Type.ToString(), "VehicleType"),
                HullPct = v.HasHealth ? ClampPct(v.Health * 100f) : 100f,
                ShieldPct = v.Shields is not null ? ClampPct(v.Shields.Level * 100f) : 0f,
                ShieldFaces = v.Shields?.Faces.Select(f => ClampPct(f * 100f)).ToList() ?? new List<float>(),
                Speed = inst?.Speed ?? 0f,
                Altitude = inst?.HasAltitude == true ? inst.Altitude : null,
                RadarAltitude = inst?.RadarAltitude ?? 0f,
                VerticalSpeed = inst?.VerticalSpeedIndicator ?? 0f,
                Heading = inst?.Heading ?? 0f,
                HydrogenPct = inst is not null ? ClampPct(inst.HydrogenFuel * 100f) : 0f,
                QuantumFuelPct = inst?.HasQuantumFuel == true ? ClampPct(inst.QuantumFuel * 100f) : null,
                BoostPct = inst?.Boost is not null ? ClampPct(inst.Boost.Reserves * 100f) : 0f,
                BoostEngaged = inst?.Boost?.Engaged ?? false,
                GForce = inst?.GMeter?.Current,
                MasterMode = v.MasterMode is not null ? StripPrefix(v.MasterMode.Mode.ToString(), "VehicleMasterMode") : "SCM",
                MasterModeSpooled = v.MasterMode?.Spooled ?? true,
                QtState = qt is not null ? StripPrefix(qt.State.ToString(), "QuantumTravelState") : "OFF",
                QtSpoolPct = qt is not null ? ClampPct(qt.SpoolRatio * 100f) : 0f,
                QtCalibrationPct = qt is not null ? ClampPct(qt.CalibrationRatio * 100f) : 0f,
                QtDestination = qt?.Destination?.DisplayName,
                QtEtaSeconds = qt?.HasEtaSeconds == true ? qt.EtaSeconds : null,
                QtRemainingDistM = qt?.HasRemainingDistanceM == true ? qt.RemainingDistanceM : null,
                Gear = fState?.HasGear == true ? StripPrefix(fState.Gear.ToString(), "VehicleComponentDeploymentState") : "UNSPECIFIED",
                Vtol = fState?.HasVtol == true ? StripPrefix(fState.Vtol.ToString(), "VehicleComponentDeploymentState") : "UNSPECIFIED",
                IsLanded = fState?.IsLanded ?? false,
                LightsOn = v.LightsEnabled,
                DoorsOpen = v.Doors is not null ? StripPrefix(v.Doors.OpenState.ToString(), "DoorOpenState") : "UNSPECIFIED",
                DoorsLocked = v.Doors is not null ? StripPrefix(v.Doors.LockState.ToString(), "DoorLockState") : "UNSPECIFIED",
                PowerOn = pwr?.Powerplants ?? false,
                EnginesOn = pwr?.Engines ?? false,
                ShieldsOn = pwr?.ShieldGenerators ?? false,
                WeaponsOn = pwr?.Weapons ?? false,
                Coupled = fSet?.IfcsCoupled?.Active ?? true,
                GSafe = fSet?.IfcsGSafe?.Active ?? true,
                SpeedLimiter = fSet?.IfcsSpeedLimiter?.Active ?? false,
                Cruise = fSet?.IfcsCruiseMode?.Active ?? false,
                Warnings = warnings
            };
        }

        List<string>? events = null;
        if (frame.Events?.Events.Count > 0)
        {
            events = frame.Events.Events
                .Select(e => StripPrefix(e.Type.ToString(), "GameEventType"))
                .ToList();
        }

        return new TelemetryPayload
        {
            Sequence = frame.Header?.Sequence ?? 0,
            GameTimeMs = frame.Header?.GameTimeUnixMs ?? DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            GameState = StripPrefix(frame.Game?.State.ToString(), "GameState"),
            MenuOpen = frame.Game?.MenuOpen ?? false,
            SimulatorMode = simulatorMode,
            Fps = frame.Game?.Debug?.Fps,
            PingMs = frame.Game?.Debug?.Network?.PingMs,
            ShardName = frame.Game?.Debug?.ShardName,
            Actor = actor,
            Vehicle = vehicle,
            Events = events,
            HealthAvailable = frame.Actor?.Vitals?.Health is { } health && float.IsFinite(health.Current) && float.IsFinite(health.Max)
        };
    }

    private static float GaugePct(Gauge? g)
    {
        if (g is null) return 0f;
        if (g.Max <= 0f) return ClampPct(g.Current);
        return ClampPct((g.Current / g.Max) * 100f);
    }

    private static float ClampPct(float v) => Math.Clamp(MathF.Round(v, 1), 0f, 100f);

    public static string FormatEnum(string? val, string prefix = "")
    {
        if (string.IsNullOrEmpty(val)) return "UNSPECIFIED";
        var raw = !string.IsNullOrEmpty(prefix) && val.StartsWith(prefix, StringComparison.Ordinal)
            ? val[prefix.Length..]
            : val;
        if (raw.Length == 0) return "UNSPECIFIED";

        var sb = new System.Text.StringBuilder(raw.Length + 4);
        for (int i = 0; i < raw.Length; i++)
        {
            char c = raw[i];
            if (i > 0 && char.IsUpper(c) && (char.IsLower(raw[i - 1]) || (i + 1 < raw.Length && char.IsLower(raw[i + 1]))))
            {
                if (sb.Length > 0 && sb[^1] != '_') sb.Append('_');
            }
            sb.Append(char.ToUpperInvariant(c));
        }
        return sb.ToString();
    }

    private static string StripPrefix(string? val, string prefix) => FormatEnum(val, prefix);

    private static void AddWarn(List<string> list, string code, VehicleAnnunciator.Types.AnnunciatorState state)
    {
        if (state is VehicleAnnunciator.Types.AnnunciatorState.MinorFlashing
            or VehicleAnnunciator.Types.AnnunciatorState.MinorOn
            or VehicleAnnunciator.Types.AnnunciatorState.MajorFlashing
            or VehicleAnnunciator.Types.AnnunciatorState.MajorOn)
        {
            list.Add(code);
        }
    }
}
