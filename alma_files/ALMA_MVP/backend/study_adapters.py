
import re

MAX_OUTPUT = 800

def request_spec(provider, model, topic):

    if not isinstance(topic, str):
        raise ValueError("Tema invalido")

    topic = topic.strip()

    if not 1 <= len(topic) <= 500:
        raise ValueError("Tema invalido")

    if not re.fullmatch(r"[a-zA-Z0-9._-]{1,100}", model):
        raise ValueError("Modelo invalido")

    prompt = (
        "Explica el siguiente tema educativo. "
        "Distingue hechos, incertidumbres y fuentes. "
        "No solicites informacion personal. Tema: "
        + topic
    )

    if provider == "anthropic":
        return {
            "url": "https://api.anthropic.com/v1/messages",
            "headers": {
                "anthropic-version": "2026-10-21",
                "Content-Type": "application/json"
            },
            "key_header": "x-api-key",
            "body": {
                "model": model,
                "max_tokens": MAX_OUTPUT,
                "messages": [
                    {"role": "user", "content": prompt}
                ]
            }
        }

    if provider == "gemini":
        return {
            "url": (
                "https://generativelanguage.googleapis.com/"
                "v1beta/models/" + model + ":generateContent"
            ),
            "headers": {
                "Content-Type": "application/json"
            },
            "key_header": "x-goog-api-key",
            "body": {
                "contents": [
                    {"parts": [{"text": prompt}]}
                ],
                "generationConfig": {
                    "maxOutputTokens": MAX_OUTPUT,
                    "candidateCount": 1
                }
            }
        }

    raise ValueError("Proveedor no autorizado")


def parse_answer(provider, data):

    if provider == "anthropic":
        if data.get("stop_reason") != "end_turn":
            raise ValueError("Respuesta incompleta")

        parts = [
            x["text"] for x in data["content"]
            if x.get("type") == "text"
        ]

    elif provider == "gemini":
        candidate = data["candidates"][0]

        if candidate.get("finishReason") != "STOP":
            raise ValueError("Respuesta incompleta")

        parts = [
            x["text"]
            for x in candidate["content"]["parts"]
            if "text" in x and not x.get("thought")
        ]

    else:
        raise ValueError("Proveedor desconocido")

    answer = " ".join(parts).strip()

    if not 1 <= len(answer) <= 8000:
        raise ValueError("Respuesta invalida")

    return answer
