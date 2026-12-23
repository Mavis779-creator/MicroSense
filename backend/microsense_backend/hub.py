"""Minimal RFC 6455 text-frame hub implemented with the Python standard library."""

from __future__ import annotations

import json
import socket
import struct
import threading
import uuid
from typing import Any


def encode_frame(payload: bytes, opcode: int = 1) -> bytes:
    """Encode one unmasked server-to-client WebSocket frame."""

    first = 0x80 | (opcode & 0x0F)
    length = len(payload)
    if length < 126:
        header = bytes((first, length))
    elif length < 65536:
        header = struct.pack("!BBH", first, 126, length)
    else:
        header = struct.pack("!BBQ", first, 127, length)
    return header + payload


class WebSocketClient:
    def __init__(self, sock: socket.socket, address: Any) -> None:
        self.id = uuid.uuid4().hex
        self.sock = sock
        self.address = address
        self._send_lock = threading.Lock()

    def send_frame(self, payload: bytes, opcode: int = 1) -> None:
        frame = encode_frame(payload, opcode=opcode)
        with self._send_lock:
            self.sock.sendall(frame)

    def send_json(self, value: dict[str, Any]) -> None:
        payload = json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self.send_frame(payload, opcode=1)


class EventHub:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._clients: dict[str, WebSocketClient] = {}

    @property
    def count(self) -> int:
        with self._lock:
            return len(self._clients)

    def register(self, sock: socket.socket, address: Any, initial_state: dict[str, Any]) -> WebSocketClient:
        client = WebSocketClient(sock, address)
        try:
            client.send_json(initial_state)
        except OSError:
            raise
        with self._lock:
            self._clients[client.id] = client
        return client

    def unregister(self, client: WebSocketClient) -> None:
        with self._lock:
            self._clients.pop(client.id, None)

    def broadcast(self, state: dict[str, Any]) -> None:
        with self._lock:
            clients = list(self._clients.values())
        failed: list[WebSocketClient] = []
        for client in clients:
            try:
                client.send_json(state)
            except OSError:
                failed.append(client)
        for client in failed:
            self.unregister(client)
            try:
                client.sock.close()
            except OSError:
                pass

