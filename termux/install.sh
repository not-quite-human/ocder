# Ocder: Termux tarafı kurulum. Ocder uygulaması bu betiği RUN_COMMAND ile çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder-install <daemon_jar_url> <sha256>
set -eu
URL="$1"; SHA="$2"
case "$URL" in https://github.com/*/releases/download/*/ocder-daemon.jar) ;; *) echo "geçersiz adres"; exit 2 ;; esac
case "$SHA" in [0-9a-f]*) [ ${#SHA} -eq 64 ] || { echo "geçersiz özet"; exit 2; } ;; *) echo "geçersiz özet"; exit 2 ;; esac

echo "[1/3] Paketler kuruluyor (openjdk-21, git, gh)…"
export DEBIAN_FRONTEND=noninteractive
yes | pkg install -y openjdk-21 git gh termux-api >/dev/null 2>&1 || yes | pkg install -y openjdk-21 git gh

echo "[2/3] Daemon indiriliyor ve doğrulanıyor…"
umask 077
mkdir -p "$HOME/.ocder/bin"
TMP="$HOME/.ocder/bin/.ocder-daemon.jar.part"
curl -fsSL --retry 3 -o "$TMP" "$URL"
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
if [ "$GOT" != "$SHA" ]; then rm -f "$TMP"; echo "SHA-256 uyuşmuyor! beklenen $SHA, gelen $GOT"; exit 3; fi
mv -f "$TMP" "$HOME/.ocder/bin/ocder-daemon.jar"

echo "[3/3] Kontrol"
java -jar "$HOME/.ocder/bin/ocder-daemon.jar" doctor || true
echo "TAMAM"
