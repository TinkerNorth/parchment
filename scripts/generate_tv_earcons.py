#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Generate deterministic 48 kHz 16-bit mono PCM WAV earcons for Android TV.

All earcons use raised-cosine 4 ms attack/release ramps to exact zero with DC
offset removal so HDMI/eARC sinks never click or pop.
"""

from __future__ import annotations

import argparse
import math
import pathlib
import struct
import wave
from collections.abc import Callable, Iterable

SAMPLE_RATE = 48_000
CHANNELS = 1
SAMPLE_WIDTH_BYTES = 2
MAX_INT16 = 32_767
RAMP_MS = 4.0
TWO_PI = 2.0 * math.pi


def _raised_cosine_envelope(index: int, total: int, ramp_samples: int) -> float:
    """Return a smooth [0, 1] envelope that hits exact 0.0 at index 0 and total-1."""
    if total <= 1:
        return 0.0
    if index == 0 or index == total - 1:
        return 0.0
    if index < ramp_samples:
        return 0.5 * (1.0 - math.cos(math.pi * index / ramp_samples))
    tail = total - 1 - index
    if tail < ramp_samples:
        return 0.5 * (1.0 - math.cos(math.pi * tail / ramp_samples))
    return 1.0


def _synthesize(
    duration_ms: float,
    generator: Callable[[float, float], float],
    peak_gain: float = 0.78,
) -> list[int]:
    """Synthesize deterministic 16-bit mono PCM samples with zero DC offset."""
    total = int(round(SAMPLE_RATE * duration_ms / 1000.0))
    ramp_samples = max(2, int(round(SAMPLE_RATE * RAMP_MS / 1000.0)))
    ramp_samples = min(ramp_samples, total // 2)
    duration_sec = total / SAMPLE_RATE

    raw: list[float] = []
    for index in range(total):
        t = index / SAMPLE_RATE
        env = _raised_cosine_envelope(index, total, ramp_samples)
        raw.append(generator(t, duration_sec) * env)

    # Remove residual DC bias on interior samples while preserving exact 0 endpoints.
    if total > 2:
        mean = sum(raw[1:-1]) / (total - 2)
        for index in range(1, total - 1):
            # Re-weight DC correction by envelope so endpoints remain exact zero.
            env = _raised_cosine_envelope(index, total, ramp_samples)
            raw[index] -= mean * env

    peak = max((abs(value) for value in raw), default=0.0)
    scale = (peak_gain * MAX_INT16 / peak) if peak > 1e-9 else 0.0
    pcm = [max(-MAX_INT16, min(MAX_INT16, int(round(value * scale)))) for value in raw]
    if pcm:
        pcm[0] = 0
        pcm[-1] = 0
    return pcm


def _focus_tick(t: float, _duration: float) -> float:
    """Soft wooden/glass damped tick (~26 ms)."""
    decay = math.exp(-t / 0.0065)
    body = math.sin(TWO_PI * 1080.0 * t)
    overtone = 0.35 * math.sin(TWO_PI * 2160.0 * t) * math.exp(-t / 0.0032)
    warmth = 0.22 * math.sin(TWO_PI * 540.0 * t)
    return (body + overtone + warmth) * decay


def _select_chime(t: float, duration: float) -> float:
    """Crisp two-note ascending confirm chime (C6 -> G6, ~65 ms)."""
    split = duration * 0.42
    note1 = math.sin(TWO_PI * 1046.50 * t) * math.exp(-t / 0.018)
    note1 += 0.20 * math.sin(TWO_PI * 2093.00 * t) * math.exp(-t / 0.010)
    if t < split:
        return note1
    t2 = t - split
    attack2 = min(1.0, t2 / 0.003)
    note2 = (
        math.sin(TWO_PI * 1567.98 * t2)
        + 0.25 * math.sin(TWO_PI * 3135.96 * t2) * math.exp(-t2 / 0.012)
    ) * math.exp(-t2 / 0.026) * attack2
    return 0.55 * note1 + note2


def _deck_like(t: float, duration: float) -> float:
    """Warm ascending major-third chime (E5 -> G#5 -> B5, ~88 ms)."""
    step1 = duration * 0.32
    step2 = duration * 0.58
    sig = math.sin(TWO_PI * 659.25 * t) * math.exp(-t / 0.032)
    if t >= step1:
        t1 = t - step1
        sig += 0.90 * math.sin(TWO_PI * 830.61 * t1) * math.exp(-t1 / 0.034) * min(1.0, t1 / 0.003)
    if t >= step2:
        t2 = t - step2
        sig += 0.75 * math.sin(TWO_PI * 987.77 * t2) * math.exp(-t2 / 0.036) * min(1.0, t2 / 0.003)
    return sig


def _deck_nope(t: float, duration: float) -> float:
    """Muted descending wooden tap (420 Hz -> 240 Hz glide, ~72 ms)."""
    # Instantaneous frequency f(t) = f0 + (f1 - f0) * (t / duration)
    f0 = 420.0
    f1 = 240.0
    phase = TWO_PI * (f0 * t + 0.5 * (f1 - f0) * (t * t) / duration)
    decay = math.exp(-t / 0.022)
    return (math.sin(phase) + 0.25 * math.sin(2.0 * phase) * math.exp(-t / 0.010)) * decay


def _deck_super(t: float, _duration: float) -> float:
    """Bright ascending triad shimmer (C6 -> E6 -> G6 -> C7, ~105 ms)."""
    notes = (
        (0.000, 1046.50, 1.00),
        (0.020, 1318.51, 0.90),
        (0.040, 1567.98, 0.85),
        (0.060, 2093.00, 0.72),
    )
    sig = 0.0
    for onset, freq, weight in notes:
        if t >= onset:
            dt = t - onset
            attack = min(1.0, dt / 0.003)
            sig += (
                weight
                * (
                    math.sin(TWO_PI * freq * dt)
                    + 0.18 * math.sin(TWO_PI * 2.0 * freq * dt) * math.exp(-dt / 0.014)
                )
                * math.exp(-dt / 0.038)
                * attack
            )
    return sig


def _deck_undo(t: float, duration: float) -> float:
    """Gentle resolution tone (G5 -> E5 -> C5, ~78 ms)."""
    step1 = duration * 0.34
    step2 = duration * 0.62
    sig = math.sin(TWO_PI * 783.99 * t) * math.exp(-t / 0.026)
    if t >= step1:
        t1 = t - step1
        sig += 0.85 * math.sin(TWO_PI * 659.25 * t1) * math.exp(-t1 / 0.028) * min(1.0, t1 / 0.003)
    if t >= step2:
        t2 = t - step2
        sig += 0.80 * math.sin(TWO_PI * 523.25 * t2) * math.exp(-t2 / 0.032) * min(1.0, t2 / 0.003)
    return sig


EARCON_SPECS: tuple[tuple[str, float, Callable[[float, float], float], float], ...] = (
    ("earcon_focus_tick.wav", 26.0, _focus_tick, 0.68),
    ("earcon_select_chime.wav", 65.0, _select_chime, 0.78),
    ("earcon_deck_like.wav", 88.0, _deck_like, 0.78),
    ("earcon_deck_nope.wav", 72.0, _deck_nope, 0.72),
    ("earcon_deck_super.wav", 105.0, _deck_super, 0.80),
    ("earcon_deck_undo.wav", 78.0, _deck_undo, 0.74),
)


def write_wav(path: pathlib.Path, samples: Iterable[int]) -> int:
    """Write 48 kHz 16-bit mono PCM WAV and return file size in bytes."""
    pcm = list(samples)
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as wav_file:
        wav_file.setnchannels(CHANNELS)
        wav_file.setsampwidth(SAMPLE_WIDTH_BYTES)
        wav_file.setframerate(SAMPLE_RATE)
        wav_file.writeframes(struct.pack(f"<{len(pcm)}h", *pcm))
    return path.stat().st_size


def generate_all(output_dir: pathlib.Path) -> dict[str, int]:
    """Generate all 6 earcon WAV assets into output_dir and return name -> byte size."""
    sizes: dict[str, int] = {}
    for filename, duration_ms, fn, gain in EARCON_SPECS:
        samples = _synthesize(duration_ms, fn, peak_gain=gain)
        sizes[filename] = write_wav(output_dir / filename, samples)
    return sizes


def main(argv: list[str] | None = None) -> int:
    repo_root = pathlib.Path(__file__).resolve().parent.parent
    default_out = repo_root / "sample" / "src" / "main" / "res" / "raw"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--output-dir",
        type=pathlib.Path,
        default=default_out,
        help=f"Directory to write WAV files (default: {default_out})",
    )
    args = parser.parse_args(argv)
    sizes = generate_all(args.output_dir)
    total = sum(sizes.values())
    for name, size in sizes.items():
        print(f"  {name}: {size:,} bytes")
    print(f"Total: {total:,} bytes ({len(sizes)} files)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
