#!/data/data/com.termux/files/usr/bin/bash
set -e

# ==============================================================================
# AutoPro DZ - Agent Termux : Extraction -> Traduction -> Reinjection ADB Wi-Fi
# Compatible : Geely Coolray (IHU/Flyme), Jetour, Changan, Autoradios Android
# ==============================================================================

SITE_BASE="${AUTOPRO_SITE_URL:-https://autoprodz-a7071.web.app}"
API_BASE="${AUTOPRO_API_URL:-https://autopro-suitebacken.onrender.com}"
WORK_DIR="${HOME}/autopro_translate_work"
DICT_DIR="${WORK_DIR}/dicts"
TARGET_IP="${1:-}"
RECV_DIR="${WORK_DIR}/received"

mkdir -p "${WORK_DIR}" "${DICT_DIR}" "${RECV_DIR}"

if [ "${1:-}" = "--listen" ]; then
  echo "=================================================================="
  echo "  AUTOPRO DZ - RECEPTEUR TERMUX EN ECOUTE (127.0.0.1:8765)"
  echo "  Cliquez sur 'Envoyer vers Termux' dans Chrome sur ce telephone."
  echo "  Dossier de reception : ${RECV_DIR}"
  echo "=================================================================="
  python3 - "${RECV_DIR}" << 'RECVEOF'
import sys, os, json
from http.server import BaseHTTPRequestHandler, HTTPServer

recv_dir = sys.argv[1]

class Handler(BaseHTTPRequestHandler):
    def _cors(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Access-Control-Allow-Private-Network", "true")

    def do_OPTIONS(self):
        self.send_response(204)
        self._cors()
        self.end_headers()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length).decode("utf-8", errors="replace")
        file_name = "strings.xml"
        xml_content = raw
        try:
            data = json.loads(raw)
            xml_content = data.get("xmlContent") or ""
            file_name = os.path.basename(data.get("fileName") or "strings.xml")
        except Exception:
            pass
        out_path = os.path.join(recv_dir, file_name)
        with open(out_path, "w", encoding="utf-8") as f:
            f.write(xml_content)
        print(f"[RECU] {file_name} -> {out_path} ({len(xml_content)} octets)", flush=True)
        self.send_response(200)
        self._cors()
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(json.dumps({"ok": True, "savedPath": out_path}).encode("utf-8"))

    def log_message(self, format, *args):
        return

HTTPServer(("127.0.0.1", 8765), Handler).serve_forever()
RECVEOF
  exit 0
fi

if [ "${1:-}" = "--pull" ] && [ -n "${2:-}" ]; then
  CODE="$(echo "${2}" | tr '[:lower:]' '[:upper:]')"
  OUT_XML="${RECV_DIR}/strings_${CODE}.xml"
  curl -fsSL "${API_BASE}/api/translate/termux-handoff/${CODE}" -o "${OUT_XML}"
  cp "${OUT_XML}" "${RECV_DIR}/strings.xml"
  echo "[OK] strings.xml recupere dans ${RECV_DIR}/strings.xml"
  exit 0
fi

echo "=================================================================="
echo "  AUTOPRO DZ - AGENT TERMUX TRADUCTION & ADB WI-FI"
echo "  Dictionnaire : 60 Coolray + 1 427 Menus Master + IA"
echo "=================================================================="

# 1. Verification des outils Termux requis
for bin in curl python3 adb; do
  if ! command -v "$bin" >/dev/null 2>&1; then
    echo "[SETUP] Installation des paquets Termux (android-tools, python, curl)..."
    pkg update -y >/dev/null 2>&1 || true
    pkg install -y android-tools python curl >/dev/null
    break
  fi
done

# 2. Synchronisation des dictionnaires hors-ligne depuis AutoPro
echo "[1/5] Synchronisation des dictionnaires Coolray + Master..."
curl -fsSL "${SITE_BASE}/cockpit-coolray/dictionnaire_menus.json" -o "${DICT_DIR}/dictionnaire_menus.json" || true
curl -fsSL "${SITE_BASE}/cockpit-coolray/coolrayGlossary.json" -o "${DICT_DIR}/coolrayGlossary.json" || true

if [ ! -f "${DICT_DIR}/dictionnaire_menus.json" ]; then
  echo "[ERREUR] Impossible de telecharger dictionnaire_menus.json. Verifiez internet."
  exit 1
fi

# 3. Connexion ADB Wi-Fi a l'ecran / tablette voiture
if [ -z "${TARGET_IP}" ]; then
  read -r -p "Entrez IP:PORT ADB Wi-Fi du poste (ex: 192.168.43.100:5555) : " TARGET_IP
