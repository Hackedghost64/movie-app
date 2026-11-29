"""Signed upstream HTTP client.

Responsibilities:
- build full app-like header set + x-tr-signature via the active profile
- host failover across protocol hosts.primary/fallbacks
- GW.<skew> clock-drift retry (protocol.signature.time_skew_error_code)
- classify auth rejections and report them to a detector callback
- append raw req/resp evidence to logs/upstream.log for diff-debugging
"""
from __future__ import annotations

import json
import logging
import threading
import time
from typing import Any, Callable, Dict, List, Optional
from urllib.parse import urlencode

import httpx

from ..config import settings
from .endpoints import Endpoint
from .identity import DeviceIdentity
from .signers import SignRequest, build_profile, derive_secret_bytes

logger = logging.getLogger(__name__)


class UpstreamAuthError(RuntimeError):
    def __init__(self, status: int, body_code: str, detail: str = ""):
        super().__init__(f"upstream auth rejection: http={status} code={body_code} {detail}")
        self.status = status
        self.body_code = body_code


class UpstreamNetworkError(RuntimeError):
    pass


def _needs_session(ep: Endpoint, proto: dict) -> bool:
    return ep.name in set(proto.get("session_token_explicit_for_endpoints") or [])


def _hosts(proto: dict) -> List[str]:
    hosts_cfg = proto.get("hosts", {})
    hosts = [hosts_cfg.get("primary")]
    hosts += list(hosts_cfg.get("fallbacks") or [])
    return [h for h in hosts if h]


def _prepare_query_and_body(
    ep: Endpoint, proto: dict, params: Optional[Dict[str, Any]], json_body: Optional[Dict[str, Any]]
) -> tuple[str, Optional[bytes]]:
    req_params = dict(params or {})
    if ep.needs_host_param and not req_params.get("host"):
        hosts_cfg = proto.get("hosts", {})
        req_params["host"] = hosts_cfg.get("primary", "")
    query = urlencode({k: v for k, v in req_params.items() if v is not None})
    body_bytes: Optional[bytes] = None
    if json_body is not None:
        body_bytes = json.dumps(json_body, separators=(",", ":")).encode("utf-8")
    return query, body_bytes


def _parse_response_body(proto: dict, resp: httpx.Response) -> tuple[Optional[dict], str]:
    try:
        parsed = resp.json()
        env = proto.get("response", {}).get(
            "envelope_keys", {"code": "code", "message": "message", "data": "data"}
        )
        body_code = str(parsed.get(env["code"], ""))
        return parsed, body_code
    except Exception as exc:
        logger.debug("Failed to parse upstream response JSON: %s", exc)
        return None, ""


def _is_rejected(resp_status: int, body_code: str, signals: dict) -> bool:
    statuses = set(signals.get("http_statuses", [401, 403]))
    prefix = signals.get("body_codes_prefix", "GW.")
    if resp_status in statuses:
        return True
    return resp_status >= 400 and body_code.startswith(prefix)


def _unwrap_response(proto: dict, resp: httpx.Response, parsed: Optional[dict]) -> Dict[str, Any]:
    ok_codes = set(proto.get("response", {}).get("ok_codes", ["0", "200"]))
    env = proto.get("response", {}).get(
        "envelope_keys", {"code": "code", "message": "message", "data": "data"}
    )
    if not isinstance(parsed, dict):
        raw_val = None if parsed is None else str(parsed)[:2000]
        return {"_raw": raw_val, "_http_status": resp.status_code}
    code = str(parsed.get(env["code"], ""))
    ok = (not code and parsed.get(env["data"]) is not None) or code in ok_codes
    out = {"ok": ok, "upstream_code": code}
    msg = parsed.get(env["message"]) or parsed.get("reason")
    if msg:
        out["upstream_message"] = msg
    out["data"] = parsed.get(env["data"])
    return out


def _write_traffic_entry(
    ep: Any, host: str, query: str, body_bytes: Optional[bytes], headers: dict, resp: Any
) -> None:
    logs_dir = settings().logs_dir
    logs_dir.mkdir(parents=True, exist_ok=True)
    log_file = logs_dir / "upstream.log"
    safe_headers = {
        k: v for k, v in headers.items() if k.lower() not in ("x-client-token", "token")
    }
    entry = {
        "ts": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "endpoint": getattr(ep, "name", str(ep)),
        "method": getattr(ep, "method", "GET"),
        "host": host,
        "path": getattr(ep, "path", ""),
        "query": query,
        "request_body": (body_bytes or b"").decode("utf-8", "replace")[:2000],
        "request_headers": safe_headers,
        "status": getattr(resp, "status_code", 0),
        "response_body": getattr(resp, "text", "")[:4000],
    }
    with open(log_file, "a", encoding="utf-8") as fh:
        fh.write(json.dumps(entry, ensure_ascii=False) + "\n")


