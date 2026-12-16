# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy>=2", "scipy>=1.13", "soundfile>=0.13", "pyloudnorm>=0.1.1"]
# ///
"""Makes BattWatch's bundled alert sounds into app/src/main/res/raw (#223).

Six sounds are made here from scratch. Nine come from Kenney's CC0 packs: unzip Interface Sounds, Digital Audio and Music Jingles from kenney.nl into one
folder and pass it with --kenney. Without it, only the six made sounds are rebuilt. Every sound ends up mono, 44.1 kHz, at most 2 s, at -16 LUFS with peaks
under -1 dBFS, so no sound in the list is louder than the others.

Usage: uv run tools/sounds/make_sounds.py [--kenney DIR] [--out DIR]
"""
import argparse
from pathlib import Path

import numpy as np
import pyloudnorm as pyln
import soundfile as sf
from scipy.signal import fftconvolve

SAMPLE_RATE = 44100
TARGET_LUFS = -16.0
PEAK_CEILING_DB = -1.0
MAX_SECONDS = 2.0
RAW_DIR = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "res" / "raw"

# Struck-instrument voices: (frequency ratio, amplitude, decay time constant in seconds) per partial.
GLASS = [(1.0, 1.0, 0.7), (2.32, 0.38, 0.35), (4.25, 0.18, 0.18), (6.63, 0.08, 0.1)]
MARIMBA = [(1.0, 1.0, 0.32), (3.93, 0.3, 0.07), (9.2, 0.1, 0.025)]
WOOD = [(1.0, 1.0, 0.09), (2.7, 0.35, 0.04), (5.1, 0.15, 0.02)]


def midi(note):
    return 440.0 * 2 ** ((note - 69) / 12)


def axis(seconds):
    return np.arange(int(seconds * SAMPLE_RATE)) / SAMPLE_RATE


def struck(rng, freq, partials, seconds, attack=0.0015):
    t = axis(seconds)
    out = np.zeros_like(t)
    for ratio, amp, tau in partials:
        if freq * ratio < SAMPLE_RATE * 0.45:
            out += amp * np.sin(2 * np.pi * freq * ratio * t + rng.uniform(0, 2 * np.pi)) * np.exp(-t / tau)
    return out * np.clip(t / attack, 0, 1)


def fm_bell(freq, seconds, ratio=1.4, index=2.2, tau=0.7, index_tau=0.25):
    t = axis(seconds)
    mod = index * np.exp(-t / index_tau) * np.sin(2 * np.pi * freq * ratio * t)
    return np.sin(2 * np.pi * freq * t + mod) * np.exp(-t / tau) * np.clip(t / 0.001, 0, 1)


def beep(freq, seconds, harmonics=(1, 3, 5, 7), attack=0.004, release=0.012):
    """A gated tone. Odd harmonics give it the square-ish edge of an alarm beeper."""
    t = axis(seconds)
    out = sum(np.sin(2 * np.pi * freq * h * t) / h for h in harmonics if freq * h < SAMPLE_RATE * 0.45)
    gate = np.minimum(np.clip(t / attack, 0, 1), np.clip((seconds - t) / release, 0, 1))
    return out * gate


def pop(freq, seconds=0.09, glide=0.7):
    """A bubble pop: a sine that jumps up in pitch as it dies away."""
    t = axis(seconds)
    f = freq * (1 + glide * (1 - np.exp(-t / 0.012)))
    phase = 2 * np.pi * np.cumsum(f) / SAMPLE_RATE
    return np.sin(phase) * np.exp(-t / 0.03) * np.clip(t / 0.001, 0, 1)


def mix(events, seconds):
    """Lay (start in seconds, signal, gain) notes on one track. Each note fades over its last 40 ms: one cut off while still ringing clicks."""
    out = np.zeros(int(seconds * SAMPLE_RATE))
    for start, signal, gain in events:
        i = int(start * SAMPLE_RATE)
        end = min(len(out), i + len(signal))
        piece = signal[: end - i].copy()
        fade = min(len(piece), int(0.04 * SAMPLE_RATE))
        piece[-fade:] *= np.linspace(1, 0, fade) ** 2
        out[i:end] += gain * piece
    return out


def room(rng, signal, wet=0.14, tail=0.6, tau=0.18):
    """A small, dark room, so the dry tones don't sound clinical."""
    t = axis(tail)
    ir = rng.standard_normal(len(t)) * np.exp(-t / tau)
    ir = np.convolve(ir, np.ones(24) / 24, mode="same")
    ir /= np.sqrt(np.sum(ir ** 2))
    return (1 - wet) * signal + wet * fftconvolve(signal, ir)[: len(signal)]


def clashing_strikes(rng):
    a, b = fm_bell(midi(96), 0.6, index=3.0, tau=0.35), fm_bell(midi(90), 0.6, index=3.0, tau=0.35)
    return room(rng, mix([(0, a, 1), (0.16, b, 1), (0.42, a, 1), (0.58, b, 1)], 1.3))


def hi_lo_alarm(_rng):
    high, low = beep(midi(95), 0.11, (1, 3)), beep(midi(88), 0.11, (1, 3))
    return mix([(i * 0.12, high if i % 2 == 0 else low, 1) for i in range(8)], 1.05)


def knock_knock(rng):
    knock = struck(rng, midi(81), WOOD, 0.3)
    return room(rng, mix([(0, knock, 1), (0.14, knock, 0.85)], 0.6), wet=0.1)


