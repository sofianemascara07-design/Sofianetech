#!/data/data/com.termux/files/usr/bin/bash
# Installation du labo AutoPro Cockpit Studio — Termux (§6 + moteur Python partagé)
set -u
LABO="${HOME}/labo"
mkdir -p "${LABO}"/{apks,work,out,backup,logs,framework}
LOG="${LABO}/logs/setup_$(date +%Y%m%d_%H%M%S).log"
exec > >(tee -a "$LOG") 2>&1

echo "== 1. Mise à jour des paquets Termux =="
pkg update -y && pkg upgrade -y

echo "== 2. Paquets de base =="
for p in python git openjdk-17 android-tools aapt2 apksigner zipalign apktool jq grep sed unzip zip curl; do
  if pkg install -y "$p" >/dev/null 2>&1; then
    echo "[OK]   $p"
  else
    echo "[ECHEC] $p -> téléchargement JAR possible via cli.py tools --install-jars"
  fi
done

echo "== 3. Python : dépendances =="
pip install --upgrade pip >/dev/null 2>&1 || true
pip install lxml cryptography >/dev/null 2>&1 && echo "[OK] lxml cryptography" || echo "[INFO] fallback Python stdlib actif"

echo "== 4. Vérification des outils =="
for t in adb apktool aapt2 zipalign apksigner java python3 jq; do
  if command -v "$t" >/dev/null 2>&1; then
    printf "[OK]     %-10s %s\n" "$t" "$(command -v "$t")"
  else
    printf "[MANQUE] %s\n" "$t"
  fi
done
java -version 2>&1 | head -1 || true
apktool --version 2>&1 | head -1 || true

echo "== 5. Stockage (/sdcard) =="
[ -d "$HOME/storage" ] || termux-setup-storage || true

echo
echo "Installation terminée. Journal : $LOG"
echo "Étape suivante : bash ${LABO}/labo_diag.sh 192.168.43.100:5555"
