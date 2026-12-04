import sqlite3
from threading import Lock


class ImprovementMonitor:

    KNOWN = {
        "empty_response":
            "Revisar la estabilidad del proveedor de respuestas.",
        "identity_violation":
            "Revisar las instrucciones de identidad de ALMA."
    }

    def __init__(self, path=":memory:"):
        self.lock = Lock()
        self.db = sqlite3.connect(
            str(path), check_same_thread=False
        )
        with self.db:
            self.db.execute(
                "CREATE TABLE IF NOT EXISTS incidents "
                "(user_id TEXT, issue TEXT, count INTEGER, "
                "PRIMARY KEY(user_id, issue))"
            )

    def observe(self, issues, user_id):
        proposals = []

        if not user_id:
            return proposals

        with self.lock, self.db:
            for issue in sorted(set(issues)):
                if issue not in self.KNOWN:
                    continue

                self.db.execute(
                    "INSERT INTO incidents VALUES (?, ?, 1) "
                    "ON CONFLICT(user_id, issue) "
                    "DO UPDATE SET count = count + 1",
                    (user_id, issue)
                )

                count = self.db.execute(
                    "SELECT count FROM incidents "
                    "WHERE user_id=? AND issue=?",
                    (user_id, issue)
                ).fetchone()[0]

                if count == 3:
                    proposals.append(self.proposal(issue, count))

        return proposals

    def proposal(self, issue, count):
        return {
            "issue": issue,
            "occurrences": count,
            "proposal": self.KNOWN[issue],
            "requires_approval": True
        }

    def list_proposals(self, user_id):
        with self.lock:
            rows = self.db.execute(
                "SELECT issue, count FROM incidents "
                "WHERE user_id=? AND count>=3",
                (user_id,)
            ).fetchall()

        return [self.proposal(i, c) for i, c in rows
                if i in self.KNOWN]

    def close(self):
        with self.lock:
            self.db.close()
