"""Application service: simulation, model inference, feedback calibration and events."""

from __future__ import annotations

from pathlib import Path
import sys
import threading
import time
from typing import Any

import torch
from torch import nn


ROOT = Path(__file__).resolve().parents[2]
MODEL_SRC = ROOT / "model" / "src"
if str(MODEL_SRC) not in sys.path:
    sys.path.insert(0, str(MODEL_SRC))

from microsense.config import SignalSpec  # noqa: E402
from microsense.inference import FeedbackCalibrator, RealtimeDetector  # noqa: E402

from . import __version__  # noqa: E402
from .hub import EventHub  # noqa: E402
from .model_runtime import ModelRuntime  # noqa: E402
from .sources import HardwareBridgeStub, ScriptedSensorSource  # noqa: E402
from .state import ApiError, StateStore, fresh_simulated_state  # noqa: E402


SIM_LABELS = (
    "staying_still",
    "nail_biting",
    "face_touch",
    "eating",
    "smoking",
    "hand_tapping",
)
LABEL_NAMES_ZH = {
    "nail_biting": "咬指甲",
    "face_touch": "正常摸脸",
    "eating": "进食",
    "smoking": "吸烟",
    "hand_tapping": "轻拍手部",
    "staying_still": "保持静止",
}


class ScriptedClassifierModel(nn.Module):
    """Constant-output classifier whose probabilities are set by the simulator."""

    def __init__(self, labels: tuple[str, ...]) -> None:
        super().__init__()
        self.labels = labels
        self.register_buffer("activity_prob", torch.full((len(labels),), 1.0 / len(labels)))
        self.register_buffer("gate_prob", torch.tensor([0.99, 0.01], dtype=torch.float32))

    @torch.no_grad()
    def set_prediction(self, label: str, confidence: float, gate_probability: float) -> None:
        if label not in self.labels:
            raise KeyError(label)
        if not (0.0 < confidence <= 1.0 and 0.0 <= gate_probability <= 1.0):
            raise ValueError("invalid scripted probabilities")
        index = self.labels.index(label)
        rest = (1.0 - confidence) / (len(self.labels) - 1)
        probabilities = torch.full((len(self.labels),), rest, dtype=torch.float32)
        probabilities[index] = confidence
        self.activity_prob.copy_(probabilities)
        self.gate_prob.copy_(
            torch.tensor([1.0 - gate_probability, gate_probability], dtype=torch.float32)
        )

    def forward(self, x: torch.Tensor) -> dict[str, torch.Tensor]:
        batch = len(x)
        activity_logits = torch.log(self.activity_prob.clamp_min(1e-9)).expand(batch, -1)
        gate_logits = torch.log(self.gate_prob.clamp_min(1e-9)).expand(batch, -1)
        embedding = torch.cat((self.activity_prob, self.gate_prob), dim=0).expand(batch, -1)
        return {
            "activity_logits": activity_logits,
            "gate_logits": gate_logits,
            "embedding": embedding,
        }


