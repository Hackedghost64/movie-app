"""MBX Textual Terminal App: Modern, visual interactive movie & series center.

Includes search, trending rankings, watch history, episode selector,
quality chooser, live download manager, and player launch (MPV/VLC).
"""
from __future__ import annotations

import asyncio
import json
import logging
import re
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from textual import work
from textual.app import App, ComposeResult
from textual.binding import Binding
from textual.containers import Horizontal, Vertical, VerticalScroll
from textual.widgets import (
    Button,
    Footer,
    Header,
    Input,
    Label,
    ListItem,
    ListView,
    OptionList,
    Static,
    TabbedContent,
    TabPane,
)
from textual.widgets.option_list import Option

from .config import settings

logger = logging.getLogger(__name__)

PORT = None

APP_CSS = """
Screen {
    background: #0f172a;
    color: #e2e8f0;
}

Header {
    background: #1e293b;
    color: #38bdf8;
    text-style: bold;
}

Footer {
    background: #1e293b;
    color: #94a3b8;
}

#status-bar {
    height: 1;
    background: #090d16;
    color: #64748b;
    padding: 0 1;
}

#main-container {
    height: 1fr;
}

#left-pane {
    width: 44%;
    height: 100%;
    border-right: solid #334155;
    padding: 0 1;
}

#search-box {
    margin: 1 0;
    background: #1e293b;
    border: tall #0284c7;
    color: #f8fafc;
}

#search-box:focus {
    border: tall #38bdf8;
}

#right-pane {
    width: 56%;
    height: 100%;
    padding: 1 2;
}

.item-row {
    height: auto;
    padding: 0 1;
}

.item-title {
    width: 1fr;
    color: #f1f5f9;
    text-style: bold;
}

.item-rating {
    width: 10;
    color: #facc15;
    text-style: bold;
}

.item-type {
    width: 12;
    color: #a855f7;
}

#detail-title {
    color: #38bdf8;
    text-style: bold;
    margin-bottom: 1;
}

#detail-badges {
    height: auto;
    margin-bottom: 1;
}

.badge {
    background: #1e293b;
    color: #cbd5e1;
    padding: 0 1;
    margin-right: 1;
    border: round #475569;
}

.badge-rating {
    background: #854d0e;
    color: #fef08a;
    text-style: bold;
}

.badge-genre {
    background: #1e1b4b;
    color: #c7d2fe;
}

.badge-sub {
    background: #064e3b;
    color: #a7f3d0;
}

#detail-synopsis {
    height: auto;
    max-height: 6;
    background: #182234;
    color: #94a3b8;
    padding: 1;
    border: round #334155;
    margin-bottom: 1;
}

#stream-info-box {
    height: auto;
    background: #0f233a;
    color: #38bdf8;
    padding: 1;
    border: round #0369a1;
    margin-bottom: 1;
}

.section-box {
    height: auto;
    margin-top: 1;
    background: #1e293b;
    border: round #475569;
    padding: 0 1;
}

.section-title {
    color: #38bdf8;
    text-style: bold;
    margin-top: 1;
}

#actions-box {
    height: auto;
    margin-top: 1;
    margin-bottom: 1;
}

Button {
    margin-right: 1;
    border: none;
}

#btn-play {
    background: #0284c7;
    color: #ffffff;
    text-style: bold;
}

#btn-play:hover {
    background: #38bdf8;
    color: #0f172a;
}

#btn-dl {
    background: #059669;
    color: #ffffff;
}

#btn-dl:hover {
    background: #34d399;
    color: #0f172a;
}

#episode-list, #quality-list, #dubs-list {
    height: 5;
}
"""


def _base() -> str:
    global PORT
    if PORT is None:
        cfg = settings()
        PORT = int(cfg.get("server.port", 8399))
    return f"http://127.0.0.1:{PORT}"


def _cli_keyfile() -> Path:
    return Path(settings().device_file.parent) / "cli.key"


