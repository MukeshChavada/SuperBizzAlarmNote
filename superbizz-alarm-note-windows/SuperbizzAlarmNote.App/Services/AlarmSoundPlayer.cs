using System.IO;
using System.Media;
using System.Speech.Synthesis;
using SuperbizzAlarmNote.Core.Models;

namespace SuperbizzAlarmNote.App.Services;

/// <summary>
/// Plays self-contained synthesized chime/alarm tones and optional Windows Voice TTS
/// without depending on external audio files.
/// </summary>
public sealed class AlarmSoundPlayer : IDisposable
{
    private SoundPlayer? _player;
    private MemoryStream? _waveStream;
    private SpeechSynthesizer? _tts;

    public void Play(AlertMode mode, string title, string note, bool recordingSafeMode)
    {
        Stop();

        if (recordingSafeMode || mode == AlertMode.VisualSilent)
        {
            return;
        }

        if (mode == AlertMode.VoiceTts)
        {
            SpeakAloud(title, note);
            return;
        }

        try
        {
            bool loop = mode == AlertMode.PersistentAlarm;
            byte[] wavBytes = BuildChimeWav(loud: loop);
            _waveStream = new MemoryStream(wavBytes);
            _player = new SoundPlayer(_waveStream);
            if (loop)
            {
                _player.PlayLooping();
            }
            else
            {
                _player.Play();
            }
        }
        catch
        {
            SystemSounds.Exclamation.Play();
        }
    }

    private void SpeakAloud(string title, string note)
    {
        try
        {
            _tts = new SpeechSynthesizer();
            _tts.SetOutputToDefaultAudioDevice();
            string spoken = string.IsNullOrWhiteSpace(note)
                ? $"Work reminder: {title}."
                : $"Work reminder: {title}. {note}";
            _tts.SpeakAsync(spoken);
        }
        catch
        {
            SystemSounds.Asterisk.Play();
        }
    }

    public void Stop()
    {
        try { _player?.Stop(); } catch { }
        _player?.Dispose();
        _player = null;

        _waveStream?.Dispose();
        _waveStream = null;

        try { _tts?.SpeakAsyncCancelAll(); } catch { }
        _tts?.Dispose();
        _tts = null;
    }

    public void Dispose() => Stop();

    private static byte[] BuildChimeWav(bool loud)
    {
        const int sampleRate = 22050;
        const double durationSec = 1.1;
        int sampleCount = (int)(sampleRate * durationSec);
        short[] samples = new short[sampleCount];
        double amplitude = loud ? 16000 : 10000;

        for (int i = 0; i < sampleCount; i++)
        {
            double t = i / (double)sampleRate;
            // Two-note pleasant rising chime: C5 (523.25Hz) -> E5 (659.25Hz) -> G5 (783.99Hz)
            double freq = t < 0.30 ? 523.25 : (t < 0.60 ? 659.25 : 783.99);
            double localT = t % 0.30;
            double envelope = Math.Exp(-localT * 5.0);
            double wave = Math.Sin(2.0 * Math.PI * freq * t);
            samples[i] = (short)(amplitude * envelope * wave);
        }

        using var ms = new MemoryStream();
        using var bw = new BinaryWriter(ms);
        int dataBytes = samples.Length * 2;

        bw.Write("RIFF"u8);
        bw.Write(36 + dataBytes);
        bw.Write("WAVE"u8);
        bw.Write("fmt "u8);
        bw.Write(16);
        bw.Write((short)1); // PCM
        bw.Write((short)1); // Mono
        bw.Write(sampleRate);
        bw.Write(sampleRate * 2);
        bw.Write((short)2);
        bw.Write((short)16);
        bw.Write("data"u8);
        bw.Write(dataBytes);
        foreach (var s in samples)
        {
            bw.Write(s);
        }
        bw.Flush();
        return ms.ToArray();
    }
}
