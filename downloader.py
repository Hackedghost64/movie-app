"""Resumable media downloader and path formatter for MovieBox CLI."""
from __future__ import annotations

import http.client
import logging
import os
import re
import shutil
import ssl
import subprocess
import time
from pathlib import Path
from typing import Any, Callable, Dict, Optional

import requests

logger = logging.getLogger(__name__)

ILLEGAL_FILENAME_CHARS_RE = re.compile(r'[/:*?"<>|\x00-\x1f]')
DEFAULT_USER_AGENT = "MovieBox/4.0.03.0922.03 (Android 14; Pixel 8 Pro)"
TRANSIENT_HTTP_STATUSES = {429, 500, 502, 503, 504}

ProgressCallback = Callable[[int, Optional[int]], None]
StateCallback = Callable[[str, Dict[str, Any]], None]


def sanitize_filename(name: str, fallback: str = "Untitled") -> str:
    """Strip illegal filesystem characters and collapse whitespace."""
    cleaned = ILLEGAL_FILENAME_CHARS_RE.sub(" ", str(name or ""))
    cleaned = re.sub(r"\s+", " ", cleaned).strip(" .")
    return cleaned or fallback


def _normalize_resolution(resolution: Optional[str]) -> Optional[str]:
    if not resolution:
        return None
    res = str(resolution).strip()
    if not res:
        return None
    if res.isdigit():
        return f"{res}p"
    return res


def format_download_path(
    base_dir: str | Path,
    title: str,
    year: Optional[str | int] = None,
    season: int = 0,
    episode: int = 0,
    resolution: Optional[str] = None,
) -> Path:
    """Build sanitized movie or series output path.

    Movies (season == 0 and episode == 0):
        <base_dir>/Title (Year) [1080p].mp4
    Series (season > 0 or episode > 0):
        <base_dir>/Title/S01/Title.S01E01.1080p.mp4
    """
    base = Path(base_dir)
    safe_title = sanitize_filename(title)
    res_tag = _normalize_resolution(resolution)

    if int(season) == 0 and int(episode) == 0:
        parts = [safe_title]
        year_str = str(year).strip() if year not in (None, "") else ""
        if year_str:
            parts.append(f"({sanitize_filename(year_str, fallback='')})".replace("()", "").strip())
        if res_tag:
            parts.append(f"[{sanitize_filename(res_tag)}]")
        filename = " ".join(p for p in parts if p) + ".mp4"
        return base / filename

    s_num = max(0, int(season))
    e_num = max(0, int(episode))
    season_dir = f"S{s_num:02d}"
    ep_code = f"S{s_num:02d}E{e_num:02d}"
    name_parts = [safe_title, ep_code]
    if res_tag:
        name_parts.append(sanitize_filename(res_tag))
    filename = ".".join(name_parts) + ".mp4"
    return base / safe_title / season_dir / filename


class DownloadError(RuntimeError):
    """Raised when a download fails permanently after exhausting retries."""


class _TruncatedTransferError(IOError):
    """Internal signal that a response stream ended before Content-Length."""


def _parse_content_range_total(header_val: Optional[str]) -> Optional[int]:
    if not header_val:
        return None
    m = re.search(r"/(\d+)$", header_val.strip())
    return int(m.group(1)) if m else None


def _is_stream_manifest(url: str, kind: Optional[str] = None) -> bool:
    if kind and kind.lower() in ("hls", "dash"):
        return True
    low = url.lower().split("?", 1)[0]
    return low.endswith((".m3u8", ".mpd"))


