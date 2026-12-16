#!/data/data/com.termux/files/usr/bin/bash
# Ocder daemon'unu arka planda başlatır (yol haritası 1.27 adım 3).
# Zaten çalışıyorsa bir şey yapmaz.
set -euo pipefail
umask 077

ROOT="$HOME/.ocder"
JAR="$ROOT/bin/ocder-daemon.jar"
PID_FILE="$ROOT/daemon.pid"
LOG="$ROOT/logs/daemon.log"

[[ -f "$JAR" ]] || { echo "ocder-start: daemon kurulu değil (önce install.sh)" >&2; exit 1; }
mkdir -p "$ROOT/logs"

if [[ -f "$PID_FILE" ]]; then
  pid="$(cat "$PID_FILE")"
  if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null \
     && tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q 'ocder-daemon.jar'; then
    echo "ocder-start: zaten çalışıyor (pid $pid)"
    exit 0
  fi
fi

if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock
fi

nohup java -Xmx256m -jar "$JAR" serve >>"$LOG" 2>&1 &
echo $! > "$PID_FILE"
echo "ocder-start: başlatıldı (pid $!)"
