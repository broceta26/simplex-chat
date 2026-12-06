import asyncio
import base64
import io
import mimetypes
import re
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

from PIL import Image, ImageOps

from .models import MAX_FILE_BYTES, BridgeError


def filename(value: str, fallback: str = "attachment") -> str:
    name = re.sub(r"[\x00-\x1f\x7f/\\]", "_", value).strip(" .")
    # Keep the name within a filesystem component even with multibyte characters.
    return name.encode()[:180].decode(errors="ignore") or fallback


def safe_mime(value: str, name: str) -> str:
    if re.fullmatch(r"[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+", value):
        return value
    return mimetypes.guess_type(name)[0] or "application/octet-stream"


def preview(data: bytes) -> str:
    try:
        original = Image.open(io.BytesIO(data))
    except Image.DecompressionBombError as error:
        raise ValueError("Image is too large to preview") from error
    with original:
        if original.width * original.height > 40_000_000:
            raise ValueError("Image is too large to preview")
        image = ImageOps.exif_transpose(original)
        image.thumbnail((96, 96))
        output = io.BytesIO()
        image.convert("RGB").save(output, "JPEG", quality=70)
    return "data:image/jpeg;base64," + base64.b64encode(output.getvalue()).decode("ascii")


def _convert_voice(data: bytes, extension: str, codec: str) -> bytes:
    with TemporaryDirectory(prefix="shapat-voice-") as directory:
        path = Path(directory) / f"voice.{extension}"
        try:
            subprocess.run(
                [
                    "ffmpeg",
                    "-nostdin",
                    "-v",
                    "error",
                    "-protocol_whitelist",
                    "pipe",
                    "-i",
                    "pipe:0",
                    "-vn",
                    "-ac",
                    "1",
                    "-c:a",
                    codec,
                    "-b:a",
                    "48k",
                    "-fs",
                    str(MAX_FILE_BYTES),
                    str(path),
                ],
                input=data,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=60,
                check=True,
            )
        except (OSError, subprocess.SubprocessError) as error:
            raise BridgeError("Voice message conversion failed.") from error
        if path.stat().st_size >= MAX_FILE_BYTES:
            raise BridgeError("The converted voice message is too large.")
        return path.read_bytes()


async def convert_voice(data: bytes, extension: str, codec: str) -> bytes:
    return await asyncio.to_thread(_convert_voice, data, extension, codec)
