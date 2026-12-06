# Shapat Most

Private, single-owner bot for the mautrix WhatsApp and Telegram bridges. The bot
joins selected Matrix rooms and forwards new messages between those rooms and
private Shapat groups. Run one instance with a dedicated SimpleX profile and
a private, persistent data directory.

## Commands

Send commands in your direct chat with the bot.

- `/list whatsapp` or `/list telegram` lists up to 30 conversations. Joined
  rooms with known recent activity appear first. Pending Matrix invitations
  may have a placeholder name until the room is joined.
- `/hide <number>` selects an entry from the latest list, finds or creates
  its Shapat group, and requests a mute on the remote network. Accept the
  group invitation to start receiving messages. Only new messages are relayed.
- `/status` lists active groups and their bot-side numbers.
- `/unhide <group>` stops forwarding in both directions. Use a group name
  or a number from `/status`. The group and remote mute are retained.
- `/wipe <group>` prompts for `/wipe #<number> confirm` within five minutes.
  This requests remote chat deletion. It is disabled for WhatsApp groups
  and channels. In Telegram groups it can leave the group.

Group messages support text, images, files and voice notes up to 25 MiB.
Voice notes are converted to M4A/AAC for Shapat and Ogg/Opus for Matrix. The
bot forwards original messages and skips edits, reactions and Matrix
redactions. It never issues a Matrix redaction. Matrix rooms must be
unencrypted and have bridge metadata from one of the configured bridge bots.

## Run

Build from the repository root.

```sh
docker build -t shapat-most:local -f apps/shapat-most/Dockerfile .
```

Connect the container to the private Matrix network. Set `MATRIX_URL`,
`MATRIX_ADMIN_USER`, and `MATRIX_ADMIN_PASSWORD` through a private environment
file. For a localpart login, set `MATRIX_SERVER_NAME` if it differs from
`shapat-most.local`. Optionally set `SHAPAT_SMP_SERVERS` and `SHAPAT_XFTP_SERVERS` to the
space-separated relay URLs for the bot's profile. Mount a private directory
owned by the container's UID 1000 at `/data`. For a local Python install, set
`SHAPAT_MOST_DATA` to the data directory and install FFmpeg separately.

The bot writes its one-time invitation to `/data/owner-link` with mode 0600.
Read it locally and connect from the intended owner profile. The first
contact is saved as owner and the file is removed. Keep the SimpleX databases,
Matrix token, attachments and mapping database together in the private
directory. Start with a separate data directory for a test owner.

The bot sees messages in plaintext while relaying them. Its SimpleX databases
retain chat items, and its volume can hold files from incomplete transfers.
Use a private host and restrict access to the volume.

## Tests

```sh
scripts/ci/scope-tests.sh shapat-most
```
