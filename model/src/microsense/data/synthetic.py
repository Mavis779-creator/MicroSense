"""Deterministic synthetic signals for smoke tests and interface demonstrations.

These waveforms verify code paths only. They are not a substitute for the
public datasets or target-device recordings and are never used for reported
accuracy on real tasks.
"""

from __future__ import annotations

import numpy as np

from ..config import CANONICAL_CHANNELS
from .adapters import LoadedDataset, SequenceSegment


MOTION_LABELS = ("still", "tap", "swipe", "typing", "other")
HABIT_LABELS = (
    "staying_still",
    "nail_biting",
    "face_touch",
    "eating",
    "smoking",
    "hand_tapping",
)


def _waveform(label: str, t: np.ndarray, rng: np.random.Generator) -> np.ndarray:
    n = len(t)
    accel = np.zeros((n, 3), dtype=np.float64)
    gyro = np.zeros((n, 3), dtype=np.float64)
    gain = float(rng.uniform(0.86, 1.14))
    phase = float(rng.uniform(0, 2 * np.pi))

    if label in {"still", "staying_still"}:
        accel[:, 0] = 0.09 * np.sin(2 * np.pi * 0.08 * t + phase)
        accel[:, 1] = -0.07 * np.cos(2 * np.pi * 0.06 * t)
        gyro[:] = 0.01 * np.sin(2 * np.pi * 0.05 * t[:, None])
    elif label == "tap":
        phase_time = (t + 0.13) % 0.50
        pulse = np.exp(-((phase_time - 0.05) / 0.028) ** 2)
        accel[:, 0] = 1.8 * pulse
        accel[:, 1] = -1.1 * pulse
        gyro[:, 2] = 0.6 * pulse
    elif label == "swipe":
        accel[:, 0] = 0.85 * np.sin(2 * np.pi * 0.85 * t + phase)
        accel[:, 1] = 0.52 * np.cos(2 * np.pi * 0.85 * t + phase)
        gyro[:, 2] = 1.45 * np.sin(2 * np.pi * 0.85 * t + phase)
        gyro[:, 0] = 0.35 * np.cos(2 * np.pi * 0.85 * t)
    elif label == "typing":
        phase_time = (t + 0.071) % 0.125
        pulse = np.exp(-phase_time / 0.018) * (phase_time < 0.07)
        accel[:, 0] = 0.65 * pulse * np.sin(2 * np.pi * 14 * t + phase)
        accel[:, 1] = -0.48 * pulse
        gyro[:, 0] = 2.0 * pulse * np.cos(2 * np.pi * 9 * t + phase)
        gyro[:, 2] = 0.9 * pulse * np.sin(2 * np.pi * 7 * t)
    elif label == "other":
        accel[:, 0] = 0.48 * np.sin(2 * np.pi * 0.32 * t + phase)
        accel[:, 2] = 0.62 * np.cos(2 * np.pi * 0.32 * t)
        gyro[:, 1] = 0.55 * np.sin(2 * np.pi * 1.65 * t + phase)
        gyro[:, 2] = 0.32 * np.cos(2 * np.pi * 0.55 * t)
    elif label == "nail_biting":
        phase_time = (t + 0.043) % 0.23
        pulse = np.exp(-((phase_time - 0.055) / 0.035) ** 2)
        accel[:, 0] = 0.36 * pulse * np.sin(2 * np.pi * 13 * t + phase)
        accel[:, 1] = -0.27 * pulse
        gyro[:, 1] = 0.82 * pulse * np.sin(2 * np.pi * 11 * t + phase)
        gyro[:, 2] = 0.46 * pulse * np.cos(2 * np.pi * 8 * t)
    elif label == "face_touch":
        accel[:, 0] = 0.55 * np.sin(2 * np.pi * 0.46 * t + phase)
        accel[:, 1] = 0.38 * np.cos(2 * np.pi * 0.46 * t)
        gyro[:, 1] = 0.72 * np.sin(2 * np.pi * 0.46 * t + phase)
        gyro[:, 2] = 0.32 * np.cos(2 * np.pi * 0.23 * t)
    elif label == "eating":
        accel[:, 0] = 0.78 * np.sin(2 * np.pi * 1.15 * t + phase)
        accel[:, 2] = 0.54 * np.cos(2 * np.pi * 1.15 * t + phase)
        gyro[:, 1] = 1.02 * np.sin(2 * np.pi * 1.15 * t)
        gyro[:, 0] = 0.28 * np.cos(2 * np.pi * 2.30 * t)
    elif label == "smoking":
        accel[:, 1] = 0.52 * np.sign(np.sin(2 * np.pi * 0.36 * t + phase))
        accel[:, 2] = 0.44 * np.cos(2 * np.pi * 0.36 * t + phase)
        gyro[:, 1] = 0.95 * np.sign(np.sin(2 * np.pi * 0.36 * t + phase))
        gyro[:, 2] = 0.31 * np.cos(2 * np.pi * 0.72 * t)
    elif label == "hand_tapping":
        phase_time = (t + 0.09) % 0.42
        pulse = np.exp(-((phase_time - 0.045) / 0.023) ** 2)
        accel[:, 2] = 1.55 * pulse
        accel[:, 1] = 0.62 * pulse
        gyro[:, 0] = 1.12 * pulse
        gyro[:, 1] = -0.52 * pulse
    else:
        raise ValueError(f"unknown synthetic label: {label}")

    accel *= gain
    gyro *= gain
    # A shared gravity-like DC term is deliberately similar across classes.
    accel[:, 2] += 1.0 + 0.08 * float(rng.uniform(-1, 1))
    signal = np.concatenate([accel, gyro], axis=1)
    noise_scale = np.array([0.035, 0.035, 0.07, 0.025, 0.025, 0.035])
    signal += rng.normal(0.0, noise_scale, size=signal.shape)
    return signal.astype(np.float32)


def make_synthetic_dataset(
    task: str = "habit",
    *,
    seed: int = 7,
    participants: int = 6,
    repeats: int = 2,
    duration_seconds: float = 8.0,
    sampling_rate: float = 50.0,
) -> LoadedDataset:
    if task not in {"motion", "habit"}:
        raise ValueError("task must be 'motion' or 'habit'")
    if participants < 3 or repeats < 1 or duration_seconds <= 0:
        raise ValueError("invalid synthetic data configuration")
    labels = list(MOTION_LABELS if task == "motion" else HABIT_LABELS)
    rng = np.random.default_rng(seed)
    n = int(round(duration_seconds * sampling_rate))
    t = np.arange(n, dtype=np.float64) / sampling_rate
    segments: list[SequenceSegment] = []
    for participant in range(1, participants + 1):
        for label in labels:
            for repeat in range(repeats):
                values = _waveform(label, t, rng)
                segments.append(
                    SequenceSegment(
                        user=str(participant),
                        activity=label,
                        values=values,
                        sampling_rate=sampling_rate,
                        segment_id=f"synthetic:{task}:u{participant}:{label}:{repeat + 1}",
                        timestamp_reliable=True,
                    )
                )
    rows = sum(len(s.values) for s in segments)
    audit = {
        "dataset": f"synthetic_{task}",
        "source_rows": rows,
        "usable_rows": rows,
        "participants": [str(i) for i in range(1, participants + 1)],
        "participant_count": participants,
        "labels": labels,
        "segment_count": len(segments),
        "sampling_rate_hz": sampling_rate,
        "channels": list(CANONICAL_CHANNELS),
        "notes": ["Synthetic waveforms for engineering smoke tests only; not real human data."],
    }
    return LoadedDataset(f"synthetic_{task}", segments, labels, sampling_rate, audit)

