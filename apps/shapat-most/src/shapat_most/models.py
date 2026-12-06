from dataclasses import dataclass
from typing import Literal

Network = Literal["whatsapp", "telegram"]
Kind = Literal["text", "image", "file", "voice"]
MAX_FILE_BYTES = 25 * 1024 * 1024


class BridgeError(Exception):
    """An error safe to report to the owner."""


@dataclass(frozen=True)
class Portal:
    room_id: str
    network: Network
    name: str
    remote_id: str = ""
    direct: bool = False
    invited: bool = False
    activity: int = 0


@dataclass(frozen=True)
class Message:
    kind: Kind
    text: str
    filename: str = ""
    mime: str = "application/octet-stream"
    data: bytes | None = None
    duration_ms: int = 0


@dataclass(frozen=True)
class Incoming:
    room_id: str
    event_id: str
    timestamp: int
    message: Message
