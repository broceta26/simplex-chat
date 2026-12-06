from simplex_chat import ChatAPIError

from shapat_most.simplex import Simplex


class FakeChatApi:
    def __init__(self):
        self.groups = []

    async def api_new_group(self, user_id, profile):
        if profile["displayName"] == "WA · Example (WA)":
            raise ChatAPIError(
                "invalid display name",
                {
                    "type": "error",
                    "errorType": {
                        "type": "invalidDisplayName",
                        "validName": "WA · Example WA",
                    },
                },
            )
        self.groups.append(profile)
        return {"groupId": 17, "groupProfile": profile}


async def test_group_creation_uses_simplex_normalized_name(tmp_path):
    api = FakeChatApi()
    assert await Simplex(api, 1, tmp_path).create_group("WA · Example (WA)") == (
        17,
        "WA · Example WA",
    )
    assert api.groups[0]["displayName"] == "WA · Example WA"


async def test_receiving_owner_attachment_waits_for_xftp_and_keeps_bytes(tmp_path):
    class FakeFileApi:
        def __init__(self):
            self.accepted = []

        async def api_receive_file(self, file_id):
            self.accepted.append(file_id)

    api = FakeFileApi()
    adapter = Simplex(api, 1, tmp_path)
    file = {
        "fileId": 10,
        "fileName": "proof.txt",
        "fileSize": 5,
        "fileStatus": {"type": "rcvInvitation"},
    }
    item = {
        "chatItem": {
            "content": {"type": "rcvMsgContent", "msgContent": {"type": "file", "text": "Test"}},
            "file": file,
        },
    }
    assert await adapter.read_message(item, complete=False) is None
    assert api.accepted == [10]

    path = tmp_path / "proof.txt"
    path.write_bytes(b"proof")
    file.update(fileStatus={"type": "rcvComplete"}, fileSource={"filePath": "proof.txt"})
    message = await adapter.read_message(item, complete=True)
    assert (message.kind, message.filename, message.data) == ("file", "proof.txt", b"proof")
    assert not path.exists()
