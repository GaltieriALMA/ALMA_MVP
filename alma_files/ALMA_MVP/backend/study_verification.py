
import json
import hashlib

def evaluate(raw, digest, proposal):

    if hashlib.sha256(raw).hexdigest() != digest:
        raise ValueError("Evidencia alterada")

    record = json.loads(raw)

    if record["learned"] is not False:
        raise ValueError("Estado invalido")

    sources = {
        s["provider"]: s
        for s in record["sources"]
    }

    if len(sources) < 2:
        raise ValueError("Fuentes insuficientes")

    claim = proposal["claim"].strip()
    verdict = proposal["verdict"]

    if not 1 <= len(claim) <= 1000:
        raise ValueError("Afirmacion invalida")

    if verdict not in (
        "supported", "contradicted", "uncertain"
    ):
        raise ValueError("Evaluacion invalida")

    references = []

    for ref in proposal["references"]:

        s = sources[ref["provider"]]
        excerpt = ref["excerpt"].strip()

        if len(excerpt) < 20:
            raise ValueError("Evidencia insuficiente")

        if excerpt not in s["content"]:
            raise ValueError("Evidencia inexistente")

        references.append({
            "provider": ref["provider"],
            "source": s["source"],
            "excerpt": excerpt
        })

    if len({r["provider"] for r in references}) < 2:
        raise ValueError("Falta contraste independiente")

    status = {
        "supported": "pending_manual_review",
        "contradicted": "disputed",
        "uncertain": "insufficient_evidence"
    }[verdict]

    return {
        "topic": record["topic"],
        "claim": claim,
        "references": references,
        "status": status,
        "evidence_sha256": digest,
        "learned": False
    }
