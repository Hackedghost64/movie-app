#!/usr/bin/env python3
"""Screenplay CLI — anime-cli style movie & series streaming, search, and resumable batch downloads."""
from __future__ import annotations

import argparse
import json
import logging
import os
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

BASE_DIR = os.path.dirname(os.path.realpath(__file__))
if BASE_DIR not in sys.path:
    sys.path.insert(0, BASE_DIR)

from downloader import (
    DEFAULT_USER_AGENT,
    DownloadError,
    ResumableDownloader,
    format_download_path,
)
from moviebox_client import MovieBoxClient

logger = logging.getLogger(__name__)

APP_VERSION = "2.0.0"
STATE_DIR = Path.home() / ".screenplay"
LEGACY_STATE_DIR = Path.home() / ".mbx"
HISTORY_FILE = STATE_DIR / "history.json"
DEFAULT_DOWNLOAD_DIR = Path.cwd() / "downloads"

C_RESET = "\033[0m"
C_BOLD = "\033[1m"
C_DIM = "\033[2m"
C_CRIMSON = "\033[38;2;229;9;20m"
C_CYAN = "\033[36m"
C_GREEN = "\033[32m"
C_YELLOW = "\033[33m"
C_ORANGE = "\033[38;2;232;184;75m"
C_GOLD = "\033[38;2;232;184;75m"
C_RED = "\033[31m"


def banner() -> None:
    print(
        f"""
{C_CRIMSON}{C_BOLD}  ███████╗ ██████╗██████╗ ███████╗███████╗███╗   ██╗██████╗ ██╗      █████╗ ██╗   ██╗
  ██╔════╝██╔════╝██╔══██╗██╔════╝██╔════╝████╗  ██║██╔══██╗██║     ██╔══██╗╚██╗ ██╔╝
  ███████╗██║     ██████╔╝█████╗  █████╗  ██╔██╗ ██║██████╔╝██║     ███████║ ╚████╔╝
  ╚════██║██║     ██╔══██╗██╔══╝  ██╔══╝  ██║╚██╗██║██╔═══╝ ██║     ██╔══██║  ╚██╔╝
  ███████║╚██████╗██║  ██║███████╗███████╗██║ ╚████║██║     ███████╗██║  ██║   ██║
  ╚══════╝ ╚═════╝╚═╝  ╚═╝╚══════╝╚══════╝╚═╝  ╚═══╝╚═╝     ╚══════╝╚═╝  ╚═╝   ╚═╝{C_RESET}
    {C_GOLD}Screenplay v{APP_VERSION}{C_RESET} {C_DIM}· Direct REST API · 1080p Streaming · Clean Search · Zero-Config{C_RESET}
"""
    )


def fzf_select(
    options: List[str],
    prompt: str = "Select > ",
    preview_cmd: Optional[str] = None,
) -> Optional[int]:
    """Interactively select an option using fzf, or fallback to clean numeric prompt."""
    if not options:
        return None

    if shutil.which("fzf"):
        cmd = ["fzf", "--ansi", f"--prompt={prompt}", "--reverse", "--height=45%", "--cycle"]
        if preview_cmd:
            cmd.extend(["--preview", preview_cmd])
        try:
            proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
            out, _ = proc.communicate(input="\n".join(options))
            if proc.returncode == 0 and out.strip():
                selected = out.strip()
                if selected in options:
                    return options.index(selected)
            return None
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            logger.debug("fzf_select failed (%s); falling back to numeric prompt", exc)

    print(f"\n{C_BOLD}{prompt}{C_RESET}")
    display_limit = min(len(options), 25)
    for i, opt in enumerate(options[:display_limit], 1):
        print(f"  {C_CYAN}[{i:2d}]{C_RESET} {opt}")
    try:
        choice = input(f"\n{C_ORANGE}Enter number (1-{display_limit}): {C_RESET}").strip()
        if choice.isdigit():
            idx = int(choice) - 1
            if 0 <= idx < len(options):
                return idx
    except (KeyboardInterrupt, EOFError):
        pass
    return None


