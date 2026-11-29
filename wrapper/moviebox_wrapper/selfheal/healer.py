"""The healer: watch-folder scan -> extract -> diff -> verify -> commit.

Flow (POST /heal or auto-scan on startup):
 1. find newest *.apk in watch/
 2. extract secrets/app facts from its manifest
 3. diff against live protocol.yaml
    - no changes            -> report "already current"
    - value-only drift      -> build candidate protocol
    - missing required keys -> structural change, needs manual RE (report)
 4. live-verify the candidate with a signed probe request (config-gated)
 5. on success: backup + write protocol.yaml, hot-reload store, reset detector
"""
from __future__ import annotations

import logging
import time
import traceback
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Optional

from ..config import settings
from ..protocol_store import ProtocolStore, apply_diff, diff_extracted
from ..upstream.identity import DeviceIdentity
from ..upstream.signers import derive_secret_bytes
from . import extractor as ext

logger = logging.getLogger(__name__)


@dataclass
class HealReport:
    status: str                     # healed | current | structural_change | failed | no_apk | probe_failed | probe_error
    source_apk: Optional[str] = None
    message: str = ""
    diff: Dict[str, Any] = field(default_factory=dict)
    new_version: Optional[int] = None

    def to_dict(self) -> Dict[str, Any]:
        return {
            "status": self.status,
            "source_apk": self.source_apk,
            "message": self.message,
            "new_protocol_version": self.new_version,
            "diff": self.diff,
        }


def _determine_apk_filename(pkg_url: str, data: dict) -> str:
    filename = pkg_url.split("/")[-1]
    if filename.endswith(".apk"):
        return filename
    notice = data.get("noticeConfig", {})
    version_name = notice.get("updateVersionName", "latest")
    return f"moviebox-v-{version_name}.apk"


def _write_stream_chunks(resp, tmp_path: Path) -> None:
    with open(tmp_path, "wb") as f:
        for chunk in resp.iter_bytes(1024 * 1024):
            f.write(chunk)


def _download_file(url: str, dest: Path) -> None:
    import httpx
    with httpx.stream("GET", url, follow_redirects=True, timeout=60.0) as r:
        r.raise_for_status()
        tmp = dest.with_suffix(".apk.tmp")
        _write_stream_chunks(r, tmp)
        tmp.replace(dest)


