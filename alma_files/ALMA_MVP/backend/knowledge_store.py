
import json
import hashlib
from pathlib import Path

def store_reviewed(directory, card, raw,
                   authorized=False):

    if authorized is not True:
        raise PermissionError("Sin autorizacion")

    digest = hashlib.sha256(raw).hexdigest()

    if card["original_sha256"] != digest:
        raise ValueError("Evidencia modificada")

    if card["status"] != "reviewed_manual":
        raise ValueError("Revision pendiente")

    evidence = json.loads(raw)

    sources = {
        s["provider"]: s
        for s in evidence["sources"]
    }

    if not card["notes"]:
        raise ValueError("Sin conocimientos")

    for note in card["notes"]:
        s = sources[note["provider"]]

        if note["source"] != s["source"]:
            raise ValueError("Fuente incorrecta")

        if not note["evidence"].strip():
            raise ValueError("Evidencia vacia")

        if note["evidence"] not in " ".join(
                s["content"].split()):
            raise ValueError("Evidencia inexistente")

        if note["status"] != "reviewed_manual":
            raise ValueError("Revision pendiente")

    record = {
        "topic": card["topic"],
        "notes": card["notes"],
        "reviewer": card["reviewer"],
        "original_sha256": digest,
        "status": "reviewed_manual"
    }

    data = json.dumps(record,
        ensure_ascii=False,
        sort_keys=True).encode()

    key = hashlib.sha256(data).hexdigest()

    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)

    f = directory/(key+".json")

    try:
        with f.open("xb") as out:
            out.write(data)
    except FileExistsError:
        if f.read_bytes() != data:
            raise ValueError("Registro alterado")

    return key


def recall(directory, topic):

    results = []

    for f in Path(directory).glob("*.json"):

        raw = f.read_bytes()

        if hashlib.sha256(raw).hexdigest() != f.stem:
            raise ValueError("Registro alterado")

        record = json.loads(raw)

        if record["topic"].casefold() == topic.casefold():
            results.append(record)

    return results
