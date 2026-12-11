
import os
import json
import sqlite3
from pathlib import Path
from datetime import datetime, timezone
from backend.free_study import TOPICS, study_public

SEED = Path(__file__).with_name(
    "study_knowledge_seed.json")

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

        return {
            "status": status,
            "topic": topic,
            "learned": False
        }

    finally:
        db.close()
