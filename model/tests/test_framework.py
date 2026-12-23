"""Fast regression tests. Run: python -m unittest discover -s tests -v."""

from __future__ import annotations

import os
from pathlib import Path
from contextlib import contextmanager
import shutil
import unittest
import uuid

import numpy as np
import torch
from torch import nn

from microsense.config import CANONICAL_CHANNELS, SignalSpec
from microsense.data import apply_channel_scaler, fit_channel_scaler, make_windows
from microsense.data import participant_split
from microsense.data.adapters import ADAMSenseAdapter, StresSenseAdapter
from microsense.data.synthetic import HABIT_LABELS, MOTION_LABELS, make_synthetic_dataset
from microsense.export import (
    architecture_summary,
    export_torchscript,
    load_checkpoint,
    make_model,
    save_checkpoint,
)
from microsense.inference import FeedbackCalibrator, RealtimeDetector
from microsense.training import evaluate_model, train_model


@contextmanager
def _writable_temp_dir():
    """Use the project directory so restricted Windows temp ACLs do not interfere."""

    root = Path.cwd() / ".test_tmp" / uuid.uuid4().hex
    root.mkdir(parents=True)
    try:
        yield root
    finally:
        shutil.rmtree(root, ignore_errors=True)


class PipelineTests(unittest.TestCase):
    def test_participant_split_is_disjoint(self) -> None:
        split = participant_split([str(i) for i in range(10)], seed=17)
        self.assertEqual(set(split), {"train", "val", "test"})
        self.assertEqual(sum(len(v) for v in split.values()), 10)
        self.assertFalse(set(split["train"]) & set(split["val"]))
        self.assertFalse(set(split["train"]) & set(split["test"]))
        self.assertFalse(set(split["val"]) & set(split["test"]))
        self.assertEqual(split, participant_split([str(i) for i in range(10)], seed=17))

    def test_synthetic_windowing_and_scaler(self) -> None:
        ds = make_synthetic_dataset(
            "habit", participants=4, repeats=1, duration_seconds=4.0, seed=5
        )
        self.assertEqual(ds.label_names, list(HABIT_LABELS))
        split = participant_split([s.user for s in ds.segments], seed=5)
        mean, std = fit_channel_scaler(ds.segments, split["train"])
        self.assertEqual(mean.shape, (6,))
        self.assertTrue(np.all(std > 0))
        scaled = apply_channel_scaler(ds.segments, mean, std)
        labels = {name: i for i, name in enumerate(ds.label_names)}
        windows = make_windows(
            scaled,
            labels,
            window_size=100,
            hop_size=50,
            allowed_users=split["train"],
        )
        self.assertEqual(windows.X.shape[1:], (100, 6))
        self.assertEqual(len(windows.X), len(windows.y))
        self.assertTrue(set(windows.users).issubset(set(split["train"])))

    def test_both_models_train_evaluate_and_export(self) -> None:
        torch.set_num_threads(min(4, os.cpu_count() or 1))
        for task, label_count in (("motion", len(MOTION_LABELS)), ("habit", len(HABIT_LABELS))):
            with self.subTest(task=task):
                ds = make_synthetic_dataset(
                    task, participants=4, repeats=1, duration_seconds=4.0, seed=11
                )
                split = participant_split([s.user for s in ds.segments], seed=11)
                labels = list(ds.label_names)
                mapping = {label: i for i, label in enumerate(labels)}
                mean, std = fit_channel_scaler(ds.segments, split["train"])
                scaled = apply_channel_scaler(ds.segments, mean, std)
                sets = {
                    name: make_windows(
                        scaled,
                        mapping,
                        window_size=100,
                        hop_size=50,
                        allowed_users=users,
                    )
                    for name, users in split.items()
                }
                spec = SignalSpec(
                    channels=CANONICAL_CHANNELS,
                    window_size=100,
                    hop_size=50,
                    sampling_rate=50.0,
                )
                model, config = make_model(task, labels, spec, hidden_channels=12)
                self.assertLess(architecture_summary(model)["total_parameters"], 50_000)
                result = train_model(
                    model,
                    sets["train"],
                    sets["val"],
                    task=task,
                    epochs=1,
                    batch_size=16,
                    seed=11,
                    device="cpu",
                )
                self.assertEqual(len(result["history"]), 1)
                self.assertEqual(model.config.num_classes, label_count)
                metrics = evaluate_model(model, sets["test"], task=task)
                self.assertEqual(metrics["window_count"], len(sets["test"]))
                self.assertTrue(0.0 <= metrics["macro_f1"] <= 1.0)
                if task == "habit":
                    self.assertIn("gate", metrics)
                with _writable_temp_dir() as temporary:
                    checkpoint = Path(temporary) / "model.pt"
                    script = Path(temporary) / "model.torchscript.pt"
                    save_checkpoint(
                        checkpoint,
                        model=model,
                        config=config,
                        task=task,
                        labels=labels,
                        spec=spec,
                        mean=mean.tolist(),
                        std=std.tolist(),
                    )
                    loaded = load_checkpoint(checkpoint)
                    self.assertEqual(loaded["task"], task)
                    self.assertEqual(loaded["labels"], labels)
                    export_torchscript(model, spec, script)
                    traced = torch.jit.load(str(script), map_location="cpu")
                    with torch.no_grad():
                        output = traced(torch.zeros(1, 100, 6))
                    self.assertEqual(tuple(output["activity_logits"].shape), (1, label_count))


