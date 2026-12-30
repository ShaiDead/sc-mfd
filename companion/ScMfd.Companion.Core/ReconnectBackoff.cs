namespace ScMfd.Companion.Core;

public sealed class ReconnectBackoff
{
    private int _failures;
    public static readonly TimeSpan Maximum = TimeSpan.FromSeconds(30);

    public TimeSpan NextDelay()
    {
        int seconds = Math.Min((int)Maximum.TotalSeconds, 1 << Math.Min(_failures, 5));
        if (_failures < 5) _failures++;
        return TimeSpan.FromSeconds(seconds);
    }

    public void Reset() => _failures = 0;
}
