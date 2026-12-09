"""Almacenamiento remoto exclusivo de investigaciones."""

import os
import re
import json
from uuid import UUID
from datetime import datetime, timezone
from urllib.parse import urlencode, urlparse
from urllib.request import (
    Request, build_opener, HTTPRedirectHandler
)

from backend.research_crypto import (
    report_key, seal_report, open_report
)

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

def request(method, route, payload=None, query=None):
    url = os.getenv("SUPABASE_URL", "").strip().rstrip("/")
    key = (
        os.getenv("SUPABASE_SECRET_KEY", "").strip()
        or os.getenv("SUPABASE_SERVICE_ROLE_KEY", "").strip()
    )

    parsed = urlparse(url)
    if (parsed.scheme != "https"
            or not re.fullmatch(r"[a-z0-9]+\.supabase\.co", parsed.netloc)
            or parsed.path or parsed.query or parsed.fragment
            or not key):
        raise ValueError("Conexion remota no disponible")

    headers = {
        "apikey": key,
        "Content-Type": "application/json",
        "Prefer": "return=representation"
    }

    if not key.startswith("sb_secret_"):
        headers["Authorization"] = "Bearer " + key

    target = url + "/rest/v1/" + route
    if query:
        target += "?" + urlencode(query)

    data = None if payload is None else json.dumps(payload).encode()

    req = Request(target, data=data,
                  headers=headers, method=method)

    with build_opener(NoRedirect()).open(req, timeout=12) as response:
        return json.loads(response.read())

def identity(run_id, owner_id):
    if not isinstance(owner_id, str) or not re.fullmatch(
        r"[A-Za-z0-9_-]{1,128}", owner_id
    ):
        raise ValueError("Propietario invalido")

    return str(UUID(str(run_id))), owner_id

def reserve(run_id, owner_id, daily_limit, monthly_limit):
    run_id, owner_id = identity(run_id, owner_id)
    report_key()

    if (type(daily_limit) is not int
            or type(monthly_limit) is not int
            or not 1 <= daily_limit <= monthly_limit):
        raise ValueError("Limites invalidos")

    result = request("POST", "rpc/alma_research_reserve", {
        "p_run_id": run_id,
        "p_owner_id": owner_id,
        "p_daily_limit": daily_limit,
        "p_monthly_limit": monthly_limit
    })

    if type(result) is not bool:
        raise ValueError("Reserva no verificable")

    return result

def finish(run_id, owner_id, status, report=None):
    run_id, owner_id = identity(run_id, owner_id)

    if status not in {"researched", "unverified", "failed"}:
        raise ValueError("Estado invalido")

    encrypted = None

    if status == "researched":
        if not isinstance(report, dict):
            raise ValueError("Informe requerido")

        payload = json.dumps(report, ensure_ascii=False)

        if len(payload.encode()) > 65536:
            raise ValueError("Informe demasiado grande")

        encrypted = seal_report(payload, run_id, owner_id)

    rows = request("PATCH", "alma_research_runs", {
        "status": status,
        "finished_at": datetime.now(timezone.utc).isoformat(),
        "encrypted_report": encrypted
    }, {
        "id": "eq." + run_id,
        "owner_id": "eq." + owner_id,
        "status": "eq.started",
        "select": "id,status"
    })

    if rows != [{"id": run_id, "status": status}]:
        raise ValueError("Finalizacion no verificable")

def get_report(run_id, owner_id):
    run_id, owner_id = identity(run_id, owner_id)

    rows = request("GET", "alma_research_runs", query={
        "id": "eq." + run_id,
        "owner_id": "eq." + owner_id,
        "status": "eq.researched",
        "select": "encrypted_report"
    })

    if rows == []:
        return None

    if not isinstance(rows, list) or len(rows) != 1:
        raise ValueError("Informe no verificable")

    return json.loads(open_report(
        rows[0]["encrypted_report"], run_id, owner_id
    ))


def recent_topics(owner_id, limit=20):
    identity("00000000-0000-0000-0000-000000000000", owner_id)

    if type(limit) is not int or not 1 <= limit <= 20:
        raise ValueError("Limite invalido")

    report_key()

    rows = request("GET", "alma_research_runs", query={
        "owner_id": "eq." + owner_id,
        "status": "eq.researched",
        "select": "id,owner_id,encrypted_report",
        "order": "started_at.desc,id.desc",
        "limit": str(limit)
    })

    if not isinstance(rows, list) or len(rows) > limit:
        raise ValueError("Historial no verificable")

    topics = []

    for row in rows:
        if row["owner_id"] != owner_id:
            raise ValueError("Propietario incorrecto")

        run_id, _ = identity(row["id"], owner_id)

        report = json.loads(open_report(
            row["encrypted_report"], run_id, owner_id
        ))

        topic = report.get("selected_topic")

        if isinstance(topic, str) and 5 <= len(topic.strip()) <= 200:
            if topic.strip() not in topics:
                topics.append(topic.strip())

    return topics
