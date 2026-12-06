import asyncio
import fcntl
import logging
import os
import sys
from pathlib import Path

import httpx
from simplex_chat import ChatError, Client, Message, Profile, SqliteDb
from simplex_chat.types import CEvt, T

from .bridge import Bridge
from .matrix import Matrix
from .models import BridgeError
from .simplex import Simplex
from .store import Store

log = logging.getLogger(__name__)


def claim_owner(store: Store, invitation: Path, contact_id: int) -> None:
    if store.claim_owner(contact_id):
        invitation.unlink(missing_ok=True)
        log.info("Owner connected.")


async def prepare_owner(store: Store, client: Client, user_id: int, invitation: Path) -> None:
    if store.owner is not None:
        invitation.unlink(missing_ok=True)
        return
    # The profile has no reusable address or outgoing requests. A contact found
    # here completed the one-time invitation while the process was starting.
    contacts = await client.api.api_list_contacts(user_id)
    if len(contacts) > 1:
        raise BridgeError("More than one contact exists in the unpaired bot profile.")
    if contacts:
        claim_owner(store, invitation, contacts[0]["contactId"])
    elif not invitation.exists():
        link = await client.api.api_create_link(user_id)
        temp = invitation.with_suffix(".tmp")
        temp.write_text(link + "\n", encoding="utf-8")
        temp.chmod(0o600)
        temp.replace(invitation)
        if sys.stdout.isatty():
            print(f"One-time owner invitation: {link}", flush=True)
        else:
            log.info("One-time owner invitation saved to %s (0600).", invitation)


def wire_handlers(client: Client, bridge: Bridge, simplex: Simplex, invitation: Path) -> None:
    @client.on_event("contactConnected")
    async def connected(event: CEvt.ContactConnected) -> None:
        if invitation.exists() and event["user"]["userId"] == simplex.user_id:
            claim_owner(bridge.store, invitation, event["contact"]["contactId"])

    async def group_item(item: T.AChatItem, *, complete: bool) -> None:
        info = item["chatInfo"]
        direction = item["chatItem"]["chatDir"]
        if info["type"] != "group" or direction["type"] != "groupRcv":
            return
        group_id = info["groupInfo"]["groupId"]
        member_id = direction["groupMember"]["groupMemberId"]
        if not bridge.owns_group_sender(group_id, member_id):
            return
        try:
            message = await simplex.read_message(item, complete=complete)
            if message:
                await bridge.from_simplex(
                    group_id, member_id, item["chatItem"]["meta"]["itemId"], message
                )
        except BridgeError as error:
            if bridge.store.owner is not None:
                await simplex.send_reply(bridge.store.owner, str(error))
        except (ChatError, OSError):
            log.error("SimpleX group item could not be processed.")

    @client.on_message()
    async def received(message: Message[T.MsgContent]) -> None:
        info = message.chat_info
        if info["type"] == "direct":
            if message.content["type"] == "text" and message.content["text"].startswith("/"):
                await bridge.command(info["contact"]["contactId"], message.content["text"])
        elif info["type"] == "group":
            await group_item(message.chat_item, complete=False)

    @client.on_event("rcvFileComplete")
    async def file_complete(event: CEvt.RcvFileComplete) -> None:
        await group_item(event["chatItem"], complete=True)

    @client.on_event("sndFileCompleteXFTP")
    async def file_sent(event: CEvt.SndFileCompleteXFTP) -> None:
        simplex.clean_sent_file(event["chatItem"])


async def run(data: Path) -> None:
    matrix_url = os.environ.get("MATRIX_URL", "http://127.0.0.1:8008")
    user_id = os.environ["MATRIX_ADMIN_USER"]
    if ":" not in user_id:
        server_name = os.environ.get("MATRIX_SERVER_NAME", "shapat-most.local")
        user_id = f"@{user_id.removeprefix('@')}:{server_name}"
    password = os.environ["MATRIX_ADMIN_PASSWORD"]
    client = Client(
        profile=Profile(display_name="Shapat Most"), db=SqliteDb(file_prefix=str(data / "simplex"))
    )
    client.install_signal_handlers()
    with Store(data / "bridge.sqlite") as store:
        async with httpx.AsyncClient(base_url=matrix_url, timeout=40, trust_env=False) as http:
            matrix = Matrix(http, user_id)
            store.set("matrix_token", await matrix.login(password, store.get("matrix_token")))
            if store.get("cursor") is None:
                store.set("cursor", await matrix.initial_cursor())
            async with client:
                user = await client.api.api_get_active_user()
                if user is None:
                    raise BridgeError("SimpleX profile unavailable.")
                simplex = Simplex(client.api, user["userId"], data / "files")
                await simplex.configure(
                    os.environ.get("SHAPAT_SMP_SERVERS", ""),
                    os.environ.get("SHAPAT_XFTP_SERVERS", ""),
                )
                invitation = data / "owner-link"
                await prepare_owner(store, client, user["userId"], invitation)
                bridge = Bridge(store, matrix, simplex)
                wire_handlers(client, bridge, simplex, invitation)
                relay = asyncio.create_task(bridge.sync_forever())
                serving = asyncio.create_task(client.serve_forever())
                log.info("Shapat Most is ready.")
                try:
                    done, _ = await asyncio.wait(
                        (relay, serving), return_when=asyncio.FIRST_COMPLETED
                    )
                    for task in done:
                        task.result()
                finally:
                    client.stop()
                    relay.cancel()
                    await asyncio.gather(relay, serving, return_exceptions=True)


def main() -> int:
    os.umask(0o077)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    # HTTP and native debug logging may include Matrix room IDs or peer metadata.
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("simplex_chat").setLevel(logging.CRITICAL)
    data = Path(os.environ.get("SHAPAT_MOST_DATA", "/data")).resolve()
    data.mkdir(mode=0o700, parents=True, exist_ok=True)
    try:
        with (data / "lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            # The core renames decrypted XFTP files into the files directory.
            # Its worker scratch space must be on the same filesystem.
            scratch = data / "tmp"
            scratch.mkdir(mode=0o700, exist_ok=True)
            os.environ["TMPDIR"] = str(scratch)
            asyncio.run(run(data))
    except Exception as error:  # noqa: BLE001 - avoid logging native errors containing private data
        log.error("Shapat Most stopped during startup or shutdown (%s).", type(error).__name__)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