def parse_range_selection(raw: str, max_count: int) -> List[int]:
    """Parse range strings like '1-12', '1,3,5', or 'all' into 0-indexed sorted integers."""
    if max_count <= 0 or not raw:
        return []
    cleaned = raw.strip().lower()
    if not cleaned:
        return []
    if cleaned in ("all", "*"):
        return list(range(max_count))

    indices = set()
    for part in (p.strip() for p in cleaned.split(",") if p.strip()):
        if "-" in part:
            bounds = part.split("-")
            if len(bounds) == 2 and bounds[0].strip().isdigit() and bounds[1].strip().isdigit():
                start = max(1, int(bounds[0].strip()))
                end = min(max_count, int(bounds[1].strip()))
                if start <= end:
                    for n in range(start, end + 1):
                        indices.add(n - 1)
        elif part.isdigit():
            val = int(part)
            if 1 <= val <= max_count:
                indices.add(val - 1)
    return sorted(indices)


def fzf_multi_select(
    options: List[str],
    prompt: str = "Select (TAB to pick multiple, Enter to confirm) > ",
) -> List[int]:
    """Interactively select multiple options using fzf -m, or fallback to range/number input."""
    if not options:
        return []

    if shutil.which("fzf"):
        cmd = [
            "fzf", "-m", "--ansi", f"--prompt={prompt}",
            "--reverse", "--height=50%", "--cycle",
            "--header=TAB: select/deselect | Shift-TAB: toggle all | Enter: confirm selection",
        ]
        try:
            proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
            out, _ = proc.communicate(input="\n".join(options))
            if proc.returncode != 0 or not out.strip():
                return []
            selected_lines = [line.strip() for line in out.strip().splitlines() if line.strip()]
            option_index = {opt: idx for idx, opt in enumerate(options)}
            return sorted({option_index[s] for s in selected_lines if s in option_index})
        except (OSError, subprocess.SubprocessError) as exc:
            logger.debug("fzf_multi_select failed (%s); falling back to range prompt", exc)

    print(f"\n{C_BOLD}{prompt}{C_RESET}")
    print(f"{C_DIM}Tip: Enter numbers or ranges like '1-12', '1,3,5', or 'all'{C_RESET}\n")
    for i, opt in enumerate(options, 1):
        print(f"  {C_CYAN}[{i:2d}]{C_RESET} {opt}")
    try:
        raw = input(f"\n{C_ORANGE}Enter selection: {C_RESET}").strip()
        return parse_range_selection(raw, len(options))
    except (KeyboardInterrupt, EOFError):
        return []


# -----------------------------------------------------------------------------
# Payload helpers (uses wrapper.moviebox_wrapper.translate when available)
# -----------------------------------------------------------------------------
def _is_safe_cinema_subject(obj: Dict[str, Any]) -> bool:
    try:
        from wrapper.moviebox_wrapper.translate import _is_safe_cinema_subject as wrapper_safe
        return wrapper_safe(obj)
    except Exception:
        pass
    import re
    stype = obj.get("subjectType") or obj.get("type")
    if stype in (5, 6, 7, 9):
        return False
    extra = obj.get("extra") if isinstance(obj.get("extra"), dict) else {}
    restrict_kid = obj.get("restrictKid") if obj.get("restrictKid") is not None else extra.get("restrictKid")
    if restrict_kid in (1, "1", True):
        return False
    if obj.get("isAdult") == 1 or obj.get("adult") is True:
        return False
    title = str(obj.get("title") or obj.get("name") or "")
    genre = str(obj.get("genre") or extra.get("genre") or "")
    corner = str(obj.get("corner") or extra.get("corner") or "")
    desc = str(obj.get("description") or obj.get("desc") or "")
    meta = f"{title} {genre} {corner}".lower()
    desc_l = desc.lower()
    bad_sub = (
        "erotic", "aiadult", "18+", "hentai", "porn", "nsfw", "onlyfans", "softcore",
        "creampie", "bareback", "pegging", "femdom", "futa", "nudist",
        "brazzers", "pornhub", "xvideos", "xnxx",
        "سكس", "نيك", "محارم", "طيز", "ميلف", "母狗", "调教", "无码",
    )
    if any(k in meta or k in desc_l for k in bad_sub):
        return False
    if re.search(
        r"\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|"
        r"sluts?|pussy|cock|dick|fuck(?:ed|ing)?|bbc)\b",
        f"{meta} {desc_l}",
        re.IGNORECASE,
    ):
        return False
    return True


