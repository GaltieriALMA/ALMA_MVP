from time import monotonic
from threading import Lock
from fastapi.responses import JSONResponse


class RequestLimiter:

    def __init__(self, per_client=120, total=600,
                 window=60, clock=monotonic):
        self.per_client = per_client
        self.total = total
        self.window = window
        self.clock = clock
        self.lock = Lock()
        self.started = clock()
        self.counts = {}
        self.used = 0

    def allow(self, client):
        with self.lock:
            now = self.clock()

            if now - self.started >= self.window:
                self.started = now
                self.counts.clear()
                self.used = 0

            count = self.counts.get(client, 0)

            if count >= self.per_client:
                return False

            if self.used >= self.total:
                return False

            self.counts[client] = count + 1
            self.used += 1
            return True


def install_request_limits(app, limiter=None):
    limiter = limiter or RequestLimiter()

    @app.middleware("http")
    async def protect(request, call_next):
        if request.url.path != "/health":
            client = (
                request.client.host
                if request.client else "unknown"
            )

            if not limiter.allow(client):
                return JSONResponse(
                    status_code=429,
                    content={
                        "detail": "Limite temporal de solicitudes."
                    },
                    headers={"Retry-After": str(limiter.window)}
                )

        return await call_next(request)
