
import os
import json
import urllib.request
import urllib.parse

from datetime import datetime, timezone

TOPICS = {
    "fotosintesis": "Fotosíntesis",
    "ciclo_del_agua": "Ciclo hidrológico",
    "gravedad": "Gravedad",
    "electricidad": "Electricidad"
}

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

def study_public(topic, authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    if os.getenv("ALMA_FREE_STUDY", "0") != "1":
        return {"status": "disabled"}

    if topic not in TOPICS:
        return {"status": "topic_not_approved"}

    agent = os.getenv("ALMA_PUBLIC_USER_AGENT", "").strip()

    if not agent:
        return {"status": "not_configured"}

    params = urllib.parse.urlencode({
        "action": "query",
        "prop": "extracts|info",
        "titles": TOPICS[topic],
        "exintro": "1",
        "explaintext": "1",
        "exchars": "1200",
        "format": "json",
        "formatversion": "2"
    })

    url = "https://es.wikipedia.org/w/api.php?" + params

    try:
        request = urllib.request.Request(
            url, headers={"User-Agent": agent})

        opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}),
            NoRedirect()
        )

        with opener.open(request, timeout=20) as response:
            raw = response.read(65537)

        if len(raw) > 65536:
            return {"status": "response_too_large"}

        page = json.loads(raw)["query"]["pages"][0]

        if page.get("missing") or page["ns"] != 0:
            return {"status": "unavailable"}

        content = page["extract"].strip()
        revision = int(page["lastrevid"])

        if not content or revision <= 0:
            return {"status": "unavailable"}

        return {
            "status": "pending_verification",
            "topic": topic,
            "provider": "wikipedia",
            "title": page["title"],
            "source": "https://es.wikipedia.org/w/index.php?oldid="
                + str(revision),
            "content": content,
            "retrieved_at": datetime.now(
                timezone.utc).isoformat(),
            "learned": False,
            "api_cost_usd": 0
        }

    except Exception:
        return {"status": "unavailable"}
