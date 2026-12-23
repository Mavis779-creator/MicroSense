"""Dependency-free HTTP + WebSocket server for the integrated MicroSense demo."""

from __future__ import annotations

import argparse
import base64
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import mimetypes
from pathlib import Path
import socket
import struct
import sys
import threading
from typing import Any
from urllib.parse import unquote, urlparse
import webbrowser

from .hub import WebSocketClient
from .service import MicroSenseService
from .state import ApiError


ROOT = Path(__file__).resolve().parents[2]
GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


class MicroSenseHTTPServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(
        self,
        address: tuple[str, int],
        service: MicroSenseService,
        static_dir: str | Path,
        *,
        verbose: bool = False,
    ) -> None:
        self.service = service
        self.static_dir = Path(static_dir).resolve()
        self.verbose = verbose
        super().__init__(address, MicroSenseRequestHandler)


class MicroSenseRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server: MicroSenseHTTPServer

    def log_message(self, fmt: str, *args: Any) -> None:
        if self.server.verbose:
            super().log_message(fmt, *args)

    def _common_headers(self) -> None:
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("X-Content-Type-Options", "nosniff")

    def _send_bytes(
        self,
        status: int,
        body: bytes,
        content_type: str,
        *,
        cache_control: str = "no-store",
    ) -> None:
        self.send_response(status)
        self._common_headers()
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache_control)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _send_json(self, status: int, value: Any) -> None:
        body = json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self._send_bytes(status, body, "application/json; charset=utf-8")

    def _error(self, error: ApiError) -> None:
        self._send_json(
            error.status,
            {"ok": False, "error": {"code": error.code, "message": error.message}},
        )

    def _read_json(self) -> Any:
        raw_length = self.headers.get("Content-Length", "0")
        try:
            length = int(raw_length)
        except ValueError as error:
            raise ApiError(400, "invalid_length", "invalid Content-Length") from error
        if length < 0 or length > 2_000_000:
            raise ApiError(413, "payload_too_large", "JSON body must be below 2 MB")
        raw = self.rfile.read(length) if length else b"{}"
        try:
            return json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, ValueError) as error:
            raise ApiError(400, "invalid_json", "request body is not valid UTF-8 JSON") from error

    def do_OPTIONS(self) -> None:
        self._send_bytes(204, b"", "text/plain")

    def do_HEAD(self) -> None:
        self.do_GET()

    def do_GET(self) -> None:
        try:
            path = urlparse(self.path).path
            if path == "/ws/events":
                self._websocket()
                return
            if path in {"/api/health", "/api/healthz"}:
                self._send_json(200, self.server.service.health())
                return
            if path == "/api/state":
                self._send_json(200, self.server.service.store.snapshot())
                return
            if path == "/api/thresholds":
                self._send_json(200, self.server.service.thresholds())
                return
            if path == "/api/hardware":
                self._send_json(200, self.server.service.hardware.status())
                return
            if path.startswith("/api/"):
                raise ApiError(404, "not_found", "API route does not exist")
            self._serve_static(path)
        except ApiError as error:
            self._error(error)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as error:
            try:
                self._error(ApiError(500, "internal_error", f"{type(error).__name__}: {error}"))
            except (BrokenPipeError, ConnectionResetError):
                pass

    def do_POST(self) -> None:
        try:
            path = urlparse(self.path).path
            body = self._read_json()
            if path == "/api/state":
                if not isinstance(body, dict) or "action" not in body:
                    raise ApiError(400, "invalid_payload", "body must contain action and payload")
                state = self.server.service.handle_action(body.get("action"), body.get("payload"))
                self._send_json(200, state)
                return
            if path == "/api/model/infer":
                if not isinstance(body, dict) or "window" not in body:
                    raise ApiError(400, "invalid_payload", "body must contain a window array")
                result = self.server.service.predict_window(body["window"])
                self._send_json(200, {"ok": True, **result})
                return
            if path == "/api/simulation/trigger":
                if not isinstance(body, dict):
                    raise ApiError(400, "invalid_payload", "body must be an object")
                state = self.server.service.manual_trigger(
                    str(body.get("label", "nail_biting")),
                    float(body.get("confidence", 0.92)),
                )
                self._send_json(200, {"ok": True, "mode": "simulated", "state": state})
                return
            if path == "/api/thresholds/reset":
                self._send_json(200, {"ok": True, **self.server.service.reset_thresholds()})
                return
            raise ApiError(404, "not_found", "API route does not exist")
        except ApiError as error:
            self._error(error)
        except (ValueError, TypeError) as error:
            self._error(ApiError(400, "invalid_payload", str(error)))
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as error:
            try:
                self._error(ApiError(500, "internal_error", f"{type(error).__name__}: {error}"))
            except (BrokenPipeError, ConnectionResetError):
                pass

    def _serve_static(self, path: str) -> None:
        if not self.server.static_dir.exists():
            self._send_json(
                503,
                {
                    "ok": False,
                    "error": {
                        "code": "frontend_missing",
                        "message": "live frontend build is missing; run the frontend build first",
                    },
                },
            )
            return
        relative = unquote(path).lstrip("/") or "index.html"
        candidate = (self.server.static_dir / relative).resolve()
        if not candidate.is_relative_to(self.server.static_dir):
            raise ApiError(403, "forbidden", "invalid static path")
        if candidate.is_dir():
            candidate = candidate / "index.html"
        if not candidate.exists() or not candidate.is_file():
            raise ApiError(404, "not_found", "static resource not found")
        content_type = mimetypes.guess_type(candidate.name)[0] or "application/octet-stream"
        if content_type.startswith("text/") or content_type in {
            "application/javascript", "application/json", "image/svg+xml"
        }:
            content_type += "; charset=utf-8"
        cache = "public, max-age=3600" if candidate.parent.name == "assets" else "no-cache"
        self._send_bytes(200, candidate.read_bytes(), content_type, cache_control=cache)

    @staticmethod
    def _decode_client_frame(data: bytes) -> tuple[int, bytes]:
        if len(data) < 2:
            return -1, b""
        first, second = data[0], data[1]
        opcode = first & 0x0F
        masked = bool(second & 0x80)
        length = second & 0x7F
        offset = 2
        if length == 126:
            if len(data) < offset + 2:
                return -1, b""
            length = struct.unpack("!H", data[offset : offset + 2])[0]
            offset += 2
        elif length == 127:
            if len(data) < offset + 8:
                return -1, b""
            length = struct.unpack("!Q", data[offset : offset + 8])[0]
            offset += 8
        mask_length = 4 if masked else 0
        if len(data) < offset + mask_length + length:
            return -1, b""
        mask = data[offset : offset + mask_length]
        offset += mask_length
        payload = data[offset : offset + length]
        if masked:
            payload = bytes(byte ^ mask[i % 4] for i, byte in enumerate(payload))
        return opcode, payload

    def _websocket(self) -> None:
        upgrade = self.headers.get("Upgrade", "").lower()
        connection = self.headers.get("Connection", "").lower()
        key = self.headers.get("Sec-WebSocket-Key")
        if upgrade != "websocket" or "upgrade" not in connection or not key:
            raise ApiError(426, "upgrade_required", "WebSocket upgrade required")
        accept = base64.b64encode(
            __import__("hashlib").sha1((key + GUID).encode("ascii")).digest()
        ).decode("ascii")
        response = (
            "HTTP/1.1 101 Switching Protocols\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Accept: {accept}\r\n\r\n"
        )
        self.connection.sendall(response.encode("ascii"))
        self.close_connection = True
        client: WebSocketClient | None = None
        try:
            client = self.server.service.hub.register(
                self.connection,
                self.client_address,
                self.server.service.store.snapshot(),
            )
            self.connection.settimeout(0.75)
            while True:
                try:
                    data = self.connection.recv(4096)
                except socket.timeout:
                    continue
                if not data:
                    break
                opcode, payload = self._decode_client_frame(data)
                if opcode == 8:
                    try:
                        client.send_frame(payload[:2], opcode=8)
                    except OSError:
                        pass
                    break
                if opcode == 9:
                    client.send_frame(payload, opcode=10)
        except (OSError, BrokenPipeError, ConnectionResetError):
            pass
        finally:
            if client is not None:
                self.server.service.hub.unregister(client)


