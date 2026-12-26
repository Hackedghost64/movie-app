"""FastAPI application: clean public API -> translated signed upstream calls."""
from __future__ import annotations

import logging
import re
from contextlib import asynccontextmanager
from typing import Any, Dict, Optional

from fastapi import Body, FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, RedirectResponse

from .cache import CacheBucket
from .config import settings
from .media_proxy import relay
from .protocol_store import ProtocolStore, mask_secrets
from .security import ApiKeyStore, SlidingWindowRateLimiter, make_auth_dependency
from .translate import (is_decoy_url, normalize_downloads, normalize_search,
                        normalize_streams, normalize_subtitles)
from .upstream.client import UpstreamAuthError, UpstreamClient, UpstreamNetworkError
from .upstream.endpoints import Endpoints
from .upstream.h5_play import H5PlayClient, extract_detail_path
from .upstream.identity import DeviceIdentity
from .selfheal.detector import StalenessDetector
from .selfheal.doctor import run as doctor_run
from .selfheal.healer import Healer

log = logging.getLogger("mbw")

state: Dict[str, Any] = {}


def build_client() -> UpstreamClient:
    return UpstreamClient(state["store"], state["identity"],
                          on_auth_failure=state["detector"].on_auth_failure,
                          on_success=state["detector"].on_success)


@asynccontextmanager
async def lifespan(app: FastAPI):
    cfg = settings()
    for d in (cfg.watch_dir, cfg.logs_dir, cfg.device_file.parent):
        d.mkdir(parents=True, exist_ok=True)
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    state["store"] = ProtocolStore(cfg.protocol_file)
    state["identity"] = DeviceIdentity(cfg.device_file, state["store"].data,
                                       region=cfg.get("region", "US"))
    state["detector"] = StalenessDetector(
        threshold=int(cfg.get("selfheal.auth_fail_threshold", 3)))
    state["client"] = build_client()
    state["h5_play"] = H5PlayClient(timeout=float(cfg.get("upstream_timeout_seconds", 15)))
    state["cache"] = CacheBucket({k: int(v) for k, v in
                                  settings().get("cache_ttl", {}).items()})
    if cfg.get("selfheal.auto_scan_on_start"):
        report = Healer(state["store"], state["identity"]).scan_and_heal(
            detector=state["detector"], client_factory=lambda s, i:
            UpstreamClient(s, i,
                           on_auth_failure=state["detector"].on_auth_failure,
                           on_success=state["detector"].on_success))
        log.info("startup heal scan: %s %s", report.status, report.message)

    state["keys"] = ApiKeyStore(cfg.device_file.parent)
    state["limiter"] = SlidingWindowRateLimiter(
        int(cfg.get("rate_limit_per_minute", 60) or 0))
    app.state.auth_guard = make_auth_dependency(
        state["keys"], cfg.get("security.require_api_key", "auto"))
    yield


app = FastAPI(title="MovieBox Wrapper",
              description="Clean API that translates requests into official "
                          "MovieBox app traffic, with self-healing when the "
                          "app rotates its protocol secrets.",
              version="0.1.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["GET", "POST", "DELETE", "OPTIONS"],
    allow_headers=["*"],
    expose_headers=["Content-Range", "Accept-Ranges", "Content-Length", "X-Wrapper-State"],
)


@app.middleware("http")
async def security_middleware(request: Request, call_next):
    limiter = state.get("limiter")
    if limiter is not None and request.url.path not in ("/health",):
        client_ip = (request.client.host if request.client
                     else request.headers.get("x-forwarded-for", "?"))
        if not limiter.check(client_ip.split(",")[0].strip()):
            return JSONResponse({"ok": False,
                                 "error": {"code": "RATE_LIMITED",
                                           "message": f"max {limiter.per_minute} req/min"}},
                                status_code=429)
    guard = getattr(app.state, "auth_guard", None)
    if guard is not None:
        try:
            guard(request)
        except HTTPException as exc:
            return JSONResponse({"ok": False,
                                 "error": {"code": "UNAUTHORIZED",
                                           "message": exc.detail}},
                                status_code=exc.status_code,
                                headers=exc.headers or {})
    return await call_next(request)