def _extract_detail_path(obj: Dict[str, Any]) -> str:
    dp = str(obj.get("detailPath") or "").strip()
    if dp:
        return dp
    extra = obj.get("extra") if isinstance(obj.get("extra"), dict) else {}
    durl = str(obj.get("detailUrl") or extra.get("detailUrl") or extra.get("detailPath") or "")
    if "/detail/" in durl:
        return durl.split("/detail/", 1)[1].split("?", 1)[0].strip("/")
    return ""


def _extract_search_items(payload: Dict[str, Any], query: str = "") -> List[Dict[str, Any]]:
    try:
        from wrapper.moviebox_wrapper.translate import normalize_search
        raw_res = normalize_search(payload, query=query).get("results", [])
        out: List[Dict[str, Any]] = []
        for it in raw_res:
            if _is_safe_cinema_subject(it):
                item = dict(it)
                dp = _extract_detail_path(item)
                if dp:
                    item["detailPath"] = dp
                out.append(item)
        return out
    except Exception:
        pass

    data = payload.get("data") if isinstance(payload, dict) else {}
    items: List[Dict[str, Any]] = []
    raw_sections = data.get("results") or data.get("items") if isinstance(data, dict) else None
    if isinstance(raw_sections, list):
        for section in raw_sections:
            if not isinstance(section, dict):
                continue
            subjects = section.get("subjects") if isinstance(section.get("subjects"), list) else [section]
            for s in subjects:
                if isinstance(s, dict) and (s.get("subjectId") or s.get("id")) and _is_safe_cinema_subject(s):
                    items.append({
                        "id": str(s.get("subjectId") or s.get("id") or ""),
                        "title": s.get("title") or s.get("name") or "Untitled",
                        "year": str(s.get("releaseDate") or s.get("year") or "")[:4] or None,
                        "type": s.get("subjectType"),
                        "rating": s.get("imdbRatingValue") or s.get("imdbRate") or s.get("score"),
                        "detailPath": _extract_detail_path(s),
                    })
    return items


