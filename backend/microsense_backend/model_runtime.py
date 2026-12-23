"""Adapter from JSON windows to the bundled MicroSense PyTorch checkpoint."""

from __future__ import annotations

import os
from pathlib import Path
import sys
from typing import Any

import numpy as np
import torch


ROOT = Path(__file__).resolve().parents[2]
MODEL_SRC = ROOT / "model" / "src"
if str(MODEL_SRC) not in sys.path:
    sys.path.insert(0, str(MODEL_SRC))

from microsense.export import architecture_summary, load_checkpoint  # noqa: E402


class ModelRuntime:
    """Lazy, read-only inference facade.

    The bundled checkpoint was trained on deterministic synthetic waveforms
    solely for smoke tests. Its predictions are labelled as demo output and
    must not be presented as real gesture-recognition performance.
    """

    def __init__(self, checkpoint: str | Path | None = None) -> None:
        configured = checkpoint or os.environ.get("MICROSENSE_CHECKPOINT")
        self.checkpoint_path = (
            Path(configured)
            if configured
            else ROOT / "model" / "artifacts" / "habit_smoke.pt"
        )
        self._payload: dict[str, Any] | None = None
        self._load_error: str | None = None

    def load(self) -> dict[str, Any]:
        if self._payload is not None:
            return self._payload
        try:
            torch.set_num_threads(max(1, min(2, torch.get_num_threads())))
            payload = load_checkpoint(self.checkpoint_path, map_location="cpu")
            self._payload = payload
            self._load_error = None
            return payload
        except Exception as error:  # loaded state feeds health endpoint
            self._load_error = f"{type(error).__name__}: {error}"
            raise

    def status(self) -> dict[str, Any]:
        try:
            payload = self.load()
            metadata = payload.get("metadata", {})
            dataset = metadata.get("dataset")
            return {
                "available": True,
                "checkpoint": str(self.checkpoint_path),
                "task": payload["task"],
                "labels": payload["labels"],
                "architecture": architecture_summary(payload["model"]),
                "demo_checkpoint": isinstance(dataset, str) and dataset.startswith("synthetic"),
                "warning": "内置 checkpoint 仅用合成波形验证代码，不是正式动作识别模型。",
            }
        except Exception as error:
            return {
                "available": False,
                "checkpoint": str(self.checkpoint_path),
                "error": self._load_error or str(error),
            }

    @torch.no_grad()
    def predict_window(self, window: Any) -> dict[str, Any]:
        payload = self.load()
        spec = payload["spec_object"]
        array = np.asarray(window, dtype=np.float32)
        expected = (spec.window_size, spec.input_channels)
        if array.ndim != 2 or tuple(array.shape) != expected:
            raise ValueError(f"window must have shape {list(expected)}, got {list(array.shape)}")
        if not np.isfinite(array).all():
            raise ValueError("window contains NaN or infinite values")
        mean = np.asarray(payload["channel_mean"], dtype=np.float32)
        std = np.asarray(payload["channel_std"], dtype=np.float32)
        normalized = (array - mean) / std
        output = payload["model"](torch.from_numpy(normalized[None, ...]))
        activity = torch.softmax(output["activity_logits"], dim=-1)[0].cpu().numpy()
        gate_probability = float(torch.softmax(output["gate_logits"], dim=-1)[0, 1].item())
        labels = list(payload["labels"])
        order = activity.argsort()[::-1]
        top = int(order[0])
        metadata = payload.get("metadata", {})
        return {
            "predicted_label": labels[top],
            "confidence": float(activity[top]),
            "gate_probability": gate_probability,
            "ranking": [
                {"label": labels[int(i)], "probability": float(activity[int(i)])}
                for i in order
            ],
            "demo_checkpoint": str(metadata.get("dataset", "")).startswith("synthetic"),
            "warning": "内置模型仅用于演示接口；真实识别效果需用公开数据正式训练并在目标设备验证。",
        }

