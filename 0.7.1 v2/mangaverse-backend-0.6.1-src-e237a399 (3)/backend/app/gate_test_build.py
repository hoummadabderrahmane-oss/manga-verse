"""Temporary gate-test backend.

The owner authorised one labelled test build (2026-12-11) so he can try a real reading session on
his Galaxy A15 before deciding about permanent activation. This module is that build: it is a
separate entry point, not a switch on the normal one, and the normal app (`app.main:app`) still
reports native_reading as proposed and refuses page retrieval.

It changes nothing about the approval record: the owner's approval, its date and the six page-cache
conditions are read from the same compliance module. What it lifts is the second hold, the one that
keeps reading closed until removal enforcement is authorised open.

Start it with:

    python -m app.gate_test_build --i-authorise-gate-test

Run it without that argument and it refuses to start, so nobody can turn the gate on by accident.
Importing the module does not serve anything; the server only starts from the command line, so a test
or a tool can import it safely. Host and port come from MANGAVERSE_HOST and MANGAVERSE_PORT and
default to 0.0.0.0:8000, which is what the phone needs to reach it over the LAN.
"""
import os
import sys

BANNER = (
    "============================================================\n"
    " MANGA VERSE GATE-TEST BACKEND\n"
    " MangaDex native reading is OPEN in this process, for the\n"
    " owner's device test only. The normal backend keeps it closed.\n"
    " Removal enforcement, cache invalidation and fail-closed\n"
    " behaviour are all still active.\n"
    "============================================================"
)

ACK = "--i-authorise-gate-test"

if ACK not in sys.argv:
    raise SystemExit(
        "refusing to start: this is the gate-test backend. Start it with `python -m app.gate_test_build "
        + ACK + "` only for the owner's authorised device test."
    )

from app import compliance  # noqa: E402

# The one thing this process changes: the second hold on native reading is lifted.
compliance.REMOVAL_ENFORCEMENT_READY = True
compliance.TEST_BUILD_ACTIVE = True

from app.main import create_app  # noqa: E402

print(BANNER, flush=True)
app = create_app()

DEFAULT_HOST = "0.0.0.0"
DEFAULT_PORT = 8000


def serve(host: str | None = None, port: int | None = None) -> None:
    """Serve this process's app. This is what `python -m app.gate_test_build ...` runs."""
    import uvicorn

    host = host or os.environ.get("MANGAVERSE_HOST") or DEFAULT_HOST
    port = int(port or os.environ.get("MANGAVERSE_PORT") or DEFAULT_PORT)
    print(f"gate-test backend listening on http://{host}:{port} "
          f"(check /health/build, it must say test_build: true)", flush=True)
    uvicorn.run(app, host=host, port=port, log_level="info")


if __name__ == "__main__":
    serve()
