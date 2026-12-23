"""Thread-safe state machine compatible with the supplied frontend's API contract."""

from __future__ import annotations

import copy
from datetime import datetime
import json
import math
import os
from pathlib import Path
import threading
from typing import Any
import uuid


class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


def _bars(length: int, seed: int) -> list[int]:
    return [
        max(0, round(18 + 9 * math.sin((i + seed) * 0.73) + 4 * math.cos(i * 1.91)))
        for i in range(length)
    ]


def fresh_simulated_state() -> dict[str, Any]:
    """Return an original, deterministic, explicitly simulated starting state."""

    today_bars = [
        4, 7, 12, 9, 16, 22, 18, 11, 13, 25, 31, 27,
        19, 12, 9, 17, 24, 20, 14, 8, 5, 2, 0, 0,
    ]
    state: dict[str, Any] = {
        "mode": "simulated",
        "minutes": 247,
        "connected": True,
        "active": True,
        "modules": [True, True, True, False],
        "goal": 3,
        "periods": [
            [28, 42, 198, 3, 38, 82, today_bars],
            [31, 54, 1390, 19, 41, 79, _bars(7, 2)],
            [29, 61, 5840, 82, 43, 80, _bars(30, 5)],
        ],
        "samples": [],
        "records": [],
    }
    return state


