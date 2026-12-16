#!/data/data/com.termux/files/usr/bin/bash
# Ocder daemon kurulumu (yol haritası 1.27 adım 2).
# Kullanım: install.sh <sürüm> <sha256>
#   <sürüm>  APK sürümüyle eşleşen release, ör. 1.1.42
#   <sha256> APK'ya derleme sırasında gömülen ocder-daemon.jar özeti
# Ortam: OCDER_SKIP_PKG=1 paket kurulumunu atlar (test için).
set -euo pipefail
umask 077

REPO="not-quite-human/ocder"
VERSION="${1:-}"
SHA="${2:-}"

die() { echo "ocder-install: $*" >&2; exit 1; }

[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "geçersiz sürüm: '$VERSION'"
[[ "$SHA" =~ ^[0-9a-f]{64}$ ]] || die "geçersiz SHA-256"

if [[ "${OCDER_SKIP_PKG:-0}" != "1" ]]; then
  pkg install -y openjdk-21 git gh nodejs
fi

if ! command -v opencode >/dev/null 2>&1; then
  echo "ocder-install: OpenCode bulunamadı. Kurmak için: npm install -g opencode-ai"
fi

ROOT="$HOME/.ocder"
BIN="$ROOT/bin"
mkdir -p "$BIN" "$ROOT/logs"
chmod 700 "$ROOT" "$BIN" "$ROOT/logs"

TMP="$(mktemp "$BIN/ocder-daemon.jar.XXXXXX")"
trap 'rm -f "$TMP"' EXIT

URL="https://github.com/$REPO/releases/download/v$VERSION/ocder-daemon.jar"
curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 \
  --retry 3 --output "$TMP" "$URL" || die "indirme başarısız: $URL"

ACTUAL="$(sha256sum "$TMP" | cut -d' ' -f1)"
[[ "$ACTUAL" == "$SHA" ]] || die "SHA-256 eşleşmedi; dosya kurulmadı"

chmod 600 "$TMP"
mv -f "$TMP" "$BIN/ocder-daemon.jar"
trap - EXIT
echo "ocder-install: ocder-daemon $VERSION kuruldu"
