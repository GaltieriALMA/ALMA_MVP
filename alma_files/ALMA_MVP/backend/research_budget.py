"""Control acumulado de investigaciones autonomas."""

import sqlite3
import json
from backend.research_crypto import seal_report, open_report
from contextlib import closing
from datetime import datetime, timezone

def valid_owner(owner_id):
    return isinstance(owner_id, str) and 0 < len(owner_id.strip()) <= 128

def reserve(path, daily_limit, monthly_limit, run_id=None, *, owner_id=None):
    if run_id is not None and not valid_owner(owner_id):
        raise ValueError("Propietario requerido")

    if not path or str(path) == ":memory:":
        raise ValueError("Almacenamiento persistente requerido")

    if not 1 <= daily_limit <= monthly_limit:
        raise ValueError("Limites invalidos")

    today = datetime.now(timezone.utc).date().isoformat()
    month = today[:7]

    with closing(sqlite3.connect(str(path), timeout=10)) as db:
        with db:
            db.execute("BEGIN IMMEDIATE")

            db.execute(
                "CREATE TABLE IF NOT EXISTS research_usage "
                "(day TEXT PRIMARY KEY, attempts INTEGER NOT NULL)"
            )

            daily = db.execute(
                "SELECT COALESCE(SUM(attempts),0) "
                "FROM research_usage WHERE day=?",
                (today,)
            ).fetchone()[0]

            monthly = db.execute(
                "SELECT COALESCE(SUM(attempts),0) "
                "FROM research_usage WHERE substr(day,1,7)=?",
                (month,)
            ).fetchone()[0]

            if daily >= daily_limit or monthly >= monthly_limit:
                return False

            db.execute(
                "INSERT INTO research_usage VALUES (?,1) "
                "ON CONFLICT(day) DO UPDATE "
                "SET attempts=attempts+1",
                (today,)
            )

            db.execute(
                "CREATE TABLE IF NOT EXISTS research_activity "
                "(id TEXT PRIMARY KEY, started TEXT NOT NULL, "
                "finished TEXT, status TEXT NOT NULL)"
            )

            columns = {row[1] for row in db.execute(
                "PRAGMA table_info(research_activity)"
            )}

            if "owner_id" not in columns:
                db.execute(
                    "ALTER TABLE research_activity ADD COLUMN owner_id TEXT"
                )

            if run_id is not None:
                db.execute(
                    "INSERT INTO research_activity (id, started, finished, status, owner_id) VALUES (?, ?, NULL, ?, ?)",
                    (run_id, datetime.now(timezone.utc).isoformat(), "started", owner_id)
                )

            return True


def finish(path, run_id, status, report=None, *, owner_id=None):
    if not valid_owner(owner_id):
        raise ValueError("Propietario requerido")

    if status not in {"researched", "unverified", "failed"}:
        raise ValueError("Estado invalido")

    with closing(sqlite3.connect(str(path), timeout=10)) as db:
        with db:
            result = db.execute(
                "UPDATE research_activity SET finished=?, status=? "
                "WHERE id=? AND owner_id=? AND status='started'",
                (datetime.now(timezone.utc).isoformat(), status, run_id, owner_id)
            )
            if result.rowcount != 1:
                raise ValueError("Actividad no encontrada")

            if status == "researched":
                if not isinstance(report, dict):
                    raise ValueError("Informe requerido")

                payload = json.dumps(report, ensure_ascii=False)

                if len(payload.encode("utf-8")) > 65536:
                    raise ValueError("Informe demasiado grande")

                db.execute(
                    "CREATE TABLE IF NOT EXISTS research_reports "
                    "(id TEXT PRIMARY KEY, payload TEXT NOT NULL)"
                )

                db.execute(
                    "INSERT INTO research_reports VALUES (?, ?)",
                    (run_id, seal_report(payload, run_id, owner_id))
                )



def get_report(path, run_id, owner_id):
    if not valid_owner(owner_id):
        raise ValueError("Propietario requerido")

    with closing(sqlite3.connect(str(path), timeout=10)) as db:
        row = db.execute(
            "SELECT r.payload FROM research_reports r "
            "JOIN research_activity a ON a.id=r.id "
            "WHERE r.id=? AND a.owner_id=? AND a.status='researched'",
            (run_id, owner_id)
        ).fetchone()

    return json.loads(open_report(row[0], run_id, owner_id)) if row else None
