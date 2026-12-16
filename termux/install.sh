# Ocder: Termux tarafı kurulum. Ocder uygulaması bu betiği RUN_COMMAND ile çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder-install <daemon_jar_url> <sha256>
# Aynı anda ikinci kez çalıştırılırsa temiz çıkar; başka bir apt işlemi sürüyorsa bitmesini bekler.
set -eu
URL="$1"; SHA="$2"
case "$URL" in https://github.com/*/releases/download/*/ocder-daemon.jar) ;; *) echo "geçersiz adres"; exit 2 ;; esac
case "$SHA" in [0-9a-f]*) [ ${#SHA} -eq 64 ] || { echo "geçersiz özet"; exit 2; } ;; *) echo "geçersiz özet"; exit 2 ;; esac

umask 077
mkdir -p "$HOME/.ocder/bin" "$HOME/.ocder/logs"
LOCK="$HOME/.ocder/.install.lock"
if ! mkdir "$LOCK" 2>/dev/null; then
  OLD=$(cat "$LOCK/pid" 2>/dev/null || true)
  if [ -n "$OLD" ] && kill -0 "$OLD" 2>/dev/null; then
    echo "Kurulum zaten çalışıyor (süreç $OLD). Bitmesini bekleyip Ocder'da 'Yeniden kontrol et'e basın."
    exit 4
  fi
  rm -rf "$LOCK"; mkdir "$LOCK"
fi
echo $$ > "$LOCK/pid"
trap 'rm -rf "$LOCK"' EXIT

LOG="$HOME/.ocder/logs/install.log"
: > "$LOG"
export DEBIAN_FRONTEND=noninteractive
# Başka bir apt/dpkg işlemi kilidi tutuyorsa hata vermek yerine en çok 10 dakika bekle.
APT="apt-get -y -o DPkg::Lock::Timeout=600 -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold"
apt_step() {
  if ! "$@" >> "$LOG" 2>&1; then
    echo "HATA: '$*' başarısız. Son satırlar:"; tail -n 15 "$LOG"; exit 5
  fi
}

echo "[1/4] Paket listesi ve yarım kalmış güncellemeler…"
dpkg --configure -a >> "$LOG" 2>&1 || true
apt_step $APT update
apt_step $APT full-upgrade

echo "[2/4] Paketler kuruluyor (openjdk-21, git, gh, termux-api)…"
apt_step $APT install openjdk-21 git gh termux-api

echo "[3/4] Daemon indiriliyor ve doğrulanıyor…"
TMP="$HOME/.ocder/bin/.ocder-daemon.jar.part"
curl -fsSL --retry 3 -o "$TMP" "$URL"
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
if [ "$GOT" != "$SHA" ]; then rm -f "$TMP"; echo "SHA-256 uyuşmuyor! beklenen $SHA, gelen $GOT"; exit 3; fi
mv -f "$TMP" "$HOME/.ocder/bin/ocder-daemon.jar"

echo "[4/4] Kontrol"
if java -jar "$HOME/.ocder/bin/ocder-daemon.jar" doctor; then
  echo "TAMAM"
else
  echo "EKSİK: yukarıda BULUNAMADI yazan araçlar çalışmıyor. Termux'ta 'pkg upgrade' çalıştırıp kurulumu yeniden deneyin."
  exit 6
fi
