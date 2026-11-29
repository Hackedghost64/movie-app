"""Layered diagnostics: pinpoints WHICH layer broke after an app update.

Layers: protocol file -> identity -> DNS -> TCP/TLS -> signature accepted
        -> endpoint categories. Run via `python -m moviebox_wrapper doctor`
or GET /doctor?live=1.
"""
from __future__ import annotations

import logging
import socket
import ssl
import time
from dataclasses import dataclass, field
from typing import Any, Callable, List, Optional

from ..config import settings
from ..protocol_store import ProtocolStore

logger = logging.getLogger(__name__)


@dataclass
class Check:
    name: str
    ok: bool
    detail: str = ""
    layer: str = "general"


@dataclass
class DoctorReport:
    checks: List[Check] = field(default_factory=list)
    state: dict = field(default_factory=dict)

    @property
    def healthy(self) -> bool:
        return all(c.ok for c in self.checks if c.layer != "info")

    def to_dict(self) -> dict:
        return {
            "healthy": self.healthy,
            "state": self.state,
            "checks": [
                {"layer": c.layer, "check": c.name,
                 "ok": c.ok, "detail": c.detail}
                for c in self.checks
            ],
        }


def _check_protocol_structure(store: ProtocolStore) -> tuple[Optional[dict], Check]:
    try:
        proto = store.data
        missing = [k for k in ("app", "secrets", "hosts", "signature", "endpoints") if k not in proto]
        secrets = proto.get("secrets", {})
        ok = not missing and bool(secrets.get("gateway_secret_online"))
        detail = (
            f"v{proto.get('version')} from {proto.get('source_apk')}"
            if ok else f"missing sections/keys: {missing}"
        )
        return proto, Check("protocol.yaml structure", ok, detail, layer="config")
    except Exception as exc:
        logger.debug("Protocol structure check failed: %s", exc)
        return None, Check("protocol.yaml structure", False, str(exc), layer="config")


def _check_signing_profile(proto: dict) -> Check:
    try:
        from ..upstream.signers import build_profile, derive_secret_bytes
        sig = proto.get("signature", {})
        build_profile(sig)
        derive_secret_bytes(sig, proto.get("secrets", {}))
        return Check(
            "signing profile + secret decode", True,
            f"profile={sig.get('profile')}", layer="config"
        )
    except Exception as exc:
        logger.debug("Signing profile check failed: %s", exc)
        return Check("signing profile + secret decode", False, str(exc), layer="config")


def _check_device_identity(cfg: Any, proto: dict) -> Check:
    try:
        from ..upstream.identity import DeviceIdentity
        ident = DeviceIdentity(cfg.device_file, proto)
        tok = ident.client_token()
        return Check(
            "device identity", bool(tok),
            f"device_id={ident.device_id[:8]}…", layer="identity"
        )
    except Exception as exc:
        logger.debug("Device identity check failed: %s", exc)
        return Check("device identity", False, str(exc), layer="identity")


def _probe_socket_tls(host: str) -> None:
    ctx = ssl.create_default_context()
    with socket.create_connection((host, 443), timeout=6) as sock:
        with ctx.wrap_socket(sock, server_hostname=host):
            pass


def _check_host_dns_tls(host: str) -> Check:
    try:
        ip = socket.gethostbyname(host)
        _probe_socket_tls(host)
        return Check(f"DNS+TLS {host}", True, f"-> {ip}", layer="network")
    except Exception as exc:
        logger.debug("Host %s DNS/TLS check failed: %s", host, exc)
        return Check(f"DNS+TLS {host}", False, f"{type(exc).__name__}: {exc}", layer="network")


def _build_probe_client(store: ProtocolStore, proto: dict, cfg: Any, client_factory: Any):
    from ..upstream.identity import DeviceIdentity as DI
    ident = DI(cfg.device_file, proto)
    if client_factory is not None:
        return client_factory(store, ident)
    from ..upstream.client import UpstreamClient
    return UpstreamClient(store, ident)


def _probe_live_signature(client: Any, proto: dict) -> tuple[Check, bool]:
    from ..upstream.endpoints import Endpoints
    from ..upstream.client import UpstreamAuthError
    try:
        ep = Endpoints(proto["endpoints"]).get("search_suggest")
        t0 = time.time()
        result = client.request(ep, params={"q": "a"})
        took = int((time.time() - t0) * 1000)
        ok = bool(result.get("ok")) or "upstream_code" in result
        detail = (f"{took}ms upstream_code={result.get('upstream_code')!r}"
                  f" msg={result.get('upstream_message')!r}")
        if not ok:
            detail += " — envelope shape may have changed; check response.ok_codes"
        return Check("signature accepted (live probe)", ok, detail, layer="signature"), ok
    except UpstreamAuthError as exc:
        logger.debug("Probe auth rejection: %s", exc)
        hint = ("endpoint demands a session token; capture one from your "
                "logged-in device and POST /session/token"
                if "441" in str(exc) or "miss token" in str(exc).lower() else
                "secrets likely rotated; drop new APK into watch/ then POST /heal")
        chk = Check(
            "signature accepted (live probe)", False,
            f"{type(exc).__name__}: {exc}  ← {hint}", layer="signature"
        )
        return chk, False