def _err(status: int, code: str, message: str, **extra) -> JSONResponse:
    body = {"ok": False, "error": {"code": code, "message": message}, **extra}
    resp = JSONResponse(body, status_code=status)
    if state.get("detector") and \
            state["detector"].status()["state"] == "PROTOCOL_STALE":
        resp.headers["X-Wrapper-State"] = "PROTOCOL_STALE"
        resp.headers["X-Wrapper-Remediation"] = (
            "drop latest APK into wrapper/watch/ then POST /heal")
    return resp


def _call(cache_kind: Optional[str], cache_key: str,
          fn, debug_raw: bool = False) -> Dict[str, Any]:
    cache = state["cache"]
    if cache_kind and not debug_raw:
        hit = cache.for_kind(cache_kind).get(cache_key)
        if hit is not None:
            return hit
    result = fn()
    if cache_kind and not debug_raw:
        cache.for_kind(cache_kind).set(cache_key, result)
    return result


# ---------------------------------------------------------------- meta routes

@app.get("/health")
def health():
    det = state["detector"].status()
    return {
        "ok": True,
        "wrapper_state": det["state"],
        "consecutive_auth_failures": det["consecutive_auth_failures"],
        "protocol_version": state["store"].data.get("version"),
        "source_apk": state["store"].data.get("source_apk"),
        "mode": settings().get("mode"),
        "remediation": det["remediation"],
    }


@app.get("/doctor")
def doctor(live: bool = False):
    rep = doctor_run(state["store"], state["detector"], live=live,
                     client_factory=lambda s, i: UpstreamClient(s, i))
    status = 200 if rep.healthy else 503
    return JSONResponse(rep.to_dict(), status_code=status)


@app.post("/heal")
def heal():
    healer = Healer(state["store"], state["identity"])
    rep = healer.scan_and_heal(detector=state["detector"])
    if rep.status == "healed":
        state["client"] = build_client()
        state["cache"].clear()
    code = {"healed": 200, "current": 200}.get(rep.status, 409 if rep.status in
                                               ("structural_change", "probe_failed") else 400)
    return JSONResponse(rep.to_dict(), status_code=code)


@app.post("/session/token")
def set_session_token(body: dict = Body(...)):
    """Plug a captured session token (from your own logged-in device) into protocol.yaml."""
    token = str(body.get("token") or "").strip()
    if not token:
        return _err(400, "BAD_REQUEST", "JSON body must be {\"token\": \"...\"}")
    data = dict(state["store"].data)
    data["session_token"] = token
    state["store"].save(data, backup_dir=settings().backups_dir)
    state["client"] = build_client()
    return {"ok": True, "message": "session token stored; subject-api endpoints "
                                   "will now send Authorization",
            "token_preview": token[:8] + "…"}


@app.delete("/session/token")
def clear_session_token():
    data = dict(state["store"].data)
    data["session_token"] = ""
    state["store"].save(data, backup_dir=settings().backups_dir)
    state["client"] = build_client()
    return {"ok": True, "message": "back to guest mode"}


@app.get("/protocol")
def protocol_view():
    return mask_secrets(state["store"].data)


@app.get("/keys")
def keys_list():
    return {"ok": True, "keys": state["keys"].list()}


@app.post("/keys")
def keys_create(body: dict = Body(...)):
    name = str(body.get("name") or "").strip() or "unnamed"
    created = state["keys"].create(name)
    return {"ok": True, "message": "store this key now - it is shown once",
            **created}


# ------------------------------------------------------------ content routes