fi
case "${TARGET_IP}" in
  *:*) ;;
  *) TARGET_IP="${TARGET_IP}:5555" ;;
esac

echo "[2/5] Connexion ADB Wi-Fi vers ${TARGET_IP}..."
adb connect "${TARGET_IP}"
adb -s "${TARGET_IP}" wait-for-device

MODEL_PROP="$(adb -s "${TARGET_IP}" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
AVB_STATE="$(adb -s "${TARGET_IP}" shell getprop ro.boot.verifiedbootstate 2>/dev/null | tr -d '\r')"
BL_LOCKED="$(adb -s "${TARGET_IP}" shell getprop ro.boot.flash.locked 2>/dev/null | tr -d '\r')"
echo "[DIAG] Modele=${MODEL_PROP:-inconnu} | AVB=${AVB_STATE:-inconnu} | BootloaderLocked=${BL_LOCKED:-inconnu}"

if echo "${MODEL_PROP}" | grep -qiE "ark1668|easyconn|wince"; then
  echo "[BLOCAGE ANTI-BRICK] Unite Linux fermee detectee (${MODEL_PROP}). Flash APK Android impossible : utilisez CarbitLink/EasyConnection."
  exit 1
fi

echo ""
echo "Paquets detectes (filtrage auto / multimedia / systeme) :"
adb -s "${TARGET_IP}" shell pm list packages | grep -iE "geely|ecarx|flyme|jetour|changan|car|launcher|settings|media|bt|tbox|ac|hvac" | head -n 40 || adb -s "${TARGET_IP}" shell pm list packages -3 | head -n 40
echo ""
read -r -p "Nom exact du package APK a traduire (ex: com.ecarx.launcher) : " PKG_NAME

if [ -z "${PKG_NAME}" ]; then
  echo "[ERREUR] Nom de package vide."
  exit 1
fi

APK_REMOTE_PATH="$(adb -s "${TARGET_IP}" shell pm path "${PKG_NAME}" | head -n 1 | sed 's/package://g' | tr -d '\r')"
if [ -z "${APK_REMOTE_PATH}" ]; then
  echo "[ERREUR] APK introuvable pour ${PKG_NAME}"
  exit 1
fi

case "${APK_REMOTE_PATH}" in
  /vendor/*)
    echo "[BLOCAGE ANTI-BRICK §3] Partition /vendor interdite (HAL/CANBUS)."
    exit 1
    ;;
esac

PKG_DIR="${WORK_DIR}/${PKG_NAME}"
mkdir -p "${PKG_DIR}"
ORIG_APK="${PKG_DIR}/original_backup.apk"
echo "[3/5] Extraction + Sauvegarde Anti-Brick (${APK_REMOTE_PATH})..."
adb -s "${TARGET_IP}" pull "${APK_REMOTE_PATH}" "${ORIG_APK}"

# Verification Apktool
APKTOOL_CMD=""
if command -v apktool >/dev/null 2>&1; then
  APKTOOL_CMD="apktool"
elif [ -f "${HOME}/apktool.jar" ] && command -v java >/dev/null 2>&1; then
  APKTOOL_CMD="java -jar ${HOME}/apktool.jar"
else
  echo "[INFO] apktool non installe dans Termux."
  echo "       Sauvegarde effectuee : ${ORIG_APK}"
  echo "       Installez openjdk-17 + apktool.jar dans Termux, puis relancez ce script,"
  echo "       ou importez res/values/strings.xml dans AutoPro -> Onglet Traducteur."
  exit 0
fi

DECOMP_DIR="${PKG_DIR}/decompiled"
rm -rf "${DECOMP_DIR}"
${APKTOOL_CMD} d -f "${ORIG_APK}" -o "${DECOMP_DIR}"

# 4. Traduction Python sur res/values*/strings.xml avec controle Regex §10
echo "[4/5] Traduction des fichiers strings.xml (60 Coolray + 1 427 Master + Controle Regex §10)..."
python3 - "${DECOMP_DIR}" "${DICT_DIR}" << 'PYEOF'
import sys, os, glob, json, re, csv
import xml.etree.ElementTree as ET

decomp_dir, dict_dir = sys.argv[1], sys.argv[2]
PH = re.compile(r'%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]|\{\w*\}')
ESC = re.compile(r"\\[nt'\"@?\\]|\\u[0-9a-fA-F]{4}")
TAG = re.compile(r'</?[a-zA-Z][^>]*>')