def create_server(
    service: MicroSenseService,
    host: str = "127.0.0.1",
    port: int = 8000,
    *,
    static_dir: str | Path | None = None,
    verbose: bool = False,
) -> MicroSenseHTTPServer:
    return MicroSenseHTTPServer(
        (host, port),
        service,
        static_dir or ROOT / "frontend" / "dist-live",
        verbose=verbose,
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="MicroSense integrated local demo server")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--data-dir", default=str(ROOT / "runtime_data"))
    parser.add_argument("--static-dir", default=str(ROOT / "frontend" / "dist-live"))
    parser.add_argument("--checkpoint", default=None)
    parser.add_argument("--no-simulation", action="store_true")
    parser.add_argument("--simulation-tick", type=float, default=0.20)
    parser.add_argument("--simulation-cooldown", type=float, default=12.0)
    parser.add_argument("--open-browser", action="store_true")
    parser.add_argument("--verbose", action="store_true")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    service = MicroSenseService(
        args.data_dir,
        checkpoint=args.checkpoint,
        simulation_tick_seconds=args.simulation_tick,
        simulation_cooldown_seconds=args.simulation_cooldown,
        auto_start=False,
    )
    server = create_server(
        service, args.host, args.port, static_dir=args.static_dir, verbose=args.verbose
    )
    if not args.no_simulation:
        service.start()
    print(f"MicroSense 集成演示已启动：http://{args.host}:{args.port}/")
    print(f"模式：仿真数据；API 状态：http://{args.host}:{args.port}/api/state")
    print("按 Ctrl+C 停止。")
    if args.open_browser:
        threading.Timer(
            0.9, lambda: webbrowser.open(f"http://{args.host}:{args.port}/")
        ).start()
    try:
        server.serve_forever(poll_interval=0.25)
    except KeyboardInterrupt:
        pass
    finally:
        service.stop()
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