def double_pop(rng):
    return room(rng, mix([(0, pop(midi(84)), 1), (0.12, pop(midi(79)), 1)], 0.4), wet=0.1)


def ding_dong_up(rng):
    return room(rng, mix([(0, struck(rng, midi(79), MARIMBA, 0.9), 1), (0.17, struck(rng, midi(86), MARIMBA, 0.9), 1)], 1.2))


def sparkle(rng):
    notes = [midi(n) for n in (84, 88, 91, 96, 100)]
    return room(rng, mix([(i * 0.055, struck(rng, f, GLASS, 1.0), 0.8) for i, f in enumerate(notes)], 1.4), wet=0.22)


# The six made sounds. The seed fixes the random partial phases and room, so a rebuild gives the same sound.
SYNTHESISED_SOUNDS = [
    ("sound_clashing_strikes", 1, clashing_strikes),
    ("sound_knock_knock", 2, knock_knock),
    ("sound_ding_dong_up", 3, ding_dong_up),
    ("sound_sparkle", 4, sparkle),
    ("sound_hi_lo_alarm", 5, hi_lo_alarm),
    ("sound_double_pop", 6, double_pop),
]

# The nine Kenney sounds: (raw name, the pack's file name, times played, seconds between starts). The tiny ones play more than once to be noticed.
KENNEY_SOUNDS = [
    ("sound_error_blips", "error_001", 3, 0.22),
    ("sound_falling_zaps", "highDown", 2, 0.45),
    ("sound_three_tone_zap", "zapThreeToneDown", 1, 0),
    ("sound_glass_clinks", "glass_001", 2, 0.2),
    ("sound_low_question", "question_002", 1, 0),
    ("sound_pizzicato_fall", "jingles_PIZZI05", 1, 0),
    ("sound_confirm_rise", "confirmation_002", 1, 0),
    ("sound_confirm_chime", "confirmation_004", 1, 0),
    ("sound_pizzicato_climb", "jingles_PIZZI02", 1, 0),
]


def finish(signal):
    """Trim the silent tail, match loudness, and keep peaks under the ceiling."""
    signal = signal[: int(MAX_SECONDS * SAMPLE_RATE)]
    signal = signal - np.mean(signal)
    loud = np.nonzero(np.abs(signal) > np.max(np.abs(signal)) * 10 ** (-60 / 20))[0]
    signal = signal[: loud[-1] + 1] if len(loud) else signal
    fade = min(len(signal), int(0.03 * SAMPLE_RATE))
    signal[-fade:] *= np.linspace(1, 0, fade)
    # Short sounds are padded to 0.5 s so the meter has enough blocks to measure them.
    padded = np.concatenate([signal, np.zeros(max(0, int(0.5 * SAMPLE_RATE) - len(signal)))])
    signal = signal * 10 ** ((TARGET_LUFS - pyln.Meter(SAMPLE_RATE, block_size=0.2).integrated_loudness(padded)) / 20)
    if 20 * np.log10(np.max(np.abs(signal))) > PEAK_CEILING_DB:
        # Soft-limit rather than turn the whole sound down, so loudness stays matched.
        ceiling = 10 ** (PEAK_CEILING_DB / 20)
        signal = ceiling * np.tanh(signal / ceiling)
    return signal


def kenney_sound(packs, stem, times, gap):
    hits = [p for p in packs.rglob("*") if p.stem == stem and p.suffix.lower() in (".ogg", ".wav")]
    if len(hits) != 1:
        raise SystemExit(f"{stem}: expected one file under {packs}, found {len(hits)}")
    samples, rate = sf.read(hits[0])
    if samples.ndim > 1:
        samples = samples.mean(axis=1)
    if rate != SAMPLE_RATE:
        raise SystemExit(f"{hits[0]}: {rate} Hz, expected {SAMPLE_RATE}")
    lead = np.nonzero(np.abs(samples) > np.max(np.abs(samples)) * 10 ** (-50 / 20))[0]
    samples = samples[lead[0]:]
    out = np.zeros(int(gap * (times - 1) * SAMPLE_RATE) + len(samples))
    for i in range(times):
        start = int(i * gap * SAMPLE_RATE)
        out[start:start + len(samples)] += samples
    return out


def write(out_dir, name, signal):
    path = out_dir / f"{name}.ogg"
    sf.write(path, signal.astype(np.float32), SAMPLE_RATE, format="OGG", subtype="VORBIS")
    decoded, _ = sf.read(path)
    print(f"{name:24} {len(decoded) / SAMPLE_RATE:5.2f} s  peak {20 * np.log10(np.max(np.abs(decoded))):5.1f} dBFS  {path.stat().st_size:6} bytes")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--kenney", type=Path, help="folder holding the unzipped Kenney Interface Sounds and Digital Audio packs")
    parser.add_argument("--out", type=Path, default=RAW_DIR, help="where the .ogg files go (default: the app's res/raw)")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    for name, seed, make in SYNTHESISED_SOUNDS:
        write(args.out, name, finish(make(np.random.default_rng(seed))))
    if args.kenney:
        for name, stem, times, gap in KENNEY_SOUNDS:
            write(args.out, name, finish(kenney_sound(args.kenney, stem, times, gap)))


if __name__ == "__main__":
    main()