class ResumableDownloader:
    """Resilient downloader with .part staging, Range resume, aria2c, and ffmpeg support."""

    def __init__(
        self,
        chunk_size: int = 256 * 1024,
        timeout: float = 20.0,
        max_retries: int = 8,
        base_backoff: float = 1.0,
        max_backoff: float = 30.0,
        prefer_aria2: bool = True,
        sleep_fn: Callable[[float], None] = time.sleep,
        session: Optional[requests.Session] = None,
    ) -> None:
        self.chunk_size = chunk_size
        self.timeout = timeout
        self.max_retries = max_retries
        self.base_backoff = base_backoff
        self.max_backoff = max_backoff
        self.prefer_aria2 = prefer_aria2
        self.sleep_fn = sleep_fn
        self.session = session or requests.Session()

    def _emit_state(
        self,
        on_state_change: Optional[StateCallback],
        state: str,
        **info: Any,
    ) -> None:
        if on_state_change is not None:
            on_state_change(state, info)

    def _build_headers(
        self,
        user_agent: Optional[str] = None,
        referer: Optional[str] = None,
        cookie: Optional[str] = None,
        extra_headers: Optional[Dict[str, str]] = None,
    ) -> Dict[str, str]:
        headers: Dict[str, str] = {
            "User-Agent": user_agent or DEFAULT_USER_AGENT,
        }
        if referer:
            headers["Referer"] = referer
        if cookie:
            headers["Cookie"] = cookie
        if extra_headers:
            headers.update(extra_headers)
        return headers

    def download(
        self,
        url: str,
        dest: str | Path,
        *,
        kind: Optional[str] = None,
        user_agent: Optional[str] = None,
        referer: Optional[str] = None,
        cookie: Optional[str] = None,
        headers: Optional[Dict[str, str]] = None,
        overwrite: bool = False,
        on_progress: Optional[ProgressCallback] = None,
        on_state_change: Optional[StateCallback] = None,
    ) -> Path:
        """Download `url` to `<dest>.part` and atomically rename to `<dest>`."""
        dest_path = Path(dest)
        part_path = Path(f"{dest_path}.part")
        dest_path.parent.mkdir(parents=True, exist_ok=True)

        if dest_path.exists() and dest_path.stat().st_size > 0 and not overwrite:
            size = dest_path.stat().st_size
            if on_progress:
                on_progress(size, size)
            self._emit_state(on_state_change, "completed", dest=str(dest_path), skipped=True)
            return dest_path

        req_headers = self._build_headers(
            user_agent=user_agent,
            referer=referer,
            cookie=cookie,
            extra_headers=headers,
        )

        self._emit_state(on_state_change, "starting", url=url, dest=str(dest_path))

        if _is_stream_manifest(url, kind):
            return self._download_ffmpeg(
                url, dest_path, part_path, req_headers,
                on_progress=on_progress, on_state_change=on_state_change,
            )

        if self.prefer_aria2 and shutil.which("aria2c"):
            try:
                return self._download_aria2c(
                    url, dest_path, part_path, req_headers,
                    on_state_change=on_state_change,
                )
            except DownloadError as exc:
                logger.warning("aria2c failed (%s); falling back to Python Range downloader", exc)

        return self._download_http_range(
            url, dest_path, part_path, req_headers,
            on_progress=on_progress, on_state_change=on_state_change,
        )

    def _download_aria2c(
        self,
        url: str,
        dest_path: Path,
        part_path: Path,
        headers: Dict[str, str],
        *,
        on_state_change: Optional[StateCallback] = None,
    ) -> Path:
        cmd = [
            "aria2c",
            "-c",
            "-x", "8",
            "-s", "8",
            "-k", "1M",
            "--file-allocation=none",
            "--allow-overwrite=true",
            "--auto-file-renaming=false",
            "--summary-interval=5",
            "-d", str(part_path.parent),
            "-o", part_path.name,
        ]
        for k, v in headers.items():
            cmd.extend(["--header", f"{k}: {v}"])
        cmd.append(url)

        self._emit_state(on_state_change, "downloading", backend="aria2c", part=str(part_path))
        proc = subprocess.run(cmd)
        if proc.returncode == 0 and part_path.exists():
            os.replace(part_path, dest_path)
            self._emit_state(on_state_change, "completed", backend="aria2c", dest=str(dest_path))
            return dest_path

        raise DownloadError(f"aria2c exited with code {proc.returncode}")

    def _probe_total_size(self, url: str, headers: Dict[str, str]) -> Optional[int]:
        try:
            resp = self.session.head(url, headers=headers, timeout=self.timeout, allow_redirects=True)
            cl = resp.headers.get("Content-Length")
            if cl and cl.isdigit():
                return int(cl)
        except requests.RequestException:
            pass
        return None

    def _handle_416(
        self,
        resp: requests.Response,
        url: str,
        headers: Dict[str, str],
        part_path: Path,
        offset: int,
        on_progress: Optional[ProgressCallback],
    ) -> Optional[bool]:
        """Handle 416 Range Not Satisfiable.

        Returns True if file is already complete, False if .part should be reset and retried,
        or None if inconclusive.
        """
        total = _parse_content_range_total(resp.headers.get("Content-Range"))
        if total is None:
            total = self._probe_total_size(url, headers)

        if total is not None and total > 0:
            if offset == total:
                if on_progress:
                    on_progress(offset, total)
                return True
            if offset > total:
                logger.warning("Local .part (%d) exceeds remote size (%d); restarting", offset, total)
                part_path.write_bytes(b"")
                return False
        return None

    def _stream_to_part(
        self,
        resp: requests.Response,
        part_path: Path,
        offset: int,
        on_progress: Optional[ProgressCallback],
    ) -> int:
        status = resp.status_code
        if status == 206:
            mode = "ab"
            written = offset
            cl_raw = resp.headers.get("Content-Length")
            expected_chunk = int(cl_raw) if (cl_raw and cl_raw.isdigit()) else None
            total = _parse_content_range_total(resp.headers.get("Content-Range"))
            if total is None and expected_chunk is not None:
                total = offset + expected_chunk
        elif status == 200:
            mode = "wb"
            written = 0
            cl_raw = resp.headers.get("Content-Length")
            expected_chunk = int(cl_raw) if (cl_raw and cl_raw.isdigit()) else None
            total = expected_chunk
        else:
            raise DownloadError(f"Unexpected HTTP status {status}")

        bytes_this_response = 0
        with open(part_path, mode) as fh:
            for chunk in resp.iter_content(chunk_size=self.chunk_size):
                if not chunk:
                    continue
                fh.write(chunk)
                fh.flush()
                written += len(chunk)
                bytes_this_response += len(chunk)
                if on_progress:
                    on_progress(written, total)

        if expected_chunk is not None and bytes_this_response < expected_chunk:
            raise _TruncatedTransferError(
                f"Stream ended early: got {bytes_this_response} of {expected_chunk} bytes"
            )
        if total is not None and written < total:
            raise _TruncatedTransferError(
                f"File incomplete: got {written} of {total} bytes"
            )
        return written

    def _download_http_range(
        self,
        url: str,
        dest_path: Path,
        part_path: Path,
        headers: Dict[str, str],
        *,
        on_progress: Optional[ProgressCallback] = None,
        on_state_change: Optional[StateCallback] = None,
    ) -> Path:
        attempt = 0
        while True:
            offset = part_path.stat().st_size if part_path.exists() else 0
            req_headers = dict(headers)
            if offset > 0:
                req_headers["Range"] = f"bytes={offset}-"

            try:
                self._emit_state(
                    on_state_change,
                    "downloading",
                    backend="http_range",
                    offset=offset,
                    attempt=attempt,
                )
                with self.session.get(
                    url,
                    headers=req_headers,
                    stream=True,
                    timeout=self.timeout,
                    allow_redirects=True,
                ) as resp:
                    if resp.status_code == 416:
                        verdict = self._handle_416(resp, url, headers, part_path, offset, on_progress)
                        if verdict is True:
                            os.replace(part_path, dest_path)
                            self._emit_state(on_state_change, "completed", dest=str(dest_path))
                            return dest_path
                        if verdict is False:
                            attempt += 1
                            if attempt > self.max_retries:
                                break
                            continue
                        raise DownloadError("416 Range Not Satisfiable")

                    if resp.status_code in TRANSIENT_HTTP_STATUSES:
                        raise requests.HTTPError(
                            f"Transient HTTP {resp.status_code}",
                            response=resp,
                        )

                    if resp.status_code >= 400:
                        raise DownloadError(f"HTTP {resp.status_code} for {url}")

                    self._stream_to_part(resp, part_path, offset, on_progress)
                    os.replace(part_path, dest_path)
                    self._emit_state(on_state_change, "completed", dest=str(dest_path))
                    return dest_path

            except (
                requests.exceptions.ConnectionError,
                requests.exceptions.Timeout,
                requests.exceptions.ChunkedEncodingError,
                requests.exceptions.HTTPError,
                http.client.IncompleteRead,
                _TruncatedTransferError,
                ConnectionError,
                TimeoutError,
                BrokenPipeError,
                ssl.SSLError,
                OSError,
            ) as exc:
                attempt += 1
                current_offset = part_path.stat().st_size if part_path.exists() else 0
                if attempt > self.max_retries:
                    self._emit_state(
                        on_state_change,
                        "failed",
                        error=str(exc),
                        offset=current_offset,
                    )
                    raise DownloadError(
                        f"Download failed after {self.max_retries} retries "
                        f"(preserved .part at {current_offset} bytes): {exc}"
                    ) from exc

                delay = min(self.max_backoff, self.base_backoff * (2 ** (attempt - 1)))
                self._emit_state(
                    on_state_change,
                    "paused_network",
                    attempt=attempt,
                    delay=delay,
                    offset=current_offset,
                    error=str(exc),
                )
                logger.warning(
                    "Network issue (%s). Preserving .part (%d bytes), retrying in %.1fs (%d/%d)...",
                    exc, current_offset, delay, attempt, self.max_retries,
                )
                self.sleep_fn(delay)

        self._emit_state(on_state_change, "failed", error="Max retries exceeded")
        raise DownloadError(f"Download failed after {self.max_retries} retries")

    def _download_ffmpeg(
        self,
        url: str,
        dest_path: Path,
        part_path: Path,
        headers: Dict[str, str],
        *,
        on_progress: Optional[ProgressCallback] = None,
        on_state_change: Optional[StateCallback] = None,
    ) -> Path:
        ffmpeg_bin = shutil.which("ffmpeg")
        if not ffmpeg_bin:
            raise DownloadError("ffmpeg is required for HLS/DASH stream downloads")

        header_lines = "".join(f"{k}: {v}\r\n" for k, v in headers.items())
        cmd = [
            ffmpeg_bin,
            "-y",
            "-nostats",
            "-progress", "pipe:1",
        ]
        if header_lines:
            cmd.extend(["-headers", header_lines])
        cmd.extend([
            "-i", url,
            "-c", "copy",
            "-bsf:a", "aac_adtstoasc",
            "-f", "mp4",
            str(part_path),
        ])

        attempt = 0
        while True:
            self._emit_state(on_state_change, "downloading", backend="ffmpeg", attempt=attempt)
            try:
                proc = subprocess.Popen(
                    cmd,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                )
                if proc.stdout:
                    for line in proc.stdout:
                        line = line.strip()
                        if line.startswith("total_size=") and on_progress:
                            val = line.split("=", 1)[1]
                            if val.isdigit():
                                on_progress(int(val), None)
                proc.wait()
                if proc.returncode == 0 and part_path.exists() and part_path.stat().st_size > 0:
                    os.replace(part_path, dest_path)
                    self._emit_state(on_state_change, "completed", backend="ffmpeg", dest=str(dest_path))
                    return dest_path
                stderr_msg = proc.stderr.read() if proc.stderr else ""
                raise OSError(f"ffmpeg exited with code {proc.returncode}: {stderr_msg[-200:]}")
            except OSError as exc:
                attempt += 1
                if attempt > self.max_retries:
                    self._emit_state(on_state_change, "failed", backend="ffmpeg", error=str(exc))
                    raise DownloadError(f"ffmpeg download failed after {self.max_retries} retries: {exc}") from exc
                delay = min(self.max_backoff, self.base_backoff * (2 ** (attempt - 1)))
                self._emit_state(
                    on_state_change,
                    "paused_network",
                    backend="ffmpeg",
                    attempt=attempt,
                    delay=delay,
                    error=str(exc),
                )
                self.sleep_fn(delay)
