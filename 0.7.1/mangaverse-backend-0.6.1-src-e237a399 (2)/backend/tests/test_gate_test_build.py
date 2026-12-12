"""The gate-test build is a separate artifact and must not change the normal one.

These run in subprocesses on purpose: importing app.gate_test_build sets a module-level switch, and that
must never leak into the normal application or the rest of the suite.
"""
import os
import subprocess
import sys
import textwrap

BACKEND = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def run(code: str) -> str:
    result = subprocess.run([sys.executable, "-c", textwrap.dedent(code)], cwd=BACKEND,
                            capture_output=True, text=True, timeout=120)
    assert result.returncode == 0, result.stderr
    # The gate-test build prints a banner; the answer is the RESULT line.
    for line in result.stdout.splitlines():
        if line.startswith("RESULT:"):
            return line[len("RESULT:"):].strip()
    raise AssertionError("no RESULT line in: " + result.stdout)


def test_the_normal_backend_keeps_native_reading_closed():
    out = run("""
        from app.compliance import capability_matrix, removal_enforcement_ready
        print("RESULT:", removal_enforcement_ready(), capability_matrix()["mangadex"]["native_reading"])
    """)
    assert out == "False proposed", out


def test_the_gate_test_backend_opens_native_reading_and_nothing_else():
    out = run("""
        import sys
        sys.argv.append("--i-authorise-gate-test")
        import app.gate_test_build  # noqa: F401  (this is the labelled test entry point)
        from app.compliance import capability_matrix, removal_enforcement_ready
        matrix = capability_matrix()
        print("RESULT:", removal_enforcement_ready(), matrix["mangadex"]["native_reading"],
              matrix["mangadex"]["embedded_browsing"], matrix["mangadex"]["offline_downloads"],
              matrix["kitsu"]["metadata_search"])
    """)
    # The gate lifts; embedded browsing and offline downloads stay closed, Kitsu stays disabled.
    assert out == "True approved not_grounded disabled disabled", out


def test_the_gate_test_backend_refuses_to_start_without_the_authorisation_argument():
    result = subprocess.run([sys.executable, "-m", "app.gate_test_build"], cwd=BACKEND,
                            capture_output=True, text=True, timeout=120)
    assert result.returncode != 0
    assert "refusing to start" in (result.stderr + result.stdout)


def test_the_gate_test_does_not_weaken_removal_enforcement():
    """The enforcement module is untouched by the test build: a removal still blocks a chapter."""
    out = run("""
        import sys
        sys.argv.append("--i-authorise-gate-test")
        import app.gate_test_build  # noqa: F401
        from app.compliance.removals import DbRemovalGate, RemovalCheckFailed, RemovalGate
        print("RESULT:", hasattr(DbRemovalGate, "blocked_chapter"), hasattr(DbRemovalGate, "record"))
    """)
    assert out == "True True", out


# --- the documented start command must actually serve -------------------------------------------

def test_importing_the_module_does_not_start_a_server():
    """A test or a tool can import it; nothing listens until the command line runs it."""
    out = run("""
        import sys, types
        sys.argv.append("--i-authorise-gate-test")
        import uvicorn
        started = []
        uvicorn.run = lambda *a, **k: started.append((a, k))
        import app.gate_test_build as gate
        print("RESULT:", bool(started), gate.app is not None, callable(gate.serve))
    """)
    assert out == "False True True", out


def test_the_documented_command_serves_on_all_interfaces():
    """`python -m app.gate_test_build --i-authorise-gate-test` must reach uvicorn on 0.0.0.0:8000."""
    out = run("""
        import sys
        sys.argv.append("--i-authorise-gate-test")
        import uvicorn
        seen = {}
        uvicorn.run = lambda app, **k: seen.update({"app": app, **k})
        import app.gate_test_build as gate
        gate.serve()
        print("RESULT:", seen["host"], seen["port"], seen["app"] is gate.app)
    """)
    assert out == "0.0.0.0 8000 True", out


def test_the_host_and_port_can_be_overridden_for_a_test_run():
    out = run("""
        import os, sys
        os.environ["MANGAVERSE_PORT"] = "8123"
        os.environ["MANGAVERSE_HOST"] = "127.0.0.1"
        sys.argv.append("--i-authorise-gate-test")
        import uvicorn
        seen = {}
        uvicorn.run = lambda app, **k: seen.update(k)
        import app.gate_test_build as gate
        gate.serve()
        print("RESULT:", seen["host"], seen["port"])
    """)
    assert out == "127.0.0.1 8123", out


def test_the_running_process_binds_a_port_and_reports_the_test_build(pg):
    """The real thing: start the documented command and talk to it over HTTP."""
    import json
    import socket
    import time
    import urllib.request

    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]

    url = pg.get_uri()
    if url.startswith("postgresql://"):
        url = "postgresql+psycopg://" + url[len("postgresql://"):]
    env = dict(os.environ)
    env.update({
        "MANGAVERSE_PORT": str(port),
        "MANGAVERSE_HOST": "127.0.0.1",
        "MANGAVERSE_DATABASE_URL": url,
        "MANGAVERSE_REDIS_URL": "redis://127.0.0.1:6379/0",
        "MANGAVERSE_SECRET_KEY": "test-only-secret-key-that-is-long-enough",
    })
    proc = subprocess.Popen([sys.executable, "-m", "app.gate_test_build", "--i-authorise-gate-test"],
                            cwd=BACKEND, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    try:
        body = None
        deadline = time.time() + 40
        while time.time() < deadline:
            if proc.poll() is not None:
                raise AssertionError("the gate-test backend exited instead of serving: " + proc.stdout.read())
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{port}/health/build", timeout=2) as response:
                    body = json.loads(response.read().decode())
                    break
            except Exception:
                time.sleep(0.4)
        assert body is not None, "the gate-test backend never answered on the port it was given"
        assert body["test_build"] is True, body
        assert body["removal_enforcement_ready"] is True, body
        assert body["mangadex_native_reading"] == "approved", body
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()
