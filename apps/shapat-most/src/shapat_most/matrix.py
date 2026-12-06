import json
import logging
import re
from dataclasses import dataclass, replace
from typing import Any
from urllib.parse import quote

import httpx

from .media import convert_voice, filename, safe_mime
from .models import MAX_FILE_BYTES, BridgeError, Incoming, Kind, Message, Network, Portal

log = logging.getLogger(__name__)
CLIENT = "/_matrix/client/v3"
NETWORKS: dict[Network, str] = {"whatsapp": "!wa", "telegram": "!tg"}
BRIDGE_STATE = ("m.bridge", "uk.half-shot.bridge")
CATALOG_TYPES = [
    *BRIDGE_STATE,
    "m.room.create",
    "m.room.name",
    "m.room.member",
    "m.room.encryption",
]
CATALOG_FIELDS = [
    "type",
    "sender",
    "state_key",
    "origin_server_ts",
    "content.name",
    "content.membership",
    "content.displayname",
    "content.bridgebot",
    "content.channel",
    r"content.com\.beeper\.room_type\.v2",
    "content.creator",
]
VOICE = "org.matrix.msc3245.voice"
DOUBLE_PUPPET = "fi.mau.double_puppet_source"
MSG_KINDS: dict[str, Kind] = {
    "m.text": "text",
    "m.image": "image",
    "m.file": "file",
    "m.audio": "file",
}


def segment(value: str) -> str:
    return quote(value, safe="")


def label(value: str, fallback: str) -> str:
    cleaned = "".join(c if c.isprintable() else " " for c in value)
    return " ".join(cleaned.split())[:85] or fallback


@dataclass(frozen=True)
class Batch:
    cursor: str
    events: list[tuple[str, dict[str, Any]]]