class StateStore:
    """Event/settings store with JSON persistence and optimistic event matching."""

    MODIFIABLE = {"connected", "active", "modules", "goal"}
    RECORD_STATUSES = {"已完成", "已跳过", "已标注", "提醒", "识别"}
    FEEDBACK_STATUSES = {"已确认", "已排除"}
    PUBLIC_KEYS = (
        "mode", "minutes", "connected", "active", "modules", "goal",
        "periods", "events", "samples",
    )

    def __init__(self, path: str | Path) -> None:
        self.path = Path(path)
        self._lock = threading.RLock()
        self._state = self._load()

    def _load(self) -> dict[str, Any]:
        if not self.path.exists():
            return fresh_simulated_state()
        try:
            value = json.loads(self.path.read_text(encoding="utf-8"))
            if isinstance(value, dict) and all(
                key in value for key in ("minutes", "connected", "active", "modules", "goal", "periods", "records")
            ):
                return value
        except (OSError, ValueError, TypeError):
            pass
        return fresh_simulated_state()

    def _persist_locked(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        temporary = self.path.with_name(self.path.name + f".{os.getpid()}.tmp")
        temporary.write_text(
            json.dumps(self._state, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
        os.replace(temporary, self.path)

    def _public_locked(self) -> dict[str, Any]:
        public = {key: copy.deepcopy(self._state.get(key)) for key in self.PUBLIC_KEYS}
        public["events"] = [
            [record["time"], record["name"], record["status"]]
            for record in self._state["records"]
        ]
        return public

    def snapshot(self) -> dict[str, Any]:
        with self._lock:
            return self._public_locked()

    def stats(self) -> dict[str, int]:
        with self._lock:
            return {
                "events": len(self._state["records"]),
                "samples": len(self._state["samples"]),
            }

    @staticmethod
    def _time_now() -> str:
        return datetime.now().strftime("%H:%M")

    def add_event(
        self,
        name: str,
        status: str,
        *,
        label: str | None = None,
        confidence: float | None = None,
        source: str = "system",
    ) -> dict[str, Any]:
        with self._lock:
            record = {
                "id": uuid.uuid4().hex,
                "time": self._time_now(),
                "name": str(name)[:80],
                "status": str(status),
                "label": label,
                "confidence": None if confidence is None else float(confidence),
                "source": source,
                "created_at": datetime.now().isoformat(timespec="seconds"),
            }
            self._state["records"].insert(0, record)
            del self._state["records"][500:]
            self._persist_locked()
            return copy.deepcopy(record)

    def set_minutes(self, minutes: int) -> bool:
        with self._lock:
            value = max(0, min(1440, int(minutes)))
            if value == self._state["minutes"]:
                return False
            self._state["minutes"] = value
            self._persist_locked()
            return True

    def _apply_set_locked(self, key: Any, value: Any) -> None:
        if key not in self.MODIFIABLE:
            raise ApiError(400, "invalid_setting", "action set only allows connected, active, modules, goal")
        if key in {"connected", "active"}:
            if not isinstance(value, bool):
                raise ApiError(400, "invalid_value", f"{key} must be boolean")
            self._state[key] = value
        elif key == "goal":
            if isinstance(value, bool) or not isinstance(value, int) or not 1 <= value <= 4:
                raise ApiError(400, "invalid_goal", "goal must be an integer from 1 to 4")
            self._state[key] = value
        elif key == "modules":
            if not isinstance(value, list) or len(value) != 4 or not all(isinstance(v, bool) for v in value):
                raise ApiError(400, "invalid_modules", "modules must contain four booleans")
            self._state["modules"] = list(value)

    def _apply_record_locked(self, payload: Any) -> None:
        if not isinstance(payload, dict):
            raise ApiError(400, "invalid_payload", "record payload must be an object")
        name = payload.get("name")
        status = payload.get("status")
        if not isinstance(name, str) or not name.strip() or len(name.strip()) > 40:
            raise ApiError(400, "invalid_name", "record name must be a non-empty short string")
        if status not in self.RECORD_STATUSES:
            raise ApiError(400, "invalid_status", "unsupported record status")
        self._state["records"].insert(
            0,
            {
                "id": uuid.uuid4().hex,
                "time": self._time_now(),
                "name": name.strip(),
                "status": status,
                "label": None,
                "confidence": None,
                "source": "user",
                "created_at": datetime.now().isoformat(timespec="seconds"),
            },
        )
        del self._state["records"][500:]

    def _apply_sample_locked(self, payload: Any) -> None:
        if not isinstance(payload, str) or not payload.strip() or len(payload.strip()) > 40:
            raise ApiError(400, "invalid_sample", "sample must be a short label")
        label = payload.strip()
        self._state["samples"].append(label)
        self._state["records"].insert(
            0,
            {
                "id": uuid.uuid4().hex,
                "time": self._time_now(),
                "name": label,
                "status": "已标注",
                "label": None,
                "confidence": None,
                "source": "user_sample",
                "created_at": datetime.now().isoformat(timespec="seconds"),
            },
        )
        del self._state["records"][500:]

    def _apply_feedback_locked(self, payload: Any) -> tuple[dict[str, Any], bool]:
        if not isinstance(payload, dict):
            raise ApiError(400, "invalid_payload", "feedback payload must be an object")
        index = payload.get("index")
        event = payload.get("event")
        status = payload.get("status")
        records = self._state["records"]
        if isinstance(index, bool) or not isinstance(index, int) or not 0 <= index < len(records):
            raise ApiError(409, "feedback_conflict", "event index no longer exists")
        if (
            not isinstance(event, list)
            or len(event) != 3
            or not all(isinstance(value, str) for value in event)
        ):
            raise ApiError(400, "invalid_event", "event must be [time, name, status]")
        if status not in self.FEEDBACK_STATUSES:
            raise ApiError(400, "invalid_status", "feedback status must be 已确认 or 已排除")
        record = records[index]
        original = [record["time"], record["name"], record["status"]]
        if original != event:
            raise ApiError(409, "feedback_conflict", "the event changed or moved; refresh state before retrying")
        if record["status"] in self.FEEDBACK_STATUSES:
            if record["status"] == status:
                return copy.deepcopy(record), False
            raise ApiError(409, "feedback_conflict", "feedback was already finalized with another status")
        record["status"] = status
        record["feedback_at"] = datetime.now().isoformat(timespec="seconds")
        return copy.deepcopy(record), True

    def apply(self, action: Any, payload: Any) -> tuple[dict[str, Any], dict[str, Any] | None, bool]:
        """Apply one frontend action.

        Returns ``(public_state, feedback_record, changed)``.
        """

        if not isinstance(action, str):
            raise ApiError(400, "invalid_action", "action must be a string")
        with self._lock:
            feedback_record: dict[str, Any] | None = None
            changed = True
            if action == "set":
                if not isinstance(payload, dict):
                    raise ApiError(400, "invalid_payload", "set payload must be an object")
                self._apply_set_locked(payload.get("key"), payload.get("value"))
            elif action == "record":
                self._apply_record_locked(payload)
            elif action == "feedback":
                feedback_record, changed = self._apply_feedback_locked(payload)
            elif action == "sample":
                self._apply_sample_locked(payload)
            elif action == "clear":
                self._state = fresh_simulated_state()
            else:
                raise ApiError(400, "invalid_action", f"unsupported action: {action}")
            if changed:
                self._persist_locked()
            return self._public_locked(), feedback_record, changed

