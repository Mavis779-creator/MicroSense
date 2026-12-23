"""Readers for the two real public datasets audited for MicroSense.

Both adapters standardise the six wrist motion channels to
``Ax, Ay, Az, Gx, Gy, Gz`` and keep a row-order sequence id for every
contiguous participant/activity run. No downloaded data is bundled here.
"""

from __future__ import annotations

from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any
import zipfile

import numpy as np
import pandas as pd

from ..config import CANONICAL_CHANNELS
from ..labels import normalize_label


@dataclass
class SequenceSegment:
    user: str
    activity: str
    values: np.ndarray  # float32 [time, 6], canonical channel order
    sampling_rate: float | None
    segment_id: str
    timestamp_reliable: bool


@dataclass
class LoadedDataset:
    name: str
    segments: list[SequenceSegment]
    label_names: list[str]
    sampling_rate: float | None
    audit: dict[str, Any]


def _open_csv(source: str | Path, preferred_suffix: str = ".csv") -> pd.DataFrame:
    path = Path(source).expanduser()
    if not path.exists():
        raise FileNotFoundError(path)
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            candidates = [
                n
                for n in archive.namelist()
                if n.lower().endswith(preferred_suffix)
                and not n.startswith("__MACOSX/")
                and not Path(n).name.startswith("._")
            ]
            if not candidates:
                raise ValueError(f"no {preferred_suffix} file found in {path.name}")
            candidates.sort(key=lambda n: (len(Path(n).parts), len(n), n))
            with archive.open(candidates[0]) as handle:
                return pd.read_csv(handle)
    return pd.read_csv(path)


def _contiguous_runs(frame: pd.DataFrame, keys: list[str]) -> list[pd.DataFrame]:
    """Split on changes of any key, without sorting away acquisition order."""

    if frame.empty:
        return []
    changed = frame[keys].astype(str).ne(frame[keys].astype(str).shift()).any(axis=1)
    run_id = changed.cumsum()
    return [part for _, part in frame.groupby(run_id, sort=True)]


class ADAMSenseAdapter:
    """ADAM-Sense adapter using wrist IMU channels only.

    The companion smartphone-in-pocket channels are intentionally excluded:
    they are unavailable in the planned wrist-only deployment condition.
    """

    name = "adam_sense"
    wrist_columns = {
        "Ax_w": "Ax",
        "Ay_w": "Ay",
        "Az_w": "Az",
        "Gx_w": "Gx",
        "Gy_w": "Gy",
        "Gz_w": "Gz",
    }

    @classmethod
    def load(cls, source: str | Path) -> LoadedDataset:
        raw = _open_csv(source)
        required = set(cls.wrist_columns) | {"User", "Activity"}
        missing = sorted(required - set(raw.columns))
        if missing:
            raise ValueError(f"ADAM-Sense missing columns: {missing}")

        original_rows = len(raw)
        duplicates = int(raw.duplicated().sum())
        cleaned = raw.copy()
        cleaned["User"] = cleaned["User"].astype(str).str.strip()
        cleaned["Activity"] = cleaned["Activity"].map(normalize_label)
        sensor = pd.DataFrame(
            {
                dst: pd.to_numeric(cleaned[src], errors="coerce")
                for src, dst in cls.wrist_columns.items()
            }
        )
        arrays = sensor.to_numpy(dtype=np.float64, copy=True)
        valid = np.isfinite(arrays).all(axis=1)
        valid &= cleaned["User"].ne("").to_numpy()
        valid &= cleaned["Activity"].ne("").to_numpy()
        work = cleaned.loc[valid, ["User", "Activity"]].reset_index(drop=True)
        values = arrays[valid].astype(np.float32)
        work["_row"] = np.arange(len(work))

        segments: list[SequenceSegment] = []
        for index, (_, part) in enumerate(
            enumerate(_contiguous_runs(work, ["User", "Activity"])), start=1
        ):
            idx = part["_row"].to_numpy(dtype=int)
            user = str(part["User"].iloc[0])
            activity = str(part["Activity"].iloc[0])
            segments.append(
                SequenceSegment(
                    user=user,
                    activity=activity,
                    values=values[idx],
                    sampling_rate=50.0,
                    segment_id=f"adam:u{user}:{activity}:{index}",
                    timestamp_reliable=True,
                )
            )

        labels = sorted({s.activity for s in segments})
        users = sorted({s.user for s in segments}, key=_participant_sort_key)
        pairs = {(s.user, s.activity) for s in segments}
        # Count rows, not segments, for an interpretable audit.
        row_labels: list[str] = []
        for segment in segments:
            row_labels.extend([segment.activity] * len(segment.values))
        label_counts = pd.Series(row_labels, dtype="string").value_counts().to_dict()
        audit = {
            "dataset": cls.name,
            "source_rows": original_rows,
            "usable_rows": int(valid.sum()),
            "participants": users,
            "participant_count": len(users),
            "labels": labels,
            "label_row_counts": {str(k): int(v) for k, v in label_counts.items()},
            "segment_count": len(segments),
            "participant_label_pairs": len(pairs),
            "expected_participant_label_pairs": len(users) * len(labels),
            "duplicate_rows": duplicates,
            "missing_required_rows": int(original_rows - valid.sum()),
            "sampling_rate_hz": 50.0,
            "notes": [
                "Only wrist channels *_w are used; pocket phone and GPS columns are excluded.",
                "Sampling rate is documented by the dataset documentation.",
                "Documentation reports 709,583 samples; the attached CSV contains 709,582 data rows.",
            ],
        }
        return LoadedDataset(cls.name, segments, labels, 50.0, audit)