@app.get("/search")
def search(q: str = Query(min_length=1),
           page: int = 1, per_page: int = 20, type: Optional[int] = None,
           debug_raw: bool = False):
    from .translate import clean_suggestion_query, fetch_h5_search_suggestions
    ep = Endpoints(state["store"].data["endpoints"]).get("search_v2")
    tab_id = {1: "Movie", 2: "TV"}.get(type, "MovieTV")
    spaced = " ".join(re.sub(r"[-_]+", " ", q).split()).strip() or q.strip()
    collapsed = re.sub(r"[-_\s]+", "", q).strip()
    variants = [spaced]
    if collapsed and collapsed.lower() != spaced.lower():
        variants.append(collapsed)

    def _search_variant(kw: str) -> dict:
        body = {"page": page, "perPage": min(per_page, 20), "keyword": kw, "tabId": tab_id}
        if type is not None:
            body["subjectType"] = type
        return _call("search", f"search:{kw}:{page}:{per_page}:{type}:{tab_id}",
                     lambda: state["client"].request(ep, json_body=body), debug_raw)

    try:
        res = _search_variant(variants[0])
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))
    except UpstreamNetworkError as exc:
        return _err(504, "UPSTREAM_UNREACHABLE", str(exc))

    if debug_raw:
        return res

    extra_queries = list(variants[1:])
    if page == 1 and len(q.strip()) >= 2:
        existing_lc = {v.lower() for v in variants}
        for word in fetch_h5_search_suggestions(q.strip(), per_page=6):
            cleaned = clean_suggestion_query(word)
            if len(cleaned) >= 2 and cleaned.lower() not in existing_lc:
                existing_lc.add(cleaned.lower())
                extra_queries.append(cleaned)
                if len(extra_queries) >= 3:
                    break

    merged_subjects: list[dict] = []
    seen_ids: set[str] = set()

    def _collect_subjects(payload_node: dict) -> None:
        data_n = payload_node.get("data") if isinstance(payload_node, dict) else {}
        results_n = (data_n.get("results") or []) if isinstance(data_n, dict) else []
        for sec in results_n:
            if not isinstance(sec, dict):
                continue
            for subj in (sec.get("subjects") or []):
                if isinstance(subj, dict):
                    sid = str(subj.get("subjectId") or subj.get("id") or "")
                    if sid and sid not in seen_ids:
                        seen_ids.add(sid)
                        merged_subjects.append(subj)

    _collect_subjects(res)
    for kw in extra_queries:
        try:
            extra_res = _search_variant(kw)
            _collect_subjects(extra_res)
        except Exception:
            pass

    combined_data = {"results": [{"subjects": merged_subjects}]} if merged_subjects else res.get("data")
    return {**res, "normalized": normalize_search(combined_data, query=q)}


@app.get("/search/suggest")
def search_suggest(q: str = Query(min_length=1)):
    ep = Endpoints(state["store"].data["endpoints"]).get("search_suggest")
    try:
        return state["client"].request(ep, params={"q": q})
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))


@app.get("/search/rank")
def search_rank():
    ep = Endpoints(state["store"].data["endpoints"]).get("search_rank")
    try:
        return _call("metadata", "rank", lambda: state["client"].request(ep))
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))


@app.get("/titles/{subject_id}")
def title_detail(subject_id: str, debug_raw: bool = False):
    ep = Endpoints(state["store"].data["endpoints"]).get("subject_get")
    try:
        res = _call("metadata", f"detail:{subject_id}",
                    lambda: state["client"].request(ep, params={"subjectId": subject_id}),
                    debug_raw)
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))
    return res


@app.get("/titles/{subject_id}/seasons")
def seasons(subject_id: str):
    ep = Endpoints(state["store"].data["endpoints"]).get("season_info")
    try:
        return _call("metadata", f"seasons:{subject_id}",
                     lambda: state["client"].request(ep, params={"subjectId": subject_id}))
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))


@app.get("/titles/{subject_id}/episodes")
def episodes(subject_id: str, season: int = 1, start: int = 1, end: int = 100):
    ep = Endpoints(state["store"].data["endpoints"]).get("season_info")
    params = {"subjectId": subject_id, "se": season,
              "startPosition": start, "endPosition": end, "pagerMode": 1}
    try:
        return _call("metadata", f"eps:{subject_id}:{season}:{start}:{end}",
                     lambda: state["client"].request(ep, params=params))
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))


def _resolve_season_episode(
    season: Optional[int], episode: Optional[int],
    se: Optional[int], ep: Optional[int]
) -> tuple[int, int, bool]:
    explicit_se = season if season is not None else se
    explicit_ep = episode if episode is not None else ep
    has_explicit = explicit_se is not None or explicit_ep is not None
    s = explicit_se if explicit_se is not None else 0
    e = explicit_ep if explicit_ep is not None else 0
    return s, e, has_explicit


def _h5_client() -> H5PlayClient:
    cli = state.get("h5_play")
    if cli is None:
        cli = H5PlayClient()
        state["h5_play"] = cli
    return cli


