#!/usr/bin/env python3
"""
MovieBox (com.community.oneroom) Complete Reverse-Engineered Python Client
Reproduces all device headers, token mechanics, and gateway signing.
"""

import base64
import hashlib
import hmac
import json
import logging
import time
import urllib.parse
import uuid
from typing import Any, Dict, Optional, Tuple
import requests

logger = logging.getLogger(__name__)

# Secrets & Constants from APK
GATEWAY_SECRET_ONLINE = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"
DEFAULT_API_HOST = "https://api6.aoneroom.com"
APP_PACKAGE = "com.community.oneroom"
APP_VERSION = "4.0.05.1217.03"
APP_VERSION_CODE = 50020142
_BASE62_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


def encode_subject_id_to_detail_path(subject_id: str | int) -> str:
    """Deterministically encode numeric `subjectId` to little-endian Base62 `detailPath`."""
    raw = str(subject_id or "").strip()
    if not raw.isdigit():
        return ""
    n = int(raw)
    if n <= 0:
        return ""
    out = []
    while n > 0:
        n, r = divmod(n, 62)
        out.append(_BASE62_ALPHABET[r])
    return "video-" + "".join(out)


def generate_device_id() -> str:
    return uuid.uuid4().hex


def generate_client_token() -> str:
    """
    Implements com.transsion.baselib.net.f & wg.a
    Formula: timestamp_ms + "," + md5(reverse(timestamp_ms))
    """
    ts_str = str(int(time.time() * 1000))
    reversed_ts = ts_str[::-1]
    md5_hash = hashlib.md5(reversed_ts.encode("utf-8")).hexdigest()
    return f"{ts_str},{md5_hash}"


def generate_client_info(device_id: str) -> str:
    """
    Implements jg.b X-Client-Info JSON payload.
    """
    info = {
        "package_name": APP_PACKAGE,
        "version_name": APP_VERSION,
        "version_code": APP_VERSION_CODE,
        "os": "android",
        "os_version": "14",
        "device_id": device_id,
        "install_store": "google_play",
        "brand": "Google",
        "model": "Pixel 8 Pro",
        "system_language": "en",
        "net": "WIFI",
        "region": "US",
        "timezone": "America/New_York",
        "sp_code": "0"
    }
    return json.dumps(info, separators=(",", ":"))


def _prepare_body(json_data: Optional[Dict[str, Any]]) -> Tuple[Optional[bytes], Dict[str, str]]:
    if json_data is None:
        return None, {}
    body_bytes = json.dumps(json_data, separators=(",", ":")).encode("utf-8")
    headers = {
        "content-type": "application/json",
        "content-length": str(len(body_bytes)),
    }
    return body_bytes, headers


class MovieBoxSigner:
    """
    Implements Transsion GateWaySdk / GatewayInterceptor HMAC-MD5 signing.
    """
    def __init__(self, secret: str = GATEWAY_SECRET_ONLINE):
        self.secret_bytes = base64.b64decode(secret)

    def _canonical_query(self, query_string: str) -> str:
        if not query_string:
            return ""
        params = urllib.parse.parse_qsl(query_string, keep_blank_values=True)
        sorted_params = sorted(params, key=lambda x: x[0])
        return urllib.parse.urlencode(sorted_params)

    def sign(
        self,
        method: str,
        path: str,
        query: str = "",
        headers: Optional[Dict[str, str]] = None,
        body: Optional[bytes] = None,
        timestamp_ms: Optional[int] = None
    ) -> str:
        if headers is None:
            headers = {}
        if timestamp_ms is None:
            timestamp_ms = int(time.time() * 1000)

        method_str = method.upper()
        accept_str = headers.get("accept", headers.get("Accept", "*/*"))
        content_type_str = headers.get("content-type", headers.get("Content-Type", ""))
        content_length_str = str(len(body)) if body is not None and len(body) > 0 else ""

        if body:
            body_to_hash = body[:102400] if len(body) > 102400 else body
            body_md5 = hashlib.md5(body_to_hash).hexdigest()
        else:
            body_md5 = ""

        canonical_q = self._canonical_query(query)
        full_path = path
        if canonical_q:
            full_path = f"{path}?{canonical_q}"

        canonical_string = (
            f"{method_str}\n"
            f"{accept_str}\n"
            f"{content_type_str}\n"
            f"{content_length_str}\n"
            f"{timestamp_ms}\n"
            f"{body_md5}\n"
            f"{full_path}"
        )

        hmac_digest = hmac.new(self.secret_bytes, canonical_string.encode("utf-8"), hashlib.md5).digest()
        sig_base64 = base64.b64encode(hmac_digest).decode("utf-8")

        return f"{timestamp_ms}|2|{sig_base64}"


