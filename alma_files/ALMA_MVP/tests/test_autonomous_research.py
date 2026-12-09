import unittest
import os
import base64
from unittest.mock import patch
from tempfile import TemporaryDirectory
from pathlib import Path

from types import SimpleNamespace as N
from backend.autonomous_research import investigate

def client(search=True, citation=True, status="completed"):
    calls = []
    output = []

    if search:
        output.append(N(type="web_search_call", status="completed"))

    annotations = []
    if citation:
        annotations.append(N(
            type="url_citation",
            url="https://example.org/research",
            title="Fuente de prueba"
        ))

    output.append(N(type="message", content=[
        N(annotations=annotations)
    ]))

    def create(**kwargs):
        calls.append(kwargs)
        return N(status=status, output=output,
                 output_text="TEMA: Tecnologia de prueba\nInforme de prueba")

    return N(responses=N(create=create)), calls

class ResearchTests(unittest.TestCase):

    def setUp(self):
        key = base64.urlsafe_b64encode(os.urandom(32)).decode()
        env = patch.dict(os.environ, {"ALMA_RESEARCH_KEY": key})
        env.start()
        self.addCleanup(env.stop)
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.budget = Path(temp.name) / "budget.db"

    def test_budget_missing(self):
        c, calls = client()
        r = investigate(c, "test", "Tecnologia", enabled=True)
        self.assertEqual(r["status"], "budget_unavailable")
        self.assertEqual(len(calls), 0)

    def test_budget_exhausted(self):
        c, calls = client()
        options = dict(enabled=True, owner_id="owner-a", budget_path=self.budget,
                       daily_limit=1, monthly_limit=3)
        self.assertEqual(investigate(c, "test", "Tecnologia", **options)["status"], "researched")
        self.assertEqual(investigate(c, "test", "Tecnologia", **options)["status"], "budget_exhausted")
        self.assertEqual(len(calls), 1)

    def test_budget_storage_failure(self):
        c, calls = client()
        r = investigate(c, "test", "Tecnologia",
                        enabled=True,
                        owner_id="owner-a", budget_path=self.budget / "invalid.db",
                        daily_limit=1, monthly_limit=3)
        self.assertEqual(r["status"], "budget_unavailable")
        self.assertEqual(len(calls), 0)


    def test_disabled(self):
        c, calls = client()
        self.assertEqual(investigate(c, "test", "Tecnologia")["status"], "disabled")
        self.assertEqual(len(calls), 0)

    def test_research(self):
        c, calls = client()
        r = investigate(c, "test", "Tecnologia", enabled=True, owner_id="owner-a", budget_path=self.budget, daily_limit=2, monthly_limit=5)
        self.assertEqual(r["status"], "researched")
        self.assertTrue(r["requires_validation"])
        self.assertEqual(
            r["selected_topic"], "Tecnologia de prueba"
        )
        self.assertEqual(len(r["sources"]), 1)
        self.assertEqual(calls[0]["max_tool_calls"], 2)
        self.assertFalse(calls[0]["store"])

    def test_no_search(self):
        c, _ = client(search=False)
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True, owner_id="owner-a", budget_path=self.budget, daily_limit=2, monthly_limit=5)["status"], "unverified")

    def test_no_sources(self):
        c, _ = client(citation=False)
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True, owner_id="owner-a", budget_path=self.budget, daily_limit=2, monthly_limit=5)["status"], "unverified")

    def test_incomplete(self):
        c, _ = client(status="incomplete")
        self.assertEqual(investigate(c, "test", "Tecnologia", enabled=True, owner_id="owner-a", budget_path=self.budget, daily_limit=2, monthly_limit=5)["status"], "unverified")

    def test_invalid_topic(self):
        c, calls = client()
        with self.assertRaises(ValueError):
            investigate(c, "test", "", enabled=True, owner_id="owner-a", budget_path=self.budget, daily_limit=2, monthly_limit=5)
        self.assertEqual(len(calls), 0)

    def test_saved_report(self):
        import sqlite3
        import json

        c, _ = client()
        r = investigate(c, "test", "Tecnologia",
                        enabled=True,
                        owner_id="owner-a", budget_path=self.budget,
                        daily_limit=2, monthly_limit=5)

        with sqlite3.connect(self.budget) as db:
            row = db.execute(
                "SELECT payload FROM research_reports WHERE id=?",
                (r["run_id"],)
            ).fetchone()

        from backend.research_budget import get_report

        self.assertTrue(row[0].startswith("ALMAR1:"))
        self.assertNotIn(r["report"], row[0])
        saved = get_report(self.budget, r["run_id"], "owner-a")
        self.assertEqual(saved["report"], r["report"])
        self.assertEqual(saved["sources"], r["sources"])
        self.assertTrue(saved["requires_validation"])

    def test_failed_activity(self):
        import sqlite3

        def fail(**kwargs):
            raise RuntimeError("Fallo simulado")

        c, _ = client()
        c.responses.create = fail

        r = investigate(c, "test", "Tecnologia",
                        enabled=True,
                        owner_id="owner-a", budget_path=self.budget,
                        daily_limit=2, monthly_limit=5)

        self.assertEqual(r["status"], "failed")

        with sqlite3.connect(self.budget) as db:
            row = db.execute(
                "SELECT status FROM research_activity WHERE id=?",
                (r["run_id"],)
            ).fetchone()

        self.assertEqual(row[0], "failed")

    def test_report_rollback(self):
        import sqlite3
        from backend.research_budget import reserve, finish

        self.assertTrue(reserve(self.budget, 2, 5, "test-run", owner_id="owner-a"))

        with self.assertRaises(ValueError):
            finish(self.budget, "test-run", "researched", owner_id="owner-a")

        with sqlite3.connect(self.budget) as db:
            row = db.execute(
                "SELECT status FROM research_activity WHERE id=?",
                ("test-run",)
            ).fetchone()

        self.assertEqual(row[0], "started")

    def test_owner_isolation(self):
        from backend.research_budget import get_report
        c, _ = client()
        r = investigate(c, "test", "Tecnologia",
                        enabled=True, budget_path=self.budget,
                        daily_limit=2, monthly_limit=5,
                        owner_id="owner-a")

        self.assertEqual(r["status"], "researched")
        self.assertIsNotNone(get_report(self.budget, r["run_id"], "owner-a"))
        self.assertIsNone(get_report(self.budget, r["run_id"], "owner-b"))

    def test_owner_required(self):
        c, calls = client()
        r = investigate(c, "test", "Tecnologia",
                        enabled=True, budget_path=self.budget,
                        daily_limit=2, monthly_limit=5)
        self.assertEqual(r["status"], "owner_required")
        self.assertEqual(len(calls), 0)

    def test_missing_encryption_key(self):
        c, calls = client()
        with patch.dict(os.environ, {"ALMA_RESEARCH_KEY": ""}):
            r = investigate(c, "test", "Tecnologia",
                            enabled=True,
                            budget_path=self.budget,
                            daily_limit=2, monthly_limit=5,
                            owner_id="owner-a")

        self.assertEqual(r["status"], "encryption_unavailable")
        self.assertEqual(len(calls), 0)

if __name__ == "__main__":
    unittest.main()
