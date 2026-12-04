import base64
import binascii
import io
import zipfile
from fastapi import HTTPException

MAX_BYTES = 15 * 1024 * 1024

ALLOWED = {
    "application/pdf",
    "text/plain",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
}


def reject():
    raise HTTPException(
        status_code=415,
        detail="Archivo invalido o formato no autorizado."
    )


def validate_file(encoded, mime):
    if mime not in ALLOWED:
        reject()

    prefix = "data:" + mime + ";base64,"

    if not encoded.startswith(prefix):
        reject()

    payload = encoded[len(prefix):]

    if len(payload) > 4 * ((MAX_BYTES + 2) // 3):
        reject()

    try:
        data = base64.b64decode(payload, validate=True)
    except (ValueError, binascii.Error):
        reject()

    if not data or len(data) > MAX_BYTES:
        reject()

    if mime == "application/pdf":
        if not data.startswith(b"%PDF-"):
            reject()

    elif mime == "application/msword":
        if not data.startswith(bytes.fromhex(
            "D0CF11E0A1B11AE1"
        )):
            reject()

    elif mime == "text/plain":
        try:
            text = data.decode("utf-8-sig")
        except UnicodeError:
            reject()

        if any(ord(c) < 32 and c not in "\n\r\t"
               for c in text):
            reject()

    else:
        try:
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                items = z.infolist()
                names = set(z.namelist())

                if len(items) > 2048:
                    reject()

                if sum(i.file_size for i in items) > 100 * 1024 * 1024:
                    reject()

                if not {
                    "[Content_Types].xml",
                    "word/document.xml"
                }.issubset(names):
                    reject()

                if any(
                    i.flag_bits & 1
                    or "vbaproject" in i.filename.lower()
                    for i in items
                ):
                    reject()

        except (zipfile.BadZipFile, ValueError):
            reject()


def validate_image(encoded, mime):
    if mime != "image/jpeg":
        reject()

    if len(encoded) > 4 * ((MAX_BYTES + 2) // 3):
        reject()

    try:
        data = base64.b64decode(encoded, validate=True)
    except (ValueError, binascii.Error):
        reject()

    if not data or len(data) > MAX_BYTES:
        reject()

    if not data.startswith(bytes.fromhex("FFD8FF")):
        reject()

    if not data.endswith(bytes.fromhex("FFD9")):
        reject()
