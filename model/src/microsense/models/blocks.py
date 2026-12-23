"""Lightweight causal temporal-convolution building blocks."""

from __future__ import annotations

import torch
from torch import nn
from torch.nn import functional as F


class ConvNormAct(nn.Module):
    def __init__(
        self,
        in_channels: int,
        out_channels: int,
        kernel_size: int,
        *,
        dilation: int = 1,
        groups: int = 1,
    ) -> None:
        super().__init__()
        # Full causal padding keeps the output length equal to the input length.
        self.left_padding = (kernel_size - 1) * dilation
        self.conv = nn.Conv1d(
            in_channels,
            out_channels,
            kernel_size,
            padding=0,
            dilation=dilation,
            groups=groups,
            bias=False,
        )
        self.norm = nn.BatchNorm1d(out_channels)
        self.activation = nn.SiLU(inplace=True)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        padded = F.pad(x, (self.left_padding, 0))
        return self.activation(self.norm(self.conv(padded)))


class CausalTemporalBlock(nn.Module):
    """Residual dilated convolution that uses past/current, never future, frames."""

    def __init__(
        self,
        channels: int,
        kernel_size: int,
        dilation: int,
        dropout: float,
    ) -> None:
        super().__init__()
        if kernel_size % 2 == 0:
            raise ValueError("kernel_size must be odd for symmetric same-length convolution")
        self.left_padding = (kernel_size - 1) * dilation
        self.conv1 = nn.Conv1d(
            channels,
            channels,
            kernel_size,
            dilation=dilation,
            bias=False,
        )
        self.norm1 = nn.BatchNorm1d(channels)
        self.conv2 = nn.Conv1d(
            channels,
            channels,
            kernel_size,
            dilation=dilation,
            bias=False,
        )
        self.norm2 = nn.BatchNorm1d(channels)
        self.activation = nn.SiLU(inplace=True)
        self.dropout = nn.Dropout(dropout)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        residual = x
        y = F.pad(x, (self.left_padding, 0))
        y = self.dropout(self.activation(self.norm1(self.conv1(y))))
        y = F.pad(y, (self.left_padding, 0))
        y = self.dropout(self.activation(self.norm2(self.conv2(y))))
        return self.activation(y + residual)


class TemporalEncoder(nn.Module):
    """Causal stem + dilated residual stack, returning frame and pooled features."""

    def __init__(
        self,
        input_channels: int,
        hidden_channels: int,
        kernel_size: int,
        dilations: tuple[int, ...],
        dropout: float,
    ) -> None:
        super().__init__()
        self.stem = ConvNormAct(input_channels, hidden_channels, kernel_size)
        self.blocks = nn.ModuleList(
            [
                CausalTemporalBlock(hidden_channels, kernel_size, dilation, dropout)
                for dilation in dilations
            ]
        )
        self.out_channels = hidden_channels

    def forward(self, x: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor]:
        # Callers pass channel-last [B, T, C]; Conv1d expects [B, C, T].
        y = self.stem(x.transpose(1, 2))
        for block in self.blocks:
            y = block(y)
        frame_features = y.transpose(1, 2)
        pooled = torch.cat((y.mean(dim=-1), y.amax(dim=-1)), dim=1)
        return frame_features, pooled


class ClassificationHead(nn.Module):
    def __init__(self, in_features: int, hidden: int, num_classes: int, dropout: float) -> None:
        super().__init__()
        self.layers = nn.Sequential(
            nn.Linear(in_features, hidden),
            nn.SiLU(inplace=True),
            nn.Dropout(dropout),
            nn.Linear(hidden, num_classes),
        )

    def forward(self, features: torch.Tensor) -> torch.Tensor:
        return self.layers(features)

