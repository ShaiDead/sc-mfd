using System.Media;
using ScMfd.Companion.Core;

namespace ScMfd.Companion;

internal sealed class PcSoundPlayer : IDisposable
{
    private SoundPlayer? _player;
    private MemoryStream? _stream;
    private bool _playingAutomatic;
    private PcAlertKind _kind;

    public PcAlertKind CurrentAutomatic => _playingAutomatic ? _kind : PcAlertKind.None;

    // All calls are serialized by MainForm's sound lock.
    public void Play(PcAlertKind kind, int volume, PcAlertSoundMode mode = PcAlertSoundMode.Voice, bool test = false)
    {
        Stop();
        if (volume <= 0 || kind == PcAlertKind.None) return;
        try
        {
            _stream = new MemoryStream(PcAlertVoiceAudio.CreateWav(kind, volume, mode), writable: false);
            _player = new SoundPlayer(_stream);
            _player.Load();
            _player.Play();
            _playingAutomatic = !test;
            _kind = kind;
        }
        catch
        {
            Stop();
            throw;
        }
    }

    public void StopAutomatic()
    {
        if (_playingAutomatic) Stop();
    }

    public void Stop()
    {
        try { _player?.Stop(); } catch { /* Audio device may have been removed. */ }
        try { _player?.Dispose(); } catch { }
        _stream?.Dispose();
        _player = null;
        _stream = null;
        _playingAutomatic = false;
    }

    public void Dispose() => Stop();
}
