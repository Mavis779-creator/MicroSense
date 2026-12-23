"""Evaluation metrics designed for class imbalance and false-alarm analysis."""

from __future__ import annotations

from typing import Sequence

import numpy as np
from sklearn.metrics import accuracy_score, balanced_accuracy_score, confusion_matrix


def classification_metrics(
    y_true: Sequence[int] | np.ndarray,
    y_pred: Sequence[int] | np.ndarray,
    labels: Sequence[str],
    *,
    target_label: str = "nail_biting",
) -> dict:
    """Compute overall, per-class and target-vs-rest window metrics.

    These are window-level metrics. Event-level false alarms per hour require
    continuous target-device recordings and are deliberately not inferred
    from overlapping public-data windows.
    """

    truth = np.asarray(y_true, dtype=np.int64)
    prediction = np.asarray(y_pred, dtype=np.int64)
    n_labels = len(labels)
    if len(truth) != len(prediction):
        raise ValueError("truth and prediction lengths differ")
    if len(truth) == 0:
        raise ValueError("cannot evaluate an empty set")
    matrix = confusion_matrix(truth, prediction, labels=np.arange(n_labels))
    per_class: dict[str, dict[str, float | int]] = {}
    recalls: list[float] = []
    f1_values: list[float] = []
    for index, label in enumerate(labels):
        tp = int(matrix[index, index])
        support = int(matrix[index, :].sum())
        predicted = int(matrix[:, index].sum())
        recall = float(tp / support) if support else 0.0
        precision = float(tp / predicted) if predicted else 0.0
        f1 = (
            float(2 * precision * recall / (precision + recall))
            if precision + recall
            else 0.0
        )
        per_class[label] = {
            "precision": precision,
            "recall": recall,
            "f1": f1,
            "support": support,
        }
        recalls.append(recall)
        f1_values.append(f1)

    result: dict = {
        "window_count": int(len(truth)),
        "accuracy": float(accuracy_score(truth, prediction)),
        "balanced_accuracy": float(balanced_accuracy_score(truth, prediction)),
        "macro_f1": float(np.mean(f1_values)),
        "macro_recall": float(np.mean(recalls)),
        "per_class": per_class,
        "confusion_matrix": matrix.tolist(),
    }
    if target_label in labels:
        index = list(labels).index(target_label)
        target_truth = truth == index
        target_prediction = prediction == index
        tp = int(np.sum(target_truth & target_prediction))
        fn = int(np.sum(target_truth & ~target_prediction))
        fp = int(np.sum(~target_truth & target_prediction))
        tn = int(np.sum(~target_truth & ~target_prediction))
        result["target_vs_rest"] = {
            "label": target_label,
            "tp": tp,
            "fn": fn,
            "fp": fp,
            "tn": tn,
            "precision": float(tp / (tp + fp)) if tp + fp else 0.0,
            "recall": float(tp / (tp + fn)) if tp + fn else 0.0,
            "false_positive_rate": float(fp / (fp + tn)) if fp + tn else 0.0,
            "specificity": float(tn / (tn + fp)) if tn + fp else 0.0,
        }
    return result

