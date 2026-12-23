"""Checkpoint, TorchScript export and model-size accounting."""

from __future__ import annotations

from dataclasses import asdict
from pathlib import Path
from typing import Any

import torch
from torch import nn

from .config import HabitConfig, MotionConfig, SignalSpec
from .models import MicroSenseHabitNet, MicroSenseMotionNet


def make_model(
    task: str,
    labels: list[str],
    spec: SignalSpec,
    *,
    hidden_channels: int | None = None,
    enable_event_head: bool = False,
) -> tuple[nn.Module, MotionConfig | HabitConfig]:
    if task == "motion":
        config = MotionConfig(
            input_channels=spec.input_channels,
            num_classes=len(labels),
            hidden_channels=hidden_channels or 20,
            enable_event_head=enable_event_head,
        )
        return MicroSenseMotionNet(config), config
    if task == "habit":
        config = HabitConfig(
            input_channels=spec.input_channels,
            num_classes=len(labels),
            hidden_channels=hidden_channels or 24,
        )
        return MicroSenseHabitNet(config), config
    raise ValueError("task must be 'motion' or 'habit'")


def architecture_summary(model: nn.Module) -> dict[str, int | float]:
    total = sum(parameter.numel() for parameter in model.parameters())
    trainable = sum(p.numel() for p in model.parameters() if p.requires_grad)
    # Binary parameters are not represented here; this is the standard
    # theoretical payload for weights, excluding scales, metadata and activations.
    return {
        "total_parameters": int(total),
        "trainable_parameters": int(trainable),
        "fp32_weight_bytes_theoretical": int(total * 4),
        "int8_weight_bytes_theoretical": int(total),
    }


def save_checkpoint(
    path: str | Path,
    *,
    model: nn.Module,
    config: MotionConfig | HabitConfig,
    task: str,
    labels: list[str],
    spec: SignalSpec,
    mean: list[float],
    std: list[float],
    metadata: dict[str, Any] | None = None,
) -> None:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "format": "microsense-checkpoint-v1",
        "task": task,
        "labels": list(labels),
        "signal": spec.to_dict(),
        "model_config": asdict(config),
        "state_dict": {
            key: value.detach().cpu() for key, value in model.state_dict().items()
        },
        "channel_mean": [float(x) for x in mean],
        "channel_std": [float(x) for x in std],
        "metadata": metadata or {},
        "architecture": architecture_summary(model),
    }
    torch.save(payload, target)


def load_checkpoint(path: str | Path, *, map_location: str = "cpu") -> dict[str, Any]:
    payload = torch.load(Path(path), map_location=map_location, weights_only=True)
    if not isinstance(payload, dict) or payload.get("format") != "microsense-checkpoint-v1":
        raise ValueError("not a MicroSense v1 checkpoint")
    task = payload["task"]
    spec = SignalSpec.from_dict(payload["signal"])
    values = payload["model_config"]
    if task == "motion":
        config: MotionConfig | HabitConfig = MotionConfig(
            input_channels=int(values["input_channels"]),
            num_classes=int(values["num_classes"]),
            hidden_channels=int(values["hidden_channels"]),
            kernel_size=int(values["kernel_size"]),
            dilations=tuple(values["dilations"]),
            dropout=float(values["dropout"]),
            enable_event_head=bool(values.get("enable_event_head", False)),
        )
        model: nn.Module = MicroSenseMotionNet(config)
    elif task == "habit":
        config = HabitConfig(
            input_channels=int(values["input_channels"]),
            num_classes=int(values["num_classes"]),
            hidden_channels=int(values["hidden_channels"]),
            kernel_size=int(values["kernel_size"]),
            dilations=tuple(values["dilations"]),
            dropout=float(values["dropout"]),
            gate_hidden=int(values["gate_hidden"]),
        )
        model = MicroSenseHabitNet(config)
    else:
        raise ValueError("unknown checkpoint task")
    model.load_state_dict(payload["state_dict"])
    model.eval()
    payload["model"] = model
    payload["config_object"] = config
    payload["spec_object"] = spec
    return payload


def export_torchscript(model: nn.Module, spec: SignalSpec, path: str | Path) -> Path:
    """Trace and save a CPU FP32 TorchScript artifact for later conversion."""

    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    model = model.eval().cpu()
    example = torch.zeros(1, spec.window_size, spec.input_channels, dtype=torch.float32)
    with torch.no_grad():
        traced = torch.jit.trace(model, example, strict=False)
        traced.save(str(target))
    return target

