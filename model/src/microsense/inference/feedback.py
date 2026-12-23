"""Conservative per-user threshold calibration from explicit feedback.

Feedback changes decision thresholds only. It never silently modifies model
weights or treats an unconfirmed prediction as a ground-truth label.
"""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
import json
from pathlib import Path


@dataclass
class ThresholdProfile:
    labels: list[str]
    base_thresholds: dict[str, float]
    thresholds: dict[str, float]
    correct_streaks: dict[str, int] = field(default_factory=dict)
    total_correct: dict[str, int] = field(default_factory=dict)
    total_false_positive: dict[str, int] = field(default_factory=dict)
    total_unclear: dict[str, int] = field(default_factory=dict)

    def to_dict(self) -> dict:
        return asdict(self)

    @classmethod
    def from_dict(cls, values: dict) -> "ThresholdProfile":
        return cls(**values)


class FeedbackCalibrator:
    def __init__(
        self,
        profile: ThresholdProfile,
        *,
        step_up: float = 0.03,
        step_down: float = 0.01,
        max_threshold: float = 0.95,
        relax_after_correct: int = 3,
    ) -> None:
        self.profile = profile
        self.step_up = step_up
        self.step_down = step_down
        self.max_threshold = max_threshold
        self.relax_after_correct = max(1, relax_after_correct)
        for label in self.profile.labels:
            self.profile.thresholds.setdefault(
                label, self.profile.base_thresholds.get(label, 0.50)
            )
            self.profile.correct_streaks.setdefault(label, 0)
            self.profile.total_correct.setdefault(label, 0)
            self.profile.total_false_positive.setdefault(label, 0)
            self.profile.total_unclear.setdefault(label, 0)

    @classmethod
    def fresh(cls, labels: list[str], base_threshold: float = 0.50) -> "FeedbackCalibrator":
        labels = list(labels)
        profile = ThresholdProfile(
            labels=labels,
            base_thresholds={label: base_threshold for label in labels},
            thresholds={label: base_threshold for label in labels},
        )
        return cls(profile)

    def threshold_for(self, label: str) -> float:
        return float(self.profile.thresholds[label])

    def record(
        self, label: str, feedback: str, *, predicted_confidence: float | None = None
    ) -> float:
        """Update and return the calibrated threshold for ``label``.

        ``feedback`` is one of ``correct``, ``false_positive`` or ``unclear``.
        A false positive raises the class threshold; only repeated correct
        confirmations relax it, and never below the initial base threshold.
        """

        if label not in self.profile.thresholds:
            raise KeyError(label)
        normalized = feedback.strip().lower()
        before = self.profile.thresholds[label]
        if normalized == "false_positive":
            self.profile.total_false_positive[label] += 1
            self.profile.correct_streaks[label] = 0
            proposed = max(before, self.profile.base_thresholds[label])
            if predicted_confidence is not None:
                # If the user rejected a prediction, make it harder to repeat:
                # at least one step above the rejected confidence.
                proposed = max(proposed, float(predicted_confidence) + self.step_up)
            else:
                proposed = before + self.step_up
            self.profile.thresholds[label] = min(self.max_threshold, proposed)
        elif normalized == "correct":
            self.profile.total_correct[label] += 1
            self.profile.correct_streaks[label] += 1
            if self.profile.correct_streaks[label] >= self.relax_after_correct:
                floor = self.profile.base_thresholds[label]
                self.profile.thresholds[label] = max(floor, before - self.step_down)
                self.profile.correct_streaks[label] = 0
        elif normalized == "unclear":
            self.profile.total_unclear[label] += 1
            self.profile.correct_streaks[label] = 0
        else:
            raise ValueError("feedback must be correct, false_positive or unclear")
        return float(self.profile.thresholds[label])

    def save(self, path: str | Path) -> None:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(
            json.dumps(self.profile.to_dict(), ensure_ascii=False, indent=2),
            encoding="utf-8",
        )

    @classmethod
    def load(
        cls,
        path: str | Path,
        *,
        step_up: float = 0.03,
        step_down: float = 0.01,
        max_threshold: float = 0.95,
        relax_after_correct: int = 3,
    ) -> "FeedbackCalibrator":
        values = json.loads(Path(path).read_text(encoding="utf-8"))
        return cls(
            ThresholdProfile.from_dict(values),
            step_up=step_up,
            step_down=step_down,
            max_threshold=max_threshold,
            relax_after_correct=relax_after_correct,
        )

