using System.Reflection;

namespace ScMfd.Companion.Core;

public enum PcAlertSoundMode
{
    Voice = 0,
    ClassicTones = 1
}

/// <summary>
/// Loads pre-rendered Piper TTS ship-computer voice callouts embedded as 16-bit PCM WAV resources
/// and scales their volume cleanly, or delegates to PcAlertSynth for Classic tones.
/// </summary>
public static class PcAlertVoiceAudio
{
    private static readonly Assembly CoreAssembly = typeof(PcAlertVoiceAudio).Assembly;
    private static readonly Dictionary<PcAlertKind, byte[]> RawCache = new();
    private static readonly object CacheLock = new();

    public static string GetFileName(PcAlertKind kind) => kind switch
    {
        PcAlertKind.HpWarning => "hp_warning.wav",
        PcAlertKind.HpCritical => "hp_critical.wav",
        PcAlertKind.CrimeStatChanged => "crimestat_changed.wav",
        PcAlertKind.ArmisticeEntered => "armistice_entered.wav",
        PcAlertKind.ArmisticeLeft => "armistice_left.wav",
        PcAlertKind.QuantumArrival => "quantum_arrival.wav",
        PcAlertKind.LandingGearUp => "landing_gear_up.wav",
        _ => throw new ArgumentOutOfRangeException(nameof(kind))
    };

    public static byte[] CreateWav(PcAlertKind kind, int volume, PcAlertSoundMode mode = PcAlertSoundMode.Voice)
    {
        if (mode == PcAlertSoundMode.ClassicTones)
            return PcAlertSynth.CreateWav(kind, volume);

        var raw = LoadRawVoiceWav(kind);
        return ScalePcm16Wav(raw, volume);
    }

    public static TimeSpan GetDuration(PcAlertKind kind, PcAlertSoundMode mode = PcAlertSoundMode.Voice)
    {
        if (mode == PcAlertSoundMode.ClassicTones)
        {
            return kind switch
            {
                PcAlertKind.HpCritical => TimeSpan.FromMilliseconds(1100),
                PcAlertKind.HpWarning => TimeSpan.FromMilliseconds(700),
                PcAlertKind.LandingGearUp => TimeSpan.FromMilliseconds(1000),
                _ => TimeSpan.FromMilliseconds(800)
            };
        }

        var raw = LoadRawVoiceWav(kind);
        var duration = ParseWavDuration(raw);
        return duration > TimeSpan.Zero ? duration + TimeSpan.FromMilliseconds(140) : TimeSpan.FromMilliseconds(1800);
    }

    public static byte[] LoadRawVoiceWav(PcAlertKind kind)
    {
        lock (CacheLock)
        {
            if (RawCache.TryGetValue(kind, out var cached)) return cached;
            var fileName = GetFileName(kind);
            var suffix = ".VoiceAlerts." + fileName;
            var resName = CoreAssembly.GetManifestResourceNames()
                .FirstOrDefault(n => n.EndsWith(suffix, StringComparison.OrdinalIgnoreCase))
                ?? throw new InvalidOperationException($"Missing embedded voice alert resource '{fileName}'.");
            using var s = CoreAssembly.GetManifestResourceStream(resName)
                ?? throw new InvalidOperationException($"Could not open embedded voice alert resource '{resName}'.");
            using var ms = new MemoryStream();
            s.CopyTo(ms);
            var bytes = ms.ToArray();
            RawCache[kind] = bytes;
            return bytes;
        }
    }

    public static byte[] ScalePcm16Wav(byte[] wav, int volume)
    {
        var copy = new byte[wav.Length];
        Buffer.BlockCopy(wav, 0, copy, 0, wav.Length);

        double gain = Math.Clamp(volume, 0, 100) / 100.0;
        if (Math.Abs(gain - 1.0) < 0.001) return copy;

        if (!TryFindDataChunk(copy, out int dataOffset, out int dataLength))
            return copy;

        int end = Math.Min(copy.Length, dataOffset + dataLength) - 1;
        for (int i = dataOffset; i < end; i += 2)
        {
            short sample = (short)(copy[i] | (copy[i + 1] << 8));
            int scaled = (int)Math.Round(sample * gain);
            if (scaled > short.MaxValue) scaled = short.MaxValue;
            else if (scaled < short.MinValue) scaled = short.MinValue;
            short outSample = (short)scaled;
            copy[i] = (byte)(outSample & 0xFF);
            copy[i + 1] = (byte)((outSample >> 8) & 0xFF);
        }
        return copy;
    }

    public static TimeSpan ParseWavDuration(byte[] wav)
    {
        if (wav.Length < 44) return TimeSpan.Zero;
        if (wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F') return TimeSpan.Zero;

        int byteRate = 0;
        int dataSize = 0;
        int pos = 12;
        while (pos + 8 <= wav.Length)
        {
            string id = System.Text.Encoding.ASCII.GetString(wav, pos, 4);
            int size = BitConverter.ToInt32(wav, pos + 4);
            if (size < 0 || pos + 8 + size > wav.Length) break;
            if (id == "fmt " && size >= 16)
                byteRate = BitConverter.ToInt32(wav, pos + 8 + 8);
            else if (id == "data")
                dataSize = size;
            pos += 8 + size + (size & 1);
        }
        if (byteRate <= 0 || dataSize <= 0) return TimeSpan.Zero;
        return TimeSpan.FromSeconds((double)dataSize / byteRate);
    }

    private static bool TryFindDataChunk(byte[] wav, out int dataOffset, out int dataLength)
    {
        dataOffset = 0;
        dataLength = 0;
        if (wav.Length < 44) return false;
        int pos = 12;
        while (pos + 8 <= wav.Length)
        {
            string id = System.Text.Encoding.ASCII.GetString(wav, pos, 4);
            int size = BitConverter.ToInt32(wav, pos + 4);
            if (size < 0) return false;
            if (id == "data")
            {
                dataOffset = pos + 8;
                dataLength = Math.Min(size, wav.Length - dataOffset);
                return true;
            }
            pos += 8 + size + (size & 1);
        }
        return false;
    }
}
