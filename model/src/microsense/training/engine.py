"""Training and evaluation loops for both MicroSense model families."""

from __future__ import annotations

from copy import deepcopy
from typing import Any
import random

import numpy as np
import torch
from torch import nn
from torch.nn import functional as F
from torch.utils.data import DataLoader, Dataset

from ..data.windowing import WindowSet
from ..labels import CONFUSER_HABIT_LABELS, NEUTRAL_HABIT_LABELS
from .metrics import classification_metrics


class _TensorWindows(Dataset):
    def __init__(self, windows: WindowSet) -> None:
        self.x = torch.from_numpy(np.ascontiguousarray(windows.X, dtype=np.float32))
        self.y = torch.from_numpy(np.ascontiguousarray(windows.y, dtype=np.int64))

    def __len__(self) -> int:
        return len(self.y)

    def __getitem__(self, index: int) -> tuple[torch.Tensor, torch.Tensor]:
        return self.x[index], self.y[index]


def seed_everything(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)


def _gate_targets(y: torch.Tensor, labels: list[str], task: str) -> torch.Tensor | None:
    if task != "habit":
        return None
    neutral = {i for i, name in enumerate(labels) if name in NEUTRAL_HABIT_LABELS}
    return torch.tensor([0 if int(v) in neutral else 1 for v in y], dtype=torch.long)


def _loss_and_logits(
    output: dict[str, torch.Tensor],
    y: torch.Tensor,
    *,
    task: str,
    labels: list[str],
    class_weights: torch.Tensor,
    hard_negative_weight: float,
    gate_weight: float,
    label_smoothing: float,
) -> tuple[torch.Tensor, torch.Tensor]:
    logits = output["activity_logits"]
    sample_weights = class_weights[y]
    if task == "habit" and hard_negative_weight != 1.0:
        confusers = torch.tensor(
            [name in CONFUSER_HABIT_LABELS for name in labels], dtype=torch.bool
        )
        mask = confusers[y]
        sample_weights = sample_weights.clone()
        sample_weights[mask] *= hard_negative_weight
    per_sample = F.cross_entropy(
        logits,
        y,
        reduction="none",
        label_smoothing=label_smoothing,
    )
    loss = (per_sample * sample_weights).mean()
    if task == "habit":
        gate_targets = _gate_targets(y, labels, task)
        assert gate_targets is not None
        gate_loss = F.cross_entropy(output["gate_logits"], gate_targets)
        loss = loss + gate_weight * gate_loss
    return loss, logits


@torch.no_grad()
def collect_predictions(
    model: nn.Module,
    windows: WindowSet,
    *,
    batch_size: int = 128,
    num_workers: int = 0,
) -> tuple[np.ndarray, np.ndarray | None]:
    was_training = model.training
    model.eval()
    loader = DataLoader(
        _TensorWindows(windows),
        batch_size=batch_size,
        shuffle=False,
        num_workers=num_workers,
    )
    activity: list[np.ndarray] = []
    gate: list[np.ndarray] = []
    for x, _ in loader:
        output = model(x)
        activity.append(output["activity_logits"].detach().cpu().numpy())
        if "gate_logits" in output:
            gate.append(torch.softmax(output["gate_logits"], dim=-1)[:, 1].cpu().numpy())
    if was_training:
        model.train()
    return np.concatenate(activity), (np.concatenate(gate) if gate else None)


def evaluate_model(
    model: nn.Module,
    windows: WindowSet,
    *,
    task: str,
    batch_size: int = 128,
) -> dict[str, Any]:
    logits, gate_scores = collect_predictions(model, windows, batch_size=batch_size)
    prediction = logits.argmax(axis=1)
    result = classification_metrics(windows.y, prediction, windows.label_names)
    result["task"] = task
    if gate_scores is not None:
        truth = np.isin(
            windows.y,
            [i for i, name in enumerate(windows.label_names) if name not in NEUTRAL_HABIT_LABELS],
        ).astype(np.int64)
        gate_prediction = (gate_scores >= 0.5).astype(np.int64)
        result["gate"] = {
            "accuracy": float(np.mean(gate_prediction == truth)),
            "positive_rate": float(np.mean(gate_scores)),
        }
    return result