def _resolve_h5_detail_path(subject_id: str) -> str:
    try:
        get_ep = Endpoints(state["store"].data["endpoints"]).get("subject_get")
        get_res = _call(
            "metadata", f"detail:{subject_id}",
            lambda: state["client"].request(get_ep, params={"subjectId": subject_id})
        )
        dp = extract_detail_path(get_res)
        if dp:
            return dp
    except Exception as exc:
        log.debug("mobile detail_path lookup failed for %s: %s", subject_id, exc)
    try:
        return _h5_client().get_detail_path(subject_id)
    except Exception as exc:
        log.debug("H5 detail_path lookup failed for %s: %s", subject_id, exc)
        return ""


def _fetch_h5_play_streams(subject_id: str, s: int, e: int, has_explicit: bool) -> list[Dict[str, Any]]:
    dp = _resolve_h5_detail_path(subject_id)
    if not dp:
        return []
    pairs = [(s, e)] + ([(1, 1)] if not has_explicit and (s, e) == (0, 0) else [])
    for ps, pe in pairs:
        try:
            h5_res = _call(
                "stream", f"h5play:{subject_id}:{ps}:{pe}",
                lambda ps=ps, pe=pe: _h5_client().get_play_v2(
                    subject_id, season=ps, episode=pe, detail_path=dp
                ),
            )
            streams = normalize_streams(h5_res)
            if streams:
                return streams
        except Exception as exc:
            log.debug("H5 play/v2 fallback failed for %s (%s/%s): %s", subject_id, ps, pe, exc)
    return []


def _fetch_fallback_streams(
    subject_id: str, ep_def: Any, has_explicit: bool, s: int = 0, e: int = 0
) -> list[Dict[str, Any]]:
    streams = _fetch_h5_play_streams(subject_id, s, e, has_explicit)
    if streams:
        return streams

    if not has_explicit:
        try:
            res = _call(
                "stream", f"stream:{subject_id}:1:1",
                lambda: state["client"].request(ep_def, params={"subjectId": subject_id, "se": 1, "ep": 1})
            )
            streams = normalize_streams(res.get("data"))
        except Exception as exc:
            log.debug("fallback play_info 1/1 failed: %s", exc)

    if not streams:
        try:
            get_ep = Endpoints(state["store"].data["endpoints"]).get("subject_get")
            get_res = _call(
                "detail", f"detail:{subject_id}",
                lambda: state["client"].request(get_ep, params={"subjectId": subject_id})
            )
            streams = normalize_streams(get_res.get("data"))
        except Exception as exc:
            log.debug("fallback subject_get resourceDetectors failed: %s", exc)
    return streams


def _matches_resolution(st: Dict[str, Any], want: str) -> bool:
    resolutions = {str(r) for r in st.get("resolutions") or []}
    if want in resolutions:
        return True
    return str(st.get("max_resolution", "")).rstrip("pP") == want


def _filter_streams_by_resolution(
    streams: list[Dict[str, Any]], resolution: Optional[str]
) -> list[Dict[str, Any]]:
    if not resolution:
        return streams
    want = resolution.rstrip("pP")
    exact = [st for st in streams if _matches_resolution(st, want)]
    return exact if exact else streams


def _format_stream_alternatives(streams: list[Dict[str, Any]]) -> list[Dict[str, Any]]:
    return [
        {
            "url": st.get("url"),
            "kind": st.get("kind"),
            "resolutions": st.get("resolutions"),
            "max_resolution": st.get("max_resolution"),
            "size_mb": st.get("size_mb"),
            "cookie": st.get("cookie"),
            "bypassed_decoy": st.get("bypassed_decoy", False),
        }
        for st in streams
    ]


@app.get("/titles/{subject_id}/stream")
async def stream(request: Request, subject_id: str,
                 season: Optional[int] = None, episode: Optional[int] = None,
                 se: Optional[int] = None, ep: Optional[int] = None,
                 resolution: Optional[str] = None,
                 mode: Optional[str] = None, index: int = 0,
                 debug_raw: bool = False):
    s, e, has_explicit = _resolve_season_episode(season, episode, se, ep)
    ep_def = Endpoints(state["store"].data["endpoints"]).get("play_info")
    params = {"subjectId": subject_id, "se": s, "ep": e}
    try:
        res = _call("stream", f"stream:{subject_id}:{s}:{e}",
                    lambda: state["client"].request(ep_def, params=params), debug_raw)
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))

    if debug_raw:
        return res
    streams = normalize_streams(res.get("data"))
    if not streams:
        streams = _fetch_fallback_streams(subject_id, ep_def, has_explicit, s, e)
    if not streams:
        return _err(404, "NO_STREAMS_FOUND",
                    "no URLs found in play-info payload; inspect with ?debug_raw=true")

    streams = sorted(streams, key=lambda st: _res_num(st.get("max_resolution")), reverse=True)
    streams = _filter_streams_by_resolution(streams, resolution)
    chosen = streams[min(index, len(streams) - 1)]
    effective_mode = mode or settings().get("mode", "links")
    if effective_mode == "proxy":
        return await relay(chosen["url"], request, cookie=chosen.get("cookie"))
    return {
        "ok": True,
        "selected": chosen,
        "alternatives": _format_stream_alternatives(streams),
    }


