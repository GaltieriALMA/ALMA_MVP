"""Ejecutor independiente de investigaciones."""

import os
import json
from backend.research_cycle import run_cycle

def run_worker(client_factory=None):
    if os.getenv("ALMA_RESEARCH_ENABLED") != "1":
        return {"status": "disabled"}

    key = os.getenv("OPENAI_API_KEY", "").strip()
    model = os.getenv("ALMA_RESEARCH_MODEL", "").strip()

    if not key or not model:
        return {"status": "provider_unavailable"}

    try:
        if client_factory is None:
            from openai import OpenAI
            client_factory = OpenAI

        client = client_factory(
            api_key=key,
            timeout=120.0,
            max_retries=0
        )

        return run_cycle(client, model)

    except Exception:
        return {"status": "worker_failed"}

def main():
    result = run_worker()
    status = result["status"]

    print(json.dumps({"status": status}))

    return 0 if status in {
        "disabled", "researched",
        "budget_exhausted", "unverified"
    } else 1

if __name__ == "__main__":
    raise SystemExit(main())
