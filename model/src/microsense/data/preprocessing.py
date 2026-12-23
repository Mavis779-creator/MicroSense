"""Leakage-aware preprocessing for participant-grouped experiments."""

from __future__ import annotations

from dataclasses import replace
from typing import Iterable, Sequence

import numpy as np

from .adapters import SequenceSegment


def fit_channel_scaler(
    segments: Iterable[SequenceSegment], train_users: Iterable[str]
) -> tuple[np.ndarray, np.ndarray]:
    """Fit per-channel mean/std on training participants only."""

    allowed = {str(u) for u in train_users}
    count = 0
    total: np.ndarray | None = None
    square_total: np.ndarray | None = None
    channels: int | None = None
    for segment in segments:
        if segment.user not in allowed:
            continue
        values = np.asarray(segment.values, dtype=np.float64)
        if channels is None:
            channels = values.shape[1]
            total = np.zeros(channels, dtype=np.float64)
            square_total = np.zeros(channels, dtype=np.float64)
        total += values.sum(axis=0)
        square_total += np.square(values).sum(axis=0)
        count += len(values)
    if count == 0 or channels is None or total is None or square_total is None:
        raise ValueError("no training samples available for scaler")
    mean = total / count
    variance = np.maximum(square_total / count - np.square(mean), 0.0)
    std = np.sqrt(variance)
    std = np.where(std < 1e-6, 1.0, std)
    return mean.astype(np.float32), std.astype(np.float32)


def apply_channel_scaler(
    segments: Iterable[SequenceSegment], mean: Sequence[float], std: Sequence[float]
) -> list[SequenceSegment]:
    """Return scaled segment copies without altering the input objects."""

    mean_array = np.asarray(mean, dtype=np.float32)
    std_array = np.asarray(std, dtype=np.float32)
    if mean_array.ndim != 1 or mean_array.shape != std_array.shape:
        raise ValueError("mean and std must be matching vectors")
    output: list[SequenceSegment] = []
    for segment in segments:
        values = (segment.values - mean_array) / std_array
        output.append(replace(segment, values=values.astype(np.float32, copy=False)))
    return output


def participant_split(
    users: Iterable[str],
    *,
    seed: int = 42,
    train_fraction: float = 0.70,
    val_fraction: float = 0.15,
) -> dict[str, list[str]]:
    """Create deterministic participant-disjoint train/validation/test sets."""

    unique = sorted({str(u) for u in users})
    n = len(unique)
    if n < 3:
        raise ValueError("at least three participants are required for a grouped split")
    if not (0.0 < train_fraction < 1.0 and 0.0 < val_fraction < 1.0):
        raise ValueError("fractions must be between zero and one")
    if train_fraction + val_fraction >= 1.0:
        raise ValueError("train_fraction + val_fraction must be below one")
    rng = np.random.default_rng(seed)
    shuffled = [unique[i] for i in rng.permutation(n)]
    n_train = max(1, int(np.floor(n * train_fraction)))
    n_val = max(1, int(np.floor(n * val_fraction)))
    if n_train + n_val >= n:
        n_train = n - 2
        n_val = 1
    result = {
        "train": shuffled[:n_train],
        "val": shuffled[n_train : n_train + n_val],
        "test": shuffled[n_train + n_val :],
    }
    assert not (set(result["train"]) & set(result["val"]))
    assert not (set(result["train"]) & set(result["test"]))
    assert not (set(result["val"]) & set(result["test"]))
    return result


def resample_values(values: np.ndarray, source_hz: float, target_hz: float) -> np.ndarray:
    """Linearly resample a channel-last signal for cross-device adaptation."""

    array = np.asarray(values, dtype=np.float32)
    if array.ndim != 2:
        raise ValueError("values must have shape [time, channels]")
    if source_hz <= 0 or target_hz <= 0:
        raise ValueError("sampling rates must be positive")
    if abs(source_hz - target_hz) < 1e-9 or len(array) == 0:
        return array.copy()
    new_length = max(1, int(round(len(array) * target_hz / source_hz)))
    old_axis = np.arange(len(array), dtype=np.float64) / source_hz
    new_axis = np.arange(new_length, dtype=np.float64) / target_hz
    output = np.empty((new_length, array.shape[1]), dtype=np.float32)
    for channel in range(array.shape[1]):
        output[:, channel] = np.interp(new_axis, old_axis, array[:, channel])
    return output