class MicroSenseService:
    def __init__(
        self,
        data_dir: str | Path,
        *,
        checkpoint: str | Path | None = None,
        simulation_tick_seconds: float = 0.20,
        simulation_cooldown_seconds: float = 12.0,
        auto_start: bool = True,
    ) -> None:
        self.root = ROOT
        self.data_dir = Path(data_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.store = StateStore(self.data_dir / "state_demo.json")
        self.threshold_path = self.data_dir / "thresholds_demo.json"
        self.hub = EventHub()
        self.source = ScriptedSensorSource()
        self.hardware = HardwareBridgeStub()
        self.runtime = ModelRuntime(checkpoint)
        self.scripted_model = ScriptedClassifierModel(SIM_LABELS)
        self.spec = SignalSpec(window_size=150, hop_size=25, sampling_rate=50.0)
        self.simulation_tick_seconds = max(0.05, float(simulation_tick_seconds))
        # The production reference default is 300 s. Simulation is accelerated
        # with a shorter cooldown and is always labelled simulated in the API.
        self.simulation_cooldown_seconds = max(0.0, float(simulation_cooldown_seconds))
        self._lock = threading.RLock()
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self._last_error: str | None = None
        self._tick_count = 0
        self._detector_ready = False
        self.detector: RealtimeDetector | None = None
        self.calibrator = self._load_calibrator()
        if auto_start:
            self.start()

    def _load_calibrator(self) -> FeedbackCalibrator:
        if self.threshold_path.exists():
            try:
                return FeedbackCalibrator.load(self.threshold_path)
            except (OSError, ValueError, TypeError, KeyError):
                pass
        return FeedbackCalibrator.fresh(list(SIM_LABELS), base_threshold=0.50)

    def _save_calibrator(self) -> None:
        self.calibrator.save(self.threshold_path)

    def _enabled(self) -> bool:
        state = self.store.snapshot()
        return bool(
            state["connected"]
            and state["active"]
            and state["modules"][2]  # 习惯动作识别
        )

    def _reset_detector(self, *, prime: bool) -> None:
        if not prime:
            self.detector = None
            self._detector_ready = False
            return
        detector = RealtimeDetector(
            self.scripted_model,
            list(SIM_LABELS),
            self.spec,
            [0.0] * 6,
            [1.0] * 6,
            gate_threshold=0.50,
            class_thresholds={
                label: self.calibrator.threshold_for(label) for label in SIM_LABELS
            },
            alert_labels=("nail_biting",),
            required_consecutive=3,
            cooldown_seconds=self.simulation_cooldown_seconds,
        )
        self.scripted_model.set_prediction("staying_still", 0.97, 0.02)
        for _ in range(self.spec.window_size - 1):
            result = detector.push_sample([0.0] * 6)
            if result is not None:
                raise RuntimeError("detector priming unexpectedly produced a decision")
        self.detector = detector
        self._detector_ready = True

    def _notify(self) -> dict[str, Any]:
        state = self.store.snapshot()
        self.hub.broadcast(state)
        return state

    def handle_action(self, action: Any, payload: Any) -> dict[str, Any]:
        changed = False
        with self._lock:
            public, feedback_record, changed = self.store.apply(action, payload)
            if action == "clear":
                self.calibrator = FeedbackCalibrator.fresh(
                    list(SIM_LABELS), base_threshold=0.50
                )
                self._save_calibrator()
                self.source.reset()
                self._reset_detector(prime=self._enabled())
            elif action == "feedback" and feedback_record is not None and changed:
                label = feedback_record.get("label")
                confidence = feedback_record.get("confidence")
                if label in SIM_LABELS and confidence is not None:
                    token = (
                        "correct"
                        if feedback_record["status"] == "已确认"
                        else "false_positive"
                    )
                    threshold = self.calibrator.record(
                        label, token, predicted_confidence=float(confidence)
                    )
                    self._save_calibrator()
                    if self.detector is not None:
                        self.detector.set_class_threshold(label, threshold)
            elif action == "set":
                self._reset_detector(prime=self._enabled())
            else:
                # Keep `public` referenced for older Python linters; it is
                # the exact snapshot returned below.
                _ = public
        # A trade-completion or other non-feedback change is also broadcast.
        if changed:
            return self._notify()
        return public

    def simulation_step(self) -> dict[str, Any] | None:
        """Advance one accelerated scripted window; deterministic for tests."""

        with self._lock:
            if not self._enabled():
                if self._detector_ready:
                    self._reset_detector(prime=False)
                return None
            if not self._detector_ready or self.detector is None:
                self._reset_detector(prime=True)
            assert self.detector is not None
            observation = self.source.next_observation()
            self.scripted_model.set_prediction(
                observation.label,
                observation.confidence,
                observation.gate_probability,
            )
            result = None
            for _ in range(self.spec.hop_size):
                step_result = self.detector.push_sample([0.0] * 6)
                if step_result is not None:
                    result = step_result
            self._tick_count += 1
            triggered = result is not None and result[1] is not None
            if triggered:
                trigger = result[1]
                assert trigger is not None
                self.store.add_event(
                    LABEL_NAMES_ZH.get(trigger.label, trigger.label),
                    "疑似",
                    label=trigger.label,
                    confidence=trigger.confidence,
                    source="scripted-simulation",
                )
            elif self._tick_count % 50 == 0:
                state = self.store.snapshot()
                self.store.set_minutes(state["minutes"] + 1)
            else:
                return None
        return self._notify()

    def _simulation_loop(self) -> None:
        while not self._stop.wait(self.simulation_tick_seconds):
            try:
                self.simulation_step()
                self._last_error = None
            except Exception as error:  # keep UI alive and expose diagnostics
                self._last_error = f"{type(error).__name__}: {error}"

    def start(self) -> None:
        with self._lock:
            if self._thread is not None and self._thread.is_alive():
                return
            self._stop.clear()
            self._thread = threading.Thread(
                target=self._simulation_loop,
                name="microsense-simulation",
                daemon=True,
            )
            self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        thread = self._thread
        if thread is not None and thread.is_alive():
            thread.join(timeout=2.0)
        self._thread = None

    def manual_trigger(self, label: str = "nail_biting", confidence: float = 0.92) -> dict[str, Any]:
        if label not in SIM_LABELS:
            raise ApiError(400, "invalid_label", f"unknown simulated label: {label}")
        if not 0.0 <= float(confidence) <= 1.0:
            raise ApiError(400, "invalid_confidence", "confidence must be in [0, 1]")
        with self._lock:
            self.store.add_event(
                LABEL_NAMES_ZH[label],
                "疑似",
                label=label,
                confidence=float(confidence),
                source="manual-simulation",
            )
        return self._notify()

    def thresholds(self) -> dict[str, Any]:
        with self._lock:
            return {
                "user_id": "demo",
                "base_thresholds": dict(self.calibrator.profile.base_thresholds),
                "thresholds": dict(self.calibrator.profile.thresholds),
                "statistics": {
                    "correct": dict(self.calibrator.profile.total_correct),
                    "false_positive": dict(self.calibrator.profile.total_false_positive),
                    "unclear": dict(self.calibrator.profile.total_unclear),
                },
                "note": "仅用于用户确认/误报后的阈值校准，不修改模型权重。",
            }

    def reset_thresholds(self) -> dict[str, Any]:
        with self._lock:
            self.calibrator = FeedbackCalibrator.fresh(
                list(SIM_LABELS), base_threshold=0.50
            )
            self._save_calibrator()
            if self.detector is not None:
                for label in SIM_LABELS:
                    self.detector.set_class_threshold(label, 0.50)
        return self.thresholds()

    def predict_window(self, window: Any) -> dict[str, Any]:
        try:
            return self.runtime.predict_window(window)
        except ValueError as error:
            raise ApiError(400, "invalid_window", str(error)) from error
        except Exception as error:
            raise ApiError(503, "model_unavailable", f"{type(error).__name__}: {error}") from error

    def health(self) -> dict[str, Any]:
        with self._lock:
            return {
                "status": "ok",
                "backend_version": __version__,
                "mode": "simulated",
                "simulation_running": bool(self._thread and self._thread.is_alive()),
                "simulation_tick_seconds": self.simulation_tick_seconds,
                "simulation_cooldown_seconds": self.simulation_cooldown_seconds,
                "websocket_clients": self.hub.count,
                "last_simulation_error": self._last_error,
                "state_counts": self.store.stats(),
                "model": self.runtime.status(),
                "hardware": self.hardware.status(),
            }

