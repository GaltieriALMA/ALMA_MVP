"""Entrada protegida para el temporizador autonomo."""

import os
import secrets
from fastapi import APIRouter, Header, HTTPException
from backend.research_worker import run_worker

router = APIRouter()

@router.post("/research/tick")
def research_tick(
    key: str | None = Header(
        default=None,
        alias="X-ALMA-Research-Key"
    )
):
    expected = os.getenv("ALMA_RESEARCH_TRIGGER_KEY", "")

    if len(expected) < 32:
        raise HTTPException(503, "Servicio no disponible")

    if not key or not secrets.compare_digest(
        key.encode(), expected.encode()
    ):
        raise HTTPException(401, "No autorizado")

    if os.getenv("ALMA_RESEARCH_ENABLED") != "1":
        return {"status": "disabled"}

    result = run_worker()

    return {"status": result["status"]}
