import logging
import time
import uuid

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from sqlalchemy import text
from starlette.exceptions import HTTPException as StarletteHTTPException

from .config import get_settings
from .logging_config import configure_logging, request_id_var
from .catalog.router import router as catalog_router
from .routers import auth, catalogue, removals, sync, userdata

log = logging.getLogger("mangaverse.http")


def create_app() -> FastAPI:
    settings = get_settings()
    settings.validate_for_runtime()
    configure_logging()
    app = FastAPI(title="MangaVerse API", version="0.4.0",
                  docs_url="/docs", openapi_url="/openapi.json")

    @app.middleware("http")
    async def request_log(request: Request, call_next):
        rid = request.headers.get("x-request-id", str(uuid.uuid4()))[:64]
        token = request_id_var.set(rid)
        start = time.perf_counter()
        try:
            response = await call_next(request)
        except Exception:
            log.exception("unhandled error", extra={"path": request.url.path, "method": request.method})
            response = JSONResponse({"error": {"code": "internal_error", "message": "Internal server error"}}, status_code=500)
        response.headers["x-request-id"] = rid
        log.info("request", extra={"method": request.method, "path": request.url.path, "status": response.status_code,
                                   "ms": round((time.perf_counter() - start) * 1000, 1)})
        request_id_var.reset(token)
        return response

    @app.exception_handler(StarletteHTTPException)
    async def http_error(_, exc: StarletteHTTPException):
        return JSONResponse({"error": {"code": f"http_{exc.status_code}", "message": exc.detail}},
                            status_code=exc.status_code, headers=getattr(exc, "headers", None))

    @app.exception_handler(RequestValidationError)
    async def validation_error(_, exc: RequestValidationError):
        details = [{"field": ".".join(str(p) for p in e["loc"][1:]), "message": e["msg"]} for e in exc.errors()]
        return JSONResponse({"error": {"code": "validation_error", "message": "Request validation failed", "details": details}}, status_code=422)

    @app.get("/health/build", tags=["ops"])
    def build_info():
        """Which build is serving: the normal one, or the labelled gate-test build."""
        from .compliance import TEST_BUILD_ACTIVE, capability_matrix, removal_enforcement_ready

        return {
            "test_build": bool(TEST_BUILD_ACTIVE),
            "removal_enforcement_ready": removal_enforcement_ready(),
            "mangadex_native_reading": capability_matrix()["mangadex"]["native_reading"],
        }

    @app.get("/health", tags=["ops"])
    def health():
        from .db import get_engine
        try:
            with get_engine().connect() as c:
                c.execute(text("SELECT 1"))
            return {"status": "ok"}
        except Exception:
            return JSONResponse({"status": "database_unavailable"}, status_code=503)

    for r in (auth.router, catalogue.router, userdata.router, sync.router, catalog_router,
              removals.router):
        app.include_router(r)
    return app


app = create_app()