def _sort_streams_desc(streams: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    def _res_val(st: Dict[str, Any]) -> int:
        raw = str(st.get("max_resolution") or "").rstrip("pP")
        return int(raw) if raw.isdigit() else 0

    return sorted(streams, key=_res_val, reverse=True)


def _extract_streams(play_payload: Dict[str, Any]) -> List[Dict[str, Any]]:
    try:
        from wrapper.moviebox_wrapper.translate import normalize_streams
        out = normalize_streams(play_payload)
        if out:
            return _sort_streams_desc(out)
    except Exception:
        pass

    data = play_payload.get("data") if isinstance(play_payload, dict) else {}
    raw_streams = data.get("streams", []) if isinstance(data, dict) else []
    out: List[Dict[str, Any]] = []
    for s in raw_streams:
        if not isinstance(s, dict) or not s.get("url"):
            continue
        url = str(s["url"])
        low = url.lower()
        has_cookie = bool(s.get("signCookie"))
        if not has_cookie and any(p in low for p in ("80da52722ee7de7a4303290af6783424", "b164fbfb4347792950bdfbfb563d39d9", "/other/", "macdn.aoneroom.com")):
            continue
        res_str = str(s.get("resolutions") or "")
        nums = [int(r.strip()) for r in res_str.split(",") if r.strip().isdigit()]
        max_res = f"{max(nums)}p" if nums else None
        out.append({
            "url": url,
            "kind": str(s.get("format") or "mp4").lower(),
            "max_resolution": max_res,
            "cookie": s.get("signCookie"),
        })
    return _sort_streams_desc(out)


def _extract_seasons(season_payload: Dict[str, Any]) -> List[Dict[str, Any]]:
    data = season_payload.get("data") if isinstance(season_payload, dict) else {}
    seasons = data.get("seasons") if isinstance(data, dict) else None
    if isinstance(seasons, list):
        return [s for s in seasons if isinstance(s, dict)]
    return []


def _build_episode_list(season_obj: Dict[str, Any], season_num: int) -> List[Dict[str, Any]]:
    max_ep = int(season_obj.get("maxEp") or season_obj.get("episodeCount") or 1)
    episodes_raw = season_obj.get("episodes")
    if isinstance(episodes_raw, list) and episodes_raw:
        out: List[Dict[str, Any]] = []
        for idx, ep in enumerate(episodes_raw, 1):
            if isinstance(ep, dict):
                ep_num = int(ep.get("ep") or ep.get("episode") or idx)
                out.append({
                    "season": season_num,
                    "episode": ep_num,
                    "title": ep.get("title") or f"Episode {ep_num}",
                })
        return out
    return [
        {"season": season_num, "episode": ep_num, "title": f"Episode {ep_num}"}
        for ep_num in range(1, max_ep + 1)
    ]


# -----------------------------------------------------------------------------
# Local History & Player helpers
# -----------------------------------------------------------------------------
def load_history(history_file: Path = HISTORY_FILE) -> Dict[str, Any]:
    if not history_file.exists():
        return {}
    try:
        return json.loads(history_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}


def save_history(entry: Dict[str, Any], history_file: Path = HISTORY_FILE) -> None:
    history_file.parent.mkdir(parents=True, exist_ok=True)
    history_file.write_text(json.dumps(entry, indent=2), encoding="utf-8")


def detect_player(override: Optional[str] = None) -> Optional[str]:
    candidates = [override] if override else ["mpv", "vlc", "ffplay"]
    for name in candidates:
        if name and shutil.which(name):
            return name
    return None


def launch_player(
    url: str,
    title: str,
    cookie: Optional[str] = None,
    player_override: Optional[str] = None,
) -> int:
    player = detect_player(player_override)
    if not player:
        print(f"{C_RED}No media player found (tried mpv, vlc, ffplay).{C_RESET}")
        print(f"{C_DIM}Stream URL: {url}{C_RESET}")
        return 1

    if player == "mpv":
        cmd = [
            "mpv",
            f"--force-media-title={title}",
            "--referrer=https://officialmoviebox.com/",
            f"--user-agent={DEFAULT_USER_AGENT}",
        ]
        if cookie:
            cmd.append(f"--http-header-fields=Cookie: {cookie}")
        cmd.append(url)
    elif player == "vlc":
        cmd = [
            "vlc",
            f"--meta-title={title}",
            "--http-referrer=https://officialmoviebox.com/",
            f":http-user-agent={DEFAULT_USER_AGENT}",
            url,
        ]
    else:
        cmd = [player, url]

    print(f"{C_GREEN}▶ Launching {player} for {title}...{C_RESET}")
    return subprocess.run(cmd).returncode


# -----------------------------------------------------------------------------
# Batch Download
# -----------------------------------------------------------------------------
def run_batch_download(
    client: MovieBoxClient,
    subject_id: str,
    title: str,
    episodes: List[Dict[str, Any]],
    download_indices: List[int],
    *,
    year: Optional[str | int] = None,
    output_dir: str | Path = DEFAULT_DOWNLOAD_DIR,
    resolution: Optional[str] = None,
    downloader: Optional[ResumableDownloader] = None,
    stream_resolver: Optional[Callable[[str, int, int], List[Dict[str, Any]]]] = None,
) -> Tuple[int, int]:
    """Download selected episodes with [i/N] progress and per-episode error isolation."""
    if not download_indices:
        print("No episodes selected for download.")
        return 0, 0

    dl = downloader or ResumableDownloader()
    resolve = stream_resolver or (
        lambda sid, se, ep: _extract_streams(client.get_play_info(sid, season=se, episode=ep))
    )

    total = len(download_indices)
    success_count = 0

    for item_idx, ep_idx in enumerate(download_indices, 1):
        if ep_idx < 0 or ep_idx >= len(episodes):
            print(f"{C_RED}[{item_idx}/{total}] Invalid episode index {ep_idx}. Skipping.{C_RESET}")
            continue

        ep_info = episodes[ep_idx]
        se_num = int(ep_info.get("season", 0))
        ep_num = int(ep_info.get("episode", 0))
        ep_label = f"S{se_num:02d}E{ep_num:02d}" if (se_num > 0 or ep_num > 0) else "Movie"

        print(f"\n{C_BOLD}{C_GREEN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━{C_RESET}")
        print(f"{C_BOLD}📥 [{item_idx}/{total}] Downloading: {title} ({ep_label}){C_RESET}")
        print(f"{C_BOLD}{C_GREEN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━{C_RESET}")

        try:
            streams = resolve(subject_id, se_num, ep_num)
            if not streams:
                print(f"{C_RED}No streams found for {ep_label}. Skipping.{C_RESET}")
                continue

            chosen = streams[0]
            if resolution:
                for st in streams:
                    if str(resolution).lower() in str(st.get("max_resolution") or "").lower():
                        chosen = st
                        break

            res_tag = chosen.get("max_resolution") or resolution
            dest = format_download_path(
                output_dir,
                title=title,
                year=year,
                season=se_num,
                episode=ep_num,
                resolution=res_tag,
            )

            dl.download(
                chosen["url"],
                dest,
                kind=chosen.get("kind"),
                cookie=chosen.get("cookie"),
                referer="https://officialmoviebox.com/",
            )
            print(f"{C_GREEN}✓ Saved: {dest}{C_RESET}")
            success_count += 1
        except (DownloadError, Exception) as exc:
            print(f"{C_RED}✗ Failed {ep_label}: {exc}{C_RESET}")
            logger.exception("Episode %s download failed", ep_label)

    print(
        f"\n{C_BOLD}{C_GREEN}🎉 Batch download finished! "
        f"({success_count}/{total} downloaded successfully){C_RESET}\n"
    )
    return success_count, total


# -----------------------------------------------------------------------------
# Interactive Workflows & Subcommands
# -----------------------------------------------------------------------------
def _pick_title(client: MovieBoxClient, query: Optional[str]) -> Optional[Dict[str, Any]]:
    if not query:
        try:
            query = input(f"{C_ORANGE}🔍 Search title: {C_RESET}").strip()
        except (KeyboardInterrupt, EOFError):
            return None
    if not query:
        return None

    payload = client.search(query)
    results = _extract_search_items(payload, query=query)
    if not results:
        print(f"{C_RED}No results found for '{query}'.{C_RESET}")
        return None

    options = [
        f"{item.get('title', 'Untitled')} ({item.get('year') or 'N/A'}) [{item.get('id')}]"
        for item in results
    ]
    idx = fzf_select(options, prompt="Select Title > ")
    if idx is None:
        return None
    return results[idx]


def _resolve_episodes_for_title(
    client: MovieBoxClient,
    subject_id: str,
    season_override: Optional[int] = None,
) -> List[Dict[str, Any]]:
    season_payload = client.get_season_info(subject_id)
    seasons = _extract_seasons(season_payload)
    if not seasons:
        return [{"season": 0, "episode": 0, "title": "Full Movie"}]

    if season_override is not None:
        for s in seasons:
            if int(s.get("se") or s.get("season") or 1) == season_override:
                return _build_episode_list(s, season_override)
        return _build_episode_list(seasons[0], season_override)

    if len(seasons) == 1:
        se_num = int(seasons[0].get("se") or seasons[0].get("season") or 1)
        if int(seasons[0].get("maxEp") or 1) <= 1 and int(seasons[0].get("se") or 0) == 0:
            return [{"season": 0, "episode": 0, "title": "Full Movie"}]
        return _build_episode_list(seasons[0], se_num)

    se_opts = [
        f"Season {s.get('se') or s.get('season') or i} ({s.get('maxEp', '?')} episodes)"
        for i, s in enumerate(seasons, 1)
    ]
    idx = fzf_select(se_opts, prompt="Select Season > ")
    if idx is None:
        return []
    chosen_s = seasons[idx]
    se_num = int(chosen_s.get("se") or chosen_s.get("season") or (idx + 1))
    return _build_episode_list(chosen_s, se_num)


def cmd_search(client: MovieBoxClient, query: Optional[str]) -> int:
    if not query:
        try:
            query = input(f"{C_ORANGE}🔍 Search query: {C_RESET}").strip()
        except (KeyboardInterrupt, EOFError):
            return 1
    if not query:
        return 1
    results = _extract_search_items(client.search(query), query=query)
    if not results:
        print(f"{C_RED}No results found for '{query}'.{C_RESET}")
        return 1
    for i, item in enumerate(results, 1):
        print(f"  {C_CYAN}[{i:2d}]{C_RESET} {item.get('title')} ({item.get('year') or 'N/A'}) — ID: {item.get('id')}")
    return 0


def cmd_info(client: MovieBoxClient, query: Optional[str]) -> int:
    item = _pick_title(client, query)
    if not item:
        return 1
    detail = client.get_subject_detail(item["id"])
    print(json.dumps(detail.get("data", detail), indent=2))
    return 0


def cmd_watch(
    client: MovieBoxClient,
    query: Optional[str] = None,
    *,
    season: Optional[int] = None,
    episode: Optional[int] = None,
    player: Optional[str] = None,
) -> int:
    item = _pick_title(client, query)
    if not item:
        return 1

    episodes = _resolve_episodes_for_title(client, item["id"], season_override=season)
    if not episodes:
        return 1

    if len(episodes) == 1 and episodes[0]["season"] == 0 and episodes[0]["episode"] == 0:
        chosen_ep = episodes[0]
    elif episode is not None:
        chosen_ep = next((e for e in episodes if e["episode"] == episode), episodes[0])
    else:
        ep_opts = [f"S{e['season']:02d}E{e['episode']:02d} — {e['title']}" for e in episodes]
        idx = fzf_select(ep_opts, prompt="Select Episode > ")
        if idx is None:
            return 1
        chosen_ep = episodes[idx]

    dp = item.get("detailPath") or ""
    play_payload = client.get_play_info(
        item["id"],
        season=chosen_ep["season"],
        episode=chosen_ep["episode"],
        detail_path=dp,
    )
    streams = _extract_streams(play_payload)
    if not streams:
        print(f"{C_RED}No playable streams found.{C_RESET}")
        return 1

    stream_opts = [
        f"{st.get('kind', 'mp4').upper()} | {st.get('max_resolution') or 'auto'} | {st.get('size_mb') or '?'} MB"
        for st in streams
    ]
    st_idx = 0 if len(streams) == 1 else fzf_select(stream_opts, prompt="Select Stream > ")
    if st_idx is None:
        return 1
    chosen_stream = streams[st_idx]

    save_history({
        "subject_id": item["id"],
        "title": item.get("title"),
        "year": item.get("year"),
        "season": chosen_ep["season"],
        "episode": chosen_ep["episode"],
        "detail_path": dp,
    })
    display_title = f"{item.get('title')} S{chosen_ep['season']:02d}E{chosen_ep['episode']:02d}"
    return launch_player(
        chosen_stream["url"],
        display_title,
        cookie=chosen_stream.get("cookie"),
        player_override=player,
    )


def cmd_dl(
    client: MovieBoxClient,
    query: Optional[str] = None,
    *,
    season: Optional[int] = None,
    episode: Optional[int] = None,
    resolution: Optional[str] = None,
    output_dir: str | Path = DEFAULT_DOWNLOAD_DIR,
    prefer_aria2: bool = True,
) -> int:
    item = _pick_title(client, query)
    if not item:
        return 1

    episodes = _resolve_episodes_for_title(client, item["id"], season_override=season)
    if not episodes:
        return 1

    if len(episodes) == 1 and episodes[0]["season"] == 0 and episodes[0]["episode"] == 0:
        indices = [0]
    elif episode is not None:
        idx = next((i for i, e in enumerate(episodes) if e["episode"] == episode), 0)
        indices = [idx]
    else:
        ep_opts = [f"S{e['season']:02d}E{e['episode']:02d} — {e['title']}" for e in episodes]
        indices = fzf_multi_select(ep_opts)
        if not indices:
            print("No episodes selected for download.")
            return 0

    downloader = ResumableDownloader(prefer_aria2=prefer_aria2)
    ok_count, total = run_batch_download(
        client,
        item["id"],
        item.get("title") or "Untitled",
        episodes,
        indices,
        year=item.get("year"),
        output_dir=output_dir,
        resolution=resolution,
        downloader=downloader,
    )
    return 0 if ok_count == total else 1


def cmd_continue(client: MovieBoxClient, player: Optional[str] = None) -> int:
    hist = load_history()
    if (not hist or not hist.get("subject_id")) and (LEGACY_STATE_DIR / "history.json").exists():
        run_legacy = json.loads((LEGACY_STATE_DIR / "history.json").read_text())
        if isinstance(run_legacy, dict):
            hist = run_legacy
    if not hist or not hist.get("subject_id"):
        print(f"{C_YELLOW}No watch history found yet.{C_RESET}")
        return 1
    se = int(hist.get("season", 0))
    ep = int(hist.get("episode", 0))
    title = hist.get("title") or "Screenplay"
    print(f"{C_CYAN}Resuming {title} (S{se:02d}E{ep:02d})...{C_RESET}")
    streams = _extract_streams(
        client.get_play_info(
            hist["subject_id"],
            season=se,
            episode=ep,
            detail_path=hist.get("detail_path") or "",
        )
    )
    if not streams:
        print(f"{C_RED}No streams available to resume.{C_RESET}")
        return 1
    return launch_player(streams[0]["url"], title, cookie=streams[0].get("cookie"), player_override=player)


def show_help() -> None:
    banner()
    print(
        f"""{C_BOLD}Usage:{C_RESET}
  screenplay                         Launch interactive menu
  screenplay "one piece"             Search & stream immediately (anime-cli style)
  screenplay -c                      Resume last watched movie or episode
  screenplay -o "blue box"           Download movie or batch series (1080p MP4)
  screenplay watch <query>           Search and stream with -s / -e / --player
  screenplay dl <query>              Download with -s / -e / -r / -o
  screenplay search <query>          Search clean cinema catalog
  screenplay info <query>            Inspect title metadata
  screenplay --server                Run Screenplay gateway daemon
  screenplay --build-apk [--install] Build Screenplay Android APK (and install via ADB)
  screenplay --update                Pull & reinstall latest Screenplay CLI + wrapper
  screenplay --clear-data [-y]       Clear saved watch history
"""
    )


def _cmd_clear_data(force: bool = False) -> int:
    if not force:
        ans = input("Clear saved Screenplay history? [y/N]: ").strip().lower()
        if ans not in ("y", "yes"):
            print("Cancelled.")
            return 0
    for f in (HISTORY_FILE, LEGACY_STATE_DIR / "history.json"):
        if f.exists():
            f.unlink()
    print(f"{C_GREEN}Cleared saved history.{C_RESET}")
    return 0


def _cmd_build_apk(install: bool = False) -> int:
    android_dir = Path(BASE_DIR) / "android"
    if not android_dir.exists():
        print(f"{C_RED}Android directory not found at {android_dir}{C_RESET}")
        return 1
    rc = subprocess.call(["./gradlew", "assembleRelease", "--no-daemon"], cwd=str(android_dir))
    if rc == 0 and install:
        apk = android_dir / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
        subprocess.call(["adb", "install", "-r", str(apk)])
    return rc


def _cmd_update() -> int:
    installer = Path(BASE_DIR) / "install.sh"
    subprocess.call(["git", "-C", BASE_DIR, "pull", "--ff-only"])
    if installer.exists():
        return subprocess.call(["bash", str(installer)])
    return 0


def interactive_menu(client: MovieBoxClient) -> int:
    menu_options = [
        "🔍 Search & Watch Movie / Series",
        "▶  Continue Watching (Resume last)",
        "📥 Download Movie or Batch Series (Resumable 1080p)",
        "🔎 Search Catalog Only",
        "ℹ️  Title Info & Metadata",
        "🎛️  Gateway Status / Daemon (screenplay-gateway status)",
        "📱 Build & Install Screenplay Android APK",
        "🔄 Update Screenplay CLI (--update)",
        "🗑️  Clear Saved History (--clear-data)",
        "❓ Help & Shortcuts Guide",
        "❌ Exit",
    ]
    while True:
        banner()
        sel = fzf_select(menu_options, prompt="Choose an action > ")
        if sel == 0:
            return cmd_watch(client)
        if sel == 1:
            return cmd_continue(client)
        if sel == 2:
            return cmd_dl(client)
        if sel == 3:
            cmd_search(client, None)
        elif sel == 4:
            cmd_info(client, None)
        elif sel == 5:
            subprocess.call(["screenplay-gateway", "status"])
        elif sel == 6:
            return _cmd_build_apk(install=True)
        elif sel == 7:
            return _cmd_update()
        elif sel == 8:
            _cmd_clear_data()
        elif sel == 9:
            show_help()
        else:
            print("Goodbye!")
            return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="screenplay",
        description="Screenplay CLI — anime-cli style movie & series streaming, search, and resumable download",
    )
    parser.add_argument("-v", "--version", action="version", version=f"screenplay {APP_VERSION}")

    sub = parser.add_subparsers(dest="command")

    p_watch = sub.add_parser("watch", help="Search and stream a movie or series")
    p_watch.add_argument("query", nargs="*", help="Title to search")
    p_watch.add_argument("-s", "--season", type=int, default=None)
    p_watch.add_argument("-e", "--episode", type=int, default=None)
    p_watch.add_argument("--player", type=str, default=None)

    p_dl = sub.add_parser("dl", aliases=["download"], help="Download movie or series episodes")
    p_dl.add_argument("query", nargs="*", help="Title to search")
    p_dl.add_argument("-s", "--season", type=int, default=None)
    p_dl.add_argument("-e", "--episode", type=int, default=None)
    p_dl.add_argument("-r", "--resolution", type=str, default=None)
    p_dl.add_argument("-o", "--output", type=str, default=str(DEFAULT_DOWNLOAD_DIR))
    p_dl.add_argument("--no-aria2", action="store_true", help="Use pure-Python Range downloader")

    p_search = sub.add_parser("search", help="Search clean cinema catalog")
    p_search.add_argument("query", nargs="*", help="Search keyword")

    p_cont = sub.add_parser("continue", help="Resume last watched title")
    p_cont.add_argument("--player", type=str, default=None)

    p_info = sub.add_parser("info", help="Show detailed title metadata")
    p_info.add_argument("query", nargs="*", help="Title to inspect")

    return parser


