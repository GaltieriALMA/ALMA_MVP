"""Ciclo independiente de investigacion."""

import os
from backend import research_remote
from datetime import datetime, timezone
from uuid import uuid5, NAMESPACE_URL

def slot_id(owner, day):
    return str(uuid5(
        NAMESPACE_URL,
        "alma-research:v1:" + owner + ":" + day
    ))

from backend.autonomous_research import investigate_remote

MISSION = (
    "Elige una oportunidad nueva de investigacion publica. "
    "Explora mejoras para asistentes inteligentes o proyectos "
    "tecnologicos independientes. Justifica tu eleccion, "
    "investiga su viabilidad y presenta resultados con fuentes."
)

def run_cycle(client, model):
    if os.getenv("ALMA_RESEARCH_ENABLED") != "1":
        return {"status": "disabled"}

    owner = os.getenv("ALMA_OWNER_USER_ID", "").strip()

    if not owner:
        return {"status": "owner_required"}

    try:
        daily = int(os.getenv("ALMA_RESEARCH_DAILY_LIMIT", "0"))
        monthly = int(os.getenv("ALMA_RESEARCH_MONTHLY_LIMIT", "0"))
    except ValueError:
        return {"status": "budget_unavailable"}

    if not 1 <= daily <= monthly:
        return {"status": "budget_unavailable"}

    try:
        history = research_remote.recent_topics(owner)
    except Exception:
        return {"status": "history_unavailable"}

    return investigate_remote(
        client, model, MISSION,
        enabled=True,
        owner_id=owner,
        daily_limit=daily,
        monthly_limit=monthly,
        previous_topics=history,
        run_id=slot_id(
            owner,
            datetime.now(timezone.utc).date().isoformat()
        )
    )
