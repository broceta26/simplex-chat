import asyncio
import logging
from pathlib import Path
from tempfile import mkdtemp

from simplex_chat import ChatApi, ChatAPIError
from simplex_chat.types import T

from .media import convert_voice, filename, preview, safe_mime
from .models import MAX_FILE_BYTES, BridgeError, Kind, Message

log = logging.getLogger(__name__)
INACTIVE_MEMBERS = {"rejected", "removed", "left", "deleted"}


class Simplex:
    def __init__(self, api: ChatApi, user_id: int, files: Path):
        self.api = api
        self.user_id = user_id
        self.files = files.resolve()
        self.outgoing = self.files / "outgoing"
        self.outgoing.mkdir(parents=True, exist_ok=True)

    async def configure(self, smp: str, xftp: str) -> None:
        commands = [f"/_files_folder {self.files}", "/_files_encrypt off"]
        if smp:
            commands.append(f"/smp {smp}")
        if xftp:
            commands.append(f"/xftp {xftp}")
        for command in commands:
            result = await self.api.send_chat_cmd(command)
            if result["type"] != "cmdOk":
                raise BridgeError("SimpleX configuration failed.")

    async def create_group(self, name: str) -> tuple[int, str]:
        profile: T.GroupProfile = {"displayName": name, "fullName": ""}
        try:
            group = await self.api.api_new_group(self.user_id, profile)
        except ChatAPIError as error:
            detail = (error.chat_error or {}).get("errorType")
            if not isinstance(detail, dict) or detail.get("type") != "invalidDisplayName":
                raise
            valid_name = detail.get("validName")
            if not isinstance(valid_name, str) or not valid_name:
                raise
            profile["displayName"] = valid_name
            group = await self.api.api_new_group(self.user_id, profile)
        return group["groupId"], group["groupProfile"]["displayName"]

    async def invite(self, group_id: int, contact_id: int) -> int:
        for member in await self.api.api_list_members(group_id):
            if member.get("memberContactId") == contact_id and member["memberStatus"] == "invited":
                return member["groupMemberId"]
        member = await self.api.api_add_member(group_id, contact_id, "member")
        return member["groupMemberId"]

    async def send_reply(self, contact_id: int, text: str) -> None:
        await self.api.api_send_messages(
            {"chatType": "direct", "chatId": contact_id},
            [{"msgContent": {"type": "text", "text": text}, "mentions": {}}],
        )

    async def send_message(self, group_id: int, member_id: int, message: Message) -> bool:
        members = await self.api.api_list_members(group_id)
        peers = [
            m
            for m in members
            if m["memberCategory"] != "user" and m["memberStatus"] not in INACTIVE_MEMBERS
        ]
        if len(peers) != 1 or peers[0]["groupMemberId"] != member_id:
            return False
        if peers[0]["memberStatus"] not in ("connected", "complete"):
            return False
        composed, path = await self._compose(message)
        try:
            await self.api.api_send_messages({"chatType": "group", "chatId": group_id}, [composed])
        except Exception:
            if path is not None:
                self._remove_outgoing(path)
            raise
        return True

    async def _compose(self, message: Message) -> tuple[T.ComposedMessage, Path | None]:
        if message.kind == "text":
            return {"msgContent": {"type": "text", "text": message.text}, "mentions": {}}, None
        data = message.data
        if not data or len(data) > MAX_FILE_BYTES:
            raise BridgeError("Missing or oversized attachment.")
        name = filename(message.filename)
        text = message.text
        content: T.MsgContent = {"type": "file", "text": text}
        if message.kind == "image":
            try:
                thumbnail = await asyncio.to_thread(preview, data)
            except (OSError, ValueError):
                log.warning("Image preview failed. Sending the file.")
            else:
                content = {"type": "image", "text": text, "image": thumbnail}
        elif message.kind == "voice":
            try:
                data = await convert_voice(data, "m4a", "aac")
            except BridgeError:
                log.warning("Voice conversion failed. Sending the original file.")
            else:
                name = f"{name.rsplit('.', 1)[0]}.m4a"
                content = {
                    "type": "voice",
                    "text": text,
                    "duration": (message.duration_ms + 500) // 1000,
                }
        folder = Path(mkdtemp(dir=self.outgoing))
        path = folder / name
        path.write_bytes(data)
        return {
            "fileSource": {"filePath": str(path.relative_to(self.files))},
            "msgContent": content,
            "mentions": {},
        }, path

    def _file_path(self, source: T.CryptoFile | None) -> Path | None:
        if source is None:
            return None
        path = (self.files / source["filePath"]).resolve()
        return path if path.is_relative_to(self.files) and path != self.files else None

    def _remove_outgoing(self, path: Path) -> None:
        if path.parent.parent == self.outgoing:
            path.unlink(missing_ok=True)
            path.parent.rmdir()

    def clean_sent_file(self, item: T.AChatItem) -> None:
        file = item["chatItem"].get("file")
        if file and (path := self._file_path(file.get("fileSource"))) and path.is_file():
            self._remove_outgoing(path)

    async def read_message(self, item: T.AChatItem, *, complete: bool) -> Message | None:
        chat_item = item["chatItem"]
        content = chat_item["content"]
        if content["type"] != "rcvMsgContent":
            return None
        msg = content["msgContent"]
        kind = msg["type"]
        file = chat_item.get("file")
        if file is None:
            if kind in ("text", "link"):
                return Message("text", msg["text"])
            return None
        if file["fileSize"] > MAX_FILE_BYTES:
            if not complete:
                raise BridgeError("Attachments are limited to 25 MiB.")
            return None
        status = file["fileStatus"]["type"]
        if not complete:
            if status == "rcvInvitation":
                await self.api.api_receive_file(file["fileId"])
            return None
        if status != "rcvComplete":
            return None
        source = file.get("fileSource")
        path = self._file_path(source)
        if (
            path is None
            or source is None
            or "cryptoArgs" in source
            or path.is_relative_to(self.outgoing)
        ):
            raise BridgeError("The attachment could not be opened.")
        with path.open("rb") as stream:
            data = stream.read(MAX_FILE_BYTES + 1)
        path.unlink()
        if len(data) > MAX_FILE_BYTES:
            raise BridgeError("Attachments are limited to 25 MiB.")
        name = filename(file["fileName"])
        media_kind: Kind = "image" if kind == "image" else "voice" if kind == "voice" else "file"
        duration = msg["duration"] * 1000 if msg["type"] == "voice" else 0
        return Message(media_kind, msg.get("text", ""), name, safe_mime("", name), data, duration)
