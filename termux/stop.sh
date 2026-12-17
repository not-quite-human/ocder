# Ocder daemon'unu durdurur.
if pkill -f "ocder-daemo[n][.]jar serve"; then
  # Veritabanı kilidi bırakılsın diye sürecin gerçekten kapanmasını bekle (en çok 10 sn).
  i=0; while pgrep -f "ocder-daemo[n][.]jar serve" >/dev/null 2>&1 && [ $i -lt 10 ]; do sleep 1; i=$((i + 1)); done
  pkill -9 -f "ocder-daemo[n][.]jar serve" 2>/dev/null || true
  echo "durduruldu"
else echo "çalışmıyordu"; fi
command -v termux-wake-unlock >/dev/null 2>&1 && termux-wake-unlock || true