def _history_file() -> Path:
    return Path(settings().device_file.parent) / "history.json"


def ensure_local_key() -> str:
    kf = _cli_keyfile()
    if kf.exists():
        raw = kf.read_text().strip()
        if raw:
            return raw
    from .security import ApiKeyStore
    out = ApiKeyStore(kf.parent).create("local-cli")
    kf.write_text(out["plaintext"])
    kf.chmod(0o600)
    return out["plaintext"]


def _api_key() -> str:
    import os
    env = os.environ.get("MBX_API_KEY")
    if env:
        return env
    try:
        return ensure_local_key()
    except Exception as exc:
        logger.debug("Failed to obtain API key: %s", exc)
        return ""


def api(
    path: str,
    params: dict | None = None,
    method: str = "GET",
    body: dict | None = None,
    key: str | None = None,
    timeout: float = 30.0,
) -> dict:
    auth_key = key if key is not None else _api_key()
    url = _base() + path
    if params:
        url += "?" + urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("accept", "application/json")
    if body is not None:
        req.add_header("content-type", "application/json")
    if auth_key:
        req.add_header("x-api-key", auth_key)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def api_soft(path: str, params: dict | None = None, **kw: Any) -> dict | None:
    try:
        return api(path, params, **kw)
    except Exception as exc:
        logger.debug("API soft call failed for %s: %s", path, exc)
        return None


# ---------------------------------------------------------------- Player Launch

def detect_player() -> str | None:
    for p in ("mpv", "vlc", "ffplay"):
        if shutil.which(p):
            return p
    return None


def _build_mpv_cmd(title: str, cookie: str | None, url: str) -> list[str]:
    cmd = [
        "mpv",
        f"--title={title}",
        f"--force-media-title={title}",
        "--profile=gpu-hq",
        "--hwdec=auto-safe",
        "--scale=spline36",
        "--cscale=spline36",
        "--dscale=mitchell",
        "--correct-downscaling=yes",
        "--ytdl-format=bestvideo+bestaudio/best",
        "--hls-bitrate=max",
        "--autofit=100%x100%",
    ]
    if cookie:
        cmd.extend([
            f"--http-header-fields=Cookie: {cookie}",
            f"--demuxer-lavf-o=headers=Cookie: {cookie}\r\n",
        ])
    cmd.append(url)
    return cmd


def _build_vlc_cmd(title: str, cookie: str | None, url: str) -> list[str]:
    cmd = [
        "vlc",
        "--play-and-exit",
        f"--meta-title={title}",
        "--http-user-agent=MovieBox/3.0.14",
        "--avcodec-hw=any",
    ]
    if cookie:
        cmd.append(f"--http-cookies={cookie}")
    cmd.append(url)
    return cmd


def _build_ffplay_cmd(title: str, cookie: str | None, url: str) -> list[str]:
    cmd = ["ffplay", "-window_title", title, "-autoexit"]
    if cookie:
        cmd.extend(["-headers", f"Cookie: {cookie}\r\n"])
    cmd.append(url)
    return cmd


def launch_player(
    player: str, url: str, title: str, cookie: str | None = None
) -> subprocess.Popen:
    if player == "mpv":
        cmd = _build_mpv_cmd(title, cookie, url)
    elif player == "vlc":
        cmd = _build_vlc_cmd(title, cookie, url)
    else:
        cmd = _build_ffplay_cmd(title, cookie, url)
    return subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def _downloads_dir() -> Path:
    d = settings().get("paths.downloads_dir")
    if d:
        return Path(d).expanduser()
    return settings().logs_dir.parent / "downloads"


def _write_stream(response: Any, dest_file: Any, on_progress: Any) -> None:
    total = int(response.headers.get("content-length") or 0)
    done = 0
    while True:
        chunk = response.read(1 << 20)
        if not chunk:
            break
        dest_file.write(chunk)
        done += len(chunk)
        if on_progress:
            on_progress(done, total)


