"""Window-level inference, gating, temporal smoothing and alert cooldown."""

from __future__ import annotations

from collections import deque
from dataclasses import asdict, dataclass
from typing import Iterable

import numpy as np
import torch
from torch import nn

from ..config import SignalSpec


@dataclass
class Decision:
    window_index: int
    label: str
    confidence: float
    gate_probability: float
    accepted: bool
    reason: str
    probabilities: dict[str, float]

    def to_dict(self) -> dict:
        return asdict(self)


@dataclass
class Trigger:
    window_index: int
    label: str
    confidence: float
    elapsed_seconds: float

    def to_dict(self) -> dict:
        return asdict(self)


class RealtimeDetector:
    """Stateful detector operating on 50 Hz-like one-sample-at-a-time input.

    This is device-independent reference logic. It does not claim that an
    OPPO watch can run the model or deliver notifications without a hardware
    integration test.
    """

    def __init__(
        self,
        model: nn.Module,
        labels: list[str],
        spec: SignalSpec,
        mean: Iterable[float],
        std: Iterable[float],
        *,
        gate_threshold: float = 0.50,
        class_thresholds: dict[str, float] | None = None,
        alert_labels: Iterable[str] = ("nail_biting",),
        required_consecutive: int = 3,
        cooldown_seconds: float = 300.0,
    ) -> None:
        self.model = model.eval()
        self.labels = list(labels)
        self.spec = spec
        self.mean = np.asarray(mean, dtype=np.float32)
        self.std = np.asarray(std, dtype=np.float32)
        if self.mean.shape != (spec.input_channels,) or self.std.shape != self.mean.shape:
            raise ValueError("scaler shape does not match signal spec")
        if not (0.0 <= gate_threshold <= 1.0):
            raise ValueError("gate_threshold must be in [0, 1]")
        self.gate_threshold = float(gate_threshold)
        self.class_thresholds = {
            label: float((class_thresholds or {}).get(label, 0.50)) for label in self.labels
        }
        self.alert_labels = {label for label in alert_labels if label in self.labels}
        self.required_consecutive = max(1, int(required_consecutive))
        self.cooldown_seconds = max(0.0, float(cooldown_seconds))
        self._buffer: deque[np.ndarray] = deque(maxlen=spec.window_size)
        self._samples_seen = 0
        self._window_index = -1
        self._pending_label: str | None = None
        self._pending_count = 0
        self._last_trigger_seconds: float | None = None

    def reset(self) -> None:
        self._buffer.clear()
        self._samples_seen = 0
        self._window_index = -1
        self._pending_label = None
        self._pending_count = 0
        self._last_trigger_seconds = None

    def set_class_threshold(self, label: str, threshold: float) -> None:
        if label not in self.class_thresholds:
            raise KeyError(label)
        if not 0.0 <= threshold <= 1.0:
            raise ValueError("threshold must be in [0, 1]")
        self.class_thresholds[label] = float(threshold)

    @torch.no_grad()
    def predict_windows(self, windows: np.ndarray) -> list[Decision]:
        """Classify a batch of already aligned, raw channel-last windows."""

        array = np.asarray(windows, dtype=np.float32)
        if array.ndim == 2:
            array = array[None, ...]
        expected = (self.spec.window_size, self.spec.input_channels)
        if array.ndim != 3 or array.shape[1:] != expected:
            raise ValueError(f"expected [batch, {expected[0]}, {expected[1]}], got {array.shape}")
        normalized = (array - self.mean) / self.std
        was_training = self.model.training
        self.model.eval()
        output = self.model(torch.from_numpy(np.ascontiguousarray(normalized)))
        activity = torch.softmax(output["activity_logits"], dim=-1).cpu().numpy()
        if "gate_logits" in output:
            gate = torch.softmax(output["gate_logits"], dim=-1)[:, 1].cpu().numpy()
        else:
            gate = np.ones(len(activity), dtype=np.float32)
        decisions: list[Decision] = []
        for index in range(len(activity)):
            top = int(activity[index].argmax())
            label = self.labels[top]
            confidence = float(activity[index, top])
            gate_probability = float(gate[index])
            gate_ok = gate_probability >= self.gate_threshold
            class_ok = confidence >= self.class_thresholds[label]
            reason = "ok" if gate_ok and class_ok else ("gate" if not gate_ok else "confidence")
            decisions.append(
                Decision(
                    window_index=index,
                    label=label,
                    confidence=confidence,
                    gate_probability=gate_probability,
                    accepted=gate_ok and class_ok,
                    reason=reason,
                    probabilities={
                        name: float(activity[index, i]) for i, name in enumerate(self.labels)
                    },
                )
            )
        if was_training:
            self.model.train()
        return decisions

    def _apply_temporal_policy(self, decision: Decision) -> Trigger | None:
        if not decision.accepted:
            self._pending_label = None
            self._pending_count = 0
            return None
        if decision.label == self._pending_label:
            self._pending_count += 1
        else:
            self._pending_label = decision.label
            self._pending_count = 1
        if decision.label not in self.alert_labels:
            return None
        if self._pending_count < self.required_consecutive:
            return None
        elapsed = self._window_index * self.spec.hop_size / self.spec.sampling_rate
        if (
            self._last_trigger_seconds is not None
            and elapsed - self._last_trigger_seconds < self.cooldown_seconds
        ):
            return None
        self._last_trigger_seconds = elapsed
        self._pending_label = None
        self._pending_count = 0
        return Trigger(
            window_index=self._window_index,
            label=decision.label,
            confidence=decision.confidence,
            elapsed_seconds=float(elapsed),
        )

    def push_sample(self, sample: Iterable[float]) -> tuple[Decision, Trigger | None] | None:
        """Append one raw sensor vector and return a result when a hop completes."""

        vector = np.asarray(sample, dtype=np.float32)
        if vector.shape != (self.spec.input_channels,):
            raise ValueError(f"expected {self.spec.input_channels} channels")
        self._buffer.append(vector)
        self._samples_seen += 1
        if len(self._buffer) < self.spec.window_size:
            return None
        if (self._samples_seen - self.spec.window_size) % self.spec.hop_size != 0:
            return None
        window = np.stack(tuple(self._buffer), axis=0)[None, ...]
        decision = self.predict_windows(window)[0]
        self._window_index += 1
        decision.window_index = self._window_index
        return decision, self._apply_temporal_policy(decision)

