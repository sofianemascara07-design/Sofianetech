#!/data/data/com.termux/files/usr/bin/bash
# Diagnostic en LECTURE SEULE (§7) — Ne modifie rien sur l'autoradio
HOST="${1:-192.168.43.100:5555}"
mkdir -p "$HOME/labo/logs"
OUT="$HOME/labo/logs/diag_$(date +%Y%m%d_%H%M%S).txt"

adb connect "$HOST" >/dev/null 2>&1
if ! adb -s "$HOST" get-state >/dev/null 2>&1; then
  echo "Poste injoignable sur $HOST (ADB Wi-Fi actif ? même réseau ?)"
  exit 1
fi

{
  echo "### Appareil"
  for k in ro.product.model ro.board.platform ro.build.version.release \
           ro.build.version.sdk ro.boot.slot_suffix ro.boot.verifiedbootstate \
           ro.boot.flash.locked ro.build.fingerprint ro.build.type ro.debuggable \
           ro.secure ro.product.cpu.abi; do
    printf "%s = %s\n" "$k" "$(adb -s "$HOST" shell getprop "$k" | tr -d '\r')"
  done

  echo; echo "### Root / remount possible ?"
  adb -s "$HOST" shell id | tr -d '\r'

  echo; echo "### Partitions montées (lecture seule)"
  adb -s "$HOST" shell mount | grep -E ' /(system|product|system_ext|vendor|odm) ' | tr -d '\r'

  echo; echo "### Packages cockpit"
  adb -s "$HOST" shell pm list packages -f | tr -d '\r' \
    | grep -Ei 'ecarx|geely|lynk|launcher|settings|systemui|canbus|vehicle|hvac|radio|carplay|jetour|changan'

  echo; echo "### Frameworks"
  adb -s "$HOST" shell 'ls /system/framework/*res*.apk /system_ext/framework/*.apk /product/framework/*.apk 2>/dev/null' | tr -d '\r'
} > "$OUT" 2>&1

cat "$OUT"
echo ""
echo "Diagnostic écrit dans : $OUT"
