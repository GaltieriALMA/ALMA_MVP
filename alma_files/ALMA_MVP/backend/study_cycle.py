import os
import json
import sqlite3
from pathlib import Path
from datetime import datetime, timezone
from backend.free_study import TOPICS, study_public

SEED = Path(__file__).with_name(
    "study_knowledge_seed.json")


from backend.study_secondary import SOURCES, retrieve
import hashlib

def collect_review(db, day, first):

    topic = first["topic"]

    db.execute("""
        CREATE TABLE IF NOT EXISTS study_reviews (
            day TEXT PRIMARY KEY,
            topic TEXT NOT NULL,
            status TEXT NOT NULL,
            evidence TEXT,
            sha256 TEXT
        )
    """)

    previous = db.execute(
        "SELECT status FROM study_reviews WHERE day=?",
        (day,)
    ).fetchone()

    if previous:
        return previous[0]

    status = "secondary_not_configured"
    data = None
    digest = None

    if topic in SOURCES:
        try:
            second = retrieve(topic, True)

            provider, url = SOURCES[topic]

            if (
                second["status"] != "pending_verification"
                or second["topic"] != topic
                or second["provider"] != provider
                or second["source"] != url
                or second["provider"] == first["provider"]
                or second["learned"] is not False
                or not 1 <= len(second["content"]) <= 6000
            ):
                raise ValueError("Fuente invalida")

            data = json.dumps({
                "topic": topic,
                "sources": [first, second],
                "status": "pending_verification",
                "learned": False
            }, ensure_ascii=False, sort_keys=True)

            digest = hashlib.sha256(
                data.encode()).hexdigest()

            status = "pending_verification"

        except Exception:
            status = "secondary_unavailable"

    db.execute(
        "INSERT OR IGNORE INTO study_reviews "
        "VALUES (?, ?, ?, ?, ?)",
        (day, topic, status, data, digest)
    )

    db.commit()

    return status


def run_once(authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    if os.getenv("ALMA_FREE_STUDY_CYCLE", "0") != "1":
        return {"status": "disabled"}

    if os.getenv("ALMA_FREE_STUDY", "0") != "1":
        return {"status": "disabled"}

    location = os.getenv("ALMA_FREE_STUDY_DB", "")

    if not location:
        return {"status": "not_configured"}

    path = Path(location)

    if not path.is_absolute() or not path.parent.is_dir():
        return {"status": "not_configured"}

    seed = json.loads(SEED.read_text())

    known = seed["topic"].casefold()

    day = datetime.now(timezone.utc).date().isoformat()

    db = sqlite3.connect(str(path), timeout=5)

    try:
        db.execute("""
            CREATE TABLE IF NOT EXISTS studies (
                day TEXT PRIMARY KEY,
                topic TEXT NOT NULL,
                status TEXT NOT NULL,
                evidence TEXT
            )
        """)

        db.commit()
        db.execute("BEGIN IMMEDIATE")

        if db.execute(
            "SELECT 1 FROM studies WHERE day=?",
            (day,)
        ).fetchone():

            db.rollback()
            return {"status": "daily_limit"}

        previous = {
            row[0] for row in db.execute(
                "SELECT topic FROM studies "
                "WHERE status != 'failed'")
        }

        available = [
            key for key, title in TOPICS.items()
            if key not in previous
            and title.casefold() != known
        ]

        if not available:
            db.rollback()
            return {"status": "no_new_topics"}

        topic = available[0]

        db.execute(
            "INSERT INTO studies VALUES (?, ?, ?, NULL)",
            (day, topic, "reserved")
        )

        db.commit()

        try:
            result = study_public(topic, True)

            if (
                result["status"] != "pending_verification"
                or result["topic"] != topic
                or result["learned"] is not False
                or result["provider"] != "wikipedia"
                or not result["source"].startswith(
                    "https://es.wikipedia.org/")
                or not 1 <= len(result["content"]) <= 16000
            ):
                raise ValueError("Resultado invalido")

            evidence = json.dumps(
                result, ensure_ascii=False)

            status = "pending_verification"

        except Exception:
            evidence = None
            status = "failed"

        db.execute(
            "UPDATE studies SET status=?, evidence=? "
            "WHERE day=?",
            (status, evidence, day)
        )

        db.commit()

        review = "not_available"

        if status == "pending_verification":
            review = collect_review(db, day, result)

        return {
            "status": status,
            "topic": topic,
            "review": review,
            "learned": False
        }

    finally:
        db.close()