def main(argv: Optional[List[str]] = None) -> int:
    raw_argv = list(sys.argv[1:] if argv is None else argv)
    known_cmds = {"watch", "dl", "download", "search", "continue", "info"}

    # Support anime-cli style direct flags and free-form query: `screenplay one piece`, `screenplay -c`, `screenplay -o dark`
    if raw_argv and raw_argv[0] not in known_cmds:
        if raw_argv[0] in ("-h", "--help", "help"):
            show_help()
            return 0
        if raw_argv[0] in ("-v", "--version"):
            print(f"screenplay {APP_VERSION}")
            return 0
        ap = argparse.ArgumentParser(prog="screenplay", add_help=False)
        ap.add_argument("-c", "--continue", dest="cont", action="store_true")
        ap.add_argument("-o", "--download", dest="dl", action="store_true")
        ap.add_argument("--clear-data", "--clear", dest="clear_data", action="store_true")
        ap.add_argument("-y", "--yes", dest="assume_yes", action="store_true")
        ap.add_argument("--build-apk", dest="build_apk", action="store_true")
        ap.add_argument("--install", dest="install", action="store_true")
        ap.add_argument("-u", "--update", dest="update", action="store_true")
        ap.add_argument("--server", dest="server", action="store_true")
        ap.add_argument("--player", type=str, default=None)
        ap.add_argument("-s", "--season", type=int, default=None)
        ap.add_argument("-e", "--episode", type=int, default=None)
        top_args, rest = ap.parse_known_args(raw_argv)
        q = " ".join(rest).strip() or None

        if top_args.clear_data:
            return _cmd_clear_data(force=top_args.assume_yes)
        if top_args.build_apk:
            return _cmd_build_apk(install=top_args.install)
        if top_args.update:
            return _cmd_update()
        if top_args.server:
            return subprocess.call(["screenplay-gateway", "up"])

        client = MovieBoxClient()
        if top_args.cont:
            return cmd_continue(client, player=top_args.player)
        if top_args.dl:
            return cmd_dl(client, q, season=top_args.season, episode=top_args.episode)
        if q:
            return cmd_watch(client, q, season=top_args.season, episode=top_args.episode, player=top_args.player)

    parser = build_parser()
    args = parser.parse_args(raw_argv)
    client = MovieBoxClient()

    if args.command is None:
        return interactive_menu(client)
    if args.command == "watch":
        q = " ".join(args.query).strip() or None
        return cmd_watch(client, q, season=args.season, episode=args.episode, player=args.player)
    if args.command in ("dl", "download"):
        q = " ".join(args.query).strip() or None
        return cmd_dl(
            client,
            q,
            season=args.season,
            episode=args.episode,
            resolution=args.resolution,
            output_dir=args.output,
            prefer_aria2=not args.no_aria2,
        )
    if args.command == "search":
        q = " ".join(args.query).strip() or None
        return cmd_search(client, q)
    if args.command == "continue":
        return cmd_continue(client, player=args.player)
    if args.command == "info":
        q = " ".join(args.query).strip() or None
        return cmd_info(client, q)
    return 0


if __name__ == "__main__":
    sys.exit(main())
