"""Encrypted Web/H5 playback client (/wefeed-h5api-bff/subject/play/v2 + /download).

Implements the ECDH P-256 + HKDF-SHA-256 + HMAC-SHA-256 + AES-256-GCM flow
with X-Play-Fingerprint verified against live officialmoviebox.com responses.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import logging
import os
import struct
import threading
import time
from typing import Any, Dict, Optional
from urllib.parse import unquote

import httpx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

logger = logging.getLogger(__name__)

DEFAULT_H5_BASE = "https://officialmoviebox.com"
_RETRYABLE_REASONS = {"KEY_MISSING", "KEY_EXPIRED_OR_NOT_FOUND", "IP_MISMATCH"}


def _b64u_enc(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode("ascii").rstrip("=")


def _b64u_dec(text: str) -> bytes:
    padded = text + "=" * (-len(text) % 4)
    return base64.urlsafe_b64decode(padded)


_BASE62_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


def encode_subject_id_to_detail_path(subject_id: str | int) -> str:
    """Deterministically encode numeric `subjectId` to canonical little-endian Base62 `detailPath`.

    MovieBox H5 `play/v2` keys resources by the trailing little-endian Base62
    token of `detailPath` (e.g. `6391474290696802080` -> `video-e1BOR6f19C7`).
    Computing this offline avoids 404s on `/wefeed-h5api-bff/detail` for
    regional / `requireMemberType=1` subjects where mobile `detailUrl` is empty.
    """
    raw = str(subject_id or "").strip()
    if not raw.isdigit():
        return ""
    n = int(raw)
    if n <= 0:
        return ""
    out: list[str] = []
    while n > 0:
        n, r = divmod(n, 62)
        out.append(_BASE62_ALPHABET[r])
    return "video-" + "".join(out)


def extract_detail_path(node: Any) -> str:
    """Extract `detailPath` slug from a subject dict, subject_get payload, or detailUrl."""
    if not isinstance(node, dict):
        return ""
    data = node.get("data") if isinstance(node.get("data"), dict) else node
    subj = data.get("subject") if isinstance(data.get("subject"), dict) else data
    dp = str(subj.get("detailPath") or data.get("detailPath") or "").strip()
    if dp:
        return dp
    extra = subj.get("extra") if isinstance(subj.get("extra"), dict) else {}
    durl = str(subj.get("detailUrl") or extra.get("detailUrl") or data.get("detailUrl") or "")
    if "/detail/" in durl:
        return durl.split("/detail/", 1)[1].split("?", 1)[0].strip("/")
    return ""


def build_play_fingerprint(base_url: str, detail_path: str) -> str:
    """Build compact base64url X-Play-Fingerprint header required by play/v2 & download."""
    canvas_hash = _b64u_enc(hashlib.sha256(b"Screenplay-Fingerprint-2026").digest())
    page_url = f"{base_url.rstrip('/')}/detail/{detail_path}" if detail_path else f"{base_url.rstrip('/')}/"
    payload = {
        "v": 1,
        "d": {
            "c": [canvas_hash, True],
            "g": ["Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce GTX 1080 Direct3D11 vs_5_0 ps_5_0)"],
            "h": 8,
            "m": 8,
            "s": [1920, 1080],
            "t": "America/New_York",
            "l": ["en-US", "en"],
            "a": {"b": [["Chromium", "126"], ["Google Chrome", "126"]], "m": False, "p": "Linux"},
            "p": "Linux x86_64",
            "w": False,
        },
        "url": page_url,
        "pId": "ssr-movieboxId",
    }
    return _b64u_enc(json.dumps(payload, separators=(",", ":")).encode("utf-8"))


def _build_play_sign_message(
    params: Dict[str, str], kid: str, request_id: str, timestamp: str, version: str = "1"
) -> bytes:
    pairs = sorted((unquote(k), unquote(v)) for k, v in params.items())
    buf = bytearray(b"wefeed-play-sign-v1")
    buf += struct.pack(">I", len(pairs))
    for k, v in pairs:
        kb = k.encode("utf-8")
        vb = v.encode("utf-8")
        buf += struct.pack(">I", len(kb)) + kb + struct.pack(">I", len(vb)) + vb
    for part in (kid, request_id, version, timestamp):
        pb = part.encode("utf-8")
        buf += struct.pack(">I", len(pb)) + pb
    return bytes(buf)


class H5PlayClient:
    """Thread-safe client for encrypted `/wefeed-h5api-bff/subject/play/v2` and `/download`."""

    def __init__(self, base_url: str = DEFAULT_H5_BASE, timeout: float = 15.0):
        self.base_url = base_url.rstrip("/")
        self._http = httpx.Client(
            timeout=timeout,
            follow_redirects=True,
            headers={
                "User-Agent": (
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    "Chrome/126.0.0.0 Safari/537.36"
                ),
                "Accept": "application/json",
                "Origin": self.base_url,
                "Referer": f"{self.base_url}/",
                "X-Client-Info": '{"timezone":"America/New_York"}',
                "X-Request-Lang": "en",
                "X-No-High-Risk-Restrict": "0",
            },
        )
        self._lock = threading.Lock()
        self._session: Optional[Dict[str, Any]] = None

    def _session_usable(self, sess: Optional[Dict[str, Any]]) -> bool:
        if not sess:
            return False
        if sess.get("mode") == "plaintext":
            return True
        now_ms = time.time() * 1000 + sess.get("offset_ms", 0)
        return float(sess.get("expires_at", 0)) * 1000 > now_ms + 15_000

    def _ensure_session(self, force: bool = False) -> Dict[str, Any]:
        with self._lock:
            if not force and self._session_usable(self._session):
                assert self._session is not None
                return self._session

            priv = ec.generate_private_key(ec.SECP256R1())
            pub_raw = priv.public_key().public_bytes(
                serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint
            )
            resp = self._http.post(
                f"{self.base_url}/wefeed-h5api-bff/play/crypto/session",
                json={"v": 1, "client_public_key": _b64u_enc(pub_raw)},
            )
            resp.raise_for_status()
            body = resp.json()
            if body.get("code") != 0:
                raise RuntimeError(body.get("reason") or body.get("message") or "session failed")

            local_ms = time.time() * 1000
            if body.get("mode") == "plaintext":
                srv_time = int(body.get("server_time") or time.time())
                self._session = {
                    "mode": "plaintext",
                    "offset_ms": srv_time * 1000 - local_ms,
                }
                return self._session

            c = body["crypto"]
            kid = c["kid"]
            site = c["site"]
            salt = _b64u_dec(c["salt"])
            srv_pub = ec.EllipticCurvePublicKey.from_encoded_point(
                ec.SECP256R1(), _b64u_dec(c["server_public_key"])
            )
            shared = priv.exchange(ec.ECDH(), srv_pub)
            aes_key = HKDF(
                algorithm=hashes.SHA256(),
                length=32,
                salt=salt,
                info=json.dumps(["wefeed-play", 1, kid, site], separators=(",", ":")).encode("utf-8"),
            ).derive(shared)
            sign_key = HKDF(
                algorithm=hashes.SHA256(),
                length=32,
                salt=salt,
                info=json.dumps(["wefeed-play-sign", 1, kid, site], separators=(",", ":")).encode("utf-8"),
            ).derive(shared)
            srv_time = int(c.get("server_time") or body.get("server_time") or time.time())
            self._session = {
                "mode": "encrypted",
                "kid": kid,
                "site": site,
                "aes_key": aes_key,
                "sign_key": sign_key,
                "expires_at": int(c["expires_at"]),
                "offset_ms": srv_time * 1000 - local_ms,
            }
            return self._session

    def get_play_v2(
        self, subject_id: str, season: int = 0, episode: int = 0, detail_path: str = ""
    ) -> Dict[str, Any]:
        """Fetch decrypted `/wefeed-h5api-bff/subject/play/v2` payload."""
        if not detail_path:
            return {"streams": [], "hasResource": False}

        params = {
            "subjectId": str(subject_id),
            "se": str(season),
            "ep": str(episode),
            "detailPath": detail_path,
            "streamSignType": "1",
        }
        fp = build_play_fingerprint(self.base_url, detail_path)
        referer = f"{self.base_url}/detail/{detail_path}"

        for attempt in range(2):
            sess = self._ensure_session(force=(attempt > 0))
            headers: Dict[str, str] = {"Referer": referer, "X-Play-Fingerprint": fp}
            req_id = ""

            if sess["mode"] == "encrypted":
                req_id = _b64u_enc(os.urandom(16))
                ts = str(int((time.time() * 1000 + sess["offset_ms"]) / 1000))
                sign_msg = _build_play_sign_message(params, sess["kid"], req_id, ts, "1")
                sig = _b64u_enc(hmac.new(sess["sign_key"], sign_msg, hashlib.sha256).digest())
                headers.update({
                    "X-Play-Key-Id": sess["kid"],
                    "X-Play-Request-Id": req_id,
                    "X-Play-Sign-Version": "1",
                    "X-Play-Timestamp": ts,
                    "X-Play-Signature": sig,
                })

            resp = self._http.get(
                f"{self.base_url}/wefeed-h5api-bff/subject/play/v2",
                params=params,
                headers=headers,
            )
            payload = resp.json()
            if resp.status_code != 200 or payload.get("code") != 0:
                reason = payload.get("reason") or payload.get("message") or ""
                if attempt == 0 and reason in _RETRYABLE_REASONS:
                    with self._lock:
                        self._session = None
                    continue
                raise RuntimeError(f"play/v2 error {resp.status_code}: {reason}")

            if sess["mode"] == "plaintext":
                return payload.get("data") or payload

            d = payload.get("data") or {}
            aad = json.dumps([1, sess["kid"], sess["site"], req_id], separators=(",", ":")).encode("utf-8")
            pt = AESGCM(sess["aes_key"]).decrypt(
                _b64u_dec(d["iv"]), _b64u_dec(d["ciphertext"]), aad
            )
            return json.loads(pt.decode("utf-8"))

        return {"streams": [], "hasResource": False}

    def get_detail_path(self, subject_id: str) -> str:
        """Resolve `detailPath` deterministically offline, falling back to `/wefeed-h5api-bff/detail`."""
        sid = str(subject_id).strip()
        if not sid:
            return ""
        synthetic = encode_subject_id_to_detail_path(sid)
        if synthetic:
            return synthetic
        bases = [self.base_url]
        mirror = "https://h5-api.aoneroom.com"
        if self.base_url.rstrip("/") != mirror:
            bases.append(mirror)
        for base in bases:
            try:
                resp = self._http.get(
                    f"{base.rstrip('/')}/wefeed-h5api-bff/detail",
                    params={"subjectId": sid},
                    headers={
                        "Accept": "application/json",
                        "Origin": base.rstrip("/"),
                        "Referer": f"{base.rstrip('/')}/",
                    },
                )
                if resp.status_code != 200:
                    continue
                dp = extract_detail_path(resp.json())
                if dp:
                    return dp
            except Exception:
                continue
        return ""

    def get_download(
        self, subject_id: str, season: int = 0, episode: int = 0, detail_path: str = ""
    ) -> Dict[str, Any]:
        """Fetch `/wefeed-h5api-bff/subject/download` (downloads + .srt captions)."""
        if not detail_path:
            return {"downloads": [], "captions": []}
        params = {
            "subjectId": str(subject_id),
            "se": str(season),
            "ep": str(episode),
            "detailPath": detail_path,
        }
        headers = {
            "Referer": f"{self.base_url}/detail/{detail_path}",
            "X-Play-Fingerprint": build_play_fingerprint(self.base_url, detail_path),
        }
        resp = self._http.get(
            f"{self.base_url}/wefeed-h5api-bff/subject/download",
            params=params,
            headers=headers,
        )
        resp.raise_for_status()
        body = resp.json()
        return body.get("data") or {}
