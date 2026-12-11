
import os
import re
import json
import hashlib
import sqlite3
import urllib.request

from pathlib import Path
from datetime import datetime, timezone
from contextlib import closing

from backend.study_secondary import SOURCES
from backend.study_evaluator import review
from backend.study_gemini_format import (
    MODEL, build_body, parse_response
)

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

def request_gemini(payload, key):

    req = urllib.request.Request(
        "https://generativelanguage.googleapis.com"
        "/v1beta/models/"+MODEL+":generateContent",
        data=json.dumps(build_body(payload)).encode(),
        headers={
            "x-goog-api-key": key,
            "Content-Type": "application/json"
        },
        method="POST"
    )

    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}),
        NoRedirect())

    with opener.open(req, timeout=60) as response:
        raw = response.read(262145)

    if len(raw) > 262144:
        raise ValueError("Respuesta demasiado grande")

    return json.loads(raw)

def run_review(authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    if any(os.getenv(flag, "0") != "1" for flag in (
        "ALMA_FREE_STUDY",
        "ALMA_FREE_STUDY_CYCLE",
        "ALMA_GEMINI_FREE_REVIEW",
        "ALMA_GEMINI_FREE_TIER_CONFIRMED"
    )):
        return {"status": "disabled"}

    if os.getenv("ALMA_STUDY_LIVE", "0") != "0":
        return {"status": "budget_blocked"}

    if os.getenv(
        "ALMA_STUDY_BUDGET_MICROUSD", "0"
    ) != "0":
        return {"status": "budget_blocked"}

    key = os.getenv(
        "ALMA_GEMINI_FREE_KEY", "").strip()

    path = Path(os.getenv("ALMA_FREE_STUDY_DB", ""))

    if not key or not path.is_absolute():
        return {"status": "not_configured"}

    if not path.is_file():
        return {"status": "not_configured"}

    day = datetime.now(timezone.utc).date().isoformat()

    with closing(sqlite3.connect(str(path), timeout=5)) as db:

        row = db.execute(
            "SELECT evidence, sha256 FROM study_reviews "
            "WHERE day=? AND status='pending_verification'",
            (day,)
        ).fetchone()

        if not row:
            return {"status": "no_evidence"}

        raw, digest = row
        raw = raw.encode()

        if hashlib.sha256(raw).hexdigest() != digest:
            return {"status": "invalid_evidence"}

        data = json.loads(raw)
        topic = data["topic"]

        if topic not in SOURCES:
            return {"status": "topic_not_approved"}

        expected = SOURCES[topic]

        if len(data["sources"]) != 2:
            return {"status": "invalid_evidence"}

        sources = {
            s["provider"]: s for s in data["sources"]
        }

        if set(sources) != {"wikipedia", expected[0]}:
            return {"status": "invalid_evidence"}

        if not re.fullmatch(
            r"https://es.wikipedia.org/w/index.php\?oldid=[0-9]+",
            sources["wikipedia"]["source"]
        ):
            return {"status": "invalid_evidence"}

        if sources[expected[0]]["source"] != expected[1]:
            return {"status": "invalid_evidence"}

        if data["learned"] is not False:
            return {"status": "invalid_evidence"}

        db.execute("""
            CREATE TABLE IF NOT EXISTS gemini_free_reviews (
                day TEXT PRIMARY KEY,
                status TEXT NOT NULL,
                result TEXT
            )
        """)

        db.commit()

        db.execute("BEGIN IMMEDIATE")

        cursor = db.execute(
            "INSERT OR IGNORE INTO gemini_free_reviews "
            "VALUES (?, 'reserved', NULL)", (day,)
        )

        if cursor.rowcount != 1:
            db.rollback()
            return {"status": "daily_limit"}

        db.commit()

        try:
            result = review(
                raw, digest,
                lambda payload: parse_response(
                    request_gemini(payload, key)),
                True
            )

            result["evaluator_model"] = MODEL
            result["learned"] = False

        except Exception:
            result = {
                "status": "failed",
                "learned": False
            }

        db.execute(
            "UPDATE gemini_free_reviews "
            "SET status=?, result=? WHERE day=?",
            (
                result["status"],
                json.dumps(result, ensure_ascii=False),
                day
            )
        )

        db.commit()

        return result
