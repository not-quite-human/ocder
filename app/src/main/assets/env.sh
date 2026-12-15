# Ocder: her hesap için ayrı OpenCode ortamı (XDG dizinleri) kurar ve komutu çalıştırır.
# Kullanım: bash -c "<bu dosya>" ocder <komut> <hesapId> <çalışmaDizini> [argümanlar...]
CMD="$1"; ID="$2"; WD="$3"; shift 3
A="$HOME/.ocder/accounts/$ID"
mkdir -p "$A/data" "$A/config" "$A/state" "$A/cache"
export XDG_DATA_HOME="$A/data" XDG_CONFIG_HOME="$A/config" XDG_STATE_HOME="$A/state" XDG_CACHE_HOME="$A/cache"
export OCDER_ACCOUNT="$ID"
cd "$WD" 2>/dev/null || cd "$HOME"

case "$CMD" in
  run)         OC="$1"; shift; exec $OC run "$@" ;;
  check)       OC="$1"; echo "hesap dizini: $A"; echo "calisma dizini: $(pwd)"; command -v ${OC%% *} || echo "komut bulunamadi: $OC"; $OC --version 2>&1 ;;
  writekey)    mkdir -p "$XDG_DATA_HOME/opencode"; printf '%s' "$1" > "$XDG_DATA_HOME/opencode/auth.json"; chmod 600 "$XDG_DATA_HOME/opencode/auth.json"; echo ok ;;
  shell)       OC="$1"; shift; export OC; bash -c "$1" 2>&1 ;;
  interactive) exec bash -i ;;
  login)       OC="$1"; $OC auth login; echo; printf 'Bitti. Kapatmak icin Enter...'; read _ ;;
  wipe)        rm -rf "$A" ;;
  *)           echo "bilinmeyen komut: $CMD"; exit 2 ;;
esac
