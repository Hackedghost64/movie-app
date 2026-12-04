"""Comprehensive edge-case tests for downloader.py using a real local HTTP server."""
from __future__ import annotations

import hashlib
import http.server
import io
import os
import shutil
import socketserver
import threading
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import pytest

from downloader import (
    DownloadError,
    ResumableDownloader,
    format_download_path,
    sanitize_filename,
)


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


class _ThreadedHTTPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


class _ScenarioHandler(http.server.BaseHTTPRequestHandler):
    """Configurable HTTP handler for testing Range, drops, 503s, and 416s."""

    payload: bytes = b""
    mode: str = "normal"  # normal | drop_once | 503_then_ok | ignore_range | 416_exact
    requests_log: List[Dict[str, Any]] = []
    call_count: int = 0
    lock = threading.Lock()

    def log_message(self, format: str, *args: Any) -> None:
        return

    def do_HEAD(self) -> None:
        self.send_response(200)
        self.send_header("Content-Length", str(len(self.payload)))
        self.send_header("Accept-Ranges", "bytes")
        self.end_headers()

    def do_GET(self) -> None:
        with self.lock:
            self.__class__.call_count += 1
            req_num = self.__class__.call_count
            self.__class__.requests_log.append({
                "num": req_num,
                "range": self.headers.get("Range"),
                "user_agent": self.headers.get("User-Agent"),
                "referer": self.headers.get("Referer"),
                "cookie": self.headers.get("Cookie"),
            })

        total = len(self.payload)
        range_hdr = self.headers.get("Range")

        if self.mode == "503_then_ok" and req_num == 1:
            self.send_response(503)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        if self.mode == "416_exact" and range_hdr:
            self.send_response(416)
            self.send_header("Content-Range", f"bytes */{total}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        if self.mode == "ignore_range" or not range_hdr:
            self.send_response(200)
            self.send_header("Content-Length", str(total))
            self.end_headers()
            if self.mode == "drop_once" and req_num == 1:
                cutoff = max(1, int(total * 0.4))
                self.wfile.write(self.payload[:cutoff])
                self.wfile.flush()
                self.connection.close()
                return
            self.wfile.write(self.payload)
            self.wfile.flush()
            return

        # Parse Range: bytes=<start>-
        start = 0
        if range_hdr and range_hdr.startswith("bytes="):
            spec = range_hdr[len("bytes="):].split(",")[0].strip()
            start_str, _, end_str = spec.partition("-")
            start = int(start_str) if start_str else 0
            end = int(end_str) if end_str else total - 1
        else:
            end = total - 1

        if start >= total:
            self.send_response(416)
            self.send_header("Content-Range", f"bytes */{total}")
            self.end_headers()
            return

        chunk = self.payload[start : end + 1]
        self.send_response(206)
        self.send_header("Content-Range", f"bytes {start}-{end}/{total}")
        self.send_header("Content-Length", str(len(chunk)))
        self.end_headers()

        if self.mode == "drop_once" and req_num == 1:
            # Write ~40% of payload, flush, and abruptly close socket mid-transfer
            cutoff = max(1, int(len(chunk) * 0.4))
            self.wfile.write(chunk[:cutoff])
            self.wfile.flush()
            self.connection.close()
            return

        self.wfile.write(chunk)
        self.wfile.flush()


def _start_server(payload: bytes, mode: str) -> Tuple[_ThreadedHTTPServer, str]:
    class Handler(_ScenarioHandler):
        pass

    Handler.payload = payload
    Handler.mode = mode
    Handler.requests_log = []
    Handler.call_count = 0
    Handler.lock = threading.Lock()

    srv = _ThreadedHTTPServer(("127.0.0.1", 0), Handler)
    port = srv.server_address[1]
    thread = threading.Thread(target=srv.serve_forever, daemon=True)
    thread.start()
    return srv, f"http://127.0.0.1:{port}/video.mp4"


# ---------------------------------------------------------------------------
# Path formatting & filename sanitization tests
# ---------------------------------------------------------------------------
def test_sanitize_filename_removes_illegal_chars() -> None:
    assert sanitize_filename('Spider-Man: No Way Home? / 2021') == "Spider-Man No Way Home 2021"
    assert sanitize_filename('A*B"C<D>E|F') == "A B C D E F"
    assert sanitize_filename("   ...   ") == "Untitled"


def test_format_download_path_movie_avoids_s00e00(tmp_path: Path) -> None:
    p = format_download_path(
        tmp_path,
        title="Spider-Man: No Way Home?",
        year="2021",
        season=0,
        episode=0,
        resolution="1080p",
    )
    assert p == tmp_path / "Spider-Man No Way Home (2021) [1080p].mp4"
    assert "S00E00" not in str(p)


def test_format_download_path_series(tmp_path: Path) -> None:
    p = format_download_path(
        tmp_path,
        title="Dark: Season/One",
        year=2017,
        season=1,
        episode=3,
        resolution="1080",
    )
    assert p == tmp_path / "Dark Season One" / "S01" / "Dark Season One.S01E03.1080p.mp4"


# ---------------------------------------------------------------------------
# ResumableDownloader HTTP Range & edge-case tests
# ---------------------------------------------------------------------------
def test_network_drop_mid_transfer_preserves_part_and_resumes_to_exact_sha256(tmp_path: Path) -> None:
    payload = os.urandom(512 * 1024)  # 512 KiB
    expected_hash = _sha256(payload)
    srv, url = _start_server(payload, mode="drop_once")
    try:
        dest = tmp_path / "movie.mp4"
        part = Path(f"{dest}.part")
        states: List[Tuple[str, Dict[str, Any]]] = []
        sleeps: List[float] = []

        dl = ResumableDownloader(
            chunk_size=16 * 1024,
            prefer_aria2=False,
            base_backoff=0.01,
            sleep_fn=sleeps.append,
        )
        out = dl.download(
            url,
            dest,
            user_agent="TestAgent/1.0",
            referer="https://example.com/",
            cookie="sid=abc123",
            on_state_change=lambda st, info: states.append((st, info)),
        )

        assert out == dest
        assert dest.exists()
        assert not part.exists()
        assert _sha256(dest.read_bytes()) == expected_hash

        # Verify paused_network occurred with non-zero preserved .part offset
        paused = [info for st, info in states if st == "paused_network"]
        assert len(paused) >= 1
        assert paused[0]["offset"] > 0
        assert len(sleeps) >= 1

        # Verify second request sent Range starting from preserved offset and custom headers
        reqs = srv.RequestHandlerClass.requests_log
        assert len(reqs) >= 2
        assert reqs[1]["range"] == f"bytes={paused[0]['offset']}-"
        assert reqs[0]["user_agent"] == "TestAgent/1.0"
        assert reqs[0]["referer"] == "https://example.com/"
        assert reqs[0]["cookie"] == "sid=abc123"
    finally:
        srv.shutdown()
        srv.server_close()


def test_503_then_206_retries_and_succeeds(tmp_path: Path) -> None:
    payload = os.urandom(128 * 1024)
    expected_hash = _sha256(payload)
    srv, url = _start_server(payload, mode="503_then_ok")
    try:
        dest = tmp_path / "retry.mp4"
        states: List[str] = []
        dl = ResumableDownloader(
            prefer_aria2=False,
            base_backoff=0.01,
            sleep_fn=lambda _: None,
        )
        out = dl.download(
            url,
            dest,
            on_state_change=lambda st, _: states.append(st),
        )
        assert out == dest
        assert _sha256(dest.read_bytes()) == expected_hash
        assert "paused_network" in states
        assert states[-1] == "completed"
    finally:
        srv.shutdown()
        srv.server_close()


def test_server_ignoring_range_rewrites_cleanly_without_corruption(tmp_path: Path) -> None:
    payload = os.urandom(100 * 1024)
    expected_hash = _sha256(payload)
    srv, url = _start_server(payload, mode="ignore_range")
    try:
        dest = tmp_path / "full_rewrite.mp4"
        part = Path(f"{dest}.part")
        # Pre-seed .part with partial bytes so downloader sends Range header
        part.write_bytes(payload[:2048])

        dl = ResumableDownloader(prefer_aria2=False, sleep_fn=lambda _: None)
        out = dl.download(url, dest)

        assert out == dest
        assert not part.exists()
        assert dest.stat().st_size == len(payload)
        assert _sha256(dest.read_bytes()) == expected_hash
    finally:
        srv.shutdown()
        srv.server_close()


def test_416_when_part_already_complete_promotes_atomically(tmp_path: Path) -> None:
    payload = os.urandom(64 * 1024)
    expected_hash = _sha256(payload)
    srv, url = _start_server(payload, mode="416_exact")
    try:
        dest = tmp_path / "already_done.mp4"
        part = Path(f"{dest}.part")
        part.write_bytes(payload)

        dl = ResumableDownloader(prefer_aria2=False, sleep_fn=lambda _: None)
        out = dl.download(url, dest)

        assert out == dest
        assert not part.exists()
        assert _sha256(dest.read_bytes()) == expected_hash
    finally:
        srv.shutdown()
        srv.server_close()


def test_ffmpeg_stream_download_uses_part_and_reports_progress(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    dest = tmp_path / "hls_video.mp4"
    part = Path(f"{dest}.part")
    progress_events: List[Tuple[int, Optional[int]]] = []

    class FakePopen:
        def __init__(self, cmd, stdout=None, stderr=None, text=None):
            self.cmd = cmd
            # Write simulated output to the .part path passed as last arg
            Path(cmd[-1]).write_bytes(b"mp4-stream-bytes")
            self.stdout = io.StringIO("out_time_us=1000\ntotal_size=16\nprogress=end\n")
            self.stderr = io.StringIO("")
            self.returncode = 0

        def wait(self):
            return 0

    monkeypatch.setattr(shutil, "which", lambda name: "/usr/bin/ffmpeg" if name == "ffmpeg" else None)
    monkeypatch.setattr("downloader.subprocess.Popen", FakePopen)

    dl = ResumableDownloader(prefer_aria2=False)
    out = dl.download(
        "https://cdn.example.com/master.m3u8",
        dest,
        kind="hls",
        on_progress=lambda d, t: progress_events.append((d, t)),
    )

    assert out == dest
    assert dest.read_bytes() == b"mp4-stream-bytes"
    assert not part.exists()
    assert (16, None) in progress_events


def test_max_retries_exceeded_preserves_part_and_raises(tmp_path: Path) -> None:
    payload = os.urandom(32 * 1024)
    srv, url = _start_server(payload, mode="503_then_ok")
    try:
        dest = tmp_path / "fail.mp4"
        part = Path(f"{dest}.part")
        part.write_bytes(b"keep-me")

        # Force 503 on every request by overriding call_count check via mode
        srv.RequestHandlerClass.mode = "503_always"

        def always_503(self):
            self.send_response(503)
            self.send_header("Content-Length", "0")
            self.end_headers()

        srv.RequestHandlerClass.do_GET = always_503  # type: ignore[method-assign]

        dl = ResumableDownloader(
            prefer_aria2=False,
            max_retries=2,
            base_backoff=0.01,
            sleep_fn=lambda _: None,
        )
        with pytest.raises(DownloadError, match="preserved .part"):
            dl.download(url, dest)

        assert part.exists()
        assert part.read_bytes() == b"keep-me"
        assert not dest.exists()
    finally:
        srv.shutdown()
        srv.server_close()
