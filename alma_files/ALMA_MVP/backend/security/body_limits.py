from starlette.responses import JSONResponse


class BodyLimitMiddleware:

    def __init__(self, app, max_bytes=24 * 1024 * 1024):
        self.app = app
        self.max_bytes = max_bytes

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.app(scope, receive, send)

        async def reject():
            response = JSONResponse(
                {"detail": "Solicitud demasiado grande."},
                status_code=413
            )
            await response(scope, receive, send)

        for key, value in scope["headers"]:
            if key.lower() == b"content-length":
                try:
                    if int(value) > self.max_bytes:
                        return await reject()
                except ValueError:
                    pass

        events = []
        total = 0

        while True:
            event = await receive()

            if event["type"] == "http.disconnect":
                return

            total += len(event.get("body", b""))

            if total > self.max_bytes:
                return await reject()

            events.append(event)

            if not event.get("more_body", False):
                break

        iterator = iter(events)

        async def replay():
            event = next(iterator, None)
            if event is not None:
                return event
            return await receive()

        await self.app(scope, replay, send)
