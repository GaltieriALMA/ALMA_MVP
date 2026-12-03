import re
import unicodedata


def _normalize(text):
    value = unicodedata.normalize("NFD", (text or "").lower())
    return "".join(
        c for c in value
        if unicodedata.category(c) != "Mn"
    )


def _tokens(text):
    return set(re.findall(r"[a-z0-9]+", _normalize(text)))


class MemoryRetrieval:
    def retrieve(self, message, memories, limit=5):
        if not memories:
            return []

        query_text = _normalize(message)
        q = _tokens(message)

        ordered = sorted(
            memories,
            key=lambda m: m.get("updated_at", ""),
            reverse=True,
        )

        visual_query = bool(q & {"foto", "fotos", "fotografia", "imagen", "imagenes", "viste", "mostre", "miraras"}) and bool(q & {"ultima", "ultimo", "anterior", "viste", "mostre", "miraras", "recordas", "recuerdas", "memoria"})
        if visual_query:
            visual = [m for m in ordered if m.get("kind") == "explicit_memory" and m.get("content", "").startswith("Observacion visual de foto o imagen:")]
            if visual:
                return visual[:limit]


        residence_query = bool(
            re.search(
                r"(donde vivo|donde resido|"
                r"mi localidad|mi domicilio|"
                r"mi lugar de residencia|"
                r"en que localidad|en que ciudad)",
                query_text
            )
        )

        if residence_query:
            residence = []

            for memory in ordered:
                if memory.get("kind") != "explicit_memory":
                    continue

                content = _normalize(
                    memory.get("content", "")
                )

                if re.search(
                    r"(vivo en|resido en|"
                    r"siempre estoy en|"
                    r"mi localidad es|"
                    r"mi domicilio es)",
                    content
                ) and not re.search(
                    r"(no vivo|no resido|"
                    r"ya no vivo|ya no resido)",
                    content
                ):
                    residence.append(memory)

            if residence:
                return residence[:limit]

        scored = []

        for memory in ordered:
            m = _tokens(memory.get("content", ""))
            overlap = len(q & m)

            bonus = 0.0
            if memory.get("kind") == "explicit_memory":
                bonus = 0.5
            elif memory.get("kind") in {"preference", "decision", "goal"}:
                bonus = 0.2

            if overlap > 0:
                scored.append((overlap + bonus, memory))

        if scored:
            scored.sort(key=lambda x: x[0], reverse=True)
            return [m for _, m in scored[:limit]]

        recall_intent = any(x in query_text for x in (
            "record",
            "acord",
            "memoria",
            "que te dije",
            "que te pedi",
            "cual era",
            "cual es mi",
            "te acordas",
        ))

        if recall_intent:
            durable = [
                m for m in ordered
                if m.get("kind") in {
                    "explicit_memory",
                    "preference",
                    "decision",
                    "goal",
                }
            ]
            return durable[:limit]

        return []