class MovieBoxClient:
    """Client for MovieBox backend."""

    def __init__(self, base_url: str = DEFAULT_API_HOST, secret: str = GATEWAY_SECRET_ONLINE):
        self.base_url = base_url.rstrip("/")
        self.signer = MovieBoxSigner(secret=secret)
        self.device_id = generate_device_id()
        self.session = requests.Session()
        self.user_token: Optional[str] = None
        self.user_id: Optional[str] = None
        self._detail_path_cache: Dict[str, str] = {}
        self._h5_client: Any = None

    def _get_h5_client(self):
        if self._h5_client is None:
            import os
            import sys
            repo_wrapper = os.path.join(os.path.dirname(os.path.realpath(__file__)), "wrapper")
            if os.path.isdir(repo_wrapper) and repo_wrapper not in sys.path:
                sys.path.insert(0, repo_wrapper)
            from moviebox_wrapper.upstream.h5_play import H5PlayClient
            self._h5_client = H5PlayClient()
        return self._h5_client

    @staticmethod
    def _extract_detail_path_from_obj(obj: Any) -> str:
        if not isinstance(obj, dict):
            return ""
        dp = str(obj.get("detailPath") or "").strip()
        if dp:
            return dp
        durl = str(obj.get("detailUrl") or "")
        if "/detail/" in durl:
            return durl.split("/detail/", 1)[1].split("?", 1)[0].strip("/")
        return ""

    def _cache_detail_paths(self, payload: Any) -> None:
        if not isinstance(payload, dict):
            return
        data = payload.get("data") if isinstance(payload.get("data"), dict) else payload
        for container_key in ("results", "items", "subjects"):
            arr = data.get(container_key)
            if not isinstance(arr, list):
                continue
            for entry in arr:
                if not isinstance(entry, dict):
                    continue
                subs = entry.get("subjects") if isinstance(entry.get("subjects"), list) else [entry]
                for s in subs:
                    if isinstance(s, dict):
                        sid = str(s.get("subjectId") or s.get("id") or "")
                        dp = self._extract_detail_path_from_obj(s)
                        if sid and dp:
                            self._detail_path_cache[sid] = dp
        subj = data.get("subject") if isinstance(data.get("subject"), dict) else data
        sid = str(subj.get("subjectId") or subj.get("id") or "")
        dp = self._extract_detail_path_from_obj(subj)
        if sid and dp:
            self._detail_path_cache[sid] = dp

    @staticmethod
    def _is_decoy_stream(st: Dict[str, Any]) -> bool:
        url = str(st.get("url") or st.get("resourceLink") or st.get("downloadUrl") or "").lower()
        if not url:
            return True
        has_cookie = bool(st.get("signCookie"))
        if any(p in url for p in (
            "80da52722ee7de7a434303290af6783424",
            "80da52722ee7de7a4303290af6783424",
            "b164fbfb4347792950bdfbfb563d39d9",
            "/other/", "/upgrade/", "/notice/",
            "macdn.aoneroom.com", "aoneroom.com/other",
            "update_app", "app_update", "dummy", "decoy", "discontinued",
        )):
            return not has_cookie
        if "aoneroom.com" in url and (url.endswith(".mp4") or ".mp4?" in url):
            return not has_cookie
        if ".mp4" in url or ".mkv" in url:
            try:
                dur = int(st.get("duration") or 0)
                sz = int(st.get("size") or 0)
                if sz == 824720 or (0 < dur <= 45) or (0 < sz <= 5_000_000):
                    return not has_cookie
            except (TypeError, ValueError):
                pass
        return False

    def _bootstrap_session(self) -> None:
        """Bootstraps anonymous session token via visitor-login, falling back to search-suggest."""
        try:
            resp = self._request("POST", "/wefeed-mobile-bff/user-api/visitor-login", json_data={"deviceModel": "Pixel 8 Pro"})
            if resp.status_code == 200:
                data = resp.json().get("data", {})
                if data.get("token"):
                    self.user_token = data["token"]
                if data.get("userId"):
                    self.user_id = str(data["userId"])
                if self.user_token:
                    return
        except Exception as exc:
            logger.debug("visitor-login bootstrap failed, falling back to search-suggest: %s", exc)

        try:
            self._request("GET", "/wefeed-mobile-bff/subject-api/search-suggest", params={"q": "a"})
        except Exception as exc:
            logger.debug("Failed to bootstrap session: %s", exc)

    def _build_default_headers(self) -> Dict[str, str]:
        client_token = generate_client_token()
        client_info = generate_client_info(self.device_id)

        req_headers = {
            "accept": "application/json, text/plain, */*",
            "User-Agent": f"MovieBox/{APP_VERSION} (Android 14; Pixel 8 Pro)",
            "X-Client-Info": client_info,
            "X-Client-Status": "1",
            "X-Play-Mode": "2",
            "X-M-Version": APP_VERSION,
            "Referer": f"{self.base_url}/",
            "X-Client-Token": client_token,
            "x-client-token": client_token,
            "token": client_token,
            "x-tr-app": APP_PACKAGE,
            "x-tr-version": APP_VERSION,
            "x-tr-device": self.device_id,
            "x-tr-region": "US"
        }

        if self.user_token:
            req_headers.pop("x-client-token", None)
            req_headers.pop("token", None)
            req_headers["Authorization"] = f"Bearer {self.user_token}"

        return req_headers

    def _harvest_user_token(self, resp: requests.Response) -> None:
        x_user = resp.headers.get("x-user")
        if not x_user:
            return
        try:
            user_obj = json.loads(x_user)
            if user_obj.get("token"):
                self.user_token = user_obj["token"]
            if user_obj.get("userId"):
                self.user_id = str(user_obj["userId"])
        except (json.JSONDecodeError, KeyError, TypeError) as exc:
            logger.debug("Failed to harvest user token: %s", exc)

    def _request(
        self,
        method: str,
        path: str,
        params: Optional[Dict[str, Any]] = None,
        json_data: Optional[Dict[str, Any]] = None,
        headers: Optional[Dict[str, str]] = None
    ) -> requests.Response:
        if not self.user_token and path not in (
            "/wefeed-mobile-bff/subject-api/search-suggest",
            "/wefeed-mobile-bff/user-api/visitor-login",
        ):
            self._bootstrap_session()

        req_headers = self._build_default_headers()
        if headers:
            req_headers.update(headers)

        body_bytes, body_headers = _prepare_body(json_data)
        req_headers.update(body_headers)

        query_str = urllib.parse.urlencode(params) if params else ""
        req_headers["x-tr-signature"] = self.signer.sign(
            method=method,
            path=path,
            query=query_str,
            headers=req_headers,
            body=body_bytes
        )

        resp = self.session.request(
            method=method,
            url=f"{self.base_url}{path}",
            params=params,
            data=body_bytes,
            headers=req_headers,
            timeout=15
        )

        self._harvest_user_token(resp)
        return resp

    # ==================== Core Media Endpoints ====================

    def search(
        self,
        keyword: str,
        page: int = 1,
        per_page: int = 20,
        subject_type: Optional[int] = None,
    ) -> Dict[str, Any]:
        """Search movies and series by keyword."""
        import re
        path = "/wefeed-mobile-bff/subject-api/search/v2"
        params = {"host": "api6.aoneroom.com"}
        tab_id = {1: "Movie", 2: "TV"}.get(subject_type, "MovieTV")
        cleaned = keyword.strip()
        spaced = re.sub(r"\s+", " ", re.sub(r"[-_]+", " ", cleaned)).strip()
        collapsed = re.sub(r"[-_\s]+", "", cleaned).strip()
        variants = []
        if spaced:
            variants.append(spaced)
        if collapsed and collapsed.lower() != spaced.lower():
            variants.append(collapsed)
        if not variants:
            variants = [keyword]

        body: Dict[str, Any] = {
            "page": page,
            "perPage": min(per_page, 20),
            "keyword": variants[0],
            "tabId": tab_id,
        }
        if subject_type is not None:
            body["subjectType"] = subject_type
        resp = self._request("POST", path, params=params, json_data=body)
        payload = resp.json()

        extra_queries = list(variants[1:])
        if page == 1 and len(cleaned) >= 2:
            try:
                from wrapper.moviebox_wrapper.translate import clean_suggestion_query, fetch_h5_search_suggestions
                seen_q = {v.lower() for v in variants}
                for word in fetch_h5_search_suggestions(cleaned, per_page=6):
                    cq = clean_suggestion_query(word)
                    if len(cq) >= 2 and cq.lower() not in seen_q:
                        seen_q.add(cq.lower())
                        extra_queries.append(cq)
                        if len(extra_queries) >= 3:
                            break
            except Exception:
                pass

        for extra_kw in extra_queries:
            body2 = dict(body, keyword=extra_kw)
            try:
                p2 = self._request("POST", path, params=params, json_data=body2).json()
                r1 = payload.get("data", {}).get("results") or []
                r2 = p2.get("data", {}).get("results") or []
                if r1 and r2 and isinstance(r1[0], dict) and isinstance(r2[0], dict):
                    s1 = r1[0].get("subjects") or []
                    s2 = r2[0].get("subjects") or []
                    seen = {str(x.get("subjectId") or x.get("id")) for x in s1}
                    for x in s2:
                        sid = str(x.get("subjectId") or x.get("id"))
                        if sid not in seen:
                            seen.add(sid)
                            s1.append(x)
                    r1[0]["subjects"] = s1
                elif not r1 and r2:
                    payload.setdefault("data", {})["results"] = r2
            except Exception:
                pass
        self._cache_detail_paths(payload)
        return payload

    def get_subject_detail(self, subject_id: str) -> Dict[str, Any]:
        """Fetch movie / series detail by subject ID."""
        path = "/wefeed-mobile-bff/subject-api/get"
        params = {"subjectId": subject_id}
        resp = self._request("GET", path, params=params)
        payload = resp.json()
        self._cache_detail_paths(payload)
        return payload

    def get_season_info(self, subject_id: str) -> Dict[str, Any]:
        """Fetch season & episode metadata for series."""
        path = "/wefeed-mobile-bff/subject-api/season-info"
        params = {"subjectId": subject_id}
        resp = self._request("GET", path, params=params)
        return resp.json()

    def get_play_info(
        self,
        subject_id: str,
        season: int = 1,
        episode: int = 1,
        detail_path: str = "",
    ) -> Dict[str, Any]:
        """Fetch genuine playable streams via H5 encrypted play/v2 (with mobile fallback)."""
        sid = str(subject_id)
        dp = (
            (detail_path or "").strip()
            or self._detail_path_cache.get(sid, "")
            or encode_subject_id_to_detail_path(sid)
        )
        if dp:
            self._detail_path_cache[sid] = dp
        h5_client = self._get_h5_client()
        if not dp:
            try:
                dp = h5_client.get_detail_path(sid)
                if dp:
                    self._detail_path_cache[sid] = dp
            except Exception as exc:
                logger.debug("H5 detail_path lookup failed for %s: %s", sid, exc)
        if not dp:
            try:
                self.get_subject_detail(sid)
                dp = self._detail_path_cache.get(sid, "")
            except Exception as exc:
                logger.debug("Detail lookup for detailPath failed: %s", exc)

        if dp:
            candidates = [(season, episode)]
            if season == 0:
                candidates.append((1, 1 if episode == 0 else episode))
            elif season > 0 and episode == 0:
                candidates.append((season, 1))
            elif season == 1 and episode == 1:
                candidates.append((0, 0))

            for se_try, ep_try in candidates:
                try:
                    h5_data = h5_client.get_play_v2(
                        sid, season=se_try, episode=ep_try, detail_path=dp
                    )
                    h5_streams = [
                        s for s in (h5_data.get("streams") or [])
                        if isinstance(s, dict) and not self._is_decoy_stream(s)
                    ]
                    if h5_streams:
                        h5_data = dict(h5_data, streams=h5_streams)
                        return {"code": 0, "message": "ok", "data": h5_data}
                except Exception as exc:
                    logger.debug("H5 play/v2 failed for %s (%s/%s): %s", sid, se_try, ep_try, exc)

            # Series starting at season > 1 (e.g. long-running shows starting at S14)
            if season == 1 and episode == 1:
                try:
                    si = (self.get_season_info(sid).get("data") or {}).get("seasons") or []
                    for s_obj in si:
                        se_num = int(s_obj.get("se") or 0)
                        if se_num <= 1:
                            continue
                        all_ep = str(s_obj.get("allEp") or "")
                        first_ep = int(all_ep.split(",")[0]) if all_ep and all_ep.split(",")[0].isdigit() else 1
                        h5_data = h5_client.get_play_v2(sid, season=se_num, episode=first_ep, detail_path=dp)
                        h5_streams = [
                            s for s in (h5_data.get("streams") or [])
                            if isinstance(s, dict) and not self._is_decoy_stream(s)
                        ]
                        if h5_streams:
                            h5_data = dict(h5_data, streams=h5_streams)
                            return {"code": 0, "message": "ok", "data": h5_data}
                except Exception as exc:
                    logger.debug("H5 multi-season fallback failed for %s: %s", sid, exc)

            try:
                dl_data = h5_client.get_download(
                    sid, season=season, episode=episode, detail_path=dp
                )
                dl_items = (
                    dl_data.get("downloads")
                    or dl_data.get("list")
                    or dl_data.get("resourceList")
                    or []
                )
                dl_streams = []
                for item in dl_items:
                    if not isinstance(item, dict) or self._is_decoy_stream(item):
                        continue
                    link = item.get("url") or item.get("resourceLink") or item.get("downloadUrl")
                    if link:
                        dl_streams.append({
                            "url": link,
                            "resolutions": str(item.get("resolution") or "720"),
                            "size": item.get("size") or 0,
                            "duration": item.get("duration") or 0,
                        })
                if dl_streams:
                    return {
                        "code": 0,
                        "message": "ok",
                        "data": {
                            "streams": dl_streams,
                            "captions": dl_data.get("captions") or [],
                        },
                    }
            except Exception as exc:
                logger.debug("H5 download fallback failed for %s: %s", sid, exc)

        path = "/wefeed-mobile-bff/subject-api/play-info"
        params = {"subjectId": sid, "se": season, "ep": episode}
        resp = self._request("GET", path, params=params)
        payload = resp.json()
        pdata = payload.get("data")
        if isinstance(pdata, dict) and isinstance(pdata.get("streams"), list):
            pdata["streams"] = [
                s for s in pdata["streams"]
                if isinstance(s, dict) and not self._is_decoy_stream(s)
            ]
        return payload

    def get_download_resources(
        self,
        subject_id: str,
        page: int = 1,
        per_page: int = 10,
        resolution: int = 0
    ) -> Dict[str, Any]:
        """Fetch direct download links."""
        path = "/wefeed-mobile-bff/subject-api/resource"
        params = {
            "subjectId": subject_id,
            "page": str(page),
            "perPage": per_page,
            "all": 0,
            "startPosition": 1,
            "endPosition": per_page,
            "pagerMode": 0,
            "resolution": resolution,
            "se": 1,
            "epFrom": 1,
            "epTo": per_page
        }
        resp = self._request("GET", path, params=params)
        return resp.json()


if __name__ == "__main__":
    print("=" * 60)
    print("🎬 MovieBox Complete Client (With X-Client-Info & Tokens)")
    print("=" * 60)

    client = MovieBoxClient()
    print(f"[*] Generated Device ID: {client.device_id}")
    print(f"[*] Target Base URL: {client.base_url}")

    test_subject_id = "5904172458474619680"
    print(f"\n[*] Querying subject detail for ID: {test_subject_id}...")
    try:
        res = client.get_subject_detail(test_subject_id)
        print(f"[+] Response:\n{json.dumps(res, indent=2)}")
    except Exception as e:
        print(f"[-] Error: {e}")
