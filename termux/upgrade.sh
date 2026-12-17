# Ocder: yalnızca daemon JAR'ını günceller (paket kurmaz). Uygulama, Termux'ta eski bir daemon bulunca bunu kendisi çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder-upgrade <daemon_jar_url> <sha256>
# Veritabanı, anahtarlar ve ayarlar (~/.ocder) olduğu gibi kalır; eski süreci start.sh kapatıp yenisini açar.
set -eu
URL="$1"; SHA="$2"
case "$URL" in http://127.0.0.1:[0-9]*/[0-9a-f]*/ocder-daemon.jar) ;; *) echo "geçersiz adres"; exit 2 ;; esac
case "$URL" in *[!A-Za-z0-9:/._-]*) echo "geçersiz adres"; exit 2 ;; esac
case "$SHA" in [0-9a-f]*) [ ${#SHA} -eq 64 ] || { echo "geçersiz özet"; exit 2; } ;; *) echo "geçersiz özet"; exit 2 ;; esac

umask 077
mkdir -p "$HOME/.ocder/bin"
LOCK="$HOME/.ocder/.install.lock"
if ! mkdir "$LOCK" 2>/dev/null; then
  OLD=$(cat "$LOCK/pid" 2>/dev/null || true)
  if [ -n "$OLD" ] && kill -0 "$OLD" 2>/dev/null; then echo "Kurulum sürüyor (süreç $OLD)."; exit 4; fi
  rm -rf "$LOCK"; mkdir "$LOCK"
fi
echo $$ > "$LOCK/pid"
trap 'rm -rf "$LOCK"' EXIT

JAR="$HOME/.ocder/bin/ocder-daemon.jar"
if [ -f "$JAR" ] && [ "$(sha256sum "$JAR" | cut -d' ' -f1)" = "$SHA" ]; then
  echo "JAR zaten güncel"
  exit 0
fi
command -v curl >/dev/null 2>&1 || { echo "HATA: curl yok; uygulamada Yeniden kur'u kullanın."; exit 3; }
TMP="$HOME/.ocder/bin/.ocder-daemon.jar.part"
if ! curl -fsS --retry 3 --noproxy 127.0.0.1 -o "$TMP" "$URL"; then
  rm -f "$TMP"; echo "HATA: daemon uygulamadan alınamadı."; exit 3
fi
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
if [ "$GOT" != "$SHA" ]; then rm -f "$TMP"; echo "SHA-256 uyuşmuyor! beklenen $SHA, gelen $GOT"; exit 3; fi
mv -f "$TMP" "$JAR"
echo "JAR güncellendi"
