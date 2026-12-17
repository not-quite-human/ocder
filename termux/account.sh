# Bir OpenCode hesabının ortamında etkileşimli iş: giriş ya da kabuk.
# Kullanım: bash -c "<bu dosya>" ocder-account <login|claude-login|shell> <hesap_id> [opencode_ya_da_claude_komutu]
MODE="$1"; ID="$2"; OC="${3:-opencode}"
case "$ID" in [a-z0-9][a-z0-9][a-z0-9][a-z0-9][a-z0-9][a-z0-9][a-z0-9][a-z0-9]) ;; *) echo "geçersiz hesap"; exit 2 ;; esac
case "$OC" in *[!A-Za-z0-9_./\ -]*) echo "geçersiz komut"; exit 2 ;; esac
A="$HOME/.ocder/accounts/$ID"
[ -d "$A" ] || { echo "hesap bulunamadı"; exit 2; }
export XDG_DATA_HOME="$A/data" XDG_CONFIG_HOME="$A/config" XDG_STATE_HOME="$A/state" XDG_CACHE_HOME="$A/cache" OCDER_ACCOUNT="$ID"
# Claude Code hesapları (Faz 3) girişlerini kendi dizinlerinde tutar.
export CLAUDE_CONFIG_DIR="$A/claude"
case "$MODE" in
  login) $OC auth login; echo; printf 'Bitti. Ocder'"'"'a dönebilirsin. Kapatmak için Enter… '; read _ ;;
  claude-login) echo "Claude Code girişi: açılan oturumda /login ile giriş yap, sonra /exit."; $OC; echo; printf 'Bitti. Ocder'"'"'a dönebilirsin. Kapatmak için Enter… '; read _ ;;
  shell) echo "Ocder hesabı $ID ortamındasın."; exec bash -i ;;
  *) echo "bilinmeyen mod"; exit 2 ;;
esac
