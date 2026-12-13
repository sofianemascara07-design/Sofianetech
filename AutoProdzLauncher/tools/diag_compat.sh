#!/usr/bin/env bash
# diag_compat.sh : collecte lecture-seule du profil d'un autoradio Android via ADB Wi-Fi / USB
set -euo pipefail

TARGET="${1:-}"
if [ -n "$TARGET" ]; then
  adb connect "$TARGET" >/dev/null || true
  ADB="adb -s $TARGET"
else
  ADB="adb"
fi

prop() { $ADB shell getprop "$1" 2>/dev/null | tr -d '\r'; }

MANUFACTURER="$(prop ro.product.manufacturer)"
MODEL="$(prop ro.product.model)"
BOARD="$(prop ro.board.platform)"
SDK="$(prop ro.build.version.sdk)"
RELEASE="$(prop ro.build.version.release)"
WM_SIZE="$($ADB shell wm size 2>/dev/null | tr -d '\r' | tail -n1 | sed 's/Physical size: //')"
WM_DENSITY="$($ADB shell wm density 2>/dev/null | tr -d '\r' | tail -n1 | sed 's/Physical density: //')"
HOME_RESOLVE="$($ADB shell cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN 2>/dev/null | grep -E 'packageName=|name=' | tr '\r\n' ' ')"
HAS_GMS="$($ADB shell pm list packages com.google.android.gms 2>/dev/null | grep -c 'com.google.android.gms' || true)"

OUT_FILE="profil_$(echo "${MANUFACTURER}_${MODEL}" | tr '[:upper:] /' '[:lower:]__' | tr -cd 'a-z0-9_').json"
cat > "$OUT_FILE" <<EOF
{
  "manufacturer": "$MANUFACTURER",
  "model": "$MODEL",
  "board": "$BOARD",
  "androidSdk": "$SDK",
  "androidRelease": "$RELEASE",
  "resolution": "$WM_SIZE",
  "density": "$WM_DENSITY",
  "currentHome": "$HOME_RESOLVE",
  "hasGms": $HAS_GMS,
  "status": "non_valide"
}
EOF
echo "Profil généré (lecture seule) : $OUT_FILE"
