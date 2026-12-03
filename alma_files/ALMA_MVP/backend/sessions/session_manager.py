import json
import os
from pathlib import Path
from datetime import datetime, timezone
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from backend.recovery.safe_json_store import SafeJsonStore


class SessionManager:
    def __init__(self, path: str | None = None):
        default = Path(__file__).resolve().parents[1] / "data" / "sessions.json"
        self.path = Path(path) if path else default
        self.store = SafeJsonStore(self.path, dict)

        self.supabase_url = os.getenv("SUPABASE_URL", "").strip().rstrip("/")
        self.supabase_key = os.getenv("SUPABASE_SERVICE_ROLE_KEY", "").strip()
        self.use_supabase = bool(self.supabase_url and self.supabase_key)

    def _read(self) -> dict:
        data = self.store.read()
        return data if isinstance(data, dict) else {}

    def _write(self, data: dict) -> None:
        self.store.write(data)

    def _supabase_request(self, method: str, query=None, payload=None, prefer=None):
        url = self.supabase_url + "/rest/v1/alma_sessions"

        if query:
            url += "?" + urlencode(query)

        body = None
        if payload is not None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")

        headers = {
            "apikey": self.supabase_key,
            "Content-Type": "application/json",
        }

        if not self.supabase_key.startswith("sb_secret_"):
            headers["Authorization"] = "Bearer " + self.supabase_key

        if prefer:
            headers["Prefer"] = prefer

        request = Request(
            url,
            data=body,
            method=method,
            headers=headers,
        )

        with urlopen(request, timeout=12) as response:
            raw = response.read().decode("utf-8").strip()
            return json.loads(raw) if raw else None

    def append(self, user_id: str, session_id: str, role: str, content: str) -> None:
        message = {
            "role": role,
            "content": content,
            "at": datetime.now(timezone.utc).isoformat(),
        }

        if self.use_supabase:
            try:
                existing = self._supabase_request(
                    "GET",
                    {
                        "select": "id,messages",
                        "user_id": "eq." + user_id,
                        "session_id": "eq." + session_id,
                        "limit": "1",
                    },
                ) or []

                if existing:
                    item = existing[0]
                    messages = item.get("messages") or []
                    if not isinstance(messages, list):
                        messages = []

                    messages = messages + [message]

                    self._supabase_request(
                        "PATCH",
                        {"id": "eq." + item["id"]},
                        {
                            "messages": messages,
                            "updated_at": datetime.now(timezone.utc).isoformat(),
                        },
                        "return=minimal",
                    )
                else:
                    self._supabase_request(
                        "POST",
                        None,
                        {
                            "user_id": user_id,
                            "session_id": session_id,
                            "messages": [message],
                            "updated_at": datetime.now(timezone.utc).isoformat(),
                        },
                        "return=minimal",
                    )
                return

            except Exception as exc:
                print(
                    "ALMA_SESSION_SUPABASE_APPEND_ERROR:",
                    type(exc).__name__,
                    str(exc)[:300],
                )

        data = self._read()
        key = f"{user_id}::{session_id}"
        session = data.setdefault(key, {"messages": [], "updated_at": None})
        session["messages"].append(message)
        session["updated_at"] = datetime.now(timezone.utc).isoformat()
        self._write(data)

    def recent(self, user_id: str, session_id: str, limit: int = 12) -> list[dict]:
        if self.use_supabase:
            try:
                rows = self._supabase_request(
                    "GET",
                    {
                        "select": "messages",
                        "user_id": "eq." + user_id,
                        "session_id": "eq." + session_id,
                        "limit": "1",
                    },
                ) or []

                if rows:
                    messages = rows[0].get("messages") or []
                    if isinstance(messages, list):
                        return messages[-limit:]

            except Exception as exc:
                print(
                    "ALMA_SESSION_SUPABASE_READ_ERROR:",
                    type(exc).__name__,
                    str(exc)[:300],
                )

        data = self._read()
        key = f"{user_id}::{session_id}"
        return data.get(key, {}).get("messages", [])[-limit:]

    def search_local(self, user_id, query, limit=5, include_cloud=False):
        from backend.memory.retrieval import _tokens, _normalize
        from backend.memory.classifier import classify_memory
        import re

        if not user_id or "::" in user_id:
            return []

        stop = set("que como cuando donde para por los las del una uno con sobre este esta eso esas me te de el la y a en recordas recuerdas".split())
        words = _tokens(query) - stop
        results = []
        normalized = _normalize(query)

        recall = bool(re.search(
            r"record|acord|memoria|te dije|te pedi|cual era|cual es mi",
            normalized
        ))

        residence = bool(re.search(
            r"donde vivo|donde resido|mi localidad|mi domicilio|"
            r"mi lugar de residencia|en que localidad|en que ciudad",
            normalized
        ))

        if not words:
            return []

        for sid, session in self.history_sources(user_id, include_cloud):

            messages = session.get("messages", [])

            for i, item in enumerate(messages):
                if item.get("role") != "user":
                    continue

                answer = ""
                if i + 1 < len(messages):
                    following = messages[i + 1]
                    if following.get("role") == "assistant":
                        answer = following.get("content", "")

                question = item.get("content", "")
                if classify_memory(question) == "do_not_store":
                    continue

                user_words = words & _tokens(question)
                score = len(words & _tokens(question + " " + answer))

                if (recall and user_words and
                        classify_memory(question) == "explicit_memory"):
                    score += 1

                statement = _normalize(question)

                if (residence and "?" not in question
                        and re.search(
                            r"\b(vivo en|resido en|siempre estoy en|"
                            r"mi localidad es|mi domicilio es)\b",
                            statement)
                        and not re.search(
                            r"\b(no vivo|no resido|no estoy|ya no|antes vivia)\b",
                            statement)):
                    score += len(words) + 2

                if score:
                    results.append({
                        "session_id": sid,
                        "question": question[:2000],
                        "answer": answer[:2000],
                        "at": item.get("at", ""),
                        "score": score
                    })

        unique = {}
        for r in results:
            key = (r["session_id"], r["question"], r["answer"], r["at"])
            unique[key] = r

        results = list(unique.values())
        results.sort(key=lambda r: (r["score"], r["at"]), reverse=True)
        return results[:max(1, min(limit, 10))]

    def cloud_sessions(self, user_id):
        if not self.use_supabase or not user_id:
            return

        offset = 0

        while True:
            rows = self._supabase_request(
                "GET",
                {
                    "select": "id,user_id,session_id,messages",
                    "user_id": "eq." + user_id,
                    "order": "id.asc",
                    "limit": "20",
                    "offset": str(offset)
                }
            ) or []

            if not rows:
                break

            for row in rows:
                if row.get("user_id") == user_id:
                    yield row

            offset += len(rows)

    def history_sources(self, user_id, include_cloud=False):
        for key, session in self._read().items():
            owner, sep, sid = key.partition("::")
            if sep and owner == user_id:
                yield sid, session

        if include_cloud and self.use_supabase:
            try:
                for row in self.cloud_sessions(user_id):
                    if row.get("user_id") == user_id:
                        yield row["session_id"], row
            except Exception as exc:
                print("ALMA_CLOUD_HISTORY_ERROR:", type(exc).__name__)

    def search_history(self, user_id, query, limit=5):
        return self.search_local(user_id, query, limit, include_cloud=True)