class Healer:
    def __init__(self, store: ProtocolStore, identity: DeviceIdentity):
        self.store = store
        self.identity = identity

    def fetch_upstream_apk(self, client=None) -> tuple[bool, str, Optional[Path]]:
        """Query upstream /app/check-update and download any new APK into watch_dir."""
        cfg = settings()
        watch = Path(cfg.watch_dir)
        watch.mkdir(parents=True, exist_ok=True)
        try:
            active_client = client or self._build_default_client()
            pkg_url, data = self._query_update_package(active_client)
            if not pkg_url:
                return False, "no installPkgUrl in check-update response", None
            dest = watch / _determine_apk_filename(pkg_url, data)
            if dest.exists() and dest.stat().st_size > 1000000:
                return True, f"APK already exists: {dest.name}", dest
            _download_file(pkg_url, dest)
            return True, f"Downloaded {dest.name} ({dest.stat().st_size} bytes)", dest
        except Exception as exc:
            logger.debug("Failed to fetch upstream APK: %s", exc)
            return False, f"Failed to fetch upstream APK: {exc}", None

    def _build_default_client(self):
        _ = self.store
        from ..upstream.client import UpstreamClient
        return UpstreamClient(self.store, self.identity)

    def _query_update_package(self, client) -> tuple[Optional[str], dict]:
        _ = self.store
        from ..upstream.endpoints import Endpoint
        ep = Endpoint(
            name="check_update", method="GET",
            path="/wefeed-mobile-bff/app/check-update", needs_host_param=True
        )
        res = client.request(ep)
        data = res.get("data") or {}
        return data.get("installPkgUrl"), data

    def scan_and_heal(self, detector=None, client_factory=None,
                      probe_endpoint_name: str = "search_suggest") -> HealReport:
        apk, no_apk_rep = self._find_or_fetch_apk(client_factory)
        if no_apk_rep is not None:
            return no_apk_rep
        assert apk is not None

        try:
            extracted = ext.extract(apk)
        except Exception as exc:
            logger.debug("Extraction failed for %s: %s", apk.name, exc)
            return HealReport(status="failed", source_apk=apk.name,
                              message=f"extraction failed: {exc}",
                              diff={"traceback": traceback.format_exc(limit=3)})

        required = self.store.required_keys()
        diff = diff_extracted(self.store.data, extracted.to_protocol_facts(), required)

        if not diff.has_changes:
            return self._handle_no_changes(extracted, diff, apk.name, detector)

        if not diff.healable:
            return HealReport(
                status="structural_change", source_apk=apk.name,
                message="Structural manifest drift detected (required signing keys "
                        "missing/renamed in the new APK). Automatic healing is not safe "
                        "here; manual RE required. See diff for exactly what moved.",
                diff=diff.summary())

        candidate = apply_diff(self.store.data, diff, apk.name)
        probe_err = self._verify_candidate(candidate, probe_endpoint_name, client_factory)
        if probe_err:
            return HealReport(
                status="probe_failed", source_apk=apk.name,
                message=f"Candidate secrets still rejected upstream; keeping old "
                        f"protocol. Probe detail: {probe_err}",
                diff=diff.summary())

        msg = (f"Auto-healed from {apk.name}: "
               f"{len(diff.changed_secrets)} secret(s) rotated"
               + (f", app fields updated: {sorted(diff.changed_app)}" if diff.changed_app else ""))
        return self._commit(candidate, diff, apk.name, detector, msg)

    def _find_or_fetch_apk(self, client_factory) -> tuple[Optional[Path], Optional[HealReport]]:
        cfg = settings()
        watch = Path(cfg.watch_dir)
        apk = ext.newest_apk_in(watch)
        if apk is not None:
            return apk, None
        cli = client_factory(self.store, self.identity) if client_factory else None
        fetched, fetch_msg, new_apk = self.fetch_upstream_apk(cli)
        if fetched and new_apk is not None:
            return new_apk, None
        rep = HealReport(
            status="no_apk",
            message=f"No APK found in {watch} ({fetch_msg}). Download the latest MovieBox APK "
                    f"and place it there, then retry."
        )
        return None, rep

    def _handle_no_changes(self, extracted, diff, apk_name: str, detector) -> HealReport:
        bump = ext.looks_like_version_bump(extracted, self.store.data["app"])
        msg = ("APK protocol facts identical to current protocol.yaml"
               + (" (version code matches too)" if not bump else
                  f"; version_code differs ({extracted.version_code}) but no secret drift"))
        if bump:
            candidate = dict(self.store.data)
            candidate.setdefault("app", {})
            candidate["app"]["version_code"] = extracted.version_code
            candidate["app"]["version_name"] = extracted.version_name
            return self._commit(candidate, diff, apk_name, detector, msg)
        return HealReport(status="current", source_apk=apk_name, message=msg,
                          diff=diff.summary())

    def _verify_candidate(self, candidate: dict, probe_endpoint_name: str, client_factory) -> Optional[str]:
        cfg = settings()
        if not (cfg.get("selfheal.verify_probe_on_heal") and not cfg.get("selfheal.offline")):
            return None
        ok, detail = self._probe(candidate, probe_endpoint_name, client_factory)
        return None if ok else detail

    def _build_probe_client(self, tmp_store, tmp_identity):
        _ = self.store
        from ..upstream.client import UpstreamClient
        return UpstreamClient(tmp_store, tmp_identity)

    def _probe(self, candidate: dict, ep_name: str, client_factory) -> tuple[bool, str]:
        """Sign a cheap request with the candidate protocol and see if upstream accepts."""
        try:
            tmp_store = _ShadowStore(candidate)
            tmp_identity = _ShadowIdentity(self.identity, candidate)
            client = client_factory(tmp_store, tmp_identity) if client_factory else self._build_probe_client(tmp_store, tmp_identity)
            ep = client.store_ep(ep_name) if hasattr(client, "store_ep") else None
            if ep is None:
                from ..upstream.endpoints import Endpoints
                ep = Endpoints(candidate["endpoints"]).get(ep_name)
            client.request(ep, params={"q": "a", "page": 1, "perPage": 1})
            return True, ""
        except Exception as exc:
            logger.debug("Probe request failed: %s", exc)
            return False, f"{type(exc).__name__}: {exc}"

    def _commit(self, candidate, diff, apk_name, detector, message) -> HealReport:
        self.store.save(candidate, backup_dir=settings().backups_dir)
        if detector is not None:
            detector.reset()
        return HealReport(status="healed" if diff.changed_secrets else "current",
                          source_apk=apk_name, message=message,
                          diff=diff.summary(),
                          new_version=candidate.get("version"))


class _ShadowStore:
    """ProtocolStore duck-type over a candidate dict (no disk IO)."""
    def __init__(self, data: dict):
        self._data = data

    @property
    def data(self) -> dict:
        return self._data


class _ShadowIdentity(DeviceIdentity):
    def __init__(self, real: DeviceIdentity, proto: dict):
        self.path = real.path
        self.protocol = proto
        self.region = real.region
        self._lock = real._lock
        self._data = real._data
