# AutoPro Cockpit Studio : améliorations du dictionnaire, de l’extraction et de la signature

À donner à Google AI Studio avec `dict_tools.py` et `extract_apks.sh`. Travail par petits correctifs ciblés, sur une branche, build vert et tests passés avant chaque étape. Ne pas toucher à `LicenseManager`. Aucune clé, mot de passe ni jeton dans le chat.

## 0. Chaîne de travail (Termux)

```bash
bash extract_apks.sh 192.168.43.100:5555                       # 1. extraction en lecture seule
python3 dict_tools.py rank ~/labo/apks/<date> \
        --framework ~/labo/apks/<date>/framework/framework-res.apk   # 2. quelles APK traduire en premier
python3 dict_tools.py merge dico1.json dico2.json patch.py --trust 2 --out sortie   # 3. dictionnaire propre
python3 dict_tools.py missing --dict sortie/dict_fusionne.json apk1.apk apk2.apk --out a_traduire.tsv  # 4. ce qui manque
# remplir la colonne « francais » (cloud, Qwen ou à la main), puis re-fusionner :
python3 dict_tools.py merge sortie/dict_fusionne.json a_traduire.tsv --trust 1 --out sortie2
```

## 1. Signature (priorité haute)

### 1.1 Clé de signature
- **Retirer `assets/signer/autopro_apk_signer.p12` de l’APK** et la tâche Gradle `ensureApkSignerKeystore` qui le crée. Une clé embarquée dans un APK public est récupérable.
- Générer la clé **sur l’appareil, au premier usage** : paire RSA 2048 + certificat auto-signé (`CN=AutoPro Signer`), stockée dans le stockage privé de l’application, chiffrée (Android Keystore ou `EncryptedFile`), hors sauvegarde. Elle est **stable** : jamais recréée à chaque build ni à chaque traduction.
- Option « Exporter / importer ma clé » protégée par une phrase secrète choisie par l’utilisateur, pour garder la même signature sur un nouveau téléphone. Sans cela, un téléphone réinitialisé ne pourra plus mettre à jour ses APK traduites.
- La clé qui signe **Studio lui-même** vient d’un secret GitHub **différent**, jamais présent dans l’APK.

### 1.2 Pipeline de signature (ordre obligatoire)
1. Dézipper l’APK d’origine et appliquer les traductions.
2. **Supprimer** les anciens `META-INF/*.SF`, `*.RSA`, `*.DSA`, `*.MF` et tout bloc de signature précédent (sinon l’ancien signataire reste visible).
3. Écrire `resources.arsc` **non compressé (STORED)** et **aligné sur 4 octets** (obligatoire pour les applications visant Android 11 ou plus).
4. Aligner (`zipalign` 4 octets ; `-P 16` si l’APK contient des `.so` et doit tourner sur Android 15 avec pages de 16 Ko).
5. Signer avec la bibliothèque apksig en lisant le `minSdkVersion` du manifeste : v1 seulement si minSdk < 24 ; v2 toujours ; v3 activée.
6. **Vérifier** le résultat avec `ApkVerifier`. En cas d’erreur : ne rien proposer à l’installation, afficher la raison.

### 1.3 Contrôles avant installation
- Lire le manifeste : si `sharedUserId` commence par `android.uid.system` (ou phone, bluetooth, nfc, radio, shell) ou si la signature est celle de `framework-res.apk`, **refuser** : « Application système : elle ne peut pas être remplacée par une copie signée par AutoPro. »
- Interroger `PackageManager` (`GET_SIGNING_CERTIFICATES`) :
  - non installée : installation normale ;
  - installée avec **la même clé** : mise à jour possible ;
  - installée avec **une autre clé** : message « Désinstaller d’abord l’application d’origine. Ses données seront perdues » et bouton qui ouvre la **boîte de dialogue système** de désinstallation (jamais de désinstallation silencieuse).
- Comparer `versionCode` pour éviter un refus pour rétrogradation.