def _extract_season_episode(
    season: Optional[int], episode: Optional[int],
    se: Optional[int], ep: Optional[int]
) -> tuple[Optional[int], Optional[int]]:
    s = season if season is not None else se
    e = episode if episode is not None else ep
    return s, e


def _build_download_params(
    subject_id: str, p: int, per_page: int, resolution: int,
    se_ep: tuple[Optional[int], Optional[int]]
) -> Dict[str, Any]:
    s, e = se_ep
    params: Dict[str, Any] = {
        "subjectId": subject_id, "page": p, "perPage": per_page,
        "all": 0, "startPosition": 1, "endPosition": per_page,
        "pagerMode": 0, "resolution": resolution,
    }
    if s is not None:
        params["se"] = s
        params["epFrom"] = e if e is not None else 1
        params["epTo"] = e if e is not None else per_page * p or per_page
    return params


def _fetch_download_pages(
    subject_id: str, page_range: range, per_page: int, resolution: int,
    se_ep: tuple[Optional[int], Optional[int]]
) -> tuple[list[Dict[str, Any]], Optional[int]]:
    ep_def = Endpoints(state["store"].data["endpoints"]).get("resource")
    items: list[Dict[str, Any]] = []
    last_upstream_code: Optional[int] = None
    for p in page_range:
        params = _build_download_params(subject_id, p, per_page, resolution, se_ep)
        res = state["client"].request(ep_def, params=params)
        last_upstream_code = res.get("upstream_code")
        data = res.get("data")
        lst = (data or {}).get("list") or [] if isinstance(data, dict) else []
        if not lst:
            break
        items.extend(lst)
    return items, last_upstream_code


def _filter_items_by_season_episode(
    items: list[Dict[str, Any]], s: Optional[int], e: Optional[int]
) -> list[Dict[str, Any]]:
    if s is None or e is None:
        return items
    return [
        it for it in items
        if str(it.get("se")) == str(s) and str(it.get("ep")) == str(e)
    ]


