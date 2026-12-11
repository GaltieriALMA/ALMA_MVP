import os
import json
import urllib.request

from backend.study_adapters import (
    request_spec, parse_answer
)

from backend.study_budget import reserve

MAX_RESPONSE = 262144

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

def consult(provider, topic, authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    if os.getenv("ALMA_STUDY_LIVE", "0") != "1":
        return {"status": "disabled"}

    approved = json.loads(
        os.getenv("ALMA_STUDY_APPROVED_TOPICS", "[]"))

    if not isinstance(approved, list) or topic not in approved:
        return {"status": "topic_not_approved"}

    config = {
        "anthropic": ("ANTHROPIC_API_KEY",
                      "ALMA_CLAUDE_MODEL"),
        "gemini": ("GEMINI_API_KEY",
                   "ALMA_GEMINI_MODEL")
    }

    if provider not in config:
        return {"status": "provider_not_allowed"}

    key_name, model_name = config[provider]

    key = os.getenv(key_name, "").strip()
    model = os.getenv(model_name, "").strip()

    if not key or not model:
        return {"status": "not_configured"}

    try:
        spec = request_spec(provider, model, topic)

        headers = dict(spec["headers"])
        headers[spec["key_header"]] = key

        request = urllib.request.Request(
            spec["url"],
            data=json.dumps(spec["body"]).encode(),
            headers=headers,
            method="POST"
        )

        if not reserve(provider):
            return {"status": "budget_blocked"}

        opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}),
            NoRedirect()
        )

        with opener.open(request, timeout=25) as response:
            raw = response.read(MAX_RESPONSE + 1)

        if len(raw) > MAX_RESPONSE:
            return {"status": "response_too_large"}

        answer = parse_answer(
            provider, json.loads(raw))

        return {
            "status": "unverified",
            "provider": provider,
            "model": model,
            "response": answer
        }

    except Exception:
        return {"status": "unavailable"}
