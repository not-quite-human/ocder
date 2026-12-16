# Ocder daemon'unu arka planda başlatır (zaten çalışıyorsa bir şey yapmaz).
# Kullanım: bash -c "<bu dosya>" ocder-start
set -eu
JAR="$HOME/.ocder/bin/ocder-daemon.jar"
[ -f "$JAR" ] || { echo "daemon kurulu değil"; exit 2; }
if pgrep -f "ocder-daemon.jar serve" >/dev/null 2>&1; then echo "zaten çalışıyor"; exit 0; fi
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock || true
mkdir -p "$HOME/.ocder/logs"
nohup java -Xmx256m -Dfile.encoding=UTF-8 -jar "$JAR" serve >> "$HOME/.ocder/logs/daemon.out" 2>&1 &
sleep 1
echo "başlatıldı"