class StresSenseAdapter:
    """StresSense adapter with explicit timestamp-quality reporting.

    The distributed CSV stores timestamps in scientific notation. In the
    audited file only ten distinct values remain, so row order is retained
    and ``timestamp_reliable`` is false. A caller must supply a sampling rate
    as an explicit assumption before windowing this dataset.
    """

    name = "stressense"
    raw_columns = {
        "Ax": "Ax",
        "Ay": "Ay",
        "Az": "Az",
        "Gx": "Gx",
        "Gy": "Gy",
        "Gz": "Gz",
    }

    @classmethod
    def load(cls, source: str | Path) -> LoadedDataset:
        raw = _open_csv(source, ".csv")
        required = set(cls.raw_columns) | {"User", "Activity", "TimeStamp"}
        missing = sorted(required - set(raw.columns))
        if missing:
            raise ValueError(f"StresSense missing columns: {missing}")

        original_rows = len(raw)
        duplicates = int(raw.duplicated().sum())
        cleaned = raw.copy()
        cleaned["User"] = cleaned["User"].astype(str).str.strip()
        cleaned["Activity"] = cleaned["Activity"].map(normalize_label)
        sensor = pd.DataFrame(
            {
                dst: pd.to_numeric(cleaned[src], errors="coerce")
                for src, dst in cls.raw_columns.items()
            }
        )
        arrays = sensor.to_numpy(dtype=np.float64, copy=True)
        valid = np.isfinite(arrays).all(axis=1)
        valid &= cleaned["User"].ne("").to_numpy()
        valid &= cleaned["Activity"].ne("").to_numpy()
        work = cleaned.loc[valid, ["User", "Activity"]].reset_index(drop=True)
        values = arrays[valid].astype(np.float32)
        work["_row"] = np.arange(len(work))

        timestamps = pd.to_numeric(raw["TimeStamp"], errors="coerce")
        timestamp_unique = int(timestamps.nunique(dropna=True))
        timestamp_reliable = timestamp_unique >= max(100, int(0.5 * max(1, original_rows)))

        segments: list[SequenceSegment] = []
        for index, (_, part) in enumerate(
            enumerate(_contiguous_runs(work, ["User", "Activity"])), start=1
        ):
            idx = part["_row"].to_numpy(dtype=int)
            user = str(part["User"].iloc[0])
            activity = str(part["Activity"].iloc[0])
            segments.append(
                SequenceSegment(
                    user=user,
                    activity=activity,
                    values=values[idx],
                    sampling_rate=None,
                    segment_id=f"stress:u{user}:{activity}:{index}",
                    timestamp_reliable=timestamp_reliable,
                )
            )

        labels = sorted({s.activity for s in segments})
        users = sorted({s.user for s in segments}, key=_participant_sort_key)
        pairs = {(s.user, s.activity) for s in segments}
        row_labels: list[str] = []
        for segment in segments:
            row_labels.extend([segment.activity] * len(segment.values))
        label_counts = pd.Series(row_labels, dtype="string").value_counts().to_dict()
        coverage = {
            label: sorted({s.user for s in segments if s.activity == label}, key=_participant_sort_key)
            for label in labels
        }
        notes = [
            "Six wrist channels Ax/Ay/Az/Gx/Gy/Gz are used; magnetometer columns are excluded.",
            "The CSV has no README or device/unit metadata.",
            f"Only {timestamp_unique} distinct TimeStamp values survive in the audited CSV.",
        ]
        if not timestamp_reliable:
            notes.append(
                "Timestamps are not reliable for real-time reconstruction; pass an explicit sampling-rate assumption."
            )
        audit = {
            "dataset": cls.name,
            "source_rows": original_rows,
            "usable_rows": int(valid.sum()),
            "participants": users,
            "participant_count": len(users),
            "labels": labels,
            "label_row_counts": {str(k): int(v) for k, v in label_counts.items()},
            "label_participant_counts": {k: len(v) for k, v in coverage.items()},
            "segment_count": len(segments),
            "participant_label_pairs": len(pairs),
            "expected_participant_label_pairs": len(users) * len(labels),
            "duplicate_rows": duplicates,
            "missing_required_rows": int(original_rows - valid.sum()),
            "sampling_rate_hz": None,
            "timestamp_unique_values": timestamp_unique,
            "timestamp_reliable": bool(timestamp_reliable),
            "notes": notes,
        }
        return LoadedDataset(cls.name, segments, labels, None, audit)


def _participant_sort_key(value: str) -> tuple[int, str]:
    return (int(value), "") if value.isdigit() else (10**9, value)


def audit_as_dict(audit: dict[str, Any]) -> dict[str, Any]:
    """Copy an audit object as plain JSON-ready data."""

    return dict(asdict(audit) if hasattr(audit, "__dataclass_fields__") else audit)

