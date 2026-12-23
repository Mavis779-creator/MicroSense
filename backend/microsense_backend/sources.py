"""Data sources used by the integration backend.

Only ScriptedSensorSource runs by default. HardwareBridgeStub is an explicit
placeholder for a future Android/OPPO bridge; CsvReplaySource is a working
offline replay utility for real public CSV/ZIP files.
"""

from __future__ import annotations

from collections import deque
from dataclasses import dataclass
import csv
import io
import math
from pathlib import Path
from typing import Iterator, Sequence
import zipfile

import numpy as np


@dataclass(frozen=True)
class ScriptedObservation:
    label: str
    confidence: float
    gate_probability: float


class ScriptedSensorSource:
    """Accelerated, deterministic observations for frontend demonstrations."""

    mode = "scripted-simulation"
    PLAN = (
        ScriptedObservation("nail_biting", 0.92, 0.91),
        ScriptedObservation("nail_biting", 0.91, 0.90),
        ScriptedObservation("nail_biting", 0.93, 0.92),
        ScriptedObservation("face_touch", 0.82, 0.90),
        ScriptedObservation("face_touch", 0.80, 0.88),
        ScriptedObservation("eating", 0.84, 0.93),
        ScriptedObservation("eating", 0.81, 0.90),
        ScriptedObservation("nail_biting", 0.90, 0.89),
        ScriptedObservation("nail_biting", 0.91, 0.90),
        ScriptedObservation("nail_biting", 0.89, 0.88),
        ScriptedObservation("hand_tapping", 0.77, 0.72),
        ScriptedObservation("hand_tapping", 0.75, 0.70),
        ScriptedObservation("staying_still", 0.96, 0.03),
        ScriptedObservation("staying_still", 0.95, 0.04),
        ScriptedObservation("staying_still", 0.97, 0.02),
    )

    def __init__(self) -> None:
        self._index = -1

    def reset(self) -> None:
        self._index = -1

    def next_observation(self) -> ScriptedObservation:
        self._index += 1
        return self.PLAN[self._index % len(self.PLAN)]


class HardwareBridgeStub:
    """Contract placeholder; deliberately does not pretend a watch is connected."""

    mode = "hardware-unavailable"

    def status(self) -> dict:
        return {
            "available": False,
            "connected": False,
            "simulated": True,
            "reason": "真实 OPPO/Android 采集桥尚未接入，当前使用仿真数据源。",
            "required_future_inputs": [
                "经用户授权的腕部六轴运动样本",
                "设备型号、坐标轴方向、量程与采样时间戳",
                "手机端仅统计型用屏/交互事件，不上传屏幕内容",
            ],
        }

    def connect(self) -> None:
        raise NotImplementedError("hardware bridge is a placeholder in v0.2")

    def read_sample(self) -> Sequence[float]:
        raise NotImplementedError("hardware bridge is a placeholder in v0.2")


class CsvReplaySource:
    """Replay wrist channels from ADAM-Sense, StresSense or a custom CSV/ZIP.

    The source yields raw six-channel rows in acquisition order. Speed only
    affects optional pacing at the call site; this class is an offline
    iterator and does not alter timestamps or claim a sampling rate.
    """

    ADAM_COLUMNS = ("Ax_w", "Ay_w", "Az_w", "Gx_w", "Gy_w", "Gz_w")
    RAW_COLUMNS = ("Ax", "Ay", "Az", "Gx", "Gy", "Gz")

    def __init__(self, source: str | Path, columns: Sequence[str] | None = None) -> None:
        self.source = Path(source)
        self.columns = tuple(columns) if columns else None

    def _open_text(self):
        if not self.source.exists():
            raise FileNotFoundError(self.source)
        if zipfile.is_zipfile(self.source):
            archive = zipfile.ZipFile(self.source)
            names = [
                n for n in archive.namelist()
                if n.lower().endswith(".csv")
                and not n.startswith("__MACOSX/")
                and not Path(n).name.startswith("._")
            ]
            if not names:
                archive.close()
                raise ValueError("no CSV found in archive")
            names.sort(key=lambda n: (len(Path(n).parts), len(n), n))
            binary = archive.open(names[0])
            text = io.TextIOWrapper(binary, encoding="utf-8-sig", newline="")
            return archive, binary, text
        binary = self.source.open("rb")
        text = io.TextIOWrapper(binary, encoding="utf-8-sig", newline="")
        return None, binary, text

    def iter_rows(self, *, limit: int | None = None) -> Iterator[list[float]]:
        archive, binary, text = self._open_text()
        try:
            reader = csv.DictReader(text)
            fields = set(reader.fieldnames or [])
            if self.columns:
                columns = self.columns
                missing = sorted(set(columns) - fields)
                if missing:
                    raise ValueError(f"CSV missing replay columns: {missing}")
            elif set(self.ADAM_COLUMNS).issubset(fields):
                columns = self.ADAM_COLUMNS
            elif set(self.RAW_COLUMNS).issubset(fields):
                columns = self.RAW_COLUMNS
            else:
                raise ValueError("cannot infer wrist columns; pass explicit columns")
            count = 0
            for row in reader:
                if limit is not None and count >= limit:
                    break
                try:
                    vector = [float(row[name]) for name in columns]
                except (TypeError, ValueError):
                    continue
                if all(math.isfinite(value) for value in vector):
                    yield vector
                    count += 1
        finally:
            text.close()
            binary.close()
            if archive is not None:
                archive.close()

    def iter_windows(
        self, *, window_size: int = 150, hop_size: int = 25, max_windows: int | None = None
    ) -> Iterator[np.ndarray]:
        if window_size < 2 or hop_size < 1:
            raise ValueError("invalid window parameters")
        buffer: deque[list[float]] = deque(maxlen=window_size)
        produced = 0
        rows_seen = 0
        for row in self.iter_rows():
            buffer.append(row)
            rows_seen += 1
            if (
                rows_seen >= window_size
                and (rows_seen - window_size) % hop_size == 0
            ):
                yield np.asarray(buffer, dtype=np.float32)
                produced += 1
                if max_windows is not None and produced >= max_windows:
                    break

