#!/usr/bin/env bash
# termux/start.sh, stop.sh ve upgrade.sh için sahte java/curl ile davranış testi (CI'da PR denetiminde çalışır).
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
T=$(mktemp -d); trap 'pkill -f "ocder-daemo[n][.]jar serve" 2>/dev/null; kill "${SRV:-0}" 2>/dev/null; rm -rf "$T"' EXIT
FAIL=0
expect() { if printf '%s' "$2" | grep -q -- "$3"; then echo "ok   $1"; else echo "FAIL $1: '$3' bekleniyordu, gelen: $2"; FAIL=1; fi; }

mkdir -p "$T/bin" "$T/home/.ocder/bin"
cat > "$T/bin/java" <<'X'
#!/bin/bash
touch "$HOME/.up"; trap 'rm -f "$HOME/.up"; exit 0' TERM; while true; do sleep 1; done
X
cat > "$T/bin/curl" <<'X'
#!/bin/bash
case "$*" in *7420*) [ -f "$HOME/.up" ] && printf 401 || printf 000 ;; *) exec /usr/bin/curl "$@" ;; esac
X
chmod +x "$T/bin/java" "$T/bin/curl"
sh_run() { HOME="$T/home" PATH="$T/bin:$PATH" bash -c "$(cat "$ROOT/termux/$1")" "ocder-x" "${@:2}" 2>&1; }

echo v1 > "$T/home/.ocder/bin/ocder-daemon.jar"
expect "ilk başlatma" "$(sh_run start.sh)" "başlatıldı"
expect "aynı JAR'da dokunmaz" "$(sh_run start.sh)" "zaten çalışıyor"
rm -f "$T/home/.ocder/run/daemon.jar.sha256"
expect "kaydı olmayan eski süreç yeniden başlar" "$(sh_run start.sh)" "eski sürüm çalışıyor"
echo v2 > "$T/home/.ocder/bin/ocder-daemon.jar"
expect "JAR değişince yeniden başlar" "$(sh_run start.sh)" "eski sürüm çalışıyor"
expect "tek süreç kalır" "$(pgrep -fc 'ocder-daemo[n][.]jar serve')" "^1$"
expect "durdurma" "$(sh_run stop.sh)" "durduruldu"
expect "süreç kalmaz" "$(pgrep -fc 'ocder-daemo[n][.]jar serve' || true)" "^0$"

mkdir -p "$T/srv/abc123"; head -c 2000 /dev/urandom > "$T/srv/abc123/ocder-daemon.jar"
SHA=$(sha256sum "$T/srv/abc123/ocder-daemon.jar" | cut -d' ' -f1)
PORT=$((20000 + RANDOM % 20000))
(cd "$T/srv" && exec python3 -m http.server "$PORT" --bind 127.0.0.1 >/dev/null 2>&1) & SRV=$!
for _ in $(seq 20); do /usr/bin/curl -s -o /dev/null "http://127.0.0.1:$PORT/" && break; sleep 0.3; done
U="http://127.0.0.1:$PORT/abc123/ocder-daemon.jar"
expect "upgrade JAR'ı değiştirir" "$(sh_run upgrade.sh "$U" "$SHA")" "JAR güncellendi"
expect "upgrade aynı JAR'da indirmez" "$(sh_run upgrade.sh "$U" "$SHA")" "zaten güncel"
expect "upgrade yanlış özeti reddeder" "$(sh_run upgrade.sh "$U" "$(printf '0%.0s' $(seq 64))")" "uyuşmuyor"
expect "yanlış özette eski JAR kalır" "$(sha256sum "$T/home/.ocder/bin/ocder-daemon.jar" | cut -d' ' -f1)" "$SHA"
expect "upgrade dış adresi reddeder" "$(sh_run upgrade.sh "http://example.com/a/ocder-daemon.jar" "$SHA")" "geçersiz adres"
exit $FAIL
