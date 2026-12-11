
import os
import sqlite3
from pathlib import Path

def reserve(provider):

    db = None

    try:
        limit = int(os.getenv(
            "ALMA_STUDY_BUDGET_MICROUSD", "0"))

        cost = int(os.getenv(
            "ALMA_STUDY_" + provider.upper()
            + "_MAX_MICROUSD", "0"))

        if not 0 < cost <= limit <= 1000000000:
            return False

        location = os.getenv(
            "ALMA_STUDY_BUDGET_DB", "")

        if not location:
            return False

        path = Path(location)

        if not path.is_absolute():
            return False

        if not path.parent.is_dir():
            return False

        db = sqlite3.connect(str(path), timeout=5)

        db.execute("BEGIN IMMEDIATE")

        db.execute(
            "CREATE TABLE IF NOT EXISTS budget "
            "(id INTEGER PRIMARY KEY, spent INTEGER)"
        )

        db.execute(
            "INSERT OR IGNORE INTO budget VALUES (1, 0)"
        )

        spent = db.execute(
            "SELECT spent FROM budget WHERE id=1"
        ).fetchone()[0]

        if spent < 0 or spent + cost > limit:
            db.rollback()
            return False

        db.execute(
            "UPDATE budget SET spent=? WHERE id=1",
            (spent + cost,)
        )

        db.commit()
        return True

    except Exception:
        return False

    finally:
        if db is not None:
            db.close()