def download_file(url: str, dest: Path, on_progress: Any = None) -> bool:
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    try:
        with urllib.request.urlopen(url, timeout=60) as r, open(tmp, "wb") as f:
            _write_stream(r, f, on_progress)
        tmp.replace(dest)
        return True
    except Exception as exc:
        logger.debug("Download failed from %s: %s", url, exc)
        tmp.unlink(missing_ok=True)
        return False


def ffmpeg_stream_download(
    manifest_url: str, dest: Path, cookie: str | None = None
) -> bool:
    if not shutil.which("ffmpeg"):
        return False
    dest.parent.mkdir(parents=True, exist_ok=True)
    cmd = ["ffmpeg", "-y"]
    if cookie:
        cmd.extend(["-headers", f"Cookie: {cookie}\r\n"])
    cmd.extend(["-i", manifest_url, "-c", "copy", "-bsf:a", "aac_adtstoasc", str(dest)])
    rc = subprocess.call(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return rc == 0 and dest.exists()


def _format_download_filename(title: str, se: Any, ep: Any) -> str:
    raw_title = str(title) if title else "video"
    cleaned = "".join(c for c in raw_title if (c.isalnum() or c in " .-_"))
    base = cleaned.strip().replace(" ", ".")
    return f"{base}.S{int(se):02d}E{int(ep):02d}.mp4"


def _download_stream_target(stream: dict, dest: Path) -> bool:
    url = stream.get("url")
    if not url:
        return False
    ok = ffmpeg_stream_download(url, dest, stream.get("cookie"))
    if not ok and dest.exists():
        dest.unlink()
    return ok


def smart_download(
    res: dict | None, stream: dict | None, title: str, se: Any, ep: Any
) -> tuple[bool, Path | None]:
    dest = _downloads_dir() / _format_download_filename(title, se, ep)
    if res and res.get("signed_url"):
        return download_file(res["signed_url"], dest), dest
    if stream:
        return _download_stream_target(stream, dest), dest
    return False, None


def parse_sxe(s: str) -> tuple[int, int]:
    m = re.match(r"^(\d+)[xe](\d+)$", s.strip().lower().replace(" ", ""))
    if not m:
        raise ValueError(f"bad season/episode {s!r} (want e.g. 1x1 or 1x01)")
    return int(m.group(1)), int(m.group(2))


def load_history() -> List[Dict[str, Any]]:
    hf = _history_file()
    if not hf.exists():
        return []
    try:
        return json.loads(hf.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, OSError) as exc:
        logger.debug("Failed to load history from %s: %s", hf, exc)
        return []


def save_history_item(item: Dict[str, Any]) -> None:
    hf = _history_file()
    history = load_history()
    item_id = str(item.get("id"))
    history = [h for h in history if str(h.get("id")) != item_id]
    entry = dict(item)
    entry["watched_at"] = int(time.time())
    history.insert(0, entry)
    history = history[:50]
    try:
        hf.parent.mkdir(parents=True, exist_ok=True)
        hf.write_text(json.dumps(history, indent=2), encoding="utf-8")
    except (OSError, TypeError) as exc:
        logger.debug("Failed to save history: %s", exc)


# ---------------------------------------------------------------- Textual UI

class TitleItemWidget(ListItem):
    """Custom list item widget for movie/show row."""

    def __init__(self, title_data: Dict[str, Any]):
        super().__init__()
        self.title_data = title_data

    def compose(self) -> ComposeResult:
        title = str(self.title_data.get("title") or "Unknown")
        year = str(self.title_data.get("year") or "")
        rating = self.title_data.get("rating")
        stype = self.title_data.get("type")
        type_badge = "🎬 Movie" if stype == 1 else ("📺 Series" if stype == 2 else "📼 Video")
        rating_str = f"★ {rating}" if rating else ""
        year_str = f"({year})" if year else ""

        yield Horizontal(
            Label(f"{title} {year_str}", classes="item-title"),
            Label(rating_str, classes="item-rating"),
            Label(type_badge, classes="item-type"),
            classes="item-row",
        )


def _render_tab_panes() -> ComposeResult:
    with TabPane("Results", id="tab-results"):
        yield ListView(id="results-list")
    with TabPane("Trending", id="tab-trending"):
        yield ListView(id="trending-list")
    with TabPane("History", id="tab-history"):
        yield ListView(id="history-list")


def _render_left_pane() -> ComposeResult:
    yield Input(placeholder="🔍 Search movies, series, anime… (Press Enter)", id="search-box")
    with TabbedContent(id="tabs"):
        yield from _render_tab_panes()


def _render_right_sections() -> ComposeResult:
    with Vertical(id="quality-section", classes="section-box"):
        yield Label("Stream & Resolution Quality (1080p / 720p / 480p):", classes="section-title")
        yield OptionList(id="quality-list")

    with Vertical(id="dubs-section", classes="section-box"):
        yield Label("Audio Dubs & Languages (Select to switch track):", classes="section-title")
        yield OptionList(id="dubs-list")

    with Vertical(id="episodes-section", classes="section-box"):
        yield Label("Seasons & Episodes:", classes="section-title")
        yield OptionList(id="episode-list")


def _render_right_pane() -> ComposeResult:
    yield Static("Select a movie or series from the list", id="detail-title")
    yield Horizontal(id="detail-badges")
    yield Static("", id="detail-synopsis")
    yield Static("", id="stream-info-box")

    with Horizontal(id="actions-box"):
        yield Button("▶ Watch in HD", id="btn-play")
        yield Button("⭳ Download", id="btn-dl")
        yield Button("🗘 Refresh", id="btn-reload")

    yield from _render_right_sections()


def _build_badge_specs(meta: Dict[str, Any]) -> List[Tuple[str, str]]:
    specs: List[Tuple[str, str]] = []
    stype = meta.get("stype", 1)
    specs.append(("🎬 Movie" if stype == 1 else "📺 Series", "badge"))
    if meta.get("rating"):
        specs.append((f"★ {meta['rating']} IMDb", "badge badge-rating"))
    if meta.get("release"):
        specs.append((f"📅 {meta['release']}", "badge"))
    if meta.get("duration"):
        specs.append((f"⏱ {meta['duration']}", "badge"))
    return specs


def _build_extra_badge_specs(meta: Dict[str, Any]) -> List[Tuple[str, str]]:
    specs: List[Tuple[str, str]] = []
    if meta.get("languages"):
        specs.append((f"🗣 {str(meta['languages'])[:35]}", "badge"))
    if meta.get("genre"):
        specs.append((f"🏷 {meta['genre']}", "badge badge-genre"))
    if meta.get("country"):
        specs.append((f"🌍 {meta['country']}", "badge"))
    if meta.get("subtitles"):
        top_subs = ", ".join(str(meta["subtitles"]).split(",")[:4])
        specs.append((f"💬 Subs: {top_subs}", "badge badge-sub"))
    return specs


async def _mount_badges(badges_box: Horizontal, meta: Dict[str, Any]) -> None:
    all_specs = _build_badge_specs(meta) + _build_extra_badge_specs(meta)
    for text, cls in all_specs:
        await badges_box.mount(Static(text, classes=cls))


def _populate_dubs(dubs_list: OptionList, dubs: List[Dict[str, Any]]) -> None:
    if not dubs:
        dubs_list.add_option(Option("🔊 Standard / Original Audio", id="dub_0"))
        return
    for idx, d in enumerate(dubs):
        is_orig = " (Original)" if d.get("original") else ""
        lan = d.get("lanName", "Audio")
        dubs_list.add_option(Option(f"🔊 {lan}{is_orig}", id=f"dub_{idx}"))


def _populate_episodes(ep_list: OptionList, stype: int, seasons: List[Dict[str, Any]]) -> None:
    ep_list.clear_options()
    if stype != 2:
        ep_list.add_option(Option("Full Feature Movie (0x00)", id="0x0"))
        return
    for s in seasons:
        se_num = s.get("se", 1)
        max_ep = s.get("maxEp", 1)
        for ep in range(1, max_ep + 1):
            ep_list.add_option(Option(f"Season {se_num} · Episode {ep:02d}", id=f"{se_num}x{ep}"))


def _format_resource_option(idx: int, r: Dict[str, Any]) -> Option:
    res_str = r.get("resolution", "HD")
    size_mb = r.get("size_mb")
    size_str = f"{size_mb} MB" if size_mb else ""
    codec_str = r.get("codec") or "HEVC/H264"
    return Option(f"💎 Direct MP4 · {res_str} ({size_str}) - {codec_str}", id=f"res_{idx}")


def _populate_quality_options(
    quality_list: OptionList,
    resources: List[Dict[str, Any]],
    stream: Optional[Dict[str, Any]],
) -> None:
    for idx, r in enumerate(resources):
        quality_list.add_option(_format_resource_option(idx, r))
    if stream:
        kind = str(stream.get("kind", "dash")).upper()
        max_res = stream.get("max_resolution", "1080p")
        quality_list.add_option(Option(f"⚡ Adaptive {kind} Stream · {max_res}", id="stream_dash"))


def _determine_best_quality_label(
    resource: Optional[Dict[str, Any]], stream: Optional[Dict[str, Any]]
) -> str:
    if resource:
        return f"Direct MP4 ({resource.get('resolution')})"
    if stream:
        kind = str(stream.get("kind", "")).upper()
        return f"Adaptive {kind} ({stream.get('max_resolution')})"
    return "1080p Full HD"


def _handle_resource_select(app: Any, opt_id: str) -> None:
    idx = int(opt_id.split("_")[1])
    if idx < len(app.all_resources):
        app.resolved_resource = app.all_resources[idx]
        res_str = app.resolved_resource.get("resolution", "HD")
        size_mb = app.resolved_resource.get("size_mb")
        app.query_one("#stream-info-box", Static).update(
            f"● Selected Quality: [bold green]{res_str} ({size_mb} MB)[/]"
        )
        app.notify(f"Selected {res_str} quality", severity="information")


def _handle_dub_select(app: Any, opt_id: str) -> None:
    idx = int(opt_id.split("_")[1])
    if idx < len(app.dubs_list):
        dub_item = app.dubs_list[idx]
        target_id = str(dub_item.get("subjectId"))
        lan_name = dub_item.get("lanName", "Audio")
        app.notify(f"Switching to {lan_name}…", severity="information")
        app.fetch_details(target_id)


def _handle_episode_select(app: Any, opt_id: str) -> None:
    se, ep = parse_sxe(opt_id)
    app.current_se = se
    app.current_ep = ep
    if app.selected_item:
        app.resolve_episode_worker(str(app.selected_item["id"]), se, ep)


def _handle_option_selection(app: Any, opt_id: str) -> None:
    if opt_id.startswith("res_"):
        _handle_resource_select(app, opt_id)
    elif opt_id == "stream_dash":
        app.resolved_resource = None
        app.query_one("#stream-info-box", Static).update(
            "● Selected Quality: [bold green]Adaptive DASH Master Stream[/]"
        )
        app.notify("Selected DASH Master Stream", severity="information")
    elif opt_id.startswith("dub_"):
        _handle_dub_select(app, opt_id)
    elif "x" in opt_id:
        _handle_episode_select(app, opt_id)


def _resolve_playback_url(
    resource: Optional[Dict[str, Any]], stream: Optional[Dict[str, Any]]
) -> Tuple[Optional[str], Optional[str]]:
    url = (resource or {}).get("signed_url") or (stream or {}).get("url")
    cookie = (stream or {}).get("cookie")
    return url, cookie


def _build_player_title(
    item: Dict[str, Any],
    se: int,
    ep: int,
    resource: Optional[Dict[str, Any]],
    stream: Optional[Dict[str, Any]],
) -> str:
    raw_title = item.get("title")
    title = str(raw_title) if raw_title else "Video"
    if se or ep:
        title = f"{title} S{se:02d}E{ep:02d}"
    quality = (resource or {}).get("resolution") or (stream or {}).get("max_resolution") or "HD"
    return f"{title} [{quality}]"


def _extract_trending_items(resp: Optional[Dict[str, Any]]) -> List[Dict[str, Any]]:
    if not resp or not isinstance(resp.get("data"), dict):
        return []
    items: List[Dict[str, Any]] = []
    for sec in resp["data"].get("list", []):
        for sub in sec.get("subjects", []):
            items.append(sub)
    return items


def _first_non_empty(*values: Any) -> Optional[Any]:
    for val in values:
        if val:
            return val
    return None


def _extract_detail_meta(
    info: Dict[str, Any], selected_item: Optional[Dict[str, Any]]
) -> Dict[str, Any]:
    sel = selected_item if selected_item else {}
    dubs = info.get("dubs")
    return {
        "title": _first_non_empty(info.get("title"), sel.get("title"), "Title"),
        "rating": _first_non_empty(info.get("imdbRatingValue"), sel.get("rating")),
        "release": _first_non_empty(info.get("releaseDate"), sel.get("year")),
        "genre": _first_non_empty(info.get("genre"), "General"),
        "duration": _first_non_empty(info.get("duration"), ""),
        "country": _first_non_empty(info.get("countryName"), ""),
        "languages": _first_non_empty(info.get("language"), ""),
        "subtitles": _first_non_empty(info.get("subtitles"), ""),
        "stype": _first_non_empty(info.get("subjectType"), sel.get("type"), 1),
        "synopsis": _first_non_empty(info.get("description"), "No synopsis available."),
        "dubs": dubs if dubs is not None else [],
    }


class NavigationActionsMixin:
    """Navigation key bindings and tab switching actions."""

    def action_focus_search(self) -> None:
        self.query_one("#search-box", Input).focus()

    def action_load_trending(self) -> None:
        self.query_one("#tabs", TabbedContent).active = "tab-trending"
        self.fetch_trending()

    def action_load_history(self) -> None:
        self.query_one("#tabs", TabbedContent).active = "tab-history"
        self.load_history_tab()

    def load_history_tab(self) -> None:
        history = load_history()
        h_list = self.query_one("#history-list", ListView)
        h_list.clear()
        for item in history:
            h_list.append(TitleItemWidget(item))

    @work(exclusive=True)
    async def update_gateway_status(self) -> None:
        bar = self.query_one("#status-bar", Static)
        health = await asyncio.to_thread(api_soft, "/health")
        if health and health.get("ok"):
            state = health.get("wrapper_state", "HEALTHY")
            mode = health.get("mode", "direct")
            player = detect_player() or "None"
            bar.update(f"● GATEWAY ONLINE (:8399)  |  State: {state}  |  Mode: {mode}  |  Player: {player}")
        else:
            bar.update("▲ GATEWAY OFFLINE or UNREACHABLE  |  Run 'mbx serve' or check port 8399")


class MBXApp(NavigationActionsMixin, App):
    """MBX Terminal Cinema & Stream Center."""

    CSS = APP_CSS

    BINDINGS = [
        Binding("/", "focus_search", "Search", show=True),
        Binding("p", "play_title", "Play", show=True),
        Binding("d", "download_title", "Download", show=True),
        Binding("r", "load_trending", "Rankings", show=True),
        Binding("h", "load_history", "History", show=True),
        Binding("q", "quit", "Quit", show=True),
    ]

    def __init__(self):
        super().__init__()
        self.selected_item: Optional[Dict[str, Any]] = None
        self.selected_detail: Optional[Dict[str, Any]] = None
        self.seasons_data: Optional[Dict[str, Any]] = None
        self.all_resources: List[Dict[str, Any]] = []
        self.all_streams: List[Dict[str, Any]] = []
        self.resolved_stream: Optional[Dict[str, Any]] = None
        self.resolved_resource: Optional[Dict[str, Any]] = None
        self.dubs_list: List[Dict[str, Any]] = []
        self.current_se = 0
        self.current_ep = 0

    def compose(self) -> ComposeResult:
        yield Header(show_clock=True)
        yield Static(id="status-bar", content="Connecting to local gateway…")
        with Horizontal(id="main-container"):
            with Vertical(id="left-pane"):
                yield from _render_left_pane()
            with VerticalScroll(id="right-pane"):
                yield from _render_right_pane()
        yield Footer()

    def on_mount(self) -> None:
        self.title = "MBX · Private Streaming Gateway"
        self.update_gateway_status()
        self.load_history_tab()
        self.query_one("#search-box", Input).focus()
        self.fetch_trending()

    def on_input_submitted(self, event: Input.Submitted) -> None:
        query = event.value.strip()
        if query:
            self.search_query(query)

    @work(exclusive=True)
    async def search_query(self, query: str) -> None:
        self.query_one("#status-bar", Static).update(f"Searching for '{query}'…")
        resp = await asyncio.to_thread(api_soft, "/search", {"q": query})
        results = ((resp or {}).get("normalized") or {}).get("results") or []

        self.query_one("#tabs", TabbedContent).active = "tab-results"
        list_view = self.query_one("#results-list", ListView)
        list_view.clear()

        if not results:
            self.query_one("#status-bar", Static).update(f"No results found for '{query}'.")
            return

        for item in results:
            list_view.append(TitleItemWidget(item))

        self.query_one("#status-bar", Static).update(f"Found {len(results)} matches for '{query}'.")
        list_view.index = 0

    @work(exclusive=True)
    async def fetch_trending(self) -> None:
        resp = await asyncio.to_thread(api_soft, "/search/rank")
        items = _extract_trending_items(resp)
        if items:
            t_list = self.query_one("#trending-list", ListView)
            t_list.clear()
            from .translate import normalize_title_item
            for item in items[:25]:
                t_list.append(TitleItemWidget(normalize_title_item(item)))

    def on_list_view_selected(self, event: ListView.Selected) -> None:
        if isinstance(event.item, TitleItemWidget):
            self.selected_item = event.item.title_data
            self.fetch_details(str(self.selected_item.get("id")))

    @work(exclusive=True)
    async def fetch_details(self, subject_id: str) -> None:
        title_box = self.query_one("#detail-title", Static)
        badges_box = self.query_one("#detail-badges", Horizontal)
        synopsis_box = self.query_one("#detail-synopsis", Static)
        stream_box = self.query_one("#stream-info-box", Static)
        ep_list = self.query_one("#episode-list", OptionList)
        dubs_list = self.query_one("#dubs-list", OptionList)
        quality_list = self.query_one("#quality-list", OptionList)

        title_box.update("Fetching metadata and streams…")
        badges_box.remove_children()
        synopsis_box.update("")
        stream_box.update("Analyzing video streams…")
        ep_list.clear_options()
        dubs_list.clear_options()
        quality_list.clear_options()

        detail_resp = await asyncio.to_thread(api_soft, f"/titles/{subject_id}")
        info = (detail_resp or {}).get("data") or {}
        meta = _extract_detail_meta(info, self.selected_item)

        title_box.update(f"{meta['title']}")
        await _mount_badges(badges_box, meta)
        synopsis_box.update(meta["synopsis"])

        self.dubs_list = meta["dubs"]
        _populate_dubs(dubs_list, self.dubs_list)

        if meta["stype"] == 2:
            self.current_se = 1
            self.current_ep = 1
            seasons_resp = await asyncio.to_thread(api_soft, f"/titles/{subject_id}/seasons")
            self.seasons_data = (seasons_resp or {}).get("data") or {}
            _populate_episodes(ep_list, 2, self.seasons_data.get("seasons") or [])
        else:
            self.current_se = 0
            self.current_ep = 0
            _populate_episodes(ep_list, 1, [])

        await self._resolve_streams(subject_id, self.current_se, self.current_ep)

    async def _resolve_streams(self, subject_id: str, se: int, ep: int) -> None:
        stream_box = self.query_one("#stream-info-box", Static)
        quality_list = self.query_one("#quality-list", OptionList)
        stream_box.update(f"Resolving video streams and qualities for S{se}E{ep:02d}…")
        quality_list.clear_options()

        query_params = {"season": se, "episode": ep}
        dl_resp = await asyncio.to_thread(api_soft, f"/titles/{subject_id}/download", query_params)
        st_resp = await asyncio.to_thread(api_soft, f"/titles/{subject_id}/stream", query_params)

        self.all_resources = (dl_resp or {}).get("all") or []
        self.resolved_resource = (dl_resp or {}).get("selected")
        self.resolved_stream = (st_resp or {}).get("selected")

        _populate_quality_options(quality_list, self.all_resources, self.resolved_stream)
        best_str = _determine_best_quality_label(self.resolved_resource, self.resolved_stream)
        stream_box.update(f"● Active Stream: [bold cyan]{best_str}[/]  |  Highest Bitrate Ready")

    @work(exclusive=True)
    async def resolve_episode_worker(self, subject_id: str, se: int, ep: int) -> None:
        await self._resolve_streams(subject_id, se, ep)

    def on_option_list_option_selected(self, event: OptionList.OptionSelected) -> None:
        _handle_option_selection(self, str(event.option_id or ""))

    def on_button_pressed(self, event: Button.Pressed) -> None:
        btn_id = event.button.id
        if btn_id == "btn-play":
            self.action_play_title()
        elif btn_id == "btn-dl":
            self.action_download_title()
        elif btn_id == "btn-reload" and self.selected_item:
            self.fetch_details(str(self.selected_item["id"]))

    def action_play_title(self) -> None:
        if not self.selected_item:
            self.notify("Please select a movie or show first.", severity="warning")
            return
        player = detect_player()
        if not player:
            self.notify("No media player (MPV/VLC/FFplay) installed!", severity="error")
            return
        url, cookie = _resolve_playback_url(self.resolved_resource, self.resolved_stream)
        if not url:
            self.notify("No playable stream URL available.", severity="error")
            return

        title = _build_player_title(
            self.selected_item, self.current_se, self.current_ep, self.resolved_resource, self.resolved_stream
        )
        save_history_item(self.selected_item)
        self.load_history_tab()
        self.notify(f"Launching {player} in Full HD: {title}…", severity="information")
        launch_player(player, url, title, cookie=cookie)

    @work(exclusive=True)
    async def action_download_title(self) -> None:
        if not self.selected_item:
            self.notify("Select a title first.", severity="warning")
            return

        raw_title = self.selected_item.get("title")
        title = str(raw_title) if raw_title else "video"
        se, ep = self.current_se, self.current_ep
        self.notify(f"Starting download for {title}…", severity="information")

        ok, dest = await asyncio.to_thread(
            smart_download, self.resolved_resource, self.resolved_stream, title, se, ep
        )
        if ok and dest:
            self.notify(f"Download complete: {dest.name}", severity="information")
        else:
            self.notify(f"Download failed for {title}", severity="error")


# ---------------------------------------------------------------- Flow Helpers

def flow_search(key: str) -> None:
    main()


def flow_manage(key: str) -> None:
    main()


def tui() -> int:
    app = MBXApp()
    app.run()
    return 0


def quick(play_mode: bool, key: str) -> None:
    main()


def main() -> int:
    return tui()


if __name__ == "__main__":
    sys.exit(main())
