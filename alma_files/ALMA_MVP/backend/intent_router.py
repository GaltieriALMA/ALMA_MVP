import json

KINDS = [
    "hora", "clima", "alarma", "radio",
    "memoria", "conversacion", "otra",
    "aclaracion"
]

SCHEMA = {
    "type": "object",
    "properties": {
        "steps": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "kind": {
                        "type": "string",
                        "enum": KINDS
                    },
                    "request": {"type": "string"},
                    "locations": {
                        "type": "array",
                        "items": {"type": "string"}
                    }
                },
                "required": [
                    "kind", "request", "locations"
                ],
                "additionalProperties": False
            }
        }
    },
    "required": ["steps"],
    "additionalProperties": False
}

INSTRUCTIONS = """
Sos el interprete central de ALMA.
Comprende el significado, no solo las palabras.
Interpreta lenguaje natural argentino.
Separa todas las solicitudes y conserva su orden.
Identifica todas las ciudades mencionadas.
Conserva horarios, condiciones y dependencias.
Distingue preguntas de ordenes reales.
Respeta negaciones y pedidos hipoteticos.
Si existe una ambiguedad importante, pide aclaracion.
No inventes datos ni afirmes haber ejecutado acciones.
No ejecutes herramientas: solamente prepara el plan.
"""

def validate_plan(plan):
    steps = plan["steps"]
    if not isinstance(steps, list) or not 1 <= len(steps) <= 12:
        raise ValueError("Plan invalido")
    for step in steps:
        if step["kind"] not in KINDS:
            raise ValueError("Intencion invalida")
        if not isinstance(step["request"], str):
            raise ValueError("Solicitud invalida")
        if not step["request"].strip():
            raise ValueError("Solicitud vacia")
        if not isinstance(step["locations"], list):
            raise ValueError("Ubicaciones invalidas")
        if not all(isinstance(x, str) for x in step["locations"]):
            raise ValueError("Ubicacion invalida")
    return plan

def interpret(client, model, message):
    result = client.responses.create(
        model=model,
        instructions=INSTRUCTIONS,
        input=message,
        store=False,
        text={
            "format": {
                "type": "json_schema",
                "name": "alma_intent_plan",
                "strict": True,
                "schema": SCHEMA
            }
        }
    )
    return validate_plan(json.loads(result.output_text))
