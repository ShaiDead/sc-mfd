#!/usr/bin/env python3
"""
Rebuild the SC MFD PC companion voice callouts (reproducible).

Pipeline per callout:
  1. Piper TTS (rhasspy/piper 2023.11.14-2) with voice en_US-ljspeech-medium
     (MIT model, trained on the public-domain LJ Speech dataset).
  2. Subtle female ship-computer effect:
       - trim leading/trailing silence
       - high-pass 200 Hz, low-pass 7.5 kHz (band-limited intercom tone)
       - gentle presence boost (+2.5 dB at 3 kHz)
       - light chorus (short delays, shallow depth)
       - very short room (two early reflections, low decay)
  3. Peak control so linear loudness normalization can reach the target:
     light compression, then a lookahead peak limiter. Short callouts have a
     high peak-to-loudness ratio, so without this step linear loudnorm stops
     at the true-peak ceiling several LU below -16 LUFS.
  4. Two-pass EBU R128 loudness normalization to -16 LUFS integrated,
     true peak <= -1.5 dBTP (ffmpeg loudnorm, linear mode).
  5. Output 22,050 Hz, mono, 16-bit PCM WAV.

Usage:
  python3 tools/voice/build_voice_alerts.py --piper /path/to/piper --model /path/to/en_US-ljspeech-medium.onnx

Requires ffmpeg/ffprobe on PATH. Output goes to
companion/ScMfd.Companion.Core/VoiceAlerts/ (embedded in the companion).
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile

CALLOUTS = {
    "hp_warning": "Warning. Health low.",
    "hp_critical": "Critical. Health critical.",
    "crimestat_changed": "Alert. Crime stat updated.",
    "armistice_entered": "Entering armistice zone.",
    "armistice_left": "Leaving armistice zone.",
    "quantum_arrival": "Quantum travel complete.",
    "landing_gear_up": "Warning. Landing gear retracted.",
}

EFFECT = ",".join([
    "silenceremove=start_periods=1:start_threshold=-45dB",
    "areverse",
    "silenceremove=start_periods=1:start_threshold=-45dB",
    "areverse",
    "highpass=f=200:poles=2",
    "lowpass=f=7500:poles=2",
    "equalizer=f=3000:t=q:w=1.0:g=2.5",
    "chorus=0.7:0.9:45|60:0.25|0.2:0.25|0.3:2|1.6",
    "aecho=0.85:0.6:23|41:0.16|0.08",
])

PEAK_CONTROL = ",".join([
    "acompressor=threshold=-26dB:ratio=4:attack=3:release=60",
    "volume=18dB",
    "alimiter=limit=0.5:attack=1:release=40:level=false:asc=1",
])

TARGET_I = -16.0
TARGET_TP = -1.5
TARGET_LRA = 7.0

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_OUT = os.path.join(ROOT, "companion", "ScMfd.Companion.Core", "VoiceAlerts")


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, capture_output=True, text=True, **kw)


def loudnorm_measure(path):
    p = subprocess.run(
        ["ffmpeg", "-hide_banner", "-nostats", "-i", path, "-af",
         f"loudnorm=I={TARGET_I}:TP={TARGET_TP}:LRA={TARGET_LRA}:print_format=json",
         "-f", "null", "-"],
        check=True, capture_output=True, text=True)
    start = p.stderr.rfind("{")
    end = p.stderr.rfind("}")
    return json.loads(p.stderr[start:end + 1])


def ebur128(path):
    p = subprocess.run(
        ["ffmpeg", "-hide_banner", "-nostats", "-i", path, "-af", "ebur128=peak=true", "-f", "null", "-"],
        check=True, capture_output=True, text=True)
    tail = p.stderr[p.stderr.rfind("Summary:"):]
    i = float(re.search(r"I:\s+(-?[\d.]+) LUFS", tail).group(1))
    tp = float(re.search(r"Peak:\s+(-?[\d.]+) dBFS", tail).group(1))
    return i, tp


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--piper", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--raw-dir", help="reuse existing <name>_raw.wav files instead of running Piper")
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    report = []
    with tempfile.TemporaryDirectory() as tmp:
        for name, text in CALLOUTS.items():
            raw = os.path.join(args.raw_dir or tmp, f"{name}_raw.wav")
            if not (args.raw_dir and os.path.exists(raw)):
                run([args.piper, "--model", args.model, "--length_scale", "0.94",
                     "--noise_scale", "0.55", "--output_file", raw], input=text + "\n")
            fx = os.path.join(tmp, f"{name}_fx.wav")
            run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", raw,
                 "-af", EFFECT + "," + PEAK_CONTROL, "-ac", "1", "-c:a", "pcm_f32le", fx])

            m = loudnorm_measure(fx)
            dst = os.path.join(args.out, f"{name}.wav")
            ln = (f"loudnorm=I={TARGET_I}:TP={TARGET_TP}:LRA={TARGET_LRA}"
                  f":measured_I={m['input_i']}:measured_TP={m['input_tp']}"
                  f":measured_LRA={m['input_lra']}:measured_thresh={m['input_thresh']}"
                  f":offset={m['target_offset']}:linear=true:print_format=json")
            run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", fx, "-af", ln,
                 "-ar", "22050", "-ac", "1", "-c:a", "pcm_s16le", dst])
            i, tp = ebur128(dst)
            report.append((name, i, tp))

    print(f"{'file':24s} {'LUFS-I':>8s} {'TP dBTP':>8s}")
    ok = True
    for name, i, tp in report:
        flag = "" if (abs(i - TARGET_I) <= 1.0 and tp <= TARGET_TP) else "  <-- out of target"
        ok = ok and not flag
        print(f"{name + '.wav':24s} {i:8.1f} {tp:8.1f}{flag}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
