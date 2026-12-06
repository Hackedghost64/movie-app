"""Response normalizers.

Upstream BFF response schemas are not fully known without live captures, so
normalizers are deliberately defensive:

- best-effort field mapping for common shapes
- a generic recursive URL harvester for stream/download discovery that works
  even if the JSON shape drifts between app versions
- `debug_raw=true` on any route returns the untouched upstream payload

When you capture real responses (see logs/upstream.log), tighten these
mappings and add golden fixtures under tests/fixtures/.
"""
from __future__ import annotations

import base64
import json
import logging
import re
from typing import Any, Dict, Iterable, List, Optional, Tuple

logger = logging.getLogger(__name__)

VIDEOISH = re.compile(r"\.(mp4|m3u8|mpd|ts)(\?|$)", re.IGNORECASE)
URL_KEYS = re.compile(r"url|uri|link|src", re.IGNORECASE)

_ID_KEYS = ["id", "subjectId", "subject_id", "sid"]
_TITLE_KEYS = ["title", "name", "subjectName", "subject_name"]
_POSTER_KEYS = ["cover", "poster", "imageUrl", "verticalUrl", "image", "coverUrl", "thumbnail"]
_YEAR_KEYS = ["year", "releaseYear", "release_year", "releaseDate", "release_date"]
_RATING_KEYS = ["score", "rating", "doubanScore", "imdbScore", "imdbRatingValue"]
_TYPE_KEYS = ["subjectType", "subject_type", "type"]
_DESC_KEYS = ["description", "introduce", "synopsis", "desc"]


def _first(d: Dict[str, Any], keys: Iterable[str], default: Any = None) -> Any:
    for k in keys:
        v = d.get(k)
        if v not in (None, ""):
            return v
    return default


def _extract_poster(poster_raw: Any) -> Any:
    if not isinstance(poster_raw, dict):
        return poster_raw
    return poster_raw.get("url") or poster_raw.get("imageUrl") or str(poster_raw)


def _extract_year(item: Dict[str, Any]) -> Optional[str]:
    year_raw = _first(item, _YEAR_KEYS)
    return str(year_raw)[:4] if year_raw else None


def normalize_title_item(item: Dict[str, Any]) -> Dict[str, Any]:
    if not isinstance(item, dict):
        return {"value": item}
    poster = _extract_poster(_first(item, _POSTER_KEYS))
    year = _extract_year(item)
    rating_raw = _first(item, _RATING_KEYS)
    rating = str(rating_raw) if rating_raw is not None else None

    out = {
        "id": str(_first(item, _ID_KEYS, "")),
        "title": _first(item, _TITLE_KEYS),
        "poster": poster,
        "year": year,
        "rating": rating,
        "type": _first(item, _TYPE_KEYS),
        "description": _first(item, _DESC_KEYS),
    }
    excluded = set(_ID_KEYS + _TITLE_KEYS + _POSTER_KEYS + _DESC_KEYS)
    extras = {k: v for k, v in item.items() if k not in excluded}
    if extras:
        out["extra"] = extras
    return out


