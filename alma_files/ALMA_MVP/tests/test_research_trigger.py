import os
import unittest
from unittest.mock import patch
from fastapi import FastAPI
from fastapi.testclient import TestClient
from backend.research_trigger import router
from backend.security.body_limits import BodyLimitMiddleware
from backend.security.request_limits import (
    RequestLimiter, install_request_limits
)

class TriggerTests(unittest.TestCase):

    def setUp(self):
        self.key = "prueba-" + "x" * 40

        env = patch.dict(os.environ, {
            "ALMA_RESEARCH_TRIGGER_KEY": self.key,
            "ALMA_RESEARCH_ENABLED": "0"
        }, clear=True)

        env.start()
        self.addCleanup(env.stop)

        worker = patch("backend.research_trigger.run_worker")
        self.work = worker.start()
        self.addCleanup(worker.stop)

        app = FastAPI()
        app.add_middleware(BodyLimitMiddleware, max_bytes=1024)
        install_request_limits(
            app, RequestLimiter(per_client=3, total=10)
        )
        app.include_router(router)

        self.client = self.enterContext(TestClient(app))
        self.headers = {"X-ALMA-Research-Key": self.key}

    def test_missing_key(self):
        r = self.client.post("/research/tick")
        self.assertEqual(r.status_code, 401)
        self.work.assert_not_called()

    def test_wrong_key(self):
        r = self.client.post("/research/tick", headers={
            "X-ALMA-Research-Key": "incorrecta"
        })
        self.assertEqual(r.status_code, 401)
        self.work.assert_not_called()

    def test_missing_configuration(self):
        os.environ["ALMA_RESEARCH_TRIGGER_KEY"] = ""
        r = self.client.post("/research/tick", headers=self.headers)
        self.assertEqual(r.status_code, 503)
        self.work.assert_not_called()

    def test_disabled(self):
        r = self.client.post("/research/tick", headers=self.headers)
        self.assertEqual(r.json(), {"status": "disabled"})
        self.work.assert_not_called()

    def test_authorized(self):
        os.environ["ALMA_RESEARCH_ENABLED"] = "1"
        self.work.return_value = {
            "status": "researched",
            "report": "Informe privado"
        }
        r = self.client.post("/research/tick", headers=self.headers)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json(), {"status": "researched"})
        self.work.assert_called_once()

    def test_body_limit(self):
        r = self.client.post(
            "/research/tick",
            headers=self.headers,
            content="x" * 2048
        )
        self.assertEqual(r.status_code, 413)
        self.work.assert_not_called()

    def test_rate_limit(self):
        for _ in range(3):
            self.client.post("/research/tick", headers=self.headers)

        r = self.client.post("/research/tick", headers=self.headers)
        self.assertEqual(r.status_code, 429)
        self.work.assert_not_called()

if __name__ == "__main__":
    unittest.main()
