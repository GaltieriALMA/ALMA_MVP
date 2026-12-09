import os
import base64
import unittest
from unittest.mock import patch
from backend.autonomous_research import investigate_remote
from backend.research_crypto import open_report

class IntegrationTests(unittest.TestCase):

    def setUp(self):
        key = base64.urlsafe_b64encode(os.urandom(32)).decode()
        env = patch.dict(os.environ, {"ALMA_RESEARCH_KEY": key})
        env.start()
        self.addCleanup(env.stop)

        transport = patch("backend.research_remote.request")
        self.remote = transport.start()
        self.addCleanup(transport.stop)

        worker = patch("backend.autonomous_research.execute_research")
        self.work = worker.start()
        self.addCleanup(worker.stop)

        self.options = dict(
            enabled=True,
            owner_id="usuario-prueba",
            daily_limit=2,
            monthly_limit=5
        )

    def run_research(self):
        return investigate_remote(
            None, "test", "Tecnologia", **self.options
        )

    def test_disabled(self):
        self.options["enabled"] = False
        self.assertEqual(self.run_research()["status"], "disabled")
        self.remote.assert_not_called()
        self.work.assert_not_called()

    def test_exhausted(self):
        self.remote.return_value = False
        self.assertEqual(self.run_research()["status"], "budget_exhausted")
        self.work.assert_not_called()

    def test_network_failure(self):
        self.remote.side_effect = OSError("Fallo simulado")
        self.assertEqual(self.run_research()["status"], "budget_unavailable")
        self.work.assert_not_called()

    def test_encrypted_cycle(self):
        report = {
            "status": "researched",
            "report": "Investigacion de prueba",
            "sources": {"https://example.org": "Fuente"},
            "requires_validation": True
        }

        self.work.return_value = report

        def transport(method, route, payload=None, query=None):
            if method == "POST":
                return True

            run = query["id"][3:]
            encrypted = payload["encrypted_report"]

            self.assertTrue(encrypted.startswith("ALMAR1:"))
            self.assertNotIn(report["report"], encrypted)

            decoded = open_report(
                encrypted, run, "usuario-prueba"
            )
            self.assertIn(report["report"], decoded)

            return [{"id": run, "status": "researched"}]

        self.remote.side_effect = transport

        result = self.run_research()
        self.assertEqual(result["status"], "researched")
        self.assertEqual(self.remote.call_count, 2)

    def test_missing_confirmation(self):
        self.remote.side_effect = [True, []]
        self.work.return_value = {"status": "failed"}
        self.assertEqual(self.run_research()["status"], "audit_unavailable")

if __name__ == "__main__":
    unittest.main()
