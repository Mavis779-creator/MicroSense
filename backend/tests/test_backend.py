"""End-to-end tests for backend state, simulation, HTTP, WebSocket and model bridge."""

from __future__ import annotations

import base64
from contextlib import contextmanager
import http.client
import json
import os
from pathlib import Path
import shutil
import socket
import struct
import threading
import unittest
import uuid

from microsense_backend.server import create_server
from microsense_backend.service import MicroSenseService
from microsense_backend.sources import CsvReplaySource
from microsense_backend.state import ApiError, StateStore


ROOT = Path(__file__).resolve().parents[2]


@contextmanager
def scratch_dir():
    path = ROOT / ".test_tmp_backend" / uuid.uuid4().hex
    path.mkdir(parents=True)
    try:
        yield path
    finally:
        shutil.rmtree(path, ignore_errors=True)


def http_json(port: int, method: str, path: str, body=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=8)
    payload = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json"} if payload is not None else {}
    connection.request(method, path, body=payload, headers=headers)
    response = connection.getresponse()
    raw = response.read()
    connection.close()
    content_type = response.getheader("Content-Type", "")
    parsed = json.loads(raw.decode("utf-8")) if "json" in content_type else raw.decode("utf-8")
    return response.status, parsed, dict(response.getheaders())


class _WSReader:
    def __init__(self, sock: socket.socket, initial: bytes = b"") -> None:
        self.sock = sock
        self.buffer = initial

    def _need(self, count: int) -> None:
        while len(self.buffer) < count:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise EOFError
            self.buffer += chunk

    def read_text(self) -> str:
        self._need(2)
        first, second = self.buffer[0], self.buffer[1]
        length = second & 0x7F
        offset = 2
        if length == 126:
            self._need(4)
            length = struct.unpack("!H", self.buffer[2:4])[0]
            offset = 4
        elif length == 127:
            self._need(10)
            length = struct.unpack("!Q", self.buffer[2:10])[0]
            offset = 10
        self._need(offset + length)
        payload = self.buffer[offset : offset + length]
        self.buffer = self.buffer[offset + length :]
        if first & 0x0F != 1:
            raise AssertionError(f"unexpected opcode {first & 0x0F}")
        return payload.decode("utf-8")


class StateContractTests(unittest.TestCase):
    def test_settings_records_samples_persistence_and_conflict(self) -> None:
        with scratch_dir() as tmp:
            store = StateStore(tmp / "state.json")
            state, _, _ = store.apply("set", {"key": "goal", "value": 4})
            self.assertEqual(state["goal"], 4)
            with self.assertRaises(ApiError) as context:
                store.apply("set", {"key": "minutes", "value": 999})
            self.assertEqual(context.exception.status, 400)
            state, _, _ = store.apply("record", {"name": "手部放松", "status": "已完成"})
            self.assertEqual(state["events"][0][1:], ["手部放松", "已完成"])
            state, _, _ = store.apply("sample", "咬指甲")
            self.assertEqual(state["samples"], ["咬指甲"])
            self.assertEqual(state["events"][0][2], "已标注")
            # The original event is now at index 1; stale index 0 must conflict.
            with self.assertRaises(ApiError) as conflict:
                store.apply(
                    "feedback",
                    {"index": 0, "event": ["00:00", "不存在", "疑似"], "status": "已确认"},
                )
            self.assertEqual(conflict.exception.status, 409)
            restored = StateStore(tmp / "state.json")
            self.assertEqual(restored.snapshot()["goal"], 4)
            self.assertEqual(restored.snapshot()["samples"], ["咬指甲"])
            cleared, _, _ = store.apply("clear", None)
            self.assertEqual(cleared["goal"], 3)
            self.assertEqual(cleared["events"], [])


class SimulationAndModelTests(unittest.TestCase):
    def test_accelerated_simulation_feedback_and_threshold_calibration(self) -> None:
        with scratch_dir() as tmp:
            service = MicroSenseService(tmp / "runtime", auto_start=False)
            notifications = []
            original = service.hub.broadcast
            service.hub.broadcast = notifications.append  # type: ignore[method-assign]
            for _ in range(4):
                service.simulation_step()
            state = service.store.snapshot()
            self.assertEqual(state["mode"], "simulated")
            self.assertEqual(state["events"][0][1:], ["咬指甲", "疑似"])
            self.assertGreaterEqual(len(notifications), 1)
            original_state = state["events"][0]
            updated = service.handle_action(
                "feedback",
                {"index": 0, "event": original_state, "status": "已排除"},
            )
            self.assertEqual(updated["events"][0][2], "已排除")
            thresholds = service.thresholds()
            self.assertGreaterEqual(thresholds["thresholds"]["nail_biting"], 0.94)
            self.assertEqual(thresholds["statistics"]["false_positive"]["nail_biting"], 1)
            # The rejected 0.92-confidence pattern is now harder to trigger.
            for _ in range(40):
                service.simulation_step()
            self.assertEqual(len(service.store.snapshot()["events"]), 1)
            reset = service.reset_thresholds()
            self.assertEqual(reset["thresholds"]["nail_biting"], 0.5)
            disabled = service.handle_action("set", {"key": "active", "value": False})
            self.assertFalse(disabled["active"])
            self.assertIsNone(service.simulation_step())
            restored = service.handle_action("set", {"key": "active", "value": True})
            self.assertTrue(restored["active"])

    def test_invalid_action_raises(self) -> None:
        with scratch_dir() as tmp:
            service = MicroSenseService(tmp / "runtime", auto_start=False)
            with self.assertRaises(ApiError) as context:
                service.handle_action("sett", {"key": "active", "value": True})
            self.assertEqual(context.exception.status, 400)

    def test_model_window_validation_and_demo_inference(self) -> None:
        with scratch_dir() as tmp:
            service = MicroSenseService(tmp / "runtime", auto_start=False)
            result = service.predict_window([[0.0] * 6 for _ in range(150)])
            self.assertTrue(result["demo_checkpoint"])
            self.assertEqual(len(result["ranking"]), 6)
            self.assertTrue(0.0 <= result["gate_probability"] <= 1.0)
            with self.assertRaises(ApiError) as context:
                service.predict_window([[0.0] * 6 for _ in range(10)])
            self.assertEqual(context.exception.status, 400)

    def test_csv_replay_source_overlap(self) -> None:
        with scratch_dir() as tmp:
            path = tmp / "sample.csv"
            lines = ["Ax,Ay,Az,Gx,Gy,Gz"] + [
                ",".join(str(i + channel) for channel in range(6)) for i in range(160)
            ]
            path.write_text("\n".join(lines), encoding="utf-8")
            windows = list(
                CsvReplaySource(path).iter_windows(window_size=150, hop_size=5, max_windows=2)
            )
            self.assertEqual(len(windows), 2)
            self.assertEqual(windows[0].shape, (150, 6))
            # Second window starts at row 5, not at the end of the first window.
            self.assertEqual(float(windows[0][0, 0]), 0.0)
            self.assertEqual(float(windows[1][0, 0]), 5.0)


