# Ocder: Termux tarafı kurulum. Ocder uygulaması bu betiği RUN_COMMAND ile çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder-install <daemon_jar_url> <sha256>
#           bash -c "<bu dosya>" ocder-install --yalnizca-baslaticilar   (yalnızca Ubuntu başlatıcılarını yazar; test için)
# Daemon JAR'ı APK'nın içindedir; uygulama onu bu kurulum süresince yalnızca 127.0.0.1'de verir.
# Aynı anda ikinci kez çalıştırılırsa temiz çıkar; başka bir apt işlemi sürüyorsa bitmesini bekler.
set -eu

# Yapay zekâ araçları (OpenCode, Claude Code) Termux'ta değil, Termux içindeki Ubuntu'da (proot-distro) çalışır:
# resmî Linux ikilileri glibc ister, Termux ise bionic kullanır. Daemon Termux'ta kalır ve araçları şu başlatıcılarla çalıştırır:
#   ~/.ocder/bin/ocder-ubuntu        Termux tarafı: proot-distro login ubuntu ile aracı başlatır (argv olduğu gibi geçer).
#   ~/.ocder/bin/ocder-ubuntu-guest  Ubuntu tarafı: Ocder'ın ortam değişkenlerini yükler, programı başlatır.
#   ~/.ocder/bin/opencode, claude, codex  Araç komutları; hepsi ocder-ubuntu'ya gider.
UBUNTU_IMAGE="ubuntu:24.04"
write_launchers() {
  mkdir -p "$HOME/.ocder/bin"
  local W="$HOME/.ocder/bin/ocder-ubuntu" G="$HOME/.ocder/bin/ocder-ubuntu-guest"
  { printf '#!%s/bin/bash\n' "${PREFIX:-/usr}"; cat <<'OCDER_UBUNTU'; } > "$W.tmp"
# Ocder: bir aracı Ubuntu'da (proot-distro) çalıştırır. install.sh yazar; elle değiştirme.
# Kullanım: ocder-ubuntu <program> [argümanlar...]. Argümanlar ve çalışma dizini olduğu gibi geçer.
# Ubuntu, Termux'un ortam değişkenlerini devralmaz. Ocder'ın verdiği değişkenler (bazıları sır) argv'de
# görünmesin diye 600 izinli bir dosyayla geçer; Ubuntu tarafı dosyayı okuyunca siler.
set -eu
[ $# -ge 1 ] || { echo "kullanım: ocder-ubuntu <program> [argümanlar]" >&2; exit 2; }
umask 077
mkdir -p "$HOME/.ocder/run"
ENVF=$(mktemp "$HOME/.ocder/run/ubuntu-env.XXXXXX")
for v in XDG_DATA_HOME XDG_CONFIG_HOME XDG_STATE_HOME XDG_CACHE_HOME OCDER_ACCOUNT CLAUDE_CONFIG_DIR MCP_TOOL_TIMEOUT          DISABLE_AUTOUPDATER OPENCODE_SERVER_PASSWORD OPENCODE_SERVER_USERNAME GIT_TERMINAL_PROMPT GIT_EDITOR LANG LC_ALL; do
  if [ -n "${!v+x}" ]; then printf 'export %s=%q\n' "$v" "${!v}" >> "$ENVF"; fi
done
exec proot-distro login ubuntu --work-dir "$PWD" --env "OCDER_ENV_FILE=$ENVF" -- bash "$HOME/.ocder/bin/ocder-ubuntu-guest" "$@"
OCDER_UBUNTU
  cat > "$G.tmp" <<'OCDER_GUEST'
# Ocder: Ubuntu içinde çalışır (ocder-ubuntu çağırır). Ortam dosyasını yükler, siler ve programı başlatır.
set -eu
if [ -n "${OCDER_ENV_FILE:-}" ] && [ -f "$OCDER_ENV_FILE" ]; then . "$OCDER_ENV_FILE"; rm -f "$OCDER_ENV_FILE"; fi
unset OCDER_ENV_FILE
export PATH="$HOME/.local/bin:$PATH"
exec "$@"
OCDER_GUEST
  chmod 700 "$W.tmp" "$G.tmp"; mv -f "$W.tmp" "$W"; mv -f "$G.tmp" "$G"
}
# Daemon'un çağırdığı komut: ~/.ocder/bin/<ad> → ocder-ubuntu <Ubuntu'daki program>
write_tool() {
  local W="$HOME/.ocder/bin/$1"
  printf '#!%s/bin/bash\nexec %q %q "$@"\n' "${PREFIX:-/usr}" "$HOME/.ocder/bin/ocder-ubuntu" "$2" > "$W.tmp"
  chmod 700 "$W.tmp"; mv -f "$W.tmp" "$W"
}
if [ "${1:-}" = "--yalnizca-baslaticilar" ]; then umask 077; write_launchers; write_tool claude claude; echo "başlatıcılar yazıldı"; exit 0; fi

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

echo "[1/6] Daemon uygulamadan alınıyor ve doğrulanıyor…"
# JAR'ı ilk adımda al: uygulamanın verdiği yerel adres yalnızca kurulum sürerken açıktır.
command -v curl >/dev/null 2>&1 || apt_step $APT install curl
TMP="$HOME/.ocder/bin/.ocder-daemon.jar.part"
if ! curl -fsS --retry 3 --noproxy 127.0.0.1 -o "$TMP" "$URL"; then
  rm -f "$TMP"; echo "HATA: daemon uygulamadan alınamadı. Ocder açıkken kurulumu yeniden deneyin."; exit 3
fi
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
if [ "$GOT" != "$SHA" ]; then rm -f "$TMP"; echo "SHA-256 uyuşmuyor! beklenen $SHA, gelen $GOT"; exit 3; fi
mv -f "$TMP" "$HOME/.ocder/bin/ocder-daemon.jar"

echo "[2/6] Paket listesi ve yarım kalmış güncellemeler…"
dpkg --configure -a >> "$LOG" 2>&1 || true
apt_step $APT update
apt_step $APT full-upgrade

echo "[3/6] Paketler kuruluyor (openjdk-21, git, gh, termux-api, proot-distro)…"
apt_step $APT install openjdk-21 git gh termux-api proot-distro

echo "[4/6] Ubuntu ($UBUNTU_IMAGE, proot-distro)…"
# İlk kurulum yaklaşık 1 GB indirir ve birkaç dakika sürer; sonraki kurulumlarda atlanır.
if ! proot-distro list --quiet 2>/dev/null | grep -qx ubuntu; then
  apt_step proot-distro install --name ubuntu "$UBUNTU_IMAGE"
fi
apt_step proot-distro login ubuntu -- env DEBIAN_FRONTEND=noninteractive apt-get update
apt_step proot-distro login ubuntu -- env DEBIAN_FRONTEND=noninteractive apt-get -y install curl ca-certificates git
write_launchers

# OpenCode: sürüm ve SHA-512 burada sabittir; npm'deki paket değişse bile doğrulanmamış ikili kurulmaz.
# İkili ~/.ocder altında durur (Ubuntu Termux'un dizinini aynı yolda görür) ve Ubuntu'nun glibc'siyle çalışır.
OC_VER="1.19.6"
OC_SHA512="5a79597ba060c4a31e6ae9e25ab7e228d4aadad933e051b001db0131e37958fc2cc54455bba426d9e42ebf54af98960612634ac7255f5f79b5c28aef70ff9cf5"
OC_DIR="$HOME/.ocder/opencode/$OC_VER"
echo "[5/6] OpenCode $OC_VER, Claude Code ve Codex (Ubuntu'da)…"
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
  write_tool opencode "$OC_DIR/bin/opencode"
  if "$HOME/.ocder/bin/opencode" --version >> "$LOG" 2>&1; then echo "OpenCode çalışıyor: $("$HOME/.ocder/bin/opencode" --version 2>/dev/null | head -n1)"
  else echo "UYARI: OpenCode Ubuntu'da başlamadı (ayrıntı: $LOG)."; fi
fi

# Claude Code: Anthropic'in resmî Linux kurulum komutu (https://code.claude.com/docs/en/setup), Ubuntu'da root için.
if ! proot-distro login ubuntu -- test -x /root/.local/bin/claude >> "$LOG" 2>&1; then
  proot-distro login ubuntu -- bash -c 'curl -fsSL https://claude.ai/install.sh | bash' >> "$LOG" 2>&1 \
    || echo "UYARI: Claude Code kurulamadı (ayrıntı: $LOG). Yalnızca Claude Code hesabı kullanacaksan gerekir; kurulumu yeniden deneyebilirsin."
fi
write_tool claude claude
if "$HOME/.ocder/bin/claude" --version >> "$LOG" 2>&1; then echo "Claude Code çalışıyor: $("$HOME/.ocder/bin/claude" --version 2>/dev/null | head -n1)"; fi

# OpenAI Codex CLI: OpenAI'nin resmî Linux kurulum komutu (https://github.com/openai/codex), Ubuntu'da root için (~/.local/bin/codex).
# CODEX_NON_INTERACTIVE=1: kurulum sonunda "Codex'i şimdi başlat?" sorusunu sormaz.
if ! proot-distro login ubuntu -- test -x /root/.local/bin/codex >> "$LOG" 2>&1; then
  proot-distro login ubuntu -- bash -c 'curl -fsSL https://chatgpt.com/codex/install.sh | CODEX_NON_INTERACTIVE=1 sh' >> "$LOG" 2>&1 \
    || echo "UYARI: Codex kurulamadı (ayrıntı: $LOG). Yalnızca Codex kullanacaksan gerekir; kurulumu yeniden deneyebilirsin."
fi
write_tool codex codex
if "$HOME/.ocder/bin/codex" --version >> "$LOG" 2>&1; then echo "Codex çalışıyor: $("$HOME/.ocder/bin/codex" --version 2>/dev/null | head -n1)"; fi

echo "[6/6] Kontrol"
if java -jar "$HOME/.ocder/bin/ocder-daemon.jar" doctor; then
  echo "TAMAM"
else
  echo "EKSİK: yukarıda BULUNAMADI yazan araçlar çalışmıyor. Termux'ta 'pkg upgrade' çalıştırıp kurulumu yeniden deneyin."
  exit 6
fi
