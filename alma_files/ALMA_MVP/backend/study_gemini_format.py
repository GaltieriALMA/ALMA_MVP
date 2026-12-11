
import json

MODEL = "gemini-3.5-flash-lite"

def build_body(payload):

    data = json.loads(payload)

    providers = [
        s["provider"] for s in data["evidence"]
    ]

    if len(set(providers)) != 2:
        raise ValueError("Fuentes invalidas")

    schema = {
        "type": "object",
        "properties": {
            "claim": {"type": "string"},
            "verdict": {
                "type": "string",
                "enum": [
                    "supported",
                    "contradicted",
                    "uncertain"
                ]
            },
            "references": {
                "type": "array",
                "items": {
                    "type": "object",
                    "properties": {
                        "provider": {
                            "type": "string",
                            "enum": providers
                        },
                        "excerpt": {"type": "string"}
                    },
                    "required": ["provider", "excerpt"]
                }
            }
        },
        "required": ["claim", "verdict", "references"]
    }

    return {
        "systemInstruction": {
            "parts": [{
                "text": data["instructions"] +
                " Devuelve un unico objeto JSON. "
                "Copia citas breves y exactas."
            }]
        },
        "contents": [{
            "parts": [{
                "text": json.dumps({
                    "topic": data["topic"],
                    "evidence": data["evidence"]
                }, ensure_ascii=False)
            }]
        }],
        "generationConfig": {
            "maxOutputTokens": 2048,
            "responseMimeType": "application/json",
            "responseJsonSchema": schema
        }
    }

def parse_response(result):

    candidate = result["candidates"][0]

    if candidate.get("finishReason") != "STOP":
        raise ValueError("Respuesta incompleta")

    answer = "\n".join(
        p.get("text", "")
        for p in candidate["content"]["parts"]
        if not p.get("thought", False)
    ).strip()

    proposal = json.loads(answer)

    if not isinstance(proposal, dict):
        raise ValueError("Se esperaba un objeto")

    if set(proposal) != {
        "claim", "verdict", "references"
    }:
        raise ValueError("Estructura invalida")

    if not isinstance(proposal["claim"], str):
        raise ValueError("Afirmacion invalida")

    if not isinstance(proposal["references"], list):
        raise ValueError("Referencias invalidas")

    return answer
