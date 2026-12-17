# Ocder: Termux tarafı kurulum. Ocder uygulaması bu betiği RUN_COMMAND ile çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder-install <daemon_jar_url> <sha256>
# Daemon JAR'ı APK'nın içindedir; uygulama onu bu kurulum süresince yalnızca 127.0.0.1'de verir.
# Aynı anda ikinci kez çalıştırılırsa temiz çıkar; başka bir apt işlemi sürüyorsa bitmesini bekler.
set -eu
URL="$1"; SHA="$2"
case "$URL" in http://127.0.0.1:[0-9]*/[0-9a-f]*/ocder-daemon.jar) ;; *) echo "geçersiz adres"; exit 2 ;; esac
case "$URL" in *[!A-Za-z0-9:/._-]*) echo "geçersiz adres"; exit 2 ;; esac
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

echo "[1/5] Daemon uygulamadan alınıyor ve doğrulanıyor…"
# JAR'ı ilk adımda al: uygulamanın verdiği yerel adres yalnızca kurulum sürerken açıktır.
command -v curl >/dev/null 2>&1 || apt_step $APT install curl
TMP="$HOME/.ocder/bin/.ocder-daemon.jar.part"
if ! curl -fsS --retry 3 --noproxy 127.0.0.1 -o "$TMP" "$URL"; then
  rm -f "$TMP"; echo "HATA: daemon uygulamadan alınamadı. Ocder açıkken kurulumu yeniden deneyin."; exit 3
fi
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
if [ "$GOT" != "$SHA" ]; then rm -f "$TMP"; echo "SHA-256 uyuşmuyor! beklenen $SHA, gelen $GOT"; exit 3; fi
mv -f "$TMP" "$HOME/.ocder/bin/ocder-daemon.jar"

echo "[2/5] Paket listesi ve yarım kalmış güncellemeler…"
dpkg --configure -a >> "$LOG" 2>&1 || true
apt_step $APT update
apt_step $APT full-upgrade

echo "[3/5] Paketler kuruluyor (openjdk-21, git, gh, termux-api, glibc-runner)…"
apt_step $APT install openjdk-21 git gh termux-api glibc-repo
apt_step $APT update
apt_step $APT install glibc-runner

# Resmî OpenCode ikilisi glibc ister (yorumlayıcısı /lib/ld-linux-aarch64.so.1); Termux bionic olduğu için
# doğrudan çalıştırınca "required file not found" verir. glibc-runner (grun) ile çalıştırılır.
# Sürüm ve SHA-512 burada sabittir: npm'deki paket değişse bile doğrulanmamış ikili kurulmaz.
OC_VER="1.19.6"
OC_SHA512="5a79597ba060c4a31e6ae9e25ab7e228d4aadad933e051b001db0131e37958fc2cc54455bba426d9e42ebf54af98960612634ac7255f5f79b5c28aef70ff9cf5"
OC_DIR="$HOME/.ocder/opencode/$OC_VER"
echo "[4/5] OpenCode $OC_VER (glibc, grun ile)…"
if [ "$(uname -m)" != "aarch64" ]; then
  echo "UYARI: cihaz $(uname -m); hazır OpenCode sadece aarch64 için kuruluyor. OpenCode'u kendin kurup Ayarlar'dan komutu gir."
elif [ ! -x "$OC_DIR/bin/opencode" ]; then
  OCT="$HOME/.ocder/opencode/.part.tgz"
  mkdir -p "$HOME/.ocder/opencode"
  if curl -fsSL --retry 3 -o "$OCT" "https://registry.npmjs.org/opencode-linux-arm64/-/opencode-linux-arm64-$OC_VER.tgz" \
     && [ "$(sha512sum "$OCT" | cut -d' ' -f1)" = "$OC_SHA512" ]; then
    rm -rf "$OC_DIR.tmp"; mkdir -p "$OC_DIR.tmp"
    tar -xzf "$OCT" -C "$OC_DIR.tmp" --strip-components=1 package/bin/opencode
    chmod 700 "$OC_DIR.tmp/bin/opencode"
    rm -rf "$OC_DIR"; mv "$OC_DIR.tmp" "$OC_DIR"
  else
    echo "UYARI: OpenCode indirilemedi ya da SHA-512 uyuşmadı; kurulmadı."
  fi
  rm -f "$OCT"
fi
if [ -x "$OC_DIR/bin/opencode" ]; then
  # Sarmalayıcı: Termux'un bionic LD_PRELOAD'u glibc ikilisini bozar, grun ile glibc yükleyicisinden başlatılır.
  W="$HOME/.ocder/bin/opencode"
  printf '%s\n' "#!$PREFIX/bin/sh" "unset LD_PRELOAD" "exec grun \"$OC_DIR/bin/opencode\" \"\$@\"" > "$W.tmp"
  chmod 700 "$W.tmp"; mv -f "$W.tmp" "$W"
  if "$W" --version >> "$LOG" 2>&1; then echo "OpenCode çalışıyor: $("$W" --version 2>/dev/null | head -n1)"
  else echo "UYARI: OpenCode grun ile başlamadı (ayrıntı: $LOG). Topluluk uyarlamasını kurup Ayarlar > OpenCode komutu'na yolunu yazabilirsin."; fi
fi

echo "[5/5] Kontrol"
if java -jar "$HOME/.ocder/bin/ocder-daemon.jar" doctor; then
  echo "TAMAM"
else
  echo "EKSİK: yukarıda BULUNAMADI yazan araçlar çalışmıyor. Termux'ta 'pkg upgrade' çalıştırıp kurulumu yeniden deneyin."
  exit 6
fi
