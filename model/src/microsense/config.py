"""Typed configuration objects shared by training, inference and export."""

from __future__ import annotations

from dataclasses import asdict, dataclass
from typing import Any


CANONICAL_CHANNELS = ("Ax", "Ay", "Az", "Gx", "Gy", "Gz")


@dataclass(frozen=True)
class SignalSpec:
    """Description of the signal expected by a trained model.

    Arrays use channel-last windows: ``[batch, time, channel]``.
    """

    channels: tuple[str, ...] = CANONICAL_CHANNELS
    sampling_rate: float = 50.0
    window_size: int = 150
    hop_size: int = 25

    def __post_init__(self) -> None:
        if self.sampling_rate <= 0:
            raise ValueError("sampling_rate must be positive")
        if self.window_size < 8 or self.hop_size < 1:
            raise ValueError("window_size must be >= 8 and hop_size >= 1")

    @property
    def input_channels(self) -> int:
        return len(self.channels)

    @property
    def window_seconds(self) -> float:
        return self.window_size / self.sampling_rate

    def to_dict(self) -> dict[str, Any]:
        d = asdict(self)
        d["channels"] = list(self.channels)
        return d

    @classmethod
    def from_dict(cls, values: dict[str, Any]) -> "SignalSpec":
        return cls(
            channels=tuple(values["channels"]),
            sampling_rate=float(values["sampling_rate"]),
            window_size=int(values["window_size"]),
            hop_size=int(values["hop_size"]),
        )


@dataclass(frozen=True)
class MotionConfig:
    """Compact causal dilated network for hand-operation activity windows."""

    input_channels: int = 6
    num_classes: int = 5
    hidden_channels: int = 20
    kernel_size: int = 5
    dilations: tuple[int, ...] = (1, 2, 4, 8)
    dropout: float = 0.10
    enable_event_head: bool = False

    def __post_init__(self) -> None:
        if self.input_channels < 1 or self.num_classes < 2:
            raise ValueError("invalid channel or class count")
        if self.hidden_channels < 4 or self.kernel_size < 3:
            raise ValueError("invalid network width or kernel size")
        if any(d < 1 for d in self.dilations):
            raise ValueError("dilations must be positive")


@dataclass(frozen=True)
class HabitConfig:
    """Two-decision model: movement pre-screen plus fine-grained activity head."""

    input_channels: int = 6
    num_classes: int = 11
    hidden_channels: int = 24
    kernel_size: int = 5
    dilations: tuple[int, ...] = (1, 2, 4, 8)
    dropout: float = 0.10
    gate_hidden: int = 16

    def __post_init__(self) -> None:
        if self.input_channels < 1 or self.num_classes < 2:
            raise ValueError("invalid channel or class count")
        if self.hidden_channels < 4 or self.gate_hidden < 2:
            raise ValueError("invalid network width")

