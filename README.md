# Screenplay

Native Kotlin & Jetpack Compose **Android** and **Android TV** streaming apps, an interactive terminal CLI (`screenplay`), and a Python FastAPI streaming gateway (`screenplay-gateway`).

## Repository Structure

- `android/`: Native Kotlin & Jetpack Compose **Screenplay Mobile** Android app with Material 3 / cinema UI, offline downloads, and ExoPlayer playback.
- `android-tv/`: Native Kotlin & Jetpack Compose **Screenplay TV** Android TV app with 10-foot D-pad spatial navigation, spotlight hero, swimlanes, and ExoPlayer playback.
- `web/`: Static **Screenplay Web** app (HTML/CSS/ES modules, PWA-ready) deployed via GitHub Actions to GitHub Pages, connecting to any `screenplay-gateway` instance.
- `cli.py`: Interactive `screenplay` terminal CLI for search, streaming (`mpv`/`vlc`), watch history, and resumable batch downloads.
- `wrapper/`: Python FastAPI streaming gateway & proxy server (`screenplay-gateway`) with automatic self-healing protocol extraction.
- `moviebox_client.py`: Standalone Python client for signing requests and resolving streams via encrypted H5 `play/v2`.
- `docs/`: Protocol documentation, specifications, and architectural designs.

## Quick Start

### 1. Screenplay Android & Android TV Apps (APKs)
Download `Screenplay-Mobile-Release.apk` and `Screenplay-TV-Release.apk` directly from the [GitHub Releases](https://github.com/Hackedghost64/movie-app/releases/latest) page (built automatically via GitHub Actions).

Or build locally:
```bash
cd android      # or: cd android-tv
./gradlew assembleRelease
```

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
