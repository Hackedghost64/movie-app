#!/usr/bin/env bash
set -e

# Universal one-command installer for Screenplay CLI & streaming gateway.
# Works on Linux, macOS, WSL, and Android (Termux).

REPO_URL="https://github.com/Hackedghost64/movie-app.git"
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" 2>/dev/null && pwd || pwd)"

if ! command -v python3 >/dev/null 2>&1; then
  echo "Error: python3 is required."
  exit 1
fi

PIP_CMD="python3 -m pip"
USER_FLAG="--user"
if [[ -n "$PREFIX" && -d "$PREFIX" ]] || [[ -d "/data/data/com.termux" ]]; then
  USER_FLAG=""
fi

if [[ -f "$DIR/wrapper/pyproject.toml" ]]; then
  echo "Installing Screenplay gateway & CLI from local checkout ($DIR)..."
  $PIP_CMD install $USER_FLAG --no-build-isolation --no-deps --force-reinstall "$DIR/wrapper"
else
  echo "Installing Screenplay gateway from GitHub ($REPO_URL)..."
  $PIP_CMD install $USER_FLAG "git+${REPO_URL}#subdirectory=wrapper"
fi

BIN_DIR="$HOME/.local/bin"
if [[ -n "$PREFIX" && -d "$PREFIX/bin" ]]; then
  BIN_DIR="$PREFIX/bin"
fi
mkdir -p "$BIN_DIR"
if [[ -f "$DIR/cli.py" ]]; then
  chmod +x "$DIR/cli.py"
  ln -sf "$DIR/cli.py" "$BIN_DIR/screenplay"
  ln -sf "$DIR/cli.py" "$BIN_DIR/screenplay-cli"
fi

echo ""
echo "✓ Screenplay installed globally!"
if [[ -z "$USER_FLAG" ]]; then
  echo "  Run: screenplay                (interactive CLI)"
  echo "  Run: screenplay-gateway proxy  (host media proxy server)"
else
  if [[ ":$PATH:" != *":$HOME/.local/bin:"* ]]; then
    echo "  Note: Add ~/.local/bin to your PATH to run 'screenplay' from anywhere:"
    echo "    export PATH=\"\$HOME/.local/bin:\$PATH\""
  fi
  echo "  Run: screenplay                (interactive CLI)"
  echo "  Run: screenplay-gateway proxy  (host media proxy server)"
fi
