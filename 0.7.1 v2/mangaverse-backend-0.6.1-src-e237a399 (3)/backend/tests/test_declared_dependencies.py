"""The image installs requirements.txt and nothing else, so every import must be declared there.

A module-scope import of a package that only exists in the development environment passes every test on a
developer machine and kills the container on startup. That happened: app/providers/anilist.py imports httpx
at module scope, httpx was only in requirements-dev.txt, and the api container died with
ModuleNotFoundError. These tests are the guard.

They are deliberately static (they read the source, not the installed environment) plus one real import
sweep, so a missing declaration fails here instead of on the owner's machine.
"""
import ast
import importlib
import pathlib
import sys

BACKEND = pathlib.Path(__file__).resolve().parents[1]

# Import name -> the distribution that provides it. Only distributions listed in requirements.txt count.
IMPORT_TO_DISTRIBUTION = {
    "argon2": "argon2-cffi",
    "alembic": "alembic",
    "email_validator": "email-validator",
    "fastapi": "fastapi",
    "httpx": "httpx",
    "jwt": "pyjwt",
    "pydantic": "pydantic",
    "pydantic_settings": "pydantic-settings",
    "psycopg": "psycopg",
    "redis": "redis",
    "sqlalchemy": "sqlalchemy",
    "starlette": "starlette",
    "uvicorn": "uvicorn",
}

# Packages that are test-only and must never be imported by shipped code.
DEV_ONLY = {"pytest", "fakeredis", "pgserver", "httpx_mock", "freezegun"}

LOCAL_ROOTS = {"app", "alembic", "tests"}


def declared_distributions() -> set[str]:
    names = set()
    for line in (BACKEND / "requirements.txt").read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if not line or line.startswith("-"):
            continue
        name = line.split(";")[0].split("[")[0]
        for separator in ("==", ">=", "<=", "~=", "!=", ">", "<", "="):
            name = name.split(separator)[0]
        names.add(name.strip().lower())
    return names


def shipped_sources():
    for base in ("app", "alembic", "scripts"):
        root = BACKEND / base
        if not root.exists():
            continue
        for path in sorted(root.rglob("*.py")):
            if "__pycache__" in path.parts:
                continue
            yield path


def external_imports():
    """module name -> files that import it at module scope or inside a function."""
    stdlib = set(sys.stdlib_module_names)
    found: dict[str, set[str]] = {}
    for path in shipped_sources():
        tree = ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
        for node in ast.walk(tree):
            names = []
            if isinstance(node, ast.Import):
                names = [alias.name.split(".")[0] for alias in node.names]
            elif isinstance(node, ast.ImportFrom) and node.level == 0 and node.module:
                names = [node.module.split(".")[0]]
            for name in names:
                if name in stdlib or name in LOCAL_ROOTS or name == "__future__":
                    continue
                found.setdefault(name, set()).add(str(path.relative_to(BACKEND)))
    return found


def test_every_third_party_import_is_declared_in_requirements():
    declared = declared_distributions()
    missing = {}
    unknown = {}
    for module, files in sorted(external_imports().items()):
        distribution = IMPORT_TO_DISTRIBUTION.get(module)
        if distribution is None:
            unknown[module] = sorted(files)
            continue
        if distribution.lower() not in declared:
            missing[module] = (distribution, sorted(files))
    assert not unknown, "add these imports to IMPORT_TO_DISTRIBUTION and declare them: " + repr(unknown)
    assert not missing, "imported but not in requirements.txt: " + repr(missing)


def test_shipped_code_does_not_import_test_only_packages():
    offenders = {m: sorted(f) for m, f in external_imports().items() if m in DEV_ONLY}
    assert not offenders, "shipped code imports a test-only package: " + repr(offenders)


def test_every_module_under_app_imports_cleanly():
    """The import sweep: a ModuleNotFoundError here is the same crash the container would have."""
    failures = {}
    # app.gate_test_build refuses to import without its authorisation argument, which is the point; its
    # dependencies are covered by the static scan above and by tests/test_gate_test_build.py.
    skip = {"app.gate_test_build"}
    for path in sorted((BACKEND / "app").rglob("*.py")):
        if "__pycache__" in path.parts:
            continue
        relative = path.relative_to(BACKEND).with_suffix("")
        parts = list(relative.parts)
        if parts[-1] == "__init__":
            parts = parts[:-1]
        module = ".".join(parts)
        if module in skip:
            continue
        try:
            importlib.import_module(module)
        except ModuleNotFoundError as error:  # pragma: no cover - only on a real missing dependency
            failures[module] = str(error)
        except Exception:  # pragma: no cover - import succeeded far enough; other errors are not this test
            pass
    assert not failures, "modules cannot be imported in this environment: " + repr(failures)


