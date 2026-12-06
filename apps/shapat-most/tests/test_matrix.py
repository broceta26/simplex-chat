import json

import httpx
import pytest

from shapat_most.matrix import Matrix
from shapat_most.models import BridgeError, Message, Portal

ADMIN = "@operator:local"
BOT = "@whatsappbot:local"
GHOST = "@whatsapp_1:local"
ROOM = "!room:local"
PORTAL = Portal(ROOM, "whatsapp", "Test", "1@lid", True)


async def test_matrix_write_surface_only_sends_messages_and_never_redacts():
    writes = []

    def handle(request):
        writes.append((request.method, request.url.path, json.loads(request.content)))
        return httpx.Response(200, json={"event_id": "$event"})

    async with httpx.AsyncClient(
        base_url="http://matrix", transport=httpx.MockTransport(handle)
    ) as http:
        matrix = Matrix(http, ADMIN)
        await matrix.mute(PORTAL, "mute")
        await matrix.send_message(PORTAL, Message("text", "Hello"), "message")
        await matrix.wipe(PORTAL, "confirmed")
        with pytest.raises(BridgeError):
            await matrix.send_message(PORTAL, Message("text", "!wa delete-chat"), "blocked")
        assert not hasattr(matrix, "redact")
    assert writes == [
        (
            "PUT",
            "/_matrix/client/v3/rooms/!room:local/send/m.room.message/mute",
            {"msgtype": "m.text", "body": "!wa mute"},
        ),
        (
            "PUT",
            "/_matrix/client/v3/rooms/!room:local/send/m.room.message/message",
            {"msgtype": "m.text", "body": "Hello"},
        ),
        (
            "PUT",
            "/_matrix/client/v3/rooms/!room:local/send/m.room.message/confirmed",
            {"msgtype": "m.text", "body": "!wa delete-chat"},
        ),
    ]


async def test_matrix_verifies_portal_sender_and_disallows_group_jids_for_wipe():
    state = [
        {
            "type": "m.bridge",
            "sender": BOT,
            "content": {
                "bridgebot": BOT,
                "channel": {"id": "1@g.us", "displayname": "Test group"},
                "com.beeper.room_type.v2": "dm",
            },
        },
    ]

    def handle(request):
        assert request.method == "GET"
        return httpx.Response(200, json=state)

    async with httpx.AsyncClient(
        base_url="http://matrix", transport=httpx.MockTransport(handle)
    ) as http:
        matrix = Matrix(http, ADMIN)
        group = await matrix.open_portal(PORTAL)
        with pytest.raises(BridgeError, match="only allowed in direct"):
            await matrix.wipe(group, "wipe")
        state[0]["sender"] = "@untrusted:local"
        with pytest.raises(BridgeError, match="unverified"):
            await matrix.open_portal(PORTAL)


async def test_matrix_ignores_redactions_edits_and_echoes_without_making_calls():
    event = {
        "type": "m.room.message",
        "sender": GHOST,
        "event_id": "$remote",
        "origin_server_ts": 100,
        "content": {"msgtype": "m.text", "body": "Hello"},
    }
    reads = []

    def handle(request):
        reads.append(request.url.path)
        return httpx.Response(200, json={"displayname": "Alice"})

    async with httpx.AsyncClient(
        base_url="http://matrix", transport=httpx.MockTransport(handle)
    ) as http:
        matrix = Matrix(http, ADMIN)
        for ignored in (
            {**event, "type": "m.room.redaction"},
            {**event, "unsigned": {"redacted_because": {}}},
            {**event, "sender": ADMIN},
            {**event, "sender": BOT},
            {**event, "content": {**event["content"], "m.relates_to": {"rel_type": "m.replace"}}},
        ):
            assert await matrix.decode(ROOM, "whatsapp", ignored) is None
        assert reads == []
        received = await matrix.decode(ROOM, "whatsapp", event)
    assert received.message == Message("text", "Alice: Hello")
    assert len(reads) == 1


