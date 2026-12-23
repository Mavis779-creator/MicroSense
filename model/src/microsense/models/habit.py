"""MicroSense-Habit: pre-screen plus fine-grained confusable-action model."""

from __future__ import annotations

import torch
from torch import nn

from ..config import HabitConfig
from .blocks import ClassificationHead, TemporalEncoder


class MicroSenseHabitNet(nn.Module):
    """Shared causal encoder with activity and movement-gate decisions.

    The activity head distinguishes target behavior from neutral and
    confusable actions. The binary gate is trained to suppress windows with
    no candidate action before the more specific decision is acted upon.
    """

    def __init__(self, config: HabitConfig = HabitConfig()) -> None:
        super().__init__()
        self.config = config
        self.encoder = TemporalEncoder(
            config.input_channels,
            config.hidden_channels,
            config.kernel_size,
            tuple(config.dilations),
            config.dropout,
        )
        pooled_features = 2 * config.hidden_channels
        self.activity_head = ClassificationHead(
            pooled_features,
            config.hidden_channels,
            config.num_classes,
            config.dropout,
        )
        self.gate_head = ClassificationHead(
            pooled_features,
            config.gate_hidden,
            2,
            config.dropout,
        )

    def forward(self, x: torch.Tensor) -> dict[str, torch.Tensor]:
        frames, pooled = self.encoder(x)
        return {
            "activity_logits": self.activity_head(pooled),
            "gate_logits": self.gate_head(pooled),
            "embedding": pooled,
        }