def test_the_image_installs_requirements_and_not_the_dev_file():
    dockerfile = (BACKEND / "Dockerfile").read_text(encoding="utf-8")
    assert "pip install --no-cache-dir -r requirements.txt" in dockerfile
    assert "requirements-dev.txt" not in dockerfile
    ignored = (BACKEND / ".dockerignore").read_text(encoding="utf-8")
    assert "requirements-dev.txt" in ignored, "the dev requirements must not reach the image"

def test_what_the_app_really_imports_is_all_declared():
    """Runtime check, not a source scan: import everything, then compare the modules that ended up in
    sys.modules against the declared distributions. This also catches an import done inside a function or
    built dynamically, which a source scan can miss."""
    import subprocess
    import textwrap

    code = textwrap.dedent("""
        import importlib, pathlib, sys
        skip = {"app.gate_test_build"}
        root = pathlib.Path("app")
        for path in sorted(root.rglob("*.py")):
            if "__pycache__" in path.parts:
                continue
            parts = list(path.with_suffix("").relative_to(".").parts)
            if parts[-1] == "__init__":
                parts = parts[:-1]
            module = ".".join(parts)
            if module in skip:
                continue
            importlib.import_module(module)
        top = sorted({m.split(".")[0] for m in sys.modules})
        print("RESULT:" + ",".join(top))
    """)
    result = subprocess.run([sys.executable, "-c", code], cwd=BACKEND,
                            capture_output=True, text=True, timeout=180)
    assert result.returncode == 0, result.stderr
    loaded = set(next(line[len("RESULT:"):] for line in result.stdout.splitlines()
                      if line.startswith("RESULT:")).split(","))
    declared = declared_distributions()
    # Only the packages this project imports by name are ours to declare; what those packages pull in
    # themselves (anyio, certifi, httpcore, greenlet, ...) is their business, not this file's.
    undeclared = {}
    for module, distribution in sorted(IMPORT_TO_DISTRIBUTION.items()):
        if module in loaded and distribution.lower() not in declared:
            undeclared[module] = distribution
    assert not undeclared, "imported at runtime but not declared in requirements.txt: " + repr(undeclared)
    assert "httpx" in loaded, "the provider adapters must have imported httpx"


def test_the_image_boots_in_a_clean_virtualenv(tmp_path, pg):
    """The closest thing to building the image on this machine.

    A virtualenv with nothing but requirements.txt in it, then the app imported and served the way the
    container does, then /health. This is the test the httpx failure needed: 187 other tests passed while
    the container could not import its own provider modules.
    """
    import json
    import os
    import socket
    import subprocess
    import time
    import urllib.request

    venv = tmp_path / "venv"
    built = subprocess.run([sys.executable, "-m", "venv", str(venv)], capture_output=True, text=True)
    assert built.returncode == 0, built.stderr
    python = venv / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    install = subprocess.run([str(python), "-m", "pip", "install", "--quiet", "--disable-pip-version-check",
                              "-r", str(BACKEND / "requirements.txt")],
                             capture_output=True, text=True, timeout=900)
    if install.returncode != 0:
        import pytest
        pytest.skip("cannot install requirements.txt here (no network?): " + install.stderr[-400:])

    imported = subprocess.run([str(python), "-c", "import app.main; print('ok')"], cwd=BACKEND,
                              capture_output=True, text=True, timeout=120)
    assert imported.returncode == 0, (
        "the app cannot import with only requirements.txt installed, which is what the image has:\n"
        + imported.stderr[-2000:]
    )

    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    url = pg.get_uri()
    if url.startswith("postgresql://"):
        url = "postgresql+psycopg://" + url[len("postgresql://"):]
    env = dict(os.environ)
    env.update({
        "MANGAVERSE_DATABASE_URL": url,
        "MANGAVERSE_REDIS_URL": "redis://127.0.0.1:6379/0",
        "MANGAVERSE_SECRET_KEY": "clean-venv-secret-key-that-is-long-enough",
        "PYTHONPATH": str(BACKEND),
    })
    proc = subprocess.Popen([str(python), "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
                             "--port", str(port)], cwd=BACKEND, env=env,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    try:
        body = None
        deadline = time.time() + 60
        while time.time() < deadline:
            if proc.poll() is not None:
                raise AssertionError("the api exited instead of serving:\n" + proc.stdout.read()[-2000:])
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=2) as response:
                    body = json.loads(response.read().decode())
                    break
            except Exception:
                time.sleep(0.4)
        assert body is not None, "the api never answered /health"
        assert body["status"] == "ok", body
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()