def _extract_header_args(
    args: tuple, kwargs: dict
) -> tuple[str, Optional[bytes], int, Optional[dict]]:
    query = args[0] if len(args) > 0 else kwargs.get("query", "")
    body_bytes = args[1] if len(args) > 1 else kwargs.get("body_bytes")
    ts = args[2] if len(args) > 2 else kwargs.get("timestamp_ms", int(time.time() * 1000))
    extra = args[3] if len(args) > 3 else kwargs.get("extra")
    return query, body_bytes, ts, extra


def _merge_auth_header(headers: Dict[str, str], auth: Optional[str]) -> Dict[str, str]:
    out = dict(headers)
    if not auth:
        return out
    for h in list(out):
        if h.lower() in ("x-client-token", "token"):
            del out[h]
    out["Authorization"] = auth
    return out


def _merge_body_and_extra(
    headers: Dict[str, str], body_bytes: Optional[bytes], extra: Optional[dict]
) -> Dict[str, str]:
    out = dict(headers)
    if body_bytes is not None:
        out["content-type"] = "application/json"
        out["content-length"] = str(len(body_bytes))
    if extra:
        out.update(extra)
    return out


class UpstreamClient:
    def __init__(self, store, identity: DeviceIdentity,
                 on_auth_failure: Optional[Callable[[str], None]] = None,
                 on_success: Optional[Callable[[], None]] = None):
        self.store = store
        self.identity = identity
        self.on_auth_failure = on_auth_failure
        self.on_success = on_success
        self._time_offset_ms = 0
        self._offset_lock = threading.Lock()
        cfg = settings()
        timeout = float(cfg.get("upstream_timeout_seconds", 15))
        self._http = httpx.Client(timeout=timeout, follow_redirects=True)

    # ------------------------------------------------------------------ core

    def request(self, ep: Endpoint, params: Optional[Dict[str, Any]] = None,
                json_body: Optional[Dict[str, Any]] = None,
                extra_headers: Optional[Dict[str, str]] = None) -> Dict[str, Any]:
        proto = self.store.data
        query, body_bytes = _prepare_query_and_body(ep, proto, params, json_body)

        if not self._auth_header(proto) and _needs_session(ep, proto):
            self._bootstrap_session(proto)

        resp, parsed, body_code = self._execute_with_retry(ep, query, body_bytes, extra_headers)
        self._capture_session(resp)
        self._classify(proto, resp, body_code)
        return _unwrap_response(proto, resp, parsed)

    def _execute_with_retry(
        self, ep: Endpoint, query: str, body_bytes: Optional[bytes],
        extra_headers: Optional[Dict[str, str]]
    ) -> tuple[httpx.Response, Optional[dict], str]:
        proto = self.store.data
        resp: Optional[httpx.Response] = None
        parsed: Optional[dict] = None
        body_code = ""
        for attempt in range(2):
            ts = int(time.time() * 1000) + self._get_offset()
            headers = self._build_headers(proto, ep, query, body_bytes, ts, extra_headers)
            resp, used_host = self._send_with_failover(proto, ep, query, body_bytes, headers)
            self._log_traffic(ep, used_host, query, body_bytes, headers, resp)
            parsed, body_code = _parse_response_body(proto, resp)
            if self._should_retry_skew(resp, body_code, attempt):
                continue
            break
        assert resp is not None
        return resp, parsed, body_code

    def _should_retry_skew(self, resp: httpx.Response, body_code: str, attempt: int) -> bool:
        if attempt != 0 or resp.status_code != 500:
            return False
        proto = self.store.data
        sig_cfg = proto.get("signature", {})
        skew_code = sig_cfg.get("time_skew_error_code")
        if not (skew_code and body_code == skew_code):
            return False
        return self._absorb_skew(resp.text)

    # ------------------------------------------------------------- internals

    def _bootstrap_session(self, proto: dict) -> None:
        _ = self.store
        try:
            from .endpoints import Endpoints
            warm = Endpoints(proto["endpoints"]).get("search_suggest")
            ts = int(time.time() * 1000) + self._get_offset()
            headers = self._build_headers(proto, warm, "q=a", None, ts, None)
            resp, _ = self._send_with_failover(proto, warm, "q=a", None, headers)
            self._capture_session(resp)
        except Exception as exc:
            logger.debug("Bootstrap session failed: %s", exc)

    def _send_with_failover(
        self, proto: dict, ep: Endpoint, *args, **kwargs
    ) -> tuple[httpx.Response, str]:
        _ = self.store
        query = args[0] if len(args) > 0 else kwargs.get("query", "")
        body_bytes = args[1] if len(args) > 1 else kwargs.get("body_bytes")
        headers = args[2] if len(args) > 2 else kwargs.get("headers")
        last_exc: Optional[Exception] = None
        for host in _hosts(proto):
            url = f"https://{host}{ep.path}" + (f"?{query}" if query else "")
            try:
                resp = self._http.request(ep.method, url, content=body_bytes, headers=headers)
                return resp, host
            except httpx.HTTPError as exc:
                last_exc = exc
        raise UpstreamNetworkError(f"all upstream hosts failed: {last_exc}")

    def _build_headers(
        self, proto: dict, ep: Endpoint, *args, **kwargs
    ) -> Dict[str, str]:
        _ = self.store
        query, body_bytes, ts, extra = _extract_header_args(args, kwargs)
        headers = self.identity.base_headers()
        headers = _merge_auth_header(headers, self._auth_header(proto))
        headers = _merge_body_and_extra(headers, body_bytes, extra)
        sig_cfg = proto.get("signature", {})
        profile = build_profile(sig_cfg)
        secret = derive_secret_bytes(sig_cfg, proto.get("secrets", {}))
        sig_req = SignRequest(method=ep.method, path=ep.path, query=query,
                              headers=headers, body=body_bytes, timestamp_ms=ts)
        sig_header = sig_cfg.get("header_name", "x-tr-signature")
        headers[sig_header] = profile.header_value(sig_req, secret)
        return headers

    def _auth_header(self, proto: dict) -> str | None:
        """Explicit session_token (protocol.yaml) wins; else auto-harvested X-User."""
        _ = self.store
        explicit = (proto.get("session_token") or "").strip()
        if explicit:
            raw = explicit[7:].strip() if explicit.startswith("Bearer ") else explicit
            return "Bearer " + raw
        sess = self.identity.get_session()
        return ("Bearer " + sess["token"]) if sess else None

    def _capture_session(self, resp: Any) -> None:
        """q.h(Response) parity: adopt server-pushed anonymous identity."""
        proto = self.store.data
        if (proto.get("session_token") or "").strip():
            return
        xu = resp.headers.get("x-user")
        if not xu:
            return
        try:
            payload = json.loads(xu)
            token = payload.get("token")
            current = self.identity.get_session()
            if token and (not current or current.get("token") != token):
                self.identity.save_session(payload)
        except Exception as exc:
            logger.debug("Failed to capture session from x-user: %s", exc)

    def _absorb_skew(self, error_body: str) -> bool:
        """GW.4410 carries server time; store offset like SafeStringUtils does."""
        _ = self.store
        try:
            data = json.loads(error_body)
            msg_raw = data.get("errorMsg")
            if not msg_raw:
                return False
            server_time = int(json.loads(msg_raw)["time"])
            with self._offset_lock:
                self._time_offset_ms = server_time - int(time.time() * 1000)
            return True
        except Exception as exc:
            logger.debug("Failed to absorb clock skew: %s", exc)
            return False

    def _get_offset(self) -> int:
        _ = self.store
        with self._offset_lock:
            return self._time_offset_ms

    def _classify(self, proto: dict, resp: httpx.Response, body_code: str) -> None:
        _ = self.store
        signals = proto.get("auth_failure_signals", {})
        statuses = set(signals.get("http_statuses", [401, 403]))
        if _is_rejected(resp.status_code, body_code, signals):
            self._handle_rejection(resp.status_code, body_code, statuses)
        if resp.status_code >= 500:
            raise UpstreamNetworkError(f"upstream {resp.status_code}: {body_code}")
        if self.on_success:
            self.on_success()

    def _handle_rejection(self, status_code: int, body_code: str, statuses: set[int]) -> None:
        _ = self.store
        if body_code == "441" or status_code in statuses:
            self.identity.clear_session()
        if self.on_auth_failure:
            self.on_auth_failure(f"http={status_code} code={body_code}")
        raise UpstreamAuthError(status_code, body_code)

    def _log_traffic(self, ep: Any, host: str, *args, **kwargs) -> None:
        _ = self.store
        if not settings().get("log_raw_traffic"):
            return
        try:
            query = args[0] if len(args) > 0 else kwargs.get("query", "")
            body_bytes = args[1] if len(args) > 1 else kwargs.get("body_bytes")
            headers = args[2] if len(args) > 2 else kwargs.get("headers", {})
            resp = args[3] if len(args) > 3 else kwargs.get("resp")
            _write_traffic_entry(ep, host, query, body_bytes, headers, resp)
        except Exception as exc:
            logger.debug("Failed to log upstream traffic: %s", exc)
