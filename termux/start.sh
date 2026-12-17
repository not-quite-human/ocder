# Ocder daemon'unu arka planda başlatır (zaten çalışıyorsa bir şey yapmaz).
# Kullanım: bash -c "<bu dosya>" ocder-start
set -eu
# Desen köşeli parantezli: betik "bash -c <metin>" ile çalıştığı için kendi komut satırı da bu metni içerir; parantez, pgrep/pkill'in betiğin kendisini bulmasını engeller.
JAR="$HOME/.ocder/bin/ocder-daemon.jar"
OUT="$HOME/.ocder/logs/daemon.out"
[ -f "$JAR" ] || { echo "daemon kurulu değil"; exit 2; }
up() { [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://127.0.0.1:7420/health || true)" != "000" ]; }
# Çalışan daemon'un hangi JAR'la açıldığı burada tutulur. JAR değiştiyse (yeni kurulum) eski süreç yeniden başlatılır;
# kayıt yoksa (bu betikten önce açılmış eski bir daemon) de yeniden başlatılır.
STAMP="$HOME/.ocder/run/daemon.jar.sha256"
SUM=$(sha256sum "$JAR" | cut -d' ' -f1)
if pgrep -f "ocder-daemo[n][.]jar serve" >/dev/null 2>&1 && up; then
  if [ "$(cat "$STAMP" 2>/dev/null || true)" = "$SUM" ]; then echo "zaten çalışıyor"; exit 0; fi
  echo "eski sürüm çalışıyor, yeniden başlatılıyor"
fi
pkill -f "ocder-daemo[n][.]jar serve" 2>/dev/null || true
# Eski süreç veritabanı kilidini bırakana kadar bekle (en çok 10 sn).
i=0; while pgrep -f "ocder-daemo[n][.]jar serve" >/dev/null 2>&1 && [ $i -lt 10 ]; do sleep 1; i=$((i + 1)); done
pkill -9 -f "ocder-daemo[n][.]jar serve" 2>/dev/null || true
mkdir -p "$HOME/.ocder/run"
printf '%s\n' "$SUM" > "$STAMP"
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock || true
mkdir -p "$HOME/.ocder/logs"
nohup java -Xmx256m -Dfile.encoding=UTF-8 -jar "$JAR" serve >> "$OUT" 2>&1 &
PID=$!
# Java'nın açılması yavaş telefonlarda birkaç saniye sürer; en çok 30 sn bekle.
i=0
while [ $i -lt 30 ]; do
  if up; then echo "başlatıldı"; exit 0; fi
  if ! kill -0 "$PID" 2>/dev/null; then break; fi
  sleep 1; i=$((i + 1))
done
echo "HATA: daemon başlamadı. Son satırlar ($OUT):"
tail -n 20 "$OUT" 2>/dev/null || true
exit 7
