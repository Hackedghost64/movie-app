"""Tests for cli.py: range parsing, fzf fallback, batch download isolation, and subcommands."""
from __future__ import annotations

import shutil
from pathlib import Path
from typing import Any, Dict, List

import pytest

import cli
from downloader import DownloadError, ResumableDownloader


# ---------------------------------------------------------------------------
# parse_range_selection edge cases
# ---------------------------------------------------------------------------
@pytest.mark.parametrize(
    ("raw", "max_count", "expected"),
    [
        ("1-3,5", 10, [0, 1, 2, 4]),
        ("all", 4, [0, 1, 2, 3]),
        ("*", 3, [0, 1, 2]),
        ("3,1-2,2", 5, [0, 1, 2]),
        ("0", 5, []),
        ("999", 5, []),
        ("abc", 5, []),
        ("", 5, []),
        ("   ", 5, []),
        ("5-2", 10, []),
        ("1-abc", 10, []),
        ("-3", 10, []),
        ("1-3", 0, []),
    ],
)
def test_parse_range_selection_edge_cases(raw: str, max_count: int, expected: List[int]) -> None:
    assert cli.parse_range_selection(raw, max_count) == expected


# ---------------------------------------------------------------------------
# fzf_select / fzf_multi_select fallback tests
# ---------------------------------------------------------------------------
def test_fzf_select_numeric_fallback(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(shutil, "which", lambda _: None)
    monkeypatch.setattr("builtins.input", lambda _: "2")
    idx = cli.fzf_select(["Alpha", "Beta", "Gamma"])
    assert idx == 1


def test_fzf_multi_select_range_fallback(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(shutil, "which", lambda _: None)
    monkeypatch.setattr("builtins.input", lambda _: "1-2,4")
    indices = cli.fzf_multi_select(["E1", "E2", "E3", "E4"])
    assert indices == [0, 1, 3]


# ---------------------------------------------------------------------------
# run_batch_download per-episode error isolation & summary
# ---------------------------------------------------------------------------
def test_run_batch_download_isolates_per_episode_errors(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    class FakeClient:
        base_url = "https://api.example.com"

    class FakeDownloader(ResumableDownloader):
        def __init__(self) -> None:
            super().__init__(prefer_aria2=False)

        def download(self, url: str, dest: str | Path, **kwargs: Any) -> Path:
            if "ep2" in url:
                raise DownloadError("simulated network failure on ep2")
            p = Path(dest)
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_bytes(b"ok")
            return p

    episodes: List[Dict[str, Any]] = [
        {"season": 1, "episode": 1, "title": "Ep 1"},
        {"season": 1, "episode": 2, "title": "Ep 2"},
        {"season": 1, "episode": 3, "title": "Ep 3"},
    ]

    def fake_resolver(sid: str, se: int, ep: int) -> List[Dict[str, Any]]:
        return [{"url": f"https://cdn.example.com/ep{ep}.mp4", "kind": "mp4", "max_resolution": "1080p"}]

    ok_count, total = cli.run_batch_download(
        FakeClient(),  # type: ignore[arg-type]
        "123",
        "Dark",
        episodes,
        [0, 1, 2],
        output_dir=tmp_path,
        downloader=FakeDownloader(),
        stream_resolver=fake_resolver,
    )

    assert (ok_count, total) == (2, 3)
    assert (tmp_path / "Dark" / "S01" / "Dark.S01E01.1080p.mp4").exists()
    assert not (tmp_path / "Dark" / "S01" / "Dark.S01E02.1080p.mp4").exists()
    assert (tmp_path / "Dark" / "S01" / "Dark.S01E03.1080p.mp4").exists()

    captured = capsys.readouterr().out
    assert "[1/3]" in captured
    assert "[2/3]" in captured
    assert "[3/3]" in captured
    assert "2/3 downloaded successfully" in captured


# ---------------------------------------------------------------------------
# Subcommand parser tests
# ---------------------------------------------------------------------------
@pytest.mark.parametrize(
    ("argv", "expected_cmd"),
    [
        (["watch", "inception"], "watch"),
        (["dl", "dark", "-s", "1", "-e", "2"], "dl"),
        (["search", "matrix"], "search"),
        (["continue"], "continue"),
        (["info", "interstellar"], "info"),
    ],
)
def test_cli_subcommands_parse(argv: List[str], expected_cmd: str) -> None:
    parser = cli.build_parser()
    args = parser.parse_args(argv)
    assert args.command == expected_cmd
