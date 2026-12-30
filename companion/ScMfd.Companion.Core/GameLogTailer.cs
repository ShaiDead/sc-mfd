using System.Text.RegularExpressions;

namespace ScMfd.Companion.Core;

public sealed partial class GameLogTailer
{
    public event Action<LogEntryPayload>? EntryParsed;

    [GeneratedRegex(@"<Actor Death> CActor::Kill: '([^']+)' .* killed by '([^']+)' .* using '([^']+)'", RegexOptions.Compiled)]
    private static partial Regex ActorDeathRegex();

    [GeneratedRegex(@"<Vehicle Destruction> .* '([^']+)' .* destroyed by '([^']+)'", RegexOptions.Compiled)]
    private static partial Regex VehicleDestructionRegex();

    public LogEntryPayload? ParseLine(string line)
    {
        if (string.IsNullOrWhiteSpace(line)) return null;
        var m = ActorDeathRegex().Match(line);
        if (m.Success)
        {
            return new LogEntryPayload
            {
                TimestampMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
                Source = "gamelog",
                Level = "warn",
                Message = $"{m.Groups[1].Value} killed by {m.Groups[2].Value} ({m.Groups[3].Value})"
            };
        }

        var vm = VehicleDestructionRegex().Match(line);
        if (vm.Success)
        {
            return new LogEntryPayload
            {
                TimestampMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
                Source = "gamelog",
                Level = "crit",
                Message = $"Vehicle {vm.Groups[1].Value} destroyed by {vm.Groups[2].Value}"
            };
        }

        return null;
    }

    public async Task RunAsync(string logPath, CancellationToken ct)
    {
        long position = 0;
        while (!ct.IsCancellationRequested)
        {
            try
            {
                if (!File.Exists(logPath))
                {
                    await Task.Delay(3000, ct);
                    continue;
                }

                using var fs = new FileStream(logPath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
                if (position == 0 || fs.Length < position)
                    position = fs.Length; // start at tail
                fs.Seek(position, SeekOrigin.Begin);
                using var reader = new StreamReader(fs);
                while (!ct.IsCancellationRequested)
                {
                    var line = await reader.ReadLineAsync(ct);
                    if (line is null)
                    {
                        position = fs.Position;
                        await Task.Delay(500, ct);
                        if (fs.Length < position) break; // log rotated
                        continue;
                    }
                    var entry = ParseLine(line);
                    if (entry is not null) EntryParsed?.Invoke(entry);
                }
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested) { break; }
            catch { await Task.Delay(2000, ct); }
        }
    }
}