class Matrix:
    """A narrow Client-Server API adapter for the two local bridges."""

    def __init__(self, http: httpx.AsyncClient, user_id: str):
        self.http = http
        self.user_id = user_id
        self.domain = user_id.split(":", 1)[1]

    def _bot_id(self, network: Network) -> str:
        return f"@{network}bot:{self.domain}"

    async def login(self, password: str, old_token: str | None) -> str:
        if old_token:
            self.http.headers["Authorization"] = f"Bearer {old_token}"
            response = await self.http.get(f"{CLIENT}/account/whoami")
            if response.is_success and response.json()["user_id"] == self.user_id:
                return old_token
            if response.status_code != 401:
                raise BridgeError("Matrix access token verification failed.")
            self.http.headers.pop("Authorization", None)
        response = await self.http.post(
            f"{CLIENT}/login",
            json={
                "type": "m.login.password",
                "identifier": {"type": "m.id.user", "user": self.user_id},
                "password": password,
                "initial_device_display_name": "Shapat Most",
            },
        )
        response.raise_for_status()
        token = response.json()["access_token"]
        self.http.headers["Authorization"] = f"Bearer {token}"
        return token

    async def _sync(
        self,
        room_filter: dict[str, Any],
        *,
        since: str | None = None,
        fields: list[str] | None = None,
        timeout: int = 0,
    ) -> dict[str, Any]:
        filter_: dict[str, Any] = {"presence": {"types": []}, "room": room_filter}
        if fields is not None:
            filter_["event_fields"] = fields
        params = {"timeout": str(timeout), "filter": json.dumps(filter_)}
        if since:
            params["since"] = since
        response = await self.http.get(f"{CLIENT}/sync", params=params)
        response.raise_for_status()
        return response.json()

    async def initial_cursor(self) -> str:
        response = await self._sync({"rooms": [], "timeline": {"limit": 0}})
        return response["next_batch"]

    async def catalog(self, network: Network) -> list[Portal]:
        response = await self._sync(
            {
                "state": {"types": CATALOG_TYPES},
                "timeline": {"limit": 1, "types": ["m.room.message"]},
            },
            fields=CATALOG_FIELDS,
        )
        rooms: list[Portal] = []
        for room_id, room in response.get("rooms", {}).get("join", {}).items():
            state = room.get("state", {}).get("events", [])
            portal = self._portal(room_id, network, state)
            if portal is not None:
                events = room.get("timeline", {}).get("events", [])
                activity = max((event.get("origin_server_ts", 0) for event in events), default=0)
                rooms.append(replace(portal, activity=activity))
        for room_id, room in response.get("rooms", {}).get("invite", {}).items():
            state = room.get("invite_state", {}).get("events", [])
            bot = self._bot_id(network)
            if not any(e.get("type") == "m.room.create" and e.get("sender") == bot for e in state):
                continue
            if not any(
                e.get("type") == "m.room.member"
                and e.get("sender") == bot
                and e.get("state_key") == self.user_id
                and e.get("content", {}).get("membership") == "invite"
                for e in state
            ):
                continue
            name = self._room_name(state, bot, room_id)
            candidate = Portal(room_id, network, name, invited=True)
            # The bridge names a chat after inviting, so the invite state often lacks
            # the name; joining reads the current state.
            try:
                rooms.append(await self.open_portal(candidate))
            except (BridgeError, httpx.HTTPStatusError):
                rooms.append(candidate)
        return sorted(rooms, key=lambda room: (-room.activity, room.name.casefold(), room.room_id))

    @staticmethod
    def _room_name(state: list[dict[str, Any]], bot: str, room_id: str) -> str:
        for e in state:
            if e.get("type") == "m.room.name" and e.get("sender") == bot:
                return label(e.get("content", {}).get("name", ""), f"Chat {room_id[1:9]}")
        return f"Chat {room_id[1:9]}"

    def _portal(self, room_id: str, network: Network, state: list[dict[str, Any]]) -> Portal | None:
        bot = self._bot_id(network)
        if any(e.get("type") == "m.room.encryption" for e in state):
            return None
        for e in state:
            content = e.get("content", {})
            if (
                e.get("type") not in BRIDGE_STATE
                or e.get("sender") != bot
                or content.get("bridgebot") != bot
            ):
                continue
            channel = content.get("channel", {})
            remote_id = channel.get("id")
            if not isinstance(remote_id, str) or not remote_id:
                continue
            room_name = self._room_name(state, bot, room_id)
            name = label(channel.get("displayname", ""), room_name)
            direct = content.get("com.beeper.room_type.v2") == "dm"
            if network == "whatsapp":
                # Disallow non-user JIDs even if the room type says DM.
                direct = direct and bool(re.fullmatch(r"\d+@(lid|s\.whatsapp\.net)", remote_id))
            return Portal(room_id, network, name, remote_id, direct)
        return None

    async def open_portal(self, candidate: Portal) -> Portal:
        room = segment(candidate.room_id)
        if candidate.invited:
            response = await self.http.post(f"{CLIENT}/join/{room}", json={})
            response.raise_for_status()
            if response.json()["room_id"] != candidate.room_id:
                raise BridgeError("Matrix joined a different room.")
        response = await self.http.get(f"{CLIENT}/rooms/{room}/state")
        response.raise_for_status()
        portal = self._portal(candidate.room_id, candidate.network, response.json())
        if portal is None:
            raise BridgeError("This room is unavailable, encrypted, or unverified.")
        return portal

    async def _send(self, portal: Portal, content: dict[str, Any], txn: str) -> None:
        response = await self.http.put(
            f"{CLIENT}/rooms/{segment(portal.room_id)}/send/m.room.message/{segment(txn)}",
            json=content,
        )
        response.raise_for_status()

    async def mute(self, portal: Portal, txn: str) -> None:
        await self._send(
            portal, {"msgtype": "m.text", "body": f"{NETWORKS[portal.network]} mute"}, txn
        )

    async def wipe(self, portal: Portal, txn: str) -> None:
        if portal.network == "whatsapp" and not portal.direct:
            raise BridgeError("Wipe is only allowed in direct WhatsApp chats.")
        await self._send(
            portal, {"msgtype": "m.text", "body": f"{NETWORKS[portal.network]} delete-chat"}, txn
        )

    async def send_message(self, portal: Portal, message: Message, txn: str) -> None:
        if portal.invited or not portal.remote_id:
            raise BridgeError("The destination room is unverified.")
        name = filename(message.filename)
        if message.text.lstrip().startswith(tuple(NETWORKS.values())) or name.startswith(
            tuple(NETWORKS.values())
        ):
            raise BridgeError("Messages starting with a bridge command prefix are blocked.")
        if message.kind == "text":
            await self._send(portal, {"msgtype": "m.text", "body": message.text}, txn)
            return
        data = message.data
        if not data or len(data) > MAX_FILE_BYTES:
            raise BridgeError("Missing or oversized attachment.")
        mime = safe_mime(message.mime, name)
        info: dict[str, Any] = {}
        content: dict[str, Any] = {}
        msgtype = {"image": "m.image", "file": "m.file", "voice": "m.audio"}[message.kind]
        if message.kind == "voice":
            data = await convert_voice(data, "ogg", "libopus")
            name = f"{name.rsplit('.', 1)[0]}.ogg"
            mime = "audio/ogg"
            info["duration"] = message.duration_ms
            content[VOICE] = {}
        response = await self.http.post(
            "/_matrix/media/v3/upload",
            params={"filename": name},
            content=data,
            headers={"Content-Type": mime},
        )
        response.raise_for_status()
        info.update(mimetype=mime, size=len(data))
        content.update(
            msgtype=msgtype,
            body=message.text or name,
            filename=name,
            url=response.json()["content_uri"],
            info=info,
        )
        await self._send(portal, content, txn)

    async def sync(self, since: str | None, rooms: list[str]) -> Batch:
        response = await self._sync(
            {
                "rooms": rooms,
                "state": {"types": []},
                "timeline": {"limit": 500, "types": ["m.room.message"]},
            },
            since=since,
            timeout=20_000,
        )
        events = []
        for room_id, room in response.get("rooms", {}).get("join", {}).items():
            if room_id not in rooms:
                continue
            timeline = room.get("timeline", {})
            if since is not None and timeline.get("limited"):
                older = await self._timeline_gap(room_id, timeline.get("prev_batch"), since)
                events.extend((room_id, e) for e in older)
            events.extend((room_id, e) for e in timeline.get("events", []))
        return Batch(response["next_batch"], events)

    async def _timeline_gap(
        self, room_id: str, position: str | None, since: str
    ) -> list[dict[str, Any]]:
        if position is None:
            log.warning("Matrix omitted the pagination token for a limited timeline.")
            return []
        events = []
        seen = set()
        while position and position != since and position not in seen:
            seen.add(position)
            response = await self.http.get(
                f"{CLIENT}/rooms/{segment(room_id)}/messages",
                params={
                    "dir": "b",
                    "from": position,
                    "to": since,
                    "limit": 100,
                    "filter": json.dumps({"types": ["m.room.message"]}),
                },
            )
            response.raise_for_status()
            page = response.json()
            events.extend(page.get("chunk", []))
            position = page.get("end")
        return list(reversed(events))

    async def _download(self, mxc: str) -> bytes | None:
        match = re.fullmatch(r"mxc://([^/]+)/([A-Za-z0-9_-]+)", mxc)
        if match is None or match[1] != self.domain:
            return None
        path = f"/_matrix/client/v1/media/download/{segment(match[1])}/{segment(match[2])}"
        async with self.http.stream("GET", path, params={"allow_remote": "false"}) as response:
            if response.status_code in (403, 404, 413):
                return None
            response.raise_for_status()
            data = bytearray()
            async for chunk in response.aiter_bytes(chunk_size=65536):
                if len(data) + len(chunk) > MAX_FILE_BYTES:
                    return None
                data.extend(chunk)
            return bytes(data)

    async def decode(
        self, room_id: str, network: Network, event: dict[str, Any]
    ) -> Incoming | None:
        if event.get("type") != "m.room.message" or "redacted_because" in event.get("unsigned", {}):
            return None
        content = event.get("content", {})
        sender = event.get("sender", "")
        from_ghost = sender.startswith(f"@{network}_") and sender.endswith(f":{self.domain}")
        from_puppet = sender == self.user_id and content.get(DOUBLE_PUPPET) == f"mautrix-{network}"
        if not (from_ghost or from_puppet):
            return None
        kind = MSG_KINDS.get(content.get("msgtype"))
        if kind is None or content.get("m.relates_to", {}).get("rel_type") == "m.replace":
            return None
        body = content.get("body", "")
        if not isinstance(body, str):
            return None
        name = await self._sender_name(room_id, sender)
        text = f"{name}: {body}"
        if kind == "text":
            message = Message(kind, text)
        else:
            url = content.get("url")
            if not isinstance(url, str):
                return None
            data = await self._download(url)
            if not data:
                log.warning("Matrix attachment unavailable or over the size limit.")
                return None
            info = content.get("info") or {}
            file_name = filename(content.get("filename") or body)
            duration = info.get("duration", 0)
            duration = duration if isinstance(duration, int) and 0 <= duration < 2**31 else 0
            if content.get("msgtype") == "m.audio" and VOICE in content:
                kind = "voice"
            message = Message(
                kind,
                text,
                file_name,
                safe_mime(info.get("mimetype", ""), file_name),
                data,
                duration,
            )
        return Incoming(room_id, event["event_id"], event["origin_server_ts"], message)

    async def _sender_name(self, room_id: str, sender: str) -> str:
        response = await self.http.get(
            f"{CLIENT}/rooms/{segment(room_id)}/state/m.room.member/{segment(sender)}"
        )
        fallback = sender.split(":", 1)[0]
        if response.is_success:
            return label(response.json().get("displayname", ""), fallback)
        return fallback
