#!/usr/bin/env bash
set -euo pipefail

REPO="blaz040/OfflinePlayer"
INSTALL_DIR="$HOME/.local/opt/OfflinePlayer"
BIN_DIR="$HOME/.local/bin"
BIN_LINK="$BIN_DIR/offlineplayer"
APP_DIR="$HOME/.local/share/applications"
DESKTOP_FILE="$APP_DIR/offlineplayer.desktop"
ICON_DIR="$HOME/.local/share/icons/hicolor/scalable/apps"
ICON_FILE="$ICON_DIR/offlineplayer.svg"

UNINSTALL=false
VERSION=""

usage() {
  cat <<'EOF'
OfflinePlayer Linux Installer (x86_64)

Usage:
  install-linux.sh [--version <tag>] [--uninstall]

Examples:
  curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash
  curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash -s -- --version v0.3.0
  curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash -s -- --uninstall
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --uninstall)
      UNINSTALL=true
      shift
      ;;
    --version)
      if [[ $# -lt 2 ]]; then
        echo "Error: --version requires a release tag (e.g. v0.3.0)." >&2
        exit 1
      fi
      VERSION="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Error: unknown option '$1'." >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ "$UNINSTALL" == true ]]; then
  rm -rf "$INSTALL_DIR" "$BIN_LINK" "$DESKTOP_FILE" "$ICON_FILE"
  if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database "$APP_DIR" >/dev/null 2>&1 || true
  fi
  echo "OfflinePlayer has been uninstalled."
  echo "Your settings (~/.config/offlineplayer) and downloaded media were preserved."
  exit 0
fi

ARCH="$(uname -m)"
if [[ "$ARCH" != "x86_64" && "$ARCH" != "amd64" ]]; then
  echo "Error: unsupported architecture '$ARCH'. Only x86_64 Linux builds are published currently." >&2
  exit 1
fi

for cmd in curl tar; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "Error: required command '$cmd' is not installed." >&2
    exit 1
  fi
done

find_tarball_url() {
  local json="$1"
  printf '%s\n' "$json" \
    | tr ',' '\n' \
    | grep -oE 'https://github\.com/[^"]+linux-x64\.tar\.gz' \
    | head -n 1 || true
}

find_tag_name() {
  local json="$1"
  printf '%s\n' "$json" \
    | grep -oE '"tag_name"[[:space:]]*:[[:space:]]*"[^"]+"' \
    | head -n 1 \
    | sed -E 's/.*"([^"]+)"$/\1/' || true
}

echo "Checking GitHub releases for $REPO..."
RELEASE_JSON=""
DOWNLOAD_URL=""
RESOLVED_TAG=""

if [[ -n "$VERSION" ]]; then
  RELEASE_JSON="$(curl -fsSL -H "Accept: application/vnd.github+json" "https://api.github.com/repos/${REPO}/releases/tags/${VERSION}")"
  DOWNLOAD_URL="$(find_tarball_url "$RELEASE_JSON")"
  RESOLVED_TAG="$VERSION"
else
  RELEASE_JSON="$(curl -fsSL -H "Accept: application/vnd.github+json" "https://api.github.com/repos/${REPO}/releases/latest" || true)"
  DOWNLOAD_URL="$(find_tarball_url "$RELEASE_JSON")"
  RESOLVED_TAG="$(find_tag_name "$RELEASE_JSON")"
  if [[ -z "$DOWNLOAD_URL" ]]; then
    FALLBACK_JSON="$(curl -fsSL -H "Accept: application/vnd.github+json" "https://api.github.com/repos/${REPO}/releases?per_page=10")"
    DOWNLOAD_URL="$(find_tarball_url "$FALLBACK_JSON")"
    if [[ -n "$DOWNLOAD_URL" ]]; then
      RESOLVED_TAG="$(printf '%s' "$DOWNLOAD_URL" | sed -E 's|.*/download/([^/]+)/.*|\1|')"
    fi
  fi
fi

if [[ -z "$DOWNLOAD_URL" ]]; then
  echo "Error: could not find a linux-x64.tar.gz asset in GitHub Releases for $REPO." >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

TARBALL="$TMP_DIR/offlineplayer-linux-x64.tar.gz"
echo "Downloading OfflinePlayer ${RESOLVED_TAG:-latest}..."
echo "  $DOWNLOAD_URL"
curl -fL --progress-bar -o "$TARBALL" "$DOWNLOAD_URL"

echo "Extracting..."
tar -xzf "$TARBALL" -C "$TMP_DIR"
EXTRACTED_DIR="$TMP_DIR/OfflinePlayer"
if [[ ! -x "$EXTRACTED_DIR/bin/OfflinePlayer" ]]; then
  echo "Error: archive did not contain executable OfflinePlayer/bin/OfflinePlayer." >&2
  exit 1
fi

mkdir -p "$(dirname "$INSTALL_DIR")" "$BIN_DIR" "$APP_DIR" "$ICON_DIR"
rm -rf "${INSTALL_DIR}.new"
mv "$EXTRACTED_DIR" "${INSTALL_DIR}.new"
rm -rf "$INSTALL_DIR"
mv "${INSTALL_DIR}.new" "$INSTALL_DIR"

ln -sf "$INSTALL_DIR/bin/OfflinePlayer" "$BIN_LINK"

cat > "$ICON_FILE" <<'EOF'
<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 108 108">
  <rect width="108" height="108" rx="22" fill="#071212"/>
  <circle cx="54" cy="54" r="42" fill="#0D2624"/>
  <path d="M42 32 L74 50 L42 68 Z" fill="#80CBC4"/>
  <rect x="34" y="74" width="40" height="4" rx="2" fill="#ECEFF1"/>
  <path d="M52 58 L56 58 L56 67 L61 67 L54 73 L47 67 L52 67 Z" fill="#90CAF9"/>
</svg>
EOF

cat > "$DESKTOP_FILE" <<EOF
[Desktop Entry]
Type=Application
Name=OfflinePlayer
Comment=Lightweight offline media sync and player (FTP/FTPS, SFTP, WebDAV, Jellyfin)
Exec=$BIN_LINK
Icon=offlineplayer
Terminal=false
Categories=AudioVideo;Video;Player;
StartupWMClass=com-offlineplayer-desktop-MainKt
EOF
chmod +x "$DESKTOP_FILE"

if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database "$APP_DIR" >/dev/null 2>&1 || true
fi
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
  gtk-update-icon-cache -f -t "$HOME/.local/share/icons/hicolor" >/dev/null 2>&1 || true
fi

echo ""
echo "OfflinePlayer ${RESOLVED_TAG:-latest} installed successfully!"
echo "  Binary:   $BIN_LINK"
echo "  App dir:  $INSTALL_DIR"
echo "  Launcher: $DESKTOP_FILE"
echo ""
case ":$PATH:" in
  *":$BIN_DIR:"*) echo "Run 'offlineplayer' in a terminal or open it from your app launcher." ;;
  *) echo "Tip: add '$BIN_DIR' to your PATH to run 'offlineplayer' from any terminal." ;;
esac
if ! command -v mpv >/dev/null 2>&1 && ! command -v vlc >/dev/null 2>&1; then
  echo "Tip: install 'mpv' (recommended) or 'vlc' for full codec & sidecar subtitle support."
fi