async def test_matrix_joins_verified_invites_to_read_the_current_name():
    state = [
        {"type": "m.room.create", "sender": BOT, "content": {}},
        {
            "type": "m.room.member",
            "sender": BOT,
            "state_key": ADMIN,
            "content": {"membership": "invite"},
        },
    ]
    current = [
        {
            "type": "m.bridge",
            "sender": BOT,
            "content": {
                "bridgebot": BOT,
                "channel": {"id": "1@lid", "displayname": "Alice"},
                "com.beeper.room_type.v2": "dm",
            },
        },
    ]
    calls = []

    def handle(request):
        calls.append((request.method, request.url.path))
        if request.url.path == "/_matrix/client/v3/sync":
            return httpx.Response(
                200,
                json={
                    "rooms": {
                        "invite": {
                            ROOM: {"invite_state": {"events": state}},
                            "!forged:local": {"invite_state": {"events": state[1:]}},
                        }
                    },
                },
            )
        if request.method == "POST":
            return httpx.Response(200, json={"room_id": ROOM})
        return httpx.Response(200, json=current)

    async with httpx.AsyncClient(
        base_url="http://matrix", transport=httpx.MockTransport(handle)
    ) as http:
        rooms = await Matrix(http, ADMIN).catalog("whatsapp")
    assert rooms == [Portal(ROOM, "whatsapp", "Alice", "1@lid", True)]
    assert ("POST", "/_matrix/client/v3/join/!room:local") in calls
    assert not any("forged" in path for _, path in calls)


async def test_matrix_sync_paginates_limited_timeline_in_forward_order():
    def handle(request):
        if request.url.path.endswith("/sync"):
            return httpx.Response(
                200,
                json={
                    "next_batch": "new",
                    "rooms": {
                        "join": {
                            ROOM: {
                                "timeline": {
                                    "limited": True,
                                    "prev_batch": "previous",
                                    "events": [{"event_id": "$latest"}],
                                }
                            },
                        }
                    },
                },
            )
        assert request.url.params["to"] == "old"
        assert request.url.params["dir"] == "b"
        if request.url.params["from"] == "previous":
            return httpx.Response(200, json={"end": "more", "chunk": [{"event_id": "$second"}]})
        assert request.url.params["from"] == "more"
        return httpx.Response(200, json={"end": "old", "chunk": [{"event_id": "$first"}]})

    async with httpx.AsyncClient(
        base_url="http://matrix", transport=httpx.MockTransport(handle)
    ) as http:
        batch = await Matrix(http, ADMIN).sync("old", [ROOM])
    assert batch.cursor == "new"
    assert [event["event_id"] for _, event in batch.events] == ["$first", "$second", "$latest"]


async def test_matrix_downloads_local_media_and_forwards_filename_and_caption():
    event = {
        "type": "m.room.message",
        "sender": GHOST,
        "event_id": "$image",
        "origin_server_ts": 100,
        "content": {
            "msgtype": "m.image",
            "body": "Hello",
            "filename": "real.png",
            "url": "mxc://local/object-1",
            "info": {"mimetype": "image/png"},
        },
    }

    def handle(request):
        assert request.method == "GET"
        if "/state/" in request.url.path:
            return httpx.Response(200, json={"displayname": "Alice"})
        assert request.url.path == "/_matrix/client/v1/media/download/local/object-1"
        assert request.headers["Authorization"] == "Bearer test"
        assert request.url.params["allow_remote"] == "false"
        return httpx.Response(200, content=b"image bytes")

    async with httpx.AsyncClient(
        base_url="http://matrix",
        transport=httpx.MockTransport(handle),
        headers={"Authorization": "Bearer test"},
    ) as http:
        incoming = await Matrix(http, ADMIN).decode(ROOM, "whatsapp", event)

    assert incoming.message == Message(
        "image", "Alice: Hello", "real.png", "image/png", b"image bytes"
    )
