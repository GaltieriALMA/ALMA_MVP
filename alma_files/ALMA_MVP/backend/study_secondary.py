
import urllib.request
from html.parser import HTMLParser
from datetime import datetime, timezone

SOURCES = {
    "fotosintesis": (
        "arizona_state_university",
        "https://askabiologist.asu.edu/comiendo-la-luz-del-sol"
    )
}

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

class Paragraphs(HTMLParser):
    def __init__(self):
        super().__init__()
        self.active = False
        self.parts = []
        self.paragraphs = []

    def handle_starttag(self, tag, attrs):
        if tag == "p":
            self.active = True
            self.parts = []

    def handle_data(self, data):
        if self.active:
            self.parts.append(data)

    def handle_endtag(self, tag):
        if tag == "p" and self.active:
            self.paragraphs.append(
                " ".join(self.parts).strip())
            self.active = False

def retrieve(topic, authorized=False):

    if authorized is not True:
        return {"status": "disabled"}

    if topic not in SOURCES:
        return {"status": "source_not_configured"}

    provider, url = SOURCES[topic]

    request = urllib.request.Request(url, headers={
        "User-Agent":
        "ALMAStudy/0.1 (https://github.com/GaltieriALMA)"
    })

    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}),
        NoRedirect())

    with opener.open(request, timeout=25) as response:
        raw = response.read(2000001)

    if len(raw) > 2000000:
        raise ValueError("Contenido demasiado grande")

    parser = Paragraphs()
    parser.feed(raw.decode("utf-8", errors="replace"))

    parts = [
        text for text in parser.paragraphs
        if "fotosíntesis" in text.lower()
        and len(text) > 80
    ]

    if not parts:
        raise ValueError("Sin material relevante")

    return {
        "status": "pending_verification",
        "topic": topic,
        "provider": provider,
        "source": url,
        "content": "\n".join(parts)[:6000],
        "retrieved_at": datetime.now(
            timezone.utc).isoformat(),
        "learned": False
    }