def find_lists(data: Any) -> List[List[Dict[str, Any]]]:
    """Recursively find lists-of-dicts that look like result collections."""
    found: List[List[Dict[str, Any]]] = []

    def walk(node: Any) -> None:
        if isinstance(node, list):
            dicts = [x for x in node if isinstance(x, dict)]
            if dicts and len(dicts) >= max(1, len(node) // 2):
                found.append(dicts)
            for x in node[:50]:
                walk(x)
        elif isinstance(node, dict):
            for v in node.values():
                walk(v)

    walk(data)
    return found


_ADULT_SUBSTRINGS = (
    "erotic", "aiadult", "18+", "hentai", "porn", "nsfw", "onlyfans", "softcore",
    "creampie", "bareback", "pegging", "femdom", "futa", "nudist",
    "brazzers", "pornhub", "xvideos", "xnxx",
    "سكس", "نيك", "محارم", "طيز", "ميلف", "母狗", "调教", "无码",
)
_ADULT_WORD_RE = re.compile(
    r"\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|"
    r"sluts?|pussy|cock|dick|fuck(?:ed|ing)?|bbc)\b",
    re.IGNORECASE,
)


def _is_safe_cinema_subject(subj: Dict[str, Any]) -> bool:
    if not isinstance(subj, dict):
        return False
    stype = subj.get("subjectType") or subj.get("type")
    if stype in (5, 6, 7, 9):
        return False
    extra = subj.get("extra") if isinstance(subj.get("extra"), dict) else {}
    restrict_kid = subj.get("restrictKid") if subj.get("restrictKid") is not None else extra.get("restrictKid")
    if restrict_kid in (1, "1", True):
        return False
    if subj.get("isAdult") == 1 or subj.get("adult") is True:
        return False
    restrict_level = str(subj.get("restrictLevel") or extra.get("restrictLevel") or "").lower()
    if any(tok in restrict_level for tok in ("18", "adult", "nsfw", "r18")):
        return False
    title = str(subj.get("title") or subj.get("name") or "")
    genre = str(subj.get("genre") or extra.get("genre") or "")
    corner = str(subj.get("corner") or extra.get("corner") or "")
    desc = str(subj.get("description") or subj.get("desc") or "")
    meta = f"{title} {genre} {corner}".lower()
    desc_l = desc.lower()
    if any(k in meta or k in desc_l for k in _ADULT_SUBSTRINGS):
        return False
    if _ADULT_WORD_RE.search(meta) or _ADULT_WORD_RE.search(desc_l):
        return False
    return True


def _extract_section_subjects(items_list: list[Any]) -> list[Dict[str, Any]]:
    items: list[Dict[str, Any]] = []
    seen_ids: set[str] = set()
    for section in items_list:
        if not isinstance(section, dict):
            continue
        subjects = section.get("subjects")
        if not isinstance(subjects, list):
            continue
        for subj in subjects:
            if not _is_safe_cinema_subject(subj):
                continue
            norm = normalize_title_item(subj)
            sid = norm.get("id")
            if sid and sid not in seen_ids:
                seen_ids.add(sid)
                items.append(norm)
    return items


def _fallback_search_items(payload: Any) -> list[Dict[str, Any]]:
    lists = find_lists(payload)
    for lst in lists:
        scored = [normalize_title_item(i) for i in lst if _is_safe_cinema_subject(i)]
        if scored and (scored[0].get("title") or scored[0].get("id")):
            return scored
    return []


def _extract_total(payload: Any) -> Optional[int]:
    if not isinstance(payload, dict):
        return None
    for k in ("total", "totalCount", "count"):
        val = payload.get(k)
        if isinstance(val, int):
            return val
    return None


def normalize_search(payload: Any) -> Dict[str, Any]:
    data_node = payload.get("data") if isinstance(payload, dict) else payload
    items: list[Dict[str, Any]] = []
    if isinstance(data_node, dict):
        sections = data_node.get("results") or data_node.get("items")
        if isinstance(sections, list):
            items = _extract_section_subjects(sections)

    if not items:
        items = _fallback_search_items(payload)

    total = _extract_total(payload)
    return {"results": items, "count": len(items), "total": total}


def _is_url_hit(url: str, path: str, require_media_ext: bool) -> bool:
    media_hit = bool(VIDEOISH.search(url))
    if require_media_ext:
        return media_hit
    key_hit = bool(URL_KEYS.search(path.rsplit(".", 1)[-1]))
    return key_hit or media_hit


def _child_path(parent: str, key: str | int) -> str:
    if isinstance(key, int):
        return f"{parent}[{key}]"
    return f"{parent}.{key}" if parent else str(key)


def _expand_node(curr: Any, path: str) -> list[Tuple[Any, str]]:
    if isinstance(curr, dict):
        return [(v, _child_path(path, k)) for k, v in curr.items()]
    if isinstance(curr, list):
        return [(v, _child_path(path, i)) for i, v in enumerate(curr[:200])]
    return []


def _traverse_url_nodes(root: Any, root_path: str) -> list[Tuple[str, str]]:
    results: list[Tuple[str, str]] = []
    to_visit: list[Tuple[Any, str]] = [(root, root_path)]
    while to_visit:
        curr, path = to_visit.pop(0)
        if isinstance(curr, str):
            if curr.startswith(("http://", "https://")):
                results.append((path, curr))
            continue
        to_visit.extend(_expand_node(curr, path))
    return results


def _filter_and_dedupe_urls(
    raw_urls: list[Tuple[str, str]], require_media_ext: bool
) -> List[Dict[str, str]]:
    seen: set[str] = set()
    out: List[Dict[str, str]] = []
    for path, url in raw_urls:
        if url in seen:
            continue
        if _is_url_hit(url, path, require_media_ext):
            seen.add(url)
            out.append({"key_path": path, "url": url})
    return out


def harvest_urls(node: Any, parent_key: str = "",
                 require_media_ext: bool = False) -> List[Dict[str, str]]:
    """Walk arbitrary JSON and pull out URL-ish strings with their key paths."""
    raw_urls = _traverse_url_nodes(node, parent_key)
    return _filter_and_dedupe_urls(raw_urls, require_media_ext)


def guess_resolution(url: str, context: Dict[str, Any]) -> str:
    blob = url.lower() + json_blob(context)
    for tag in ("1080", "720", "480", "360", "240"):
        if tag in blob:
            return f"{tag}p"
    m = re.search(r"(\d{3,4})p", blob)
    return f"{m.group(1)}p" if m else "unknown"


def json_blob(o: Any) -> str:
    try:
        return json.dumps(o).lower()
    except (TypeError, ValueError) as exc:
        logger.debug("json_blob serialization failed: %s", exc)
        return ""


DECOY_URL_PATTERNS = (
    "b164fbfb4347792950bdfbfb563d39d9",
    "80da52722ee7de7a4303290af6783424",
    "/other/",
    "macdn.aoneroom.com",
    "/upgrade/",
    "/notice/",
    "ailok.pe/info/",
)

DECOY_REGEX = re.compile(r"/other/(\d{4}/\d{2}/\d{2}/|.*\.mp4)", re.IGNORECASE)


def is_decoy_url(
    url: str | None, *, duration: Any = None, size: Any = None
) -> bool:
    """Detect upstream honeypot / decoy update announcement video URLs."""
    if not url:
        return False
    u = str(url).lower()
    if any(pat in u for pat in DECOY_URL_PATTERNS) or bool(DECOY_REGEX.search(u)):
        return True
    if "aoneroom.com" in u and ".mp4" in u:
        try:
            dur = int(duration or 0)
            sz = int(size or 0)
            if 0 < dur <= 35 and 0 < sz <= 2_500_000:
                return True
        except (TypeError, ValueError):
            pass
    return False


_RESOURCE_REGEX = re.compile(r'"Resource"\s*:\s*"([^"]+)"')


def _decode_b64(b64_str: str) -> str:
    s = b64_str.strip().replace("-", "+").replace("~", "/").replace("_", "/")
    s += "=" * (-len(s) % 4)
    return base64.b64decode(s).decode("utf-8", "ignore")


def _format_stream_url(base_url: str) -> Tuple[str, Optional[str]]:
    if "/hls/" in base_url:
        target = base_url if base_url.endswith(".m3u8") else base_url.rstrip("/") + "/local.m3u8"
        return target, "hls"
    if "/dash/" in base_url:
        target = base_url if base_url.endswith(".mpd") else base_url.rstrip("/") + "/index_web.mpd"
        return target, "dash"
    return base_url, None


def _parse_cloudfront_cookie(part: str) -> Optional[Tuple[str, Optional[str]]]:
    if not part.startswith("CloudFront-Policy="):
        return None
    b64 = part.split("=", 1)[1]
    try:
        raw = _decode_b64(b64)
        m = _RESOURCE_REGEX.search(raw)
        if m:
            base_url = m.group(1).rstrip("*")
            return _format_stream_url(base_url)
    except Exception as exc:
        logger.debug("Failed to decode CloudFront-Policy cookie: %s", exc)
    return None


def _extract_edge_cache_prefix(sub: str) -> Optional[Tuple[str, Optional[str]]]:
    if "urlprefix=" not in sub:
        return None
    b64 = sub.split("urlprefix=", 1)[1]
    try:
        prefix = _decode_b64(b64).strip()
        if prefix.startswith(("http://", "https://")):
            return _format_stream_url(prefix)
    except Exception as exc:
        logger.debug("Failed to decode Edge Cache urlprefix: %s", exc)
    return None


def _parse_edge_cache_cookie(part: str) -> Optional[Tuple[str, Optional[str]]]:
    if "Edge-Cache-Cookie" not in part and "urlprefix=" not in part:
        return None
    subparts = part.split(":") if ":" in part else [part]
    for sub in subparts:
        candidate = _extract_edge_cache_prefix(sub.strip())
        if candidate is not None:
            return candidate
    return None


def extract_stream_from_cookie(sign_cookie: str | None) -> Tuple[Optional[str], Optional[str]]:
    """Extract true CDN media URL and format kind ('hls'|'dash') from signed cookies.

    Handles both:
    1. AWS CloudFront signed cookies: CloudFront-Policy=<base64 JSON statement>
    2. Edge Cache signed cookies: Edge-Cache-Cookie=...urlprefix=<base64 url prefix>...
    """
    if not sign_cookie:
        return None, None

    for part in sign_cookie.split(";"):
        cleaned = part.strip()
        cf_result = _parse_cloudfront_cookie(cleaned)
        if cf_result is not None:
            return cf_result

        ec_result = _parse_edge_cache_cookie(cleaned)
        if ec_result is not None:
            return ec_result

    return None, None


def _clean_cookie(raw: Any) -> Optional[str]:
    """signCookie arrives as 'K1=V1;K2=V2;K3=V3;' (trailing ';')."""
    if not raw:
        return None
    parts = [p.strip() for p in str(raw).split(";") if p.strip()]
    return "; ".join(parts) if parts else None


def _calc_size_mb(raw_size: Any) -> Optional[float]:
    try:
        return round(int(raw_size or 0) / 1e6, 1)
    except (TypeError, ValueError):
        return None


def _deduce_stream_kind(fmt_raw: Any, deduced_kind: Optional[str]) -> str:
    fmt = str(fmt_raw or "").upper()
    if fmt == "DASH":
        return "dash"
    if fmt == "HLS":
        return "hls"
    return deduced_kind or fmt.lower()


def _resolve_stream_source(
    s: Dict[str, Any]
) -> Tuple[Optional[str], str, bool, Optional[str]]:
    raw_url = s.get("url")
    cookie = _clean_cookie(s.get("signCookie"))
    real_url, deduced_kind = extract_stream_from_cookie(cookie)
    is_decoy = is_decoy_url(raw_url, duration=s.get("duration"), size=s.get("size"))

    if real_url and (is_decoy or not raw_url):
        return real_url, (deduced_kind or "hls"), True, cookie
    if is_decoy:
        return raw_url, "mp4", False, cookie

    kind = _deduce_stream_kind(s.get("format"), deduced_kind)
    return raw_url, kind, False, cookie


def _build_stream_entry(
    s: Dict[str, Any], url: str, kind: str, bypassed: bool, cookie: Optional[str]
) -> Dict[str, Any]:
    res_list = [r.strip() for r in str(s.get("resolutions") or "").split(",") if r.strip().isdigit()]
    max_res = (
        f"{max(map(int, res_list))}p"
        if res_list
        else (f"{s.get('resolutions')}p" if s.get("resolutions") else None)
    )
    size_mb = _calc_size_mb(s.get("size"))
    return {
        "url": url,
        "kind": kind,
        "resolutions": res_list,
        "max_resolution": max_res,
        "size_mb": size_mb,
        "duration_seconds": s.get("duration"),
        "cookie": cookie,
        "episode_title": s.get("title"),
        "source_key": "streams[]",
        "bypassed_decoy": bypassed,
    }


def _normalize_raw_streams(raw_streams: list[Any]) -> list[Dict[str, Any]]:
    out: list[Dict[str, Any]] = []
    seen: set[str] = set()
    for s in raw_streams:
        if not isinstance(s, dict):
            continue
        url, kind, bypassed, cookie = _resolve_stream_source(s)
        if not url or url in seen:
            continue
        if is_decoy_url(s.get("url"), duration=s.get("duration"), size=s.get("size")) and not bypassed:
            continue
        seen.add(url)
        out.append(_build_stream_entry(s, url, kind, bypassed, cookie))
    return out


def _build_detector_entry(r: Dict[str, Any], r_url: str) -> Dict[str, Any]:
    res = str(r.get("resolution") or "720")
    max_res = f"{res}p" if not res.endswith("p") else res
    low_url = r_url.lower()
    kind = "hls" if ".m3u8" in low_url else ("dash" if ".mpd" in low_url else "mp4")
    return {
        "url": r_url,
        "kind": kind,
        "resolutions": [res.rstrip("pP")],
        "max_resolution": max_res,
        "size_mb": _calc_size_mb(r.get("size")) if r.get("size") else None,
        "duration_seconds": r.get("duration"),
        "cookie": None,
        "episode_title": r.get("title"),
        "source_key": "resourceDetectors[]",
        "bypassed_decoy": True,
    }


def _extract_detector_candidates(d: Dict[str, Any]) -> list[Tuple[Dict[str, Any], str]]:
    res_list = d.get("resolutionList")
    if not isinstance(res_list, list):
        return []
    candidates: list[Tuple[Dict[str, Any], str]] = []
    for r in res_list:
        if isinstance(r, dict):
            url = r.get("resourceLink") or r.get("downloadUrl")
            if url:
                candidates.append((r, url))
    return candidates


def _normalize_resource_detectors(payload: Dict[str, Any]) -> list[Dict[str, Any]]:
    detectors = payload.get("resourceDetectors")
    if not isinstance(detectors, list):
        return []
    out: list[Dict[str, Any]] = []
    seen: set[str] = set()
    for d in detectors:
        if not isinstance(d, dict):
            continue
        for r, r_url in _extract_detector_candidates(d):
            if not is_decoy_url(r_url) and r_url not in seen:
                seen.add(r_url)
                out.append(_build_detector_entry(r, r_url))
    return out


def _build_harvest_stream_entry(h: Dict[str, str], payload: Any) -> Dict[str, Any]:
    url = h["url"]
    low = url.lower()
    kind = "hls" if ".m3u8" in low else ("dash" if ".mpd" in low else "progressive")
    return {
        "url": url,
        "kind": kind,
        "resolutions": [],
        "max_resolution": guess_resolution(url, payload),
        "size_mb": None,
        "duration_seconds": None,
        "source_key": h["key_path"],
        "bypassed_decoy": False,
    }


def _harvest_fallback_streams(payload: Any) -> list[Dict[str, Any]]:
    out: list[Dict[str, Any]] = []
    for h in harvest_urls(payload, require_media_ext=True):
        if not is_decoy_url(h["url"]):
            out.append(_build_harvest_stream_entry(h, payload))
    return out


def _unwrap_payload(payload: Any) -> Any:
    if isinstance(payload, dict) and isinstance(payload.get("data"), dict):
        return payload["data"]
    return payload


def normalize_streams(play_payload: Any) -> List[Dict[str, Any]]:
    """Map upstream play-info `streams[]` (verified schema):
    {format: HLS|DASH, url, resolutions: "1080,720,480", size, duration, ...}.
    Automatically recovers genuine media URLs when upstream serves an update decoy.
    Falls back to generic harvester if the schema drifts."""
    payload = _unwrap_payload(play_payload)
    if isinstance(payload, dict) and isinstance(payload.get("streams"), list):
        out = _normalize_raw_streams(payload["streams"])
        if out:
            return out

    if isinstance(payload, dict) and payload.get("resourceDetectors"):
        out = _normalize_resource_detectors(payload)
        if out:
            return out

    return _harvest_fallback_streams(payload)


def _extract_episodes_hint(payload: Any) -> list[Dict[str, Any]]:
    episodes_hint: list[Dict[str, Any]] = []
    for lst in find_lists(payload):
        for item in lst:
            if len(episodes_hint) >= 500:
                return episodes_hint
            ep = _first(item, ["episode", "ep", "epNum", "number"])
            if ep is not None:
                scalar_items = {k: v for k, v in item.items() if isinstance(v, (str, int))}
                episodes_hint.append({"episode": ep, **scalar_items})
    return episodes_hint


def normalize_downloads(resource_payload: Any) -> Dict[str, Any]:
    payload = _unwrap_payload(resource_payload)
    urls = harvest_urls(payload, require_media_ext=False)
    downloads = [{
        "url": h["url"],
        "source_key": h["key_path"],
        "resolution": guess_resolution(h["url"], payload),
    } for h in urls]
    episodes_hint = _extract_episodes_hint(payload)
    return {"downloads": downloads, "episodes_raw": episodes_hint}


def normalize_subtitles(captions_payload: Any) -> List[Dict[str, Any]]:
    payload = captions_payload.get("data") if (isinstance(captions_payload, dict) and "data" in captions_payload) else captions_payload
    subs: list[Dict[str, Any]] = []
    for lst in find_lists(payload):
        for item in lst:
            lang = _first(item, ["lanName", "language", "lang", "languageName", "name", "lan"])
            url = _first(item, ["url", "fileUrl", "subtitleUrl", "path"])
            if url and not url.endswith((".mp4", ".m3u8", ".mpd", ".ts")):
                subs.append({"language": lang, "url": url})
    return subs
