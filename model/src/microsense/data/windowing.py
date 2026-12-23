"""Sliding windows kept within a single participant and activity run."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Iterable, Mapping

import numpy as np

from .adapters import SequenceSegment


@dataclass
class WindowSet:
    """Model-ready tensors stored as float32 NumPy arrays.

    ``X`` is channel-last: ``[windows, time, channels]``.
    """

    X: np.ndarray
    y: np.ndarray
    users: np.ndarray
    segment_ids: np.ndarray
    starts: np.ndarray
    label_names: list[str]

    def __len__(self) -> int:
        return int(len(self.y))

    def class_counts(self) -> dict[str, int]:
        counts = np.bincount(self.y, minlength=len(self.label_names))
        return {label: int(counts[i]) for i, label in enumerate(self.label_names)}


def make_windows(
    segments: Iterable[SequenceSegment],
    label_to_index: Mapping[str, int],
    *,
    window_size: int,
    hop_size: int,
    allowed_users: Iterable[str] | None = None,
) -> WindowSet:
    """Cut windows without crossing participant, activity or run boundaries."""

    if window_size < 2 or hop_size < 1:
        raise ValueError("invalid window or hop size")
    allowed = None if allowed_users is None else {str(u) for u in allowed_users}
    xs: list[np.ndarray] = []
    ys: list[int] = []
    users: list[str] = []
    segment_ids: list[str] = []
    starts: list[int] = []
    label_names = list(label_to_index.keys())

    for segment in segments:
        if allowed is not None and segment.user not in allowed:
            continue
        if segment.activity not in label_to_index:
            continue
        values = np.asarray(segment.values, dtype=np.float32)
        if values.ndim != 2:
            raise ValueError(f"segment {segment.segment_id} is not two-dimensional")
        if len(values) < window_size:
            continue
        label = int(label_to_index[segment.activity])
        for start in range(0, len(values) - window_size + 1, hop_size):
            xs.append(values[start : start + window_size])
            ys.append(label)
            users.append(segment.user)
            segment_ids.append(segment.segment_id)
            starts.append(start)

    if not xs:
        raise ValueError("no windows could be constructed; check lengths, users and labels")
    X = np.stack(xs).astype(np.float32, copy=False)
    return WindowSet(
        X=X,
        y=np.asarray(ys, dtype=np.int64),
        users=np.asarray(users),
        segment_ids=np.asarray(segment_ids),
        starts=np.asarray(starts, dtype=np.int64),
        label_names=label_names,
    )