class NetworkIntegrationTests(unittest.TestCase):
    def setUp(self) -> None:
        self.scratch = ROOT / ".test_tmp_backend" / uuid.uuid4().hex
        self.scratch.mkdir(parents=True)
        self.service = MicroSenseService(self.scratch / "runtime", auto_start=False)
        self.server = create_server(
            self.service,
            "127.0.0.1",
            0,
            static_dir=ROOT / "frontend" / "dist-live",
        )
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.service.stop()
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)
        shutil.rmtree(self.scratch, ignore_errors=True)

    def test_http_live_frontend_contract_and_model(self) -> None:
        status, html, headers = http_json(self.port, "GET", "/")
        self.assertEqual(status, 200)
        self.assertIn("知微 MicroSense", html)
        status, state, _ = http_json(self.port, "GET", "/api/state")
        self.assertEqual(status, 200)
        self.assertEqual(state["mode"], "simulated")
        self.assertEqual(len(state["periods"]), 3)
        self.assertEqual(len(state["modules"]), 4)
        status, state, _ = http_json(
            self.port, "POST", "/api/state", {"action": "set", "payload": {"key": "goal", "value": 4}}
        )
        self.assertEqual((status, state["goal"]), (200, 4))
        status, response, _ = http_json(self.port, "POST", "/api/simulation/trigger", {})
        self.assertEqual(status, 200)
        self.assertEqual(response["state"]["events"][0][1:], ["咬指甲", "疑似"])
        status, model, _ = http_json(
            self.port, "POST", "/api/model/infer", {"window": [[0.0] * 6 for _ in range(150)]}
        )
        self.assertEqual(status, 200)
        self.assertTrue(model["demo_checkpoint"])
        status, health, _ = http_json(self.port, "GET", "/api/health")
        self.assertEqual(status, 200)
        self.assertEqual(health["mode"], "simulated")
        self.assertFalse(health["hardware"]["available"])
        self.assertTrue(health["model"]["available"])
        status, error, _ = http_json(self.port, "POST", "/api/state", {"action": "set", "payload": {"key": "bad", "value": 1}})
        self.assertEqual(status, 400)
        self.assertEqual(error["error"]["code"], "invalid_setting")

    def test_websocket_snapshot_and_live_broadcast(self) -> None:
        sock = socket.create_connection(("127.0.0.1", self.port), timeout=5)
        key = base64.b64encode(os.urandom(16)).decode("ascii")
        request = (
            "GET /ws/events HTTP/1.1\r\n"
            f"Host: 127.0.0.1:{self.port}\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\n"
            "Sec-WebSocket-Version: 13\r\n\r\n"
        )
        sock.sendall(request.encode("ascii"))
        response = b""
        marker = b"\r\n\r\n"
        while marker not in response:
            response += sock.recv(4096)
        headers, initial = response.split(marker, 1)
        self.assertIn(b"101 Switching Protocols", headers)
        reader = _WSReader(sock, initial)
        snapshot = json.loads(reader.read_text())
        self.assertEqual(snapshot["mode"], "simulated")
        status, _, _ = http_json(
            self.port,
            "POST",
            "/api/simulation/trigger",
            {"label": "nail_biting", "confidence": 0.93},
        )
        self.assertEqual(status, 200)
        update = json.loads(reader.read_text())
        self.assertEqual(update["events"][0][1:], ["咬指甲", "疑似"])
        # Trigger one more update via state POST to verify settings broadcasts.
        http_json(
            self.port,
            "POST",
            "/api/state",
            {"action": "set", "payload": {"key": "goal", "value": 2}},
        )
        update2 = json.loads(reader.read_text())
        self.assertEqual(update2["goal"], 2)
        sock.close()


if __name__ == "__main__":
    unittest.main()

