from dataclasses import replace

import pytest

from shapat_most.bridge import Bridge
from shapat_most.models import Incoming, Message, Portal
from shapat_most.store import Store

WA = Portal("!wa:local", "whatsapp", "Self", "1@lid", True)
TG = Portal("!tg:local", "telegram", "Saved Messages", "1", True)


class FakeMatrix:
    def __init__(self):
        self.rooms = [WA, TG]
        self.actions = []

    async def initial_cursor(self):
        return "initial"

    async def catalog(self, network):
        return [room for room in self.rooms if room.network == network]

    async def open_portal(self, candidate):
        return next(room for room in self.rooms if room.room_id == candidate.room_id)

    async def mute(self, portal, txn):
        self.actions.append(("mute", portal.room_id))

    async def wipe(self, portal, txn):
        self.actions.append(("wipe", portal.room_id))

    async def send_message(self, portal, message, txn):
        self.actions.append(("send", portal.room_id, message))


class FakeSimplex:
    def __init__(self):
        self.groups = []
        self.replies = []
        self.messages = []

    async def create_group(self, name):
        self.groups.append([name, None])
        return len(self.groups), name

    async def invite(self, group_id, contact_id):
        self.groups[group_id - 1][1] = contact_id
        return 73

    async def send_reply(self, contact_id, text):
        self.replies.append((contact_id, text))

    async def send_message(self, group_id, member_id, message):
        self.messages.append((group_id, member_id, message))
        return True


@pytest.fixture
def setup(tmp_path):
    with Store(tmp_path / "bridge.sqlite") as state:
        matrix, simplex = FakeMatrix(), FakeSimplex()
        bridge = Bridge(state, matrix, simplex)
        assert state.claim_owner(42)
        yield bridge, state, matrix, simplex


async def hide(bridge, network="whatsapp"):
    await bridge.command(42, f"/list {network}")
    await bridge.command(42, "/hide 1")


async def test_owner_is_immutable_and_only_owner_can_use_commands(setup):
    bridge, state, matrix, simplex = setup
    assert not state.claim_owner(99)
    await bridge.command(99, "/list whatsapp")
    await bridge.command(99, "/hide 1")
    assert simplex.replies == simplex.groups == matrix.actions == []
    await bridge.command(42, "/status")
    assert simplex.replies[-1] == (42, "Active conversations: 0.")


async def test_hide_persists_mapping_and_mutes_then_unhide_stops_both_directions(setup):
    bridge, state, matrix, simplex = setup
    await hide(bridge)
    assert simplex.groups == [["WA · Self", 42]]
    assert matrix.actions == [("mute", WA.room_id)]
    with Store(state.path) as reopened:
        assert reopened.owner == 42
        assert reopened.by_room(WA.room_id) == reopened.active()[0]
        assert reopened.by_room(WA.room_id).group_id == 1
    await bridge.command(42, "/unhide WA · Self")
    await bridge.from_matrix(Incoming(WA.room_id, "$after", 10**15, Message("text", "in")))
    await bridge.from_simplex(1, 73, 1, Message("text", "out"))
    assert not state.active()
    assert matrix.actions == [("mute", WA.room_id)]
    assert not simplex.messages
    await bridge.command(42, "/hide 1")
    assert len(simplex.groups) == 1
    assert matrix.actions == [("mute", WA.room_id), ("mute", WA.room_id)]


@pytest.mark.parametrize("kind", ["text", "image", "file", "voice"])
async def test_relay_in_both_directions_with_member_and_event_checks(setup, kind):
    bridge, _, matrix, simplex = setup
    await hide(bridge, "telegram")
    msg = Message(kind, "test")
    await bridge.from_simplex(1, 74, 2, msg)
    await bridge.from_simplex(2, 73, 3, msg)
    await bridge.from_simplex(1, 73, 4, msg)
    assert matrix.actions == [("mute", TG.room_id), ("send", TG.room_id, msg)]
    await bridge.from_matrix(Incoming(WA.room_id, "$other", 10**15, msg))
    await bridge.from_matrix(Incoming(TG.room_id, "$past", 1, msg))
    event = Incoming(TG.room_id, "$new", 10**15, msg)
    await bridge.from_matrix(event)
    await bridge.from_matrix(event)
    assert simplex.messages == [(1, 73, msg)]


async def test_wipe_requires_matching_confirmation_and_is_consumed(setup):
    bridge, _, matrix, _ = setup
    await hide(bridge)
    await hide(bridge, "telegram")
    await bridge.command(42, "/wipe 1 confirm")
    await bridge.command(42, "/wipe 1")
    await bridge.command(99, "/wipe 1 confirm")
    await bridge.command(42, "/wipe 2 confirm")
    assert matrix.actions == [("mute", WA.room_id), ("mute", TG.room_id)]
    await bridge.command(42, "/wipe 1 confirm")
    await bridge.command(42, "/wipe 1 confirm")
    assert matrix.actions[-1] == ("wipe", WA.room_id)
    assert len(matrix.actions) == 3


async def test_wipe_checks_live_whatsapp_room_type(setup):
    bridge, _, matrix, _ = setup
    await hide(bridge)
    await bridge.command(42, "/wipe 1")
    matrix.rooms[0] = replace(WA, direct=False)
    await bridge.command(42, "/wipe 1 confirm")
    await bridge.command(42, "/wipe 1")
    assert matrix.actions == [("mute", WA.room_id)]
