# AutoPro Cockpit Studio (PC Windows .exe + Linux + Termux Android)

Suite commerciale professionnelle de traduction d'autoradios Android (chinois -> français / anglais / arabe), recompilation conforme, signature et déploiement sécurisé par clé USB ou ADB Wi-Fi/USB, protégée par **licence distante AutoPro DZ liée au HWID**.

## Ce qui est inclus
- **Interface Desktop Windows `.exe` & Linux (`app_gui.py`)** : activable à distance via clé AutoPro DZ (`POST /api/license/verify` + heartbeat `/api/license/check-session`).
- **Mode Sans Voiture (Fichier APK Local + Export Kit Clé USB)** : traduisez, recompilez (`apktool` + `aapt2`), alignez (`zipalign`), signez (`uber-apk-signer` / `apksigner`) et exportez un kit prêt à installer par clé USB (`AutoPro_Cockpit_Translated_Signed.apk` + `Installer_ADB_Windows.bat` + `Restaurer_Original_Windows.bat`) même sans avoir la voiture sous la main.
- **Dictionnaire intégré + IA optionnelle** : `1 427` chaînes Master + `60` voyants/menus Coolray hors ligne + support Qwen local (Ollama) + complément Cloud AutoPro IA.
- **Sécurité Anti-Brick (§3 & §10)** :
  - Diagnostic lecture seule (`labo_diag`), blocage automatique des unités Linux fermées (`Ark1668` / `EasyConnection`).
  - Ne touche jamais au MCU, bootloader, modem/radio ni `/vendor`.
  - Sauvegarde SHA-256 obligatoire (`original_backup.apk`) avant toute réinjection + restauration 1-clic.
  - Contrôle Regex strict (`PH`, `ESC`, `TAG`, `translatable="false"`) rejetant toute variable/balise altérée vers `error_report.csv`.

## Build automatique GitHub Actions
Chaque push sur `AutoProCockpitStudio/**` génère automatiquement :
1. **`AutoProCockpitStudio-Win64-Pack.zip`** (`.exe` Windows 64-bit + `adb.exe` + `apktool.jar` + `uber-apk-signer.jar` + dictionnaires),
2. **`AutoProCockpitStudio-Linux`**,
3. **`autopro-labo-termux-bundle.zip`** (pour téléphone Android / Termux),
4. **Validation E2E APK réelle** (`conformity-and-apk-e2e`) compilant un véritable APK de test avec Android SDK + traduction + recompilation + `zipalign -c 4` + `apksigner verify`.
