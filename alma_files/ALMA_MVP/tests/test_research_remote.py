import os
import base64
import unittest
from uuid import uuid4
from unittest.mock import patch
from cryptography.exceptions import InvalidTag
from backend import research_remote as remote

class RemoteTests(unittest.TestCase):

    def setUp(self):
        key = base64.urlsafe_b64encode(os.urandom(32)).decode()
        env = patch.dict(os.environ, {"ALMA_RESEARCH_KEY": key})
        env.start()
        self.addCleanup(env.stop)

        mock = patch.object(remote, "request")
        self.request = mock.start()
        self.addCleanup(mock.stop)

        self.run = str(uuid4())
        self.owner = "usuario-a"

    def test_reservation(self):
        self.request.return_value = True
        self.assertTrue(remote.reserve(self.run, self.owner, 2, 5))
        self.request.assert_called_once()

    def test_budget_exhausted(self):
        self.request.return_value = False
        self.assertFalse(remote.reserve(self.run, self.owner, 2, 5))

    def test_invalid_response(self):
        self.request.return_value = "true"
        with self.assertRaises(ValueError):
            remote.reserve(self.run, self.owner, 2, 5)

    def test_missing_key(self):
        with patch.dict(os.environ, {"ALMA_RESEARCH_KEY": ""}):
            with self.assertRaises(ValueError):
                remote.reserve(self.run, self.owner, 2, 5)
        self.request.assert_not_called()

    def test_encrypted_report(self):
        report = {"report": "Informe confidencial de prueba"}
        self.request.return_value = [
            {"id": self.run, "status": "researched"}
        ]

        remote.finish(self.run, self.owner, "researched", report)

        args = self.request.call_args.args
        encrypted = args[2]["encrypted_report"]

        self.assertTrue(encrypted.startswith("ALMAR1:"))
        self.assertNotIn(report["report"], encrypted)

        self.request.return_value = [
            {"encrypted_report": encrypted}
        ]

        self.assertEqual(
            remote.get_report(self.run, self.owner), report
        )

        with self.assertRaises(InvalidTag):
            remote.get_report(self.run, "usuario-b")

    def test_invalid_owner(self):
        with self.assertRaises(ValueError):
            remote.get_report(self.run, "usuario.invalido")
        self.request.assert_not_called()

    def test_unconfirmed_finish(self):
        self.request.return_value = []
        with self.assertRaises(ValueError):
            remote.finish(self.run, self.owner, "failed")

    def test_missing_report(self):
        self.request.return_value = []
        self.assertIsNone(
            remote.get_report(self.run, self.owner)
        )

if __name__ == "__main__":
    unittest.main()
