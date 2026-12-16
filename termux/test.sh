#!/usr/bin/env bash
# termux/ betiklerinin testleri; sahte curl/java/pkg ile geçici HOME'da çalışır.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAKE="$WORK/fakebin"; mkdir -p "$FAKE"
fail() { echo "BAŞARISIZ: $*" >&2; exit 1; }

# Sahte curl: --output hedefine sabit içerik yazar.
cat > "$FAKE/curl" <<'C'
#!/usr/bin/env bash
out=""
while [[ $# -gt 0 ]]; do [[ "$1" == "--output" ]] && { out="$2"; shift; }; shift; done
printf 'sahte-jar' > "$out"
C
cat > "$FAKE/java" <<'J'
#!/usr/bin/env bash
exec -a "java ocder-daemon.jar" sleep 30
J
chmod +x "$FAKE"/*
GOOD="$(printf 'sahte-jar' | sha256sum | cut -d' ' -f1)"
BAD="$(printf 'x' | sha256sum | cut -d' ' -f1)"

run() { env -i PATH="$FAKE:/usr/bin:/bin" HOME="$WORK/home" OCDER_SKIP_PKG=1 bash "$@"; }
mkdir -p "$WORK/home"

run "$HERE/install.sh" 1.2.3 "$GOOD" >/dev/null || fail "geçerli kurulum"
[[ "$(cat "$WORK/home/.ocder/bin/ocder-daemon.jar")" == "sahte-jar" ]] || fail "jar yazılmadı"
[[ "$(stat -c %a "$WORK/home/.ocder")" == "700" ]] || fail "HOME/.ocder 700 değil"
[[ "$(stat -c %a "$WORK/home/.ocder/bin/ocder-daemon.jar")" == "600" ]] || fail "jar 600 değil"

rm "$WORK/home/.ocder/bin/ocder-daemon.jar"
if run "$HERE/install.sh" 1.2.3 "$BAD" 2>/dev/null; then fail "yanlış SHA kabul edildi"; fi
[[ ! -e "$WORK/home/.ocder/bin/ocder-daemon.jar" ]] || fail "yanlış SHA'da jar kaldı"
[[ -z "$(ls "$WORK/home/.ocder/bin")" ]] || fail "geçici dosya kaldı"

if run "$HERE/install.sh" '1.2.3;id' "$GOOD" 2>/dev/null; then fail "geçersiz sürüm kabul edildi"; fi
if run "$HERE/install.sh" 1.2.3 "ABC" 2>/dev/null; then fail "geçersiz SHA biçimi kabul edildi"; fi

if run "$HERE/start.sh" 2>/dev/null; then fail "jar yokken başladı"; fi
run "$HERE/install.sh" 1.2.3 "$GOOD" >/dev/null
run "$HERE/start.sh" | grep -q "başlatıldı" || fail "başlatma"
pid="$(cat "$WORK/home/.ocder/daemon.pid")"
run "$HERE/start.sh" | grep -q "zaten çalışıyor" || fail "ikinci başlatma tekrar başlattı"
kill "$pid"

echo "termux testleri geçti"
