#!/data/data/com.termux/files/usr/bin/bash
set -e
DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$DIR"

echo "=================================================================="
echo "  AUTOPRO COCKPIT STUDIO — MODE TERMUX / ANDROID"
echo "=================================================================="
python3 cli.py status || true
echo ""
echo "Commandes utiles :"
echo "  1) Afficher HWID          : python3 cli.py hwid"
echo "  2) Activer clé distante   : python3 cli.py activate --key VOTRE_CLE"
echo "  3) Diagnostic poste ADB   : python3 cli.py diag --host 192.168.43.100:5555"
echo "  4) Traduire APK local     : python3 cli.py translate-apk --apk mon_app.apk --lang fr"
echo "  5) Extraire + traduire    : python3 cli.py pull-translate --host 192.168.43.100:5555 --package com.ecarx.launcher"
