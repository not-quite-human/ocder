# Ocder daemon'unu durdurur.
pkill -f "ocder-daemo[n][.]jar serve" && echo "durduruldu" || echo "çalışmıyordu"
command -v termux-wake-unlock >/dev/null 2>&1 && termux-wake-unlock || true
