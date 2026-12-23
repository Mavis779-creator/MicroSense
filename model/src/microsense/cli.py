"""Command line entry points: audit, train and checkpoint inspection."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time
from typing import Any, Sequence

import torch

from .config import CANONICAL_CHANNELS, SignalSpec
from .data import ADAMSenseAdapter, StresSenseAdapter, apply_channel_scaler
from .data import fit_channel_scaler, make_windows, participant_split
from .data.synthetic import make_synthetic_dataset
from .export import (
    architecture_summary,
    export_torchscript,
    load_checkpoint,
    make_model,
    save_checkpoint,
)
from .training import evaluate_model, train_model


def _write_json(result: dict[str, Any], destination: str | None) -> None:
    text = json.dumps(result, ensure_ascii=False, indent=2)
    if destination:
        path = Path(destination)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text + "\n", encoding="utf-8")
    print(text)


def _load_real(dataset: str, source: str | None):
    if not source:
        raise ValueError(f"--source is required for dataset={dataset}")
    if dataset == "adam":
        return ADAMSenseAdapter.load(source)
    if dataset == "stres":
        return StresSenseAdapter.load(source)
    raise ValueError(dataset)


def audit_command(args: argparse.Namespace) -> int:
    loaded = _load_real(args.dataset, args.source)
    _write_json(loaded.audit, args.output)
    return 0


def train_command(args: argparse.Namespace) -> int:
    started = time.perf_counter()
    if args.threads > 0:
        torch.set_num_threads(args.threads)
    if args.dataset == "synthetic":
        loaded = make_synthetic_dataset(
            args.task,
            seed=args.seed,
            participants=args.synthetic_participants,
            repeats=args.synthetic_repeats,
            duration_seconds=args.synthetic_duration,
        )
    else:
        loaded = _load_real(args.dataset, args.source)

    rate = args.sampling_rate or loaded.sampling_rate
    if rate is None:
        raise ValueError(
            "the audited StresSense CSV has unusable timestamps; pass an explicit "
            "--sampling-rate assumption (for example 50)"
        )
    window_size = max(8, int(round(args.window_seconds * rate)))
    hop_size = max(1, int(round(args.hop_seconds * rate)))
    if hop_size > window_size:
        raise ValueError("hop seconds cannot exceed window seconds")
    spec = SignalSpec(
        channels=CANONICAL_CHANNELS[: args.input_channels],
        sampling_rate=float(rate),
        window_size=window_size,
        hop_size=hop_size,
    )
    if spec.input_channels != 6:
        raise ValueError("this release supports the six-channel accel+gyro wrist profile")
    labels = list(loaded.label_names)
    label_to_index = {label: index for index, label in enumerate(labels)}
    split = participant_split(
        [segment.user for segment in loaded.segments],
        seed=args.seed,
        train_fraction=args.train_fraction,
        val_fraction=args.val_fraction,
    )
    # Restrict scaler statistics to development participants; test is untouched.
    mean, std = fit_channel_scaler(loaded.segments, split["train"])
    scaled = apply_channel_scaler(loaded.segments, mean, std)
    windows = {
        name: make_windows(
            scaled,
            label_to_index,
            window_size=window_size,
            hop_size=hop_size,
            allowed_users=users,
        )
        for name, users in split.items()
    }
    model, model_config = make_model(
        args.task,
        labels,
        spec,
        hidden_channels=args.hidden_channels,
    )
    training_result = train_model(
        model,
        windows["train"],
        windows["val"],
        task=args.task,
        epochs=args.epochs,
        batch_size=args.batch_size,
        learning_rate=args.learning_rate,
        weight_decay=args.weight_decay,
        gate_weight=args.gate_weight,
        hard_negative_weight=args.hard_negative_weight,
        label_smoothing=args.label_smoothing,
        seed=args.seed,
        num_workers=args.num_workers,
        device=args.device,
        verbose=args.verbose,
    )
    final_metrics = {
        name: evaluate_model(model, windows[name], task=args.task, batch_size=args.batch_size)
        for name in ("train", "val", "test")
    }
    metadata = {
        "dataset": loaded.name,
        "seed": args.seed,
        "participant_split": split,
        "window_counts": {name: len(value) for name, value in windows.items()},
        "class_counts": {
            name: value.class_counts() for name, value in windows.items()
        },
        "training": {
            "history": training_result["history"],
            "selected_epoch": training_result["selected_epoch"],
        },
        "metrics": final_metrics,
        "elapsed_seconds": round(time.perf_counter() - started, 3),
    }
    output = Path(args.output)
    save_checkpoint(
        output,
        model=model,
        config=model_config,
        task=args.task,
        labels=labels,
        spec=spec,
        mean=mean.tolist(),
        std=std.tolist(),
        metadata=metadata,
    )
    report = {
        "checkpoint": str(output),
        "task": args.task,
        "dataset": loaded.name,
        "sampling_rate_hz": float(rate),
        "window": [window_size, spec.input_channels],
        "hop_size": hop_size,
        "labels": labels,
        "participant_split": split,
        "window_counts": metadata["window_counts"],
        "architecture": architecture_summary(model),
        "selected_epoch": training_result["selected_epoch"],
        "metrics": final_metrics,
        "elapsed_seconds": metadata["elapsed_seconds"],
        "claims_note": (
            "Synthetic smoke results verify code only; real-data metrics require training "
            "on the designated public or target-device data."
            if loaded.name.startswith("synthetic")
            else "Window-level offline metrics on one participant-grouped split; not deployment validation."
        ),
    }
    if args.torchscript:
        script_path = export_torchscript(model, spec, args.torchscript)
        loaded_script = torch.jit.load(str(script_path), map_location="cpu")
        example = torch.zeros(1, window_size, spec.input_channels)
        with torch.no_grad():
            smoke_output = loaded_script(example)
        report["torchscript"] = {
            "path": str(script_path),
            "output_keys": sorted(smoke_output.keys()),
            "logits_shape": list(smoke_output["activity_logits"].shape),
        }
    _write_json(report, args.report)
    return 0


def info_command(args: argparse.Namespace) -> int:
    payload = load_checkpoint(args.checkpoint)
    model = payload["model"]
    result = {
        "checkpoint": args.checkpoint,
        "format": payload["format"],
        "task": payload["task"],
        "labels": payload["labels"],
        "signal": payload["signal"],
        "model_config": payload["model_config"],
        "architecture": architecture_summary(model),
        "metadata": payload.get("metadata", {}),
    }
    _write_json(result, args.output)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="microsense",
        description="MicroSense research model framework (motion + habit).",
    )
    sub = parser.add_subparsers(dest="command", required=True)

    audit = sub.add_parser("audit", help="Inspect a real dataset without training")
    audit.add_argument("--dataset", choices=["adam", "stres"], required=True)
    audit.add_argument("--source", required=True, help="CSV or ZIP path")
    audit.add_argument("--output", help="Optional JSON audit path")
    audit.set_defaults(func=audit_command)

    train = sub.add_parser("train", help="Train a motion or habit model")
    train.add_argument("--task", choices=["motion", "habit"], required=True)
    train.add_argument(
        "--dataset", choices=["synthetic", "adam", "stres"], default="synthetic"
    )
    train.add_argument("--source", help="CSV or ZIP path for adam/stres")
    train.add_argument("--output", default="artifacts/model.pt")
    train.add_argument("--torchscript", help="Optional traced CPU FP32 export path")
    train.add_argument("--report", help="Optional JSON report path")
    train.add_argument("--epochs", type=int, default=12)
    train.add_argument("--batch-size", type=int, default=64)
    train.add_argument("--learning-rate", type=float, default=2e-3)
    train.add_argument("--weight-decay", type=float, default=1e-3)
    train.add_argument("--gate-weight", type=float, default=0.3)
    train.add_argument("--hard-negative-weight", type=float, default=1.5)
    train.add_argument("--label-smoothing", type=float, default=0.05)
    train.add_argument("--hidden-channels", type=int, default=None)
    train.add_argument("--input-channels", type=int, default=6, choices=[6])
    train.add_argument("--window-seconds", type=float, default=3.0)
    train.add_argument("--hop-seconds", type=float, default=0.5)
    train.add_argument(
        "--sampling-rate",
        type=float,
        default=None,
        help="Override/assume Hz; mandatory for StresSense because timestamps are unusable",
    )
    train.add_argument("--train-fraction", type=float, default=0.70)
    train.add_argument("--val-fraction", type=float, default=0.15)
    train.add_argument("--seed", type=int, default=42)
    train.add_argument("--workers", dest="num_workers", type=int, default=0)
    train.add_argument("--threads", type=int, default=0)
    train.add_argument("--device", default="cpu")
    train.add_argument("--verbose", action="store_true")
    train.add_argument("--synthetic-participants", type=int, default=6)
    train.add_argument("--synthetic-repeats", type=int, default=2)
    train.add_argument("--synthetic-duration", type=float, default=8.0)
    train.set_defaults(func=train_command)

    info = sub.add_parser("info", help="Print saved checkpoint metadata and architecture")
    info.add_argument("checkpoint")
    info.add_argument("--output")
    info.set_defaults(func=info_command)
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return int(args.func(args))
    except (ValueError, FileNotFoundError, KeyError) as error:
        parser.exit(2, f"microsense: error: {error}\n")


if __name__ == "__main__":
    raise SystemExit(main())