def _check_subject_session_auth(client: Any, proto: dict) -> Check:
    from ..upstream.endpoints import Endpoints
    from ..upstream.client import UpstreamAuthError
    try:
        sep = Endpoints(proto["endpoints"]).get("subject_get")
        res = client.request(sep, params={"subjectId": "5904172458474619680"})
        code = str(res.get("upstream_code", ""))
        if code == "441" or res.get("upstream_message") == "miss token":
            return Check(
                "subject-api session auth", False,
                "441 miss token → capture a session token from your "
                "logged-in device and POST /session/token {\"token\": …}",
                layer="info"
            )
        return Check("subject-api session auth", True, f"accepted (code={code!r})", layer="info")
    except UpstreamAuthError as exc:
        logger.debug("Subject session auth failed with auth error: %s", exc)
        return Check(
            "subject-api session auth", False,
            f"{exc} → capture a session token from your logged-in device and POST /session/token",
            layer="info"
        )
    except Exception as exc:
        logger.debug("Subject session auth failed: %s", exc)
        return Check(
            "subject-api session auth", False,
            f"{type(exc).__name__}: {exc}", layer="info"
        )


def _check_upstream_update(client: Any, proto: dict, detector: Any) -> Check:
    from ..upstream.endpoints import Endpoint
    try:
        uep = Endpoint(
            name="check_update", method="GET",
            path="/wefeed-mobile-bff/app/check-update", needs_host_param=True
        )
        ures = client.request(uep)
        udata = ures.get("data") or {}
        has_update = udata.get("hasUpdate", False)
        force_update = udata.get("forceUpdate", False)
        if detector and hasattr(detector, "on_upstream_update_notice"):
            detector.on_upstream_update_notice(udata)
        if not has_update:
            app_cfg = proto.get("app", {})
            vcode = app_cfg.get("version_code")
            return Check(
                "upstream app update status", True,
                f"app version recognized as current by backend (code={vcode})",
                layer="upstream"
            )
        ncfg = udata.get("noticeConfig") or {}
        vname = ncfg.get("updateVersionName", "newer")
        vcode = ncfg.get("updateVersionCode", "?")
        return Check(
            "upstream app update status", not force_update,
            f"newer version available: v{vname} (code={vcode}, forceUpdate={force_update})",
            layer="upstream"
        )
    except Exception as exc:
        logger.debug("Upstream app update check failed: %s", exc)
        return Check("upstream app update status", False, f"{type(exc).__name__}: {exc}", layer="upstream")


def _evaluate_stream_checks(pstreams: list, detector: Any) -> Check:
    from ..translate import is_decoy_url
    if not pstreams:
        return Check(
            "stream resolution & decoy bypass", False,
            "no streams parsed from live play_info payload", layer="media"
        )
    if any(is_decoy_url(s.get("url")) for s in pstreams):
        return Check(
            "stream resolution & decoy bypass", False,
            "stream still points to update announcement video!", layer="media"
        )
    first = pstreams[0]
    kind_res = f"{first['kind'].upper()} ({first['max_resolution']})"
    if any(s.get("bypassed_decoy") for s in pstreams):
        if detector and hasattr(detector, "on_decoy_bypassed"):
            detector.on_decoy_bypassed()
        msg = f"decoy update video intercepted and bypassed -> {len(pstreams)} stream(s) recovered: {kind_res}"
        return Check("stream resolution & decoy bypass", True, msg, layer="media")
    msg = f"{len(pstreams)} stream(s) verified: {kind_res}"
    return Check("stream resolution & decoy bypass", True, msg, layer="media")


def _check_media_streams(client: Any, proto: dict, detector: Any) -> Check:
    from ..upstream.endpoints import Endpoints
    from ..translate import normalize_streams
    try:
        pep = Endpoints(proto["endpoints"]).get("play_info")
        pres = client.request(pep, params={"subjectId": "7845473610491125400", "se": 1, "ep": 1})
        pstreams = normalize_streams(pres.get("data"))
        return _evaluate_stream_checks(pstreams, detector)
    except Exception as exc:
        logger.debug("Media streams check failed: %s", exc)
        return Check("stream resolution & decoy bypass", False, f"{type(exc).__name__}: {exc}", layer="media")


def _collect_hosts(proto: dict) -> List[str]:
    hosts_cfg = proto.get("hosts", {})
    primary = hosts_cfg.get("primary")
    fallbacks = list(hosts_cfg.get("fallbacks") or [])
    all_hosts = [primary] + fallbacks
    return [h for h in all_hosts if h]


def _run_live_probes(
    rep: DoctorReport, store: ProtocolStore, proto: dict,
    detector: Any, client_factory: Any
) -> None:
    for host in _collect_hosts(proto):
        rep.checks.append(_check_host_dns_tls(host))

    if not any(c.ok for c in rep.checks if c.layer == "network"):
        return

    cfg = settings()
    client = _build_probe_client(store, proto, cfg, client_factory)
    sig_chk, sig_ok = _probe_live_signature(client, proto)
    rep.checks.append(sig_chk)

    if not sig_ok:
        return

    rep.checks.append(_check_subject_session_auth(client, proto))
    rep.checks.append(_check_upstream_update(client, proto, detector))
    rep.checks.append(_check_media_streams(client, proto, detector))


def run(store: ProtocolStore, detector=None, client_factory=None, live: bool = False) -> DoctorReport:
    rep = DoctorReport()
    cfg = settings()

    proto, proto_chk = _check_protocol_structure(store)
    rep.checks.append(proto_chk)
    if proto is None:
        return rep

    rep.checks.append(_check_signing_profile(proto))
    rep.checks.append(_check_device_identity(cfg, proto))

    if live:
        _run_live_probes(rep, store, proto, detector, client_factory)

    rep.state = detector.status() if detector else {}
    return rep