### 1.4 Installation et messages d’erreur
Installer avec `PackageInstaller` et un récepteur de statut. Traduire chaque code en phrase française :

| Code | Message |
|---|---|
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Une version signée différemment est déjà installée. Désinstallez-la d’abord. |
| `INSTALL_PARSE_FAILED_NO_CERTIFICATES` / `INVALID_APK` | La signature est invalide ou le fichier a été modifié après la signature. |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | Une version plus récente est déjà installée. |
| `INSTALL_FAILED_OLDER_SDK` | Cette application demande une version d’Android plus récente. |
| `INSTALL_FAILED_NO_MATCHING_ABIS` | Cette application n’est pas compatible avec le processeur de l’appareil. |
| autre | Installation refusée : (code) |

Afficher aussi l’**empreinte SHA-256 du signataire** et celle de l’APK d’origine sauvegardée.

### 1.5 Tests JUnit
- Après signature : `ApkVerifier` valide, aucun ancien `CERT.RSA` d’origine dans l’archive.
- `resources.arsc` est STORED et aligné sur 4 octets dans l’APK produite.
- Deux signatures successives avec la même clé donnent le même certificat.
- Un manifeste avec `sharedUserId="android.uid.system"` est refusé.
- Chaque code d’erreur ci-dessus renvoie son message (faux `PackageInstaller`).

## 2. Dictionnaire

- **Charger `dict_fusionne.json`** (liste `entrees` avec `zh`, `fr`, `en`, `ar`, `exact`, `src`) à la place des quatre fichiers actuels, avec un chargeur qui accepte encore l’ancien format.
- **Règles d’application** :
  - une entrée `exact: true` ne s’applique que si la chaîne **entière** est égale à la clé (ex. `中` ne doit jamais modifier « 中文 ») ;
  - les autres : le **plus long motif d’abord** ;
  - ne jamais remplacer à l’intérieur d’une variable (`%1$s`, `{0}`) ni d’une balise ;
  - priorité : dictionnaire propre à l’application, puis cockpit, puis général.
- **Contrôle à chaque remplacement** : mêmes variables, balises et échappements qu’avant, et **aucun `%` isolé** (par exemple `%1$d %.` est invalide). En cas d’échec : garder le chinois et l’ajouter à la liste des chaînes manquantes.
- **Export des manquantes** : la fonction « partager chaînes manquantes » écrit un TSV avec l’en-tête `chinois, nb_apk, source, longueur, couverture, francais, remarque`, directement utilisable par `dict_tools.py merge`.
- **Mémoire de traduction** : toute traduction cloud validée par les contrôles ci-dessus est ajoutée à un fichier local `dict_local.json` (exportable), pour ne jamais la redemander.
- **Cloud** : mêmes corrections que dans le message précédent (modèles dans des variables d’environnement, nouvelle tentative avec délai croissant, exclusion d’un modèle qui répond 401 ou 404, messages génériques côté client).

Tests : « `中` n’abîme pas `中文` » ; plus long motif d’abord ; `%1$d %.` rejeté ; chargement de `dict_fusionne.json` ; une traduction cloud valide entre dans `dict_local.json`.

## 3. Extraction

- `extract_apks.sh` reste en **lecture seule** ; ajouter ensuite `dict_tools.py rank` pour obtenir `priorites.csv`.
- Dans Studio, au moment d’importer une APK : afficher son paquet, sa version, son `targetSdk`, son signataire, son nombre de chaînes chinoises et sa **classe** (« remplaçable » ou « système : ne pas re-signer »).

## 4. Ordre de travail

1. Chargeur de `dict_fusionne.json` + règle d’exactitude + tests.
2. Pipeline de signature (1.2) + vérification + tests.
3. Contrôles avant installation et messages d’erreur (1.3 et 1.4).
4. Clé générée sur l’appareil, retrait du keystore embarqué, export/import de la clé (1.1).
5. Export des chaînes manquantes et mémoire de traduction.

Chaque étape : build vert, tests passés, aucun test désactivé, aucune nouvelle fonction avant d’avoir cherché si elle existe déjà.