def train_model(
    model: nn.Module,
    train_windows: WindowSet,
    val_windows: WindowSet,
    *,
    task: str,
    epochs: int = 12,
    batch_size: int = 64,
    learning_rate: float = 2e-3,
    weight_decay: float = 1e-3,
    gate_weight: float = 0.3,
    hard_negative_weight: float = 1.5,
    label_smoothing: float = 0.05,
    seed: int = 42,
    num_workers: int = 0,
    device: str | torch.device = "cpu",
    verbose: bool = False,
) -> dict[str, Any]:
    """Train with participant-grouped validation and return the best state."""

    if task not in {"motion", "habit"}:
        raise ValueError("task must be 'motion' or 'habit'")
    if epochs < 1:
        raise ValueError("epochs must be positive")
    if set(train_windows.users) & set(val_windows.users):
        raise ValueError("participant leakage between training and validation windows")
    if train_windows.label_names != val_windows.label_names:
        raise ValueError("train and validation label order differs")
    seed_everything(seed)
    target_device = torch.device(device)
    model.to(target_device)
    labels = list(train_windows.label_names)
    counts = np.bincount(train_windows.y, minlength=len(labels)).astype(np.float64)
    if np.any(counts == 0):
        missing = [labels[i] for i, count in enumerate(counts) if count == 0]
        raise ValueError(f"training split has no windows for classes: {missing}")
    weights = len(train_windows) / (len(labels) * counts)
    class_weights = torch.tensor(weights, dtype=torch.float32, device=target_device)

    generator = torch.Generator().manual_seed(seed)
    effective_drop_last = len(train_windows) > batch_size and len(train_windows) % batch_size == 1
    loader = DataLoader(
        _TensorWindows(train_windows),
        batch_size=batch_size,
        shuffle=True,
        num_workers=num_workers,
        drop_last=effective_drop_last,
        generator=generator,
    )
    optimizer = torch.optim.AdamW(
        model.parameters(), lr=learning_rate, weight_decay=weight_decay
    )
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=epochs)
    best_score = -1.0
    best_state: dict[str, torch.Tensor] | None = None
    best_metrics: dict[str, Any] | None = None
    history: list[dict[str, Any]] = []

    for epoch in range(1, epochs + 1):
        model.train()
        total_loss = 0.0
        seen = 0
        for x, y in loader:
            x = x.to(target_device)
            y = y.to(target_device)
            optimizer.zero_grad(set_to_none=True)
            output = model(x)
            loss, _ = _loss_and_logits(
                output,
                y,
                task=task,
                labels=labels,
                class_weights=class_weights,
                hard_negative_weight=hard_negative_weight,
                gate_weight=gate_weight,
                label_smoothing=label_smoothing,
            )
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(), max_norm=2.0)
            optimizer.step()
            batch = len(y)
            total_loss += float(loss.detach().cpu()) * batch
            seen += batch
        scheduler.step()
        val_metrics = evaluate_model(model, val_windows, task=task, batch_size=batch_size)
        mean_loss = total_loss / max(1, seen)
        record = {
            "epoch": epoch,
            "train_loss": mean_loss,
            "val_accuracy": val_metrics["accuracy"],
            "val_balanced_accuracy": val_metrics["balanced_accuracy"],
            "val_macro_f1": val_metrics["macro_f1"],
        }
        history.append(record)
        if verbose:
            print(
                f"epoch {epoch:02d}/{epochs} loss={mean_loss:.4f} "
                f"val_macro_f1={val_metrics['macro_f1']:.4f}"
            )
        score = val_metrics["balanced_accuracy"]
        if score > best_score:
            best_score = score
            best_state = {
                key: value.detach().cpu().clone() for key, value in model.state_dict().items()
            }
            best_metrics = val_metrics

    assert best_state is not None and best_metrics is not None
    model.load_state_dict(best_state)
    return {
        "history": history,
        "best_val_metrics": best_metrics,
        "selected_epoch": max(history, key=lambda item: item["val_balanced_accuracy"])[
            "epoch"
        ],
        "best_state_dict": best_state,
    }

