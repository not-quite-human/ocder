#!/usr/bin/env bash
# Ocder APK'ları için kalıcı imza anahtarı: bir kez çalıştır, yeni sürümler eskisinin üzerine kurulsun.
# İSTEĞE BAĞLI: Şimdilik gerekmez, debug APK'lar repodaki sabit app/debug.keystore ile imzalanır.
# Bu betik ileride gizli bir anahtara geçmek içindir; imzayı değiştirir, telefonda bir kez kaldır-kur gerekir.
#
# Ne yapar:
#   1. ~/.ocder-imza/ocder.keystore yoksa rastgele parolalı yeni bir anahtar üretir (varsa onu kullanır).
#   2. Anahtarı ve parolayı GitHub Secrets'a yazar: DEBUG_KEYSTORE_B64, DEBUG_KEYSTORE_PASSWORD, DEBUG_KEY_ALIAS.
#      Anahtar bu cihazdan doğrudan GitHub'a gider; hiçbir yere yazdırılmaz, repoya girmez.
#
# Gerekenler: keytool (openjdk), gh (`gh auth login` ile giriş yapılmış ve repoda yönetici).
# Termux'ta Ocder kurulumu ikisini de kurar.
#
# Kullanım:  bash scripts/imza-anahtari.sh [sahip/repo]      (varsayılan: not-quite-human/ocder)
# İleride repo değişirse (ör. gizli bir repoya taşınınca) AYNI anahtarla yeniden çalıştır:
#   bash scripts/imza-anahtari.sh not-quite-human/ocder.dev
#
# ~/.ocder-imza klasörünü sakla (yedekle). Kaybolursa yeni anahtar gerekir ve uygulama bir kez daha
# kaldırılıp kurulmak zorunda kalır.
set -euo pipefail

REPO="${1:-not-quite-human/ocder}"
DIR="$HOME/.ocder-imza"
KS="$DIR/ocder.keystore"
PASSFILE="$DIR/parola.txt"
ALIAS="ocder"

for c in keytool gh base64; do
  command -v "$c" >/dev/null || { echo "Eksik: $c (Termux: pkg install openjdk-21 gh)"; exit 1; }
done
gh auth status >/dev/null 2>&1 || { echo "Önce GitHub'a giriş yap: gh auth login"; exit 1; }

umask 077
mkdir -p "$DIR"
if [ -f "$KS" ]; then
  echo "Var olan anahtar kullanılıyor: $KS"
  [ -s "$PASSFILE" ] || { echo "Parola dosyası yok: $PASSFILE"; exit 1; }
else
  head -c 32 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32 > "$PASSFILE"
  PASS="$(cat "$PASSFILE")"
  keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 3072 \
    -validity 10000 -dname "CN=Ocder" -storepass "$PASS" -keypass "$PASS" >/dev/null 2>&1
  echo "Yeni anahtar üretildi: $KS"
fi
PASS="$(cat "$PASSFILE")"

base64 -w0 "$KS" | gh secret set DEBUG_KEYSTORE_B64 -R "$REPO"
printf '%s' "$PASS" | gh secret set DEBUG_KEYSTORE_PASSWORD -R "$REPO"
printf '%s' "$ALIAS" | gh secret set DEBUG_KEY_ALIAS -R "$REPO"

FP="$(keytool -list -keystore "$KS" -storepass "$PASS" -alias "$ALIAS" -v 2>/dev/null | grep -m1 'SHA256:' | awk '{print $2}' | tr -d ':' | tr 'A-F' 'a-f')"
echo
echo "TAMAM: $REPO için imza secret'ları kaydedildi."
echo "Sertifika SHA-256: $FP"
echo "Bundan sonraki her sürümün GitHub Actions özetinde aynı parmak izi görünmeli."
echo "Bu anahtarla imzalanan İLK sürümü kurmadan önce uygulamayı bir kez kaldır; sonrakiler üzerine kurulur."
