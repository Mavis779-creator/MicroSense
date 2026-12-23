"""MicroSense-Motion: compact hand-operation activity classifier."""

from __future__ import annotations

import torch
from torch import nn

from ..config import MotionConfig
from .blocks import ClassificationHead, TemporalEncoder


class MicroSenseMotionNet(nn.Module):
    """Lightweight causal TCN with an optional frame-level event head.

    The classifier works without event annotations. ``event_logits`` is an
    extension point for a separately validated event/count branch; it must
    receive event-level supervision before its outputs can be interpreted as
    click or gesture counts.
    """

    def __init__(self, config: MotionConfig = MotionConfig()) -> None:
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
        self.event_head = (
            nn.Conv1d(config.hidden_channels, 1, kernel_size=1)
            if config.enable_event_head
            else None
        )

    def forward(self, x: torch.Tensor) -> dict[str, torch.Tensor]:
        frames, pooled = self.encoder(x)
        output = {
            "activity_logits": self.activity_head(pooled),
            "embedding": pooled,
        }
        if self.event_head is not None:
            output["event_logits"] = self.event_head(frames.transpose(1, 2)).squeeze(1)
        return output