class _ConstantGateModel(nn.Module):
    def forward(self, x: torch.Tensor) -> dict[str, torch.Tensor]:
        batch = len(x)
        activity = torch.tensor(
            [0.0, 6.0, 0.0, 0.0, 0.0, 0.0], dtype=torch.float32
        ).expand(batch, -1)
        gate = torch.tensor([0.0, 4.0], dtype=torch.float32).expand(batch, -1)
        return {"activity_logits": activity, "gate_logits": gate, "embedding": torch.zeros(batch, 4)}


class InferencePolicyTests(unittest.TestCase):
    def test_streaming_smoothing_and_cooldown(self) -> None:
        spec = SignalSpec(
            channels=CANONICAL_CHANNELS,
            window_size=8,
            hop_size=4,
            sampling_rate=50.0,
        )
        detector = RealtimeDetector(
            _ConstantGateModel(),
            list(HABIT_LABELS),
            spec,
            mean=[0.0] * 6,
            std=[1.0] * 6,
            alert_labels=("nail_biting",),
            required_consecutive=2,
            cooldown_seconds=1.0,
        )
        triggers = []
        for _ in range(200):
            result = detector.push_sample([0.0] * 6)
            if result is not None and result[1] is not None:
                triggers.append(result[1])
        self.assertGreaterEqual(len(triggers), 2)
        self.assertTrue(all(t.label == "nail_biting" for t in triggers))
        self.assertGreaterEqual(triggers[1].elapsed_seconds - triggers[0].elapsed_seconds, 1.0)

    def test_feedback_raises_and_slowly_relaxes_threshold(self) -> None:
        calibrator = FeedbackCalibrator.fresh(list(HABIT_LABELS), base_threshold=0.5)
        after_error = calibrator.record(
            "nail_biting", "false_positive", predicted_confidence=0.56
        )
        self.assertAlmostEqual(after_error, 0.59)
        for _ in range(3):
            calibrator.record("nail_biting", "correct")
        self.assertAlmostEqual(calibrator.threshold_for("nail_biting"), 0.58)
        with _writable_temp_dir() as temporary:
            path = Path(temporary) / "profile.json"
            calibrator.save(path)
            restored = FeedbackCalibrator.load(path)
            self.assertAlmostEqual(restored.threshold_for("nail_biting"), 0.58)


class PublicAdapterAuditTests(unittest.TestCase):
    """Optional checks when the user's public-data ZIP paths are supplied."""

    def test_adam_if_available(self) -> None:
        source = os.environ.get("MICROSENSE_ADAM_ZIP")
        if not source:
            self.skipTest("MICROSENSE_ADAM_ZIP not set")
        ds = ADAMSenseAdapter.load(source)
        self.assertEqual(len(ds.segments), 121)
        self.assertEqual(ds.audit["usable_rows"], 709_582)
        self.assertEqual(ds.audit["participant_count"], 10)
        self.assertEqual(ds.audit["participant_label_pairs"], 110)

    def test_stressense_if_available(self) -> None:
        source = os.environ.get("MICROSENSE_STRESSENSE_ZIP")
        if not source:
            self.skipTest("MICROSENSE_STRESSENSE_ZIP not set")
        ds = StresSenseAdapter.load(source)
        self.assertEqual(ds.audit["usable_rows"], 495_446)
        self.assertEqual(ds.audit["participant_count"], 37)
        self.assertEqual(ds.audit["label_participant_counts"]["nail_biting"], 27)
        self.assertFalse(ds.audit["timestamp_reliable"])
        self.assertEqual(ds.audit["timestamp_unique_values"], 10)


if __name__ == "__main__":
    unittest.main()