def _normalize_download_item(it: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    url = it.get("resourceLink")
    if not url or is_decoy_url(url):
        return None
    raw_size = it.get("size")
    size_mb = round(int(raw_size or 0) / 1e6, 1) if raw_size else None
    res = it.get("resolution")
    return {
        "se": it.get("se"),
        "ep": it.get("ep"),
        "episode": it.get("episode"),
        "title": it.get("title"),
        "resolution": f"{res}p" if res else None,
        "codec": it.get("codecName"),
        "size_mb": size_mb,
        "duration_seconds": it.get("duration"),
        "require_member_type": it.get("requireMemberType"),
        "signed_url": url,
        "source_url": it.get("sourceUrl"),
        "is_decoy": False,
        "bypassed_decoy": False,
    }


def _normalize_download_resources(items: list[Dict[str, Any]]) -> list[Dict[str, Any]]:
    resources: list[Dict[str, Any]] = []
    for it in items:
        entry = _normalize_download_item(it)
        if entry is not None:
            resources.append(entry)
    return resources


def _convert_stream_to_download_resource(
    st: Dict[str, Any], s: Optional[int], e: Optional[int]
) -> Dict[str, Any]:
    return {
        "se": s or 0,
        "ep": e or 0,
        "episode": e or 0,
        "title": st.get("episode_title") or (f"Episode {e}" if e else "Feature"),
        "resolution": st.get("max_resolution"),
        "codec": "hevc" if st.get("kind") == "dash" else "h264",
        "size_mb": st.get("size_mb"),
        "duration_seconds": st.get("duration_seconds"),
        "require_member_type": 0,
        "signed_url": st.get("url"),
        "cookie": st.get("cookie"),
        "kind": st.get("kind"),
        "source_url": st.get("url"),
        "is_decoy": False,
        "bypassed_decoy": st.get("bypassed_decoy", True),
    }


def _download_play_info_fallback(
    subject_id: str, s: Optional[int], e: Optional[int]
) -> list[Dict[str, Any]]:
    try:
        play_ep = Endpoints(state["store"].data["endpoints"]).get("play_info")
        p_res = state["client"].request(play_ep, params={"subjectId": subject_id, "se": s or 0, "ep": e or 0})
        streams = normalize_streams(p_res.get("data"))
        if not streams and s is None and e is None:
            p_res = state["client"].request(play_ep, params={"subjectId": subject_id, "se": 1, "ep": 1})
            streams = normalize_streams(p_res.get("data"))
        if not streams:
            streams = _fetch_h5_play_streams(
                subject_id, s or 0, e or 0, has_explicit=(s is not None or e is not None)
            )
        return [
            _convert_stream_to_download_resource(st, s, e)
            for st in streams
            if not is_decoy_url(st.get("url"))
        ]
    except Exception as exc:
        log.debug("download play_info fallback failed: %s", exc)
        return []


def _collect_detector_pairs(detectors: list[Any]) -> list[tuple[Dict[str, Any], str]]:
    pairs: list[tuple[Dict[str, Any], str]] = []
    for d in detectors:
        if not isinstance(d, dict):
            continue
        for r in d.get("resolutionList") or []:
            url = r.get("resourceLink") or r.get("downloadUrl")
            if url and not is_decoy_url(url):
                pairs.append((r, url))
    return pairs


def _format_resolution_label(raw_res: Any) -> str:
    res_val = str(raw_res or "720")
    return res_val if res_val.endswith("p") else f"{res_val}p"


def _format_resource_title(title: Any, e: Optional[int]) -> str:
    if title:
        return str(title)
    return f"Episode {e}" if e else "Feature"


def _calc_size_mb(raw_size: Any) -> Optional[float]:
    try:
        return round(int(raw_size or 0) / 1e6, 1) if raw_size else None
    except (TypeError, ValueError):
        return None


def _convert_detector_to_download_resource(
    r: Dict[str, Any], r_url: str, s: Optional[int], e: Optional[int]
) -> Dict[str, Any]:
    se_val = s if s is not None else 0
    ep_val = e if e is not None else 0
    codec_name = r.get("codecName")
    return {
        "se": se_val,
        "ep": ep_val,
        "episode": ep_val,
        "title": _format_resource_title(r.get("title"), e),
        "resolution": _format_resolution_label(r.get("resolution")),
        "codec": codec_name if codec_name else "hevc",
        "size_mb": _calc_size_mb(r.get("size")),
        "duration_seconds": r.get("duration"),
        "require_member_type": r.get("requireMemberType", 0),
        "signed_url": r_url,
        "cookie": None,
        "kind": "mp4",
        "source_url": r_url,
        "is_decoy": False,
        "bypassed_decoy": True,
    }


def _download_subject_get_fallback(
    subject_id: str, s: Optional[int], e: Optional[int]
) -> list[Dict[str, Any]]:
    try:
        get_ep = Endpoints(state["store"].data["endpoints"]).get("subject_get")
        get_res = state["client"].request(get_ep, params={"subjectId": subject_id})
        data = get_res.get("data") if isinstance(get_res, dict) else {}
        detectors = (data or {}).get("resourceDetectors") or []
        pairs = _collect_detector_pairs(detectors)
        return [_convert_detector_to_download_resource(r, url, s, e) for r, url in pairs]
    except Exception as exc:
        log.debug("download subject_get fallback failed: %s", exc)
        return []


def _resolve_download_resources(
    items: list[Dict[str, Any]], subject_id: str,
    s: Optional[int], e: Optional[int]
) -> list[Dict[str, Any]]:
    resources = _normalize_download_resources(items)
    if not resources:
        resources = _download_play_info_fallback(subject_id, s, e)
    if not resources:
        resources = _download_subject_get_fallback(subject_id, s, e)
    return resources


def _filter_and_sort_downloads(
    resources: list[Dict[str, Any]], min_resolution: int
) -> list[Dict[str, Any]]:
    clean = [r for r in resources if not is_decoy_url(r.get("signed_url"))]
    clean.sort(key=lambda r: _res_num(r.get("resolution")), reverse=True)
    if min_resolution:
        filtered = [r for r in clean if _res_num(r.get("resolution")) >= min_resolution]
        return filtered if filtered else clean
    return clean


@app.get("/titles/{subject_id}/download")
async def download(request: Request, subject_id: str,
                   season: Optional[int] = None, episode: Optional[int] = None,
                   se: Optional[int] = None, ep: Optional[int] = None,
                   page: int = 1, pages: int = 3, per_page: int = 10,
                   resolution: int = 0,
                   mode: Optional[str] = None, index: int = 0,
                   min_resolution: int = 0, debug_raw: bool = False):
    """Direct download resources.

    season/episode (or se/ep aliases) filter to one episode when both given.
    Aggregates `pages` upstream pages so the episode catalog is complete.
    """
    s, e = _extract_season_episode(season, episode, se, ep)

    try:
        items, upstream_code = _fetch_download_pages(
            subject_id, range(page, page + max(1, pages)),
            per_page, resolution, (s, e)
        )
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))

    items = _filter_items_by_season_episode(items, s, e)
    if debug_raw:
        return {"ok": True, "upstream_code": upstream_code,
                "count": len(items), "list": items}

    resources = _resolve_download_resources(items, subject_id, s, e)
    resources = _filter_and_sort_downloads(resources, min_resolution)
    if not resources:
        return _err(404, "NO_DOWNLOADS_FOUND",
                    "no resource links; try ?debug_raw=true to inspect payload")

    chosen = resources[min(index, len(resources) - 1)]
    effective_mode = mode or settings().get("mode", "links")
    if effective_mode == "proxy":
        return await relay(chosen["signed_url"], request, cookie=chosen.get("cookie"))
    return {"ok": True, "selected": chosen, "count": len(resources),
            "all": resources}


