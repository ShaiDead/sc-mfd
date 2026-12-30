using System.Text.Json.Serialization;

namespace ScMfd.Companion.Core;

public sealed class TelemetryPayload
{
    [JsonPropertyName("type")] public string Type { get; init; } = "telemetry";
    [JsonPropertyName("seq")] public ulong Sequence { get; init; }
    [JsonPropertyName("gameTimeMs")] public long GameTimeMs { get; init; }
    [JsonPropertyName("gameState")] public string GameState { get; init; } = "IN_GAME";
    [JsonPropertyName("menuOpen")] public bool MenuOpen { get; init; }
    [JsonPropertyName("simulatorMode")] public bool SimulatorMode { get; init; }
    [JsonPropertyName("fps")] public float? Fps { get; init; }
    [JsonPropertyName("pingMs")] public float? PingMs { get; init; }
    [JsonPropertyName("shardName")] public string? ShardName { get; init; }
    [JsonPropertyName("actor")] public ActorPayload? Actor { get; init; }
    [JsonPropertyName("vehicle")] public VehiclePayload? Vehicle { get; init; }
    [JsonPropertyName("events")] public List<string>? Events { get; init; }
    // Local only: distinguish absent health telemetry from an actual value without changing the phone protocol.
    [JsonIgnore] public bool HealthAvailable { get; init; } = true;
}

public sealed class ActorPayload
{
    [JsonPropertyName("playerName")] public string PlayerName { get; init; } = "";
    [JsonPropertyName("locomotion")] public string Locomotion { get; init; } = "ON_FOOT";
    [JsonPropertyName("crewRole")] public string CrewRole { get; init; } = "UNSPECIFIED";
    [JsonPropertyName("seatName")] public string SeatName { get; init; } = "";
    [JsonPropertyName("operatorMode")] public string? OperatorMode { get; init; }
    [JsonPropertyName("uecBalance")] public long UecBalance { get; init; }
    [JsonPropertyName("crimeStat")] public uint CrimeStat { get; init; }
    [JsonPropertyName("location")] public string Location { get; init; } = "";
    [JsonPropertyName("jurisdiction")] public string? Jurisdiction { get; init; }
    [JsonPropertyName("armisticeZone")] public bool ArmisticeZone { get; init; }
    [JsonPropertyName("healthPct")] public float HealthPct { get; init; }
    [JsonPropertyName("oxygenPct")] public float OxygenPct { get; init; }
    [JsonPropertyName("hungerPct")] public float HungerPct { get; init; }
    [JsonPropertyName("thirstPct")] public float ThirstPct { get; init; }
    [JsonPropertyName("bodyTempC")] public float BodyTempC { get; init; }
    [JsonPropertyName("heartRate")] public float HeartRate { get; init; }
    [JsonPropertyName("gravity")] public float Gravity { get; init; }
    [JsonPropertyName("pressure")] public float Pressure { get; init; }
    [JsonPropertyName("intoxication")] public int Intoxication { get; init; }
    [JsonPropertyName("externalTempC")] public float ExternalTempC { get; init; }
    [JsonPropertyName("radiation")] public float Radiation { get; init; }
    [JsonPropertyName("breathable")] public bool Breathable { get; init; }
    [JsonPropertyName("contract")] public ContractPayload? Contract { get; init; }
    [JsonPropertyName("stateAvailable")] public bool StateAvailable { get; init; } = true;
}

public sealed class ContractPayload
{
    [JsonPropertyName("title")] public string Title { get; init; } = "";
    [JsonPropertyName("giver")] public string Giver { get; init; } = "";
    [JsonPropertyName("objective")] public string Objective { get; init; } = "";
    [JsonPropertyName("completed")] public uint Completed { get; init; }
    [JsonPropertyName("total")] public uint Total { get; init; }
}

