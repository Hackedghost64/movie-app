# Screenplay

Native Kotlin & Jetpack Compose **Android** and **Android TV** streaming apps, a standalone **LG webOS Smart TV** `.ipk` package with a bundled local Node.js service, an interactive terminal CLI (`screenplay`), a Python FastAPI streaming gateway (`screenplay-gateway`), and the **Screenplay Releases Portal** hosted on GitHub Pages.

## Downloads Website
- **Releases Portal:** https://hackedghost64.github.io/movie-app/
- **GitHub Releases:** https://github.com/Hackedghost64/movie-app/releases/latest

## Repository Structure

- `android/`: Native Kotlin & Jetpack Compose **Screenplay Mobile** Android app with Material 3 / cinema UI, offline downloads, and ExoPlayer playback.
- `android-tv/`: Native Kotlin & Jetpack Compose **Screenplay TV** Android TV app with 10-foot D-pad spatial navigation, spotlight hero, swimlanes, and ExoPlayer playback.
- `webos/`: Standalone **Screenplay TV for LG webOS** (`.ipk`) combining a 10-foot TV UI (`webos/app/`) with a bundled Node 8+-compatible `webos-service` local gateway & Range media proxy (`webos/service/`), plus a pure-stdlib packager (`webos/build_ipk.py`).
- `web/`: Static **Screenplay Releases & Downloads Portal** deployed via GitHub Actions to GitHub Pages, serving live release links for all binaries and a direct mirror of `Screenplay-webOS-TV.ipk`.
- `cli.py`: Interactive `screenplay` terminal CLI for search, streaming (`mpv`/`vlc`), watch history, and resumable batch downloads.
- `wrapper/`: Python FastAPI streaming gateway & proxy server (`screenplay-gateway`) with automatic self-healing protocol extraction.
- `moviebox_client.py`: Standalone Python client for signing requests and resolving streams via encrypted H5 `play/v2`.
- `docs/`: Protocol documentation, specifications, and architectural designs.

## Quick Start

### 1. Screenplay Android, Android TV & LG webOS TV Binaries
Download `Screenplay-Mobile-Release.apk`, `Screenplay-TV-Release.apk`, and `Screenplay-webOS-TV.ipk` directly from the [Screenplay Releases Portal](https://hackedghost64.github.io/movie-app/) or [GitHub Releases](https://github.com/Hackedghost64/movie-app/releases/latest) (built automatically via GitHub Actions).

Or build locally:
```bash
# Android Mobile / TV APKs
cd android      # or: cd android-tv
./gradlew assembleRelease

# LG webOS Smart TV IPK (zero external dependencies, Python 3 stdlib only)
python3 webos/build_ipk.py --out Screenplay-webOS-TV.ipk
```

Install the `.ipk` on an LG TV with Developer Mode enabled:
```bash
ares-install -d tv Screenplay-webOS-TV.ipk
ares-launch -d tv com.kinobox.screenplay
```
*(Or drag-and-drop `Screenplay-webOS-TV.ipk` into [webOS Dev Manager](https://github.com/webosbrew/dev-manager-desktop/releases).)*

### 2. Screenplay CLI & Gateway (`screenplay`)
Install globally from the repo:
```bash
curl -fsSL https://raw.githubusercontent.com/Hackedghost64/movie-app/master/install.sh | bash
```
Or from a local clone:
```bash
./install.sh
```

Usage from anywhere:
```bash
screenplay                 # Interactive menu
screenplay "inception"     # Search & stream immediately
screenplay -c              # Resume last watched title
screenplay -o "dark" -s 1  # Resumable batch download
screenplay --server        # Start Screenplay gateway daemon
screenplay-gateway proxy   # Host media proxy server on 0.0.0.0:8399
```
