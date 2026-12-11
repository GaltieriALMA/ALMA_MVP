
from datetime import datetime, timezone

ALLOWED = ("openai", "anthropic", "gemini")

def study(topic, providers, authorized=False):

    if authorized is not True:
        return {"status": "disabled", "sources": []}

    if not isinstance(topic, str):
        raise ValueError("Tema invalido")

    topic = topic.strip()

    if not 1 <= len(topic) <= 500:
        raise ValueError("Tema invalido")

    if len(providers) != 2 or any(
            name not in ALLOWED for name in providers):
        raise ValueError("Proveedores invalidos")

    sources = []

    for name, generate in providers.items():
        try:
            answer = generate(topic)

            if not isinstance(answer, str):
                raise ValueError("Respuesta invalida")

            answer = answer.strip()

            if not answer or len(answer) > 8000:
                raise ValueError("Respuesta invalida")

            sources.append({
                "provider": name,
                "response": answer,
                "status": "unverified",
                "timestamp": datetime.now(
                    timezone.utc).isoformat()
            })

        except Exception:
            sources.append({
                "provider": name,
                "status": "unavailable"
            })

    complete = all(
        x["status"] == "unverified"
        for x in sources)

    return {
        "topic": topic,
        "status": "pending_verification"
            if complete else "incomplete",
        "sources": sources,
        "learned": False
    }
