import asyncio
import logging
import sqlite3
import time
from uuid import uuid4

import httpx
from simplex_chat import ChatError

from .matrix import Matrix
from .models import BridgeError, Incoming, Message, Network, Portal
from .simplex import Simplex
from .store import Mapping, Store

log = logging.getLogger(__name__)
LIST_SIZE = 30
WIPE_CONFIRM_SECONDS = 300
DELIVERED_TTL_MS = 7 * 24 * 60 * 60 * 1000


def now_ms() -> int:
    return time.time_ns() // 1_000_000


class Bridge:
    def __init__(self, store: Store, matrix: Matrix, simplex: Simplex):
        self.store = store
        self.matrix = matrix
        self.simplex = simplex
        self.selection: list[Portal] = []
        self.pending_wipe: tuple[Mapping, float] | None = None
        self.lock = asyncio.Lock()

    async def command(self, contact_id: int, text: str) -> None:
        if self.store.owner != contact_id:
            return
        command, _, arg = text.strip().partition(" ")
        arg = arg.strip()
        async with self.lock:
            try:
                reply = await self._command(contact_id, command, arg)
            except BridgeError as error:
                reply = str(error)
            except (ChatError, httpx.HTTPError, OSError, sqlite3.Error):
                log.error("Owner command failed")
                reply = "The operation failed. Check the bridge and try again."
            await self.simplex.send_reply(contact_id, reply)

    async def _command(self, owner: int, command: str, arg: str) -> str:
        match command:
            case "/list" if arg in ("whatsapp", "telegram"):
                return await self._list(arg)
            case "/hide":
                return await self._hide(owner, arg)
            case "/unhide":
                mapping = self._find_group(arg)
                self.store.activate(mapping.group_id, 0)
                if self.pending_wipe and self.pending_wipe[0] == mapping:
                    self.pending_wipe = None
                return f"Forwarding stopped for #{mapping.group_id}."
            case "/wipe":
                return await self._wipe(arg)
            case "/status":
                return self._status()
            case _:
                return "/list whatsapp|telegram\n/hide <number>\n/unhide <group>\n/wipe <group>\n/status"

    async def _list(self, network: Network) -> str:
        self.selection = []
        rooms = await self.matrix.catalog(network)
        self.selection = rooms[:LIST_SIZE]
        lines = []
        for number, portal in enumerate(self.selection, 1):
            mapping = self.store.by_room(portal.room_id)
            suffix = f" [active #{mapping.group_id}]" if mapping and mapping.active else ""
            lines.append(f"{number}. {portal.name}{suffix}")
        return "\n".join(lines) or "No conversations found."

    def _status(self) -> str:
        groups = self.store.active()
        title = f"Active conversations: {len(groups)}."
        return "\n".join([title, *(f"#{m.group_id} {m.name}" for m in groups)])

    async def _hide(self, owner: int, arg: str) -> str:
        if not arg.isascii() or not arg.isdecimal() or len(arg) > 3:
            raise BridgeError("Use /hide <number> from the latest /list.")
        number = int(arg)
        if not 1 <= number <= len(self.selection):
            raise BridgeError("Use /hide <number> from the latest /list.")
        portal = await self.matrix.open_portal(self.selection[number - 1])
        mapping = self.store.by_room(portal.room_id)
        if mapping is not None:
            self._check_identity(mapping, portal)
            if mapping.active:
                return f"Already forwarding to #{mapping.group_id} {mapping.name}."
            group_id, name, member_id = mapping.group_id, mapping.name, mapping.member_id
        else:
            prefix = "WA" if portal.network == "whatsapp" else "TG"
            group_id, name = await self.simplex.create_group(f"{prefix} · {portal.name}")
            self.store.add(portal, group_id, name)
            member_id = None
        if member_id is None:
            member_id = await self.simplex.invite(group_id, owner)
            self.store.set_member(group_id, member_id)
        # Persist an inactive mapping before remote commands or the owner joining.
        since = now_ms()
        if not self.store.active():
            self.store.set("cursor", await self.matrix.initial_cursor())
        await self.matrix.mute(portal, f"mute-{group_id}-{since}")
        self.store.activate(group_id, since)
        return f"Forwarding to #{group_id} {name}. Mute requested. Accept the group invitation to start."

    def _find_group(self, selector: str) -> Mapping:
        number = selector.removeprefix("#")
        groups = self.store.active()
        matches = [m for m in groups if str(m.group_id) == number or m.name == selector]
        if len(matches) == 1:
            return matches[0]
        if matches:
            raise BridgeError("Group name is ambiguous. Use the group number from /status.")
        raise BridgeError("Active group not found. See /status.")

    async def _wipe(self, arg: str) -> str:
        selector = arg.removesuffix(" confirm")
        confirm = selector != arg
        mapping = self._find_group(selector)
        if confirm:
            pending = self.pending_wipe
            if pending is None or pending[0] != mapping or pending[1] < time.monotonic():
                raise BridgeError(f"Request /wipe #{mapping.group_id} first.")
            self.pending_wipe = None
        portal = await self._verified_portal(mapping)
        if portal.network == "whatsapp" and not portal.direct:
            raise BridgeError("Wipe is only allowed in direct WhatsApp chats.")
        if confirm:
            await self.matrix.wipe(portal, f"wipe-{uuid4().hex}")
            return f"Delete-chat requested for #{mapping.group_id}."
        self.pending_wipe = (mapping, time.monotonic() + WIPE_CONFIRM_SECONDS)
        warning = " This may leave the Telegram group." if not portal.direct else ""
        return (
            f"This requests deletion of the chat on {portal.network}.{warning} "
            f"To proceed within 5 minutes, send /wipe #{mapping.group_id} confirm."
        )

    @staticmethod
    def _check_identity(mapping: Mapping, portal: Portal) -> None:
        if (mapping.network, mapping.remote_id) != (portal.network, portal.remote_id):
            raise BridgeError("The bridge room identity changed.")

    async def _verified_portal(self, mapping: Mapping) -> Portal:
        network = mapping.network
        portal = await self.matrix.open_portal(
            Portal(mapping.room_id, network, mapping.name, mapping.remote_id)
        )
        self._check_identity(mapping, portal)
        return portal

    def owns_group_sender(self, group_id: int, member_id: int) -> bool:
        mapping = self.store.by_group(group_id)
        return bool(mapping and mapping.active and mapping.member_id == member_id)

    async def from_simplex(
        self, group_id: int, member_id: int, item_id: int, message: Message
    ) -> None:
        async with self.lock:
            mapping = self.store.by_group(group_id)
            if not mapping or not mapping.active or mapping.member_id != member_id:
                return
            try:
                portal = await self._verified_portal(mapping)
                await self.matrix.send_message(portal, message, f"sx-{group_id}-{item_id}")
            except BridgeError as error:
                if self.store.owner is not None:
                    await self.simplex.send_reply(self.store.owner, str(error))
            except (ChatError, httpx.HTTPError, OSError, sqlite3.Error):
                log.error("SimpleX to Matrix delivery failed")
                if self.store.owner is not None:
                    await self.simplex.send_reply(
                        self.store.owner, f"Message delivery failed for #{group_id}."
                    )

    async def from_matrix(self, event: Incoming) -> None:
        mapping = self.store.by_room(event.room_id)
        if (
            mapping is None
            or not mapping.active
            or mapping.member_id is None
            or event.timestamp < mapping.since_ms
            or self.store.delivered(event.event_id)
        ):
            return
        if await self.simplex.send_message(mapping.group_id, mapping.member_id, event.message):
            self.store.mark_delivered(event.event_id, now_ms())

    async def sync_forever(self) -> None:
        while True:
            try:
                cursor = self.store.get("cursor")
                active = self.store.active()
                if not active:
                    await asyncio.sleep(1)
                    continue
                batch = await self.matrix.sync(cursor, [m.room_id for m in active])
                async with self.lock:
                    if active != self.store.active():
                        continue
                    for room_id, event in batch.events:
                        mapping = self.store.by_room(room_id)
                        if (
                            mapping is None
                            or event.get("origin_server_ts", 0) < mapping.since_ms
                            or self.store.delivered(event["event_id"])
                        ):
                            continue
                        incoming = await self.matrix.decode(room_id, mapping.network, event)
                        if incoming is not None:
                            await self.from_matrix(incoming)
                    self.store.checkpoint(batch.cursor, now_ms() - DELIVERED_TTL_MS)
            except httpx.HTTPStatusError as error:
                if error.response.status_code == 401:
                    raise
                log.error(
                    "Matrix rejected a sync or media request (%d). Retrying.",
                    error.response.status_code,
                )
                await asyncio.sleep(3)
            except (ChatError, httpx.RequestError, OSError, sqlite3.Error):
                log.error("Matrix sync or relay failed. Retrying.")
                await asyncio.sleep(3)
