"""Daemon lifecycle: up / down / status with pidfile + health wait."""
from __future__ import annotations

import json
import logging
import os
import signal
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Tuple

logger = logging.getLogger(__name__)


def _pidfile() -> Path:
    from .config import settings
    d = settings().device_file.parent
    d.mkdir(parents=True, exist_ok=True)
    return d / "wrapper.pid"


def is_running(pid: int) -> bool:
    try:
        os.kill(pid, 0)
        return True
    except (ProcessLookupError, PermissionError, TypeError):
        return False


def get_pid() -> int | None:
    p = _pidfile()
    if not p.exists():
        return None
    try:
        return int(p.read_text().strip())
    except (ValueError, OSError) as exc:
        logger.debug("Failed to read pidfile %s: %s", p, exc)
        return None


def _check_health_url(url: str) -> bool:
    try:
        with urllib.request.urlopen(url, timeout=2) as r:
            return bool(r.status == 200)
    except (urllib.error.URLError, OSError, TimeoutError) as exc:
        logger.debug("Health probe to %s failed: %s", url, exc)
        return False


def _health(timeout: float = 20.0) -> bool:
    deadline = time.time() + timeout
    from .config import settings
    port = settings().get("server.port", 8399)
    url = f"http://127.0.0.1:{int(port)}/health"
    while time.time() < deadline:
        if _check_health_url(url):
            return True
        time.sleep(0.4)
    return False


def up(foreground_check: bool = True) -> dict:
    pid = get_pid()
    if pid and is_running(pid):
        return {"status": "already-running", "pid": pid}
    root = Path(__file__).resolve().parent.parent
    log_dir = root / "logs"
    log_dir.mkdir(exist_ok=True)
    log = log_dir / "server.log"
    from .config import settings
    cfg = settings()
    cfg_port = cfg.get("server.port", 8399)
    cfg_host = cfg.get("server.host", "0.0.0.0")
    proc = subprocess.Popen(
        [sys.executable, "-m", "uvicorn", "moviebox_wrapper.main:app",
         "--host", str(cfg_host), "--port", str(int(cfg_port))],
        cwd=str(root),
        stdout=open(log, "ab"),
        stderr=subprocess.STDOUT,
        start_new_session=True,
    )
    Path(_pidfile()).write_text(str(proc.pid))
    ok = _health() if foreground_check else True
    return {"status": "started" if ok else "started-unverified",
            "pid": proc.pid, "log": str(log)}


def down() -> dict:
    pid = get_pid()
    if not pid:
        return {"status": "not-running"}
    if not is_running(pid):
        _pidfile().unlink(missing_ok=True)
        return {"status": "stale-pidfile-removed", "pid": pid}
    try:
        os.killpg(os.getpgid(pid), signal.SIGTERM)
    except (ProcessLookupError, PermissionError):
        os.kill(pid, signal.SIGTERM)
    for _ in range(40):
        if not is_running(pid):
            break
        time.sleep(0.25)
    else:
        try:
            os.killpg(os.getpgid(pid), signal.SIGKILL)
        except (ProcessLookupError, PermissionError, OSError) as exc:
            logger.debug("Failed to SIGKILL process group %s: %s", pid, exc)
    _pidfile().unlink(missing_ok=True)
    return {"status": "stopped", "pid": pid}


def _query_health_endpoint(port: int) -> Tuple[bool, Any]:
    url = f"http://127.0.0.1:{int(port)}/health"
    try:
        with urllib.request.urlopen(url, timeout=3) as r:
            body = json.loads(r.read())
            return bool(body.get("ok")), body.get("wrapper_state")
    except (urllib.error.URLError, OSError, json.JSONDecodeError, TimeoutError) as exc:
        logger.debug("Status health check failed on %s: %s", url, exc)
        return False, None


def status() -> dict:
    pid = get_pid()
    running = bool(pid and is_running(pid))
    healthy = False
    state = None
    if running:
        from .config import settings
        port = settings().get("server.port", 8399)
        healthy, state = _query_health_endpoint(port)
    return {"running": running, "pid": pid, "healthy": healthy,
            "wrapper_state": state}
