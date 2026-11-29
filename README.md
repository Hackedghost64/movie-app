# MovieBox Monorepo

Complete reverse-engineered client ecosystem for MovieBox streaming: a Flutter Android/TV client, a Python FastAPI streaming gateway & proxy server, and an interactive terminal app (`mbx`).

## Repository Structure

- `app/`: Cross-platform Flutter client featuring Netflix-style mobile & Android TV (10-foot UI) spatial navigation, local stream relay, offline downloads, and custom player.
- `wrapper/`: Python FastAPI streaming gateway & proxy server with automatic self-healing protocol extraction, CLI, and Textual TUI (`mbx`).
- `moviebox_client.py`: Standalone Python client implementation for signing and communicating with the gateway API.
- `docs/`: Specifications and architectural designs.

## Quick Start

### 1. Android / Android TV App (APK)
Download `MBX-MovieApp-Release.apk` directly from the [GitHub Releases](https://github.com/Hackedghost64/movie-app/releases/tag/latest) page (built automatically via GitHub Actions).

Or build locally:
```bash
cd app
flutter pub get
flutter run
```

### 2. Global Terminal App & Proxy Server (`mbx`)
Install `mbx` globally from the repo:
```bash
curl -fsSL https://raw.githubusercontent.com/Hackedghost64/movie-app/master/install.sh | bash
```
Or from a local clone:
```bash
./install.sh
# or: pip install --user ./wrapper
```

Usage from anywhere:
```bash
mbx                 # Auto-starts gateway & opens interactive terminal UI
mbx proxy           # Host media proxy server on 0.0.0.0:8399
mbx play "dark" 1x1 # One-shot stream in mpv/vlc
mbx dl "dark" 1x1   # One-shot download
```

From a local clone without installing, you can also run `./mbx.sh` directly.