def _res_num(resolution) -> int:
    try:
        return int(str(resolution).rstrip("pP"))
    except (TypeError, ValueError):
        return 0


@app.get("/titles/{subject_id}/resources")
async def resources_alias(subject_id: str, request: Request,
                          season: Optional[int] = None, episode: Optional[int] = None,
                          se: Optional[int] = None, ep: Optional[int] = None,
                          page: int = 1, pages: int = 3, per_page: int = 10,
                          resolution: int = 0, index: int = 0, debug_raw: bool = False):
    """Explicit alias of /download for clarity."""
    return await download(request, subject_id, season=season, episode=episode,
                          se=se, ep=ep, page=page, pages=pages,
                          per_page=per_page, resolution=resolution,
                          index=index, debug_raw=debug_raw)


@app.get("/titles/{subject_id}/subtitles")
def subtitles(subject_id: str, season: int = 1, episode: int = 1):
    ep = Endpoints(state["store"].data["endpoints"]).get("ext_captions")
    try:
        res = state["client"].request(ep, params={"subjectId": subject_id,
                                                  "se": season, "ep": episode})
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))
    subs = normalize_subtitles(res.get("data"))
    if not subs:
        dp = _resolve_h5_detail_path(subject_id)
        if dp:
            try:
                dl = _h5_client().get_download(subject_id, season=season, episode=episode, detail_path=dp)
                subs = normalize_subtitles(dl.get("captions") or [])
            except Exception as exc:
                log.debug("H5 subtitles fallback failed for %s: %s", subject_id, exc)
    return {"ok": True, "subtitles": subs,
            "upstream_code": res.get("upstream_code")}


@app.get("/discover/tabs")
def discover_tabs(tab_id: int = 1, version: str = "0"):
    ep = Endpoints(state["store"].data["endpoints"]).get("tab_operating")
    try:
        return _call("metadata", f"tabs:{tab_id}:{version}",
                     lambda: state["client"].request(ep, params={"tabId": tab_id,
                                                                 "version": version}))
    except UpstreamAuthError as exc:
        return _err(502, "UPSTREAM_AUTH_REJECTED", str(exc))


@app.get("/proxy/media")
async def proxy_media(request: Request, url: str):
    """Byte-relay for media URLs (Range supported). Allowlist enforced."""
    return await relay(url, request)