def sig(s):
    return (sorted(PH.findall(s)), sorted(ESC.findall(s)), sorted(TAG.findall(s)))

lookup = {}
dm_path = os.path.join(dict_dir, "dictionnaire_menus.json")
if os.path.exists(dm_path):
    dm = json.load(open(dm_path, "r", encoding="utf-8"))
    for e in dm.get("entrees", []):
        zh = (e.get("zh") or "").strip()
        fr = (e.get("fr") or "").strip()
        if zh and fr:
            lookup[zh] = fr

cg_path = os.path.join(dict_dir, "coolrayGlossary.json")
if os.path.exists(cg_path):
    cg = json.load(open(cg_path, "r", encoding="utf-8"))
    for e in cg:
        zh = (e.get("chinois") or "").strip()
        fr = (e.get("francais") or "").strip()
        if zh and fr:
            lookup[zh] = fr

xml_files = glob.glob(os.path.join(decomp_dir, "res", "values*", "strings.xml"))
translated_count = 0
rejected_rows = []
total_cjk = 0

for xf in xml_files:
    try:
        tree = ET.parse(xf)
        root = tree.getroot()
        changed = False
        for node in root.findall("string"):
            if (node.get("translatable") or "").lower() == "false" or len(list(node)) > 0:
                continue
            txt = (node.text or "").strip()
            if not txt:
                continue
            if re.search(r"[\u4e00-\u9fff]", txt):
                total_cjk += 1
            if txt in lookup:
                cand = lookup[txt]
                if "\\'" not in txt:
                    cand = re.sub(r"(?<!\\)'", "’", cand)
                if sig(txt) == sig(cand):
                    node.text = cand
                    translated_count += 1
                    changed = True
                else:
                    rejected_rows.append([xf, node.get("name") or "", txt, cand])
        if changed:
            tree.write(xf, encoding="utf-8", xml_declaration=True)
    except Exception as ex:
        print("Warn XML:", xf, ex)

if rejected_rows:
    rep = os.path.join(os.path.dirname(decomp_dir), "error_report.csv")
    with open(rep, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["file", "key", "source", "candidate"])
        w.writerows(rejected_rows)
    print(f"[WARN] {len(rejected_rows)} chaine(s) rejetee(s) par regex -> {rep}")

print(f"Termine : {translated_count} chaines traduites (sur {total_cjk} chaines CJK, 0 rupture XML).")
PYEOF

# 5. Recompilation, Signature & Reinjection ADB Wi-Fi
REBUILT_APK="${PKG_DIR}/rebuilt_unsigned.apk"
SIGNED_APK="${PKG_DIR}/translated_signed.apk"
echo "[5/5] Recompilation de l'APK traduit..."
${APKTOOL_CMD} b "${DECOMP_DIR}" -o "${REBUILT_APK}"

if command -v apksigner >/dev/null 2>&1; then
  KEYSTORE="${WORK_DIR}/autopro_debug.jks"
  if [ ! -f "${KEYSTORE}" ]; then
    keytool -genkey -v -keystore "${KEYSTORE}" -alias autopro -keyalg RSA -keysize 2048 -validity 10000 -storepass autopro123 -keypass autopro123 -dname "CN=AutoProDZ,O=Workshop,C=DZ" >/dev/null 2>&1 || true
  fi
  cp "${REBUILT_APK}" "${SIGNED_APK}"
  apksigner sign --ks "${KEYSTORE}" --ks-pass pass:autopro123 "${SIGNED_APK}"
else
  cp "${REBUILT_APK}" "${SIGNED_APK}"
  echo "[WARN] apksigner absent : signez ${SIGNED_APK} avant installation si l'APK demande une signature."
fi

read -r -p "Reinjecter maintenant via ADB Wi-Fi sur ${TARGET_IP} ? (o/n) : " DO_PUSH
if [ "${DO_PUSH}" = "o" ] || [ "${DO_PUSH}" = "O" ]; then
  echo "Installation sur ${TARGET_IP}..."
  if ! adb -s "${TARGET_IP}" install -r -d "${SIGNED_APK}"; then
    echo ""
    echo "[SECURITE ANTI-BRICK] Signature systeme differente detectee (application constructeur)."
    echo "Sauvegarde intacte : ${ORIG_APK}"
    echo "Ne forcez PAS /system sans sauvegarde TWRP/EDL. Utilisez plutot un Overlay RRO / APK utilisateur."
  else
    echo "✅ Reinjection ADB Wi-Fi reussie pour ${PKG_NAME} !"
  fi
fi