public sealed class VehiclePayload
{
    [JsonPropertyName("name")] public string Name { get; init; } = "";
    [JsonPropertyName("manufacturer")] public string Manufacturer { get; init; } = "";
    [JsonPropertyName("type")] public string Type { get; init; } = "SPACESHIP";
    [JsonPropertyName("hullPct")] public float HullPct { get; init; }
    [JsonPropertyName("shieldPct")] public float ShieldPct { get; init; }
    [JsonPropertyName("shieldFaces")] public List<float> ShieldFaces { get; init; } = new();
    [JsonPropertyName("speed")] public float Speed { get; init; }
    [JsonPropertyName("altitude")] public float? Altitude { get; init; }
    [JsonPropertyName("radarAltitude")] public float RadarAltitude { get; init; }
    [JsonPropertyName("verticalSpeed")] public float VerticalSpeed { get; init; }
    [JsonPropertyName("heading")] public float Heading { get; init; }
    [JsonPropertyName("hydrogenPct")] public float HydrogenPct { get; init; }
    [JsonPropertyName("quantumFuelPct")] public float? QuantumFuelPct { get; init; }
    [JsonPropertyName("boostPct")] public float BoostPct { get; init; }
    [JsonPropertyName("boostEngaged")] public bool BoostEngaged { get; init; }
    [JsonPropertyName("gForce")] public float? GForce { get; init; }
    [JsonPropertyName("masterMode")] public string MasterMode { get; init; } = "SCM";
    [JsonPropertyName("masterModeSpooled")] public bool MasterModeSpooled { get; init; }
    [JsonPropertyName("qtState")] public string QtState { get; init; } = "IDLE";
    [JsonPropertyName("qtSpoolPct")] public float QtSpoolPct { get; init; }
    [JsonPropertyName("qtCalibrationPct")] public float QtCalibrationPct { get; init; }
    [JsonPropertyName("qtDestination")] public string? QtDestination { get; init; }
    [JsonPropertyName("qtEtaSeconds")] public float? QtEtaSeconds { get; init; }
    [JsonPropertyName("qtRemainingDistM")] public double? QtRemainingDistM { get; init; }
    [JsonPropertyName("gear")] public string Gear { get; init; } = "RETRACTED";
    [JsonPropertyName("vtol")] public string Vtol { get; init; } = "UNSPECIFIED";
    [JsonPropertyName("isLanded")] public bool IsLanded { get; init; }
    [JsonPropertyName("lightsOn")] public bool LightsOn { get; init; }
    [JsonPropertyName("doorsOpen")] public string DoorsOpen { get; init; } = "CLOSED";
    [JsonPropertyName("doorsLocked")] public string DoorsLocked { get; init; } = "LOCKED";
    [JsonPropertyName("powerOn")] public bool PowerOn { get; init; }
    [JsonPropertyName("enginesOn")] public bool EnginesOn { get; init; }
    [JsonPropertyName("shieldsOn")] public bool ShieldsOn { get; init; }
    [JsonPropertyName("weaponsOn")] public bool WeaponsOn { get; init; }
    [JsonPropertyName("coupled")] public bool Coupled { get; init; }
    [JsonPropertyName("gSafe")] public bool GSafe { get; init; }
    [JsonPropertyName("speedLimiter")] public bool SpeedLimiter { get; init; }
    [JsonPropertyName("cruise")] public bool Cruise { get; init; }
    [JsonPropertyName("warnings")] public List<string> Warnings { get; init; } = new();
}

public sealed class LogEntryPayload
{
    [JsonPropertyName("type")] public string Type { get; init; } = "log_entry";
    [JsonPropertyName("timestampMs")] public long TimestampMs { get; init; }
    [JsonPropertyName("source")] public string Source { get; init; } = "telemetry";
    [JsonPropertyName("level")] public string Level { get; init; } = "info";
    [JsonPropertyName("message")] public string Message { get; init; } = "";
}

public sealed class PairingQrPayload
{
    [JsonPropertyName("v")] public int Version { get; init; } = 1;
    [JsonPropertyName("host")] public string Host { get; init; } = "";
    [JsonPropertyName("port")] public int Port { get; init; } = 29430;
    [JsonPropertyName("fp")] public string Fingerprint { get; init; } = "";
    [JsonPropertyName("pair")] public string PairSecret { get; init; } = "";
}
