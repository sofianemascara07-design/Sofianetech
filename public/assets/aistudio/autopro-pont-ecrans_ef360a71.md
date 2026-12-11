# AutoPro Pont — parcours en 6 étapes (cahier des charges pour Google AI Studio)

Application Android **originale** : elle connecte le téléphone à l’autoradio Android d’un véhicule (ADB) et y installe des applications **vérifiées**. Tous les textes sont dans `strings.xml` (fourni, français). Rien ne doit être écrit en dur dans le code.

## 1. Règles non négociables

1. **Jamais** de lecture ou d’écriture sur : MCU, bus CAN, bootloader, partitions radio/modem, `/vendor`, aides à la conduite et systèmes de sécurité. Aucune commande `fastboot`, `dd`, flash de partition.
2. **Aucune installation sans action explicite** de l’utilisateur sur l’écran. Pas d’installation à distance ni silencieuse.
3. **Toute APK est vérifiée avant installation** : SHA-256 identique à celui du catalogue, nom de package identique, taille cohérente. En cas de différence : arrêt, message `install_fail_hash`.
4. **Sauvegarde avant chaque modification** d’une application existante (APK d’origine + version + SHA-256), et restauration possible.
5. **Aucune promesse « anti-brick »** dans l’interface. Utiliser les textes fournis.
6. Un poste **non validé** n’est jamais traité comme validé : avertissement + sauvegarde obligatoire.
7. **Licence vérifiée côté serveur**, pas seulement dans l’application (un contrôle uniquement local se contourne).

## 2. Architecture

- Kotlin, Jetpack Compose, MVVM. Un `AssistantViewModel` avec un état `StepState` (étape 1 à 6, données de connexion, infos du poste, sélection, progression).
- Couche `AdbClient` (interface) avec deux implémentations : **Wi-Fi (TCP)** d’abord, **USB hôte (OTG)** ensuite. Choisir une bibliothèque ADB ouverte, **vérifier sa licence** et son support de l’USB hôte ; sinon commencer par le Wi-Fi.
- Couche `Catalog` : liste JSON signée venant du serveur AutoPro.
- Couche `BackupStore` : stockage privé de l’application.
- Journal `OperationLog` : chaque action (date, étape, résultat) ; exportable.
- Interface : **3 onglets** en bas (`nav_assistant`, `nav_extras`, `nav_me`), indicateur d’état de connexion en haut (`status_*`).

## 3. Écrans

### 0. Consentement (première utilisation, bloquant)
Textes `consent_*`. Le bouton « Continuer » reste inactif tant que la case `consent_checkbox` n’est pas cochée. Mémoriser l’acceptation et sa date.

### Étape 1 — Préparation des outils (`step1_*`, `prep_*`, `cable_help_*`)
Écran avec, de haut en bas :

1. **Illustration** `otg_cables.svg` (fournie, originale, **sans aucun texte** : les légendes sont dans les textes `step1_image_*`, donc traduisibles). À convertir en VectorDrawable (Android Studio : Vector Asset, ou un convertisseur SVG vers VectorDrawable). Description d’accessibilité : `step1_image_desc`.
2. Bouton `step1_no_cable` : ouvre un écran d’aide `cable_help_*` (quel câble choisir, et l’option Wi-Fi). **Ne pas y mettre de lien d’achat vers une boutique d’un tiers** sans l’indiquer clairement.
3. **Trois cartes à cocher** (comme dans MyCar) :
   - câble prêt (`prep_cable_title` + `prep_cable_detail`),
   - option OTG du téléphone activée (`prep_otg_title` + `prep_otg_switch`),
   - mode accessoires ACC du véhicule (`prep_acc_title` + `prep_acc_body`).
4. Une carte supplémentaire de sécurité : véhicule à l’arrêt, frein de stationnement serré (`prep_parked`).
5. Le niveau de batterie est lu automatiquement : s’il est inférieur à 30 %, afficher `prep_battery_low` et bloquer le bouton.
6. Bouton `step1_ready` (actif quand toutes les cases sont cochées).

### Étape 2 — Choisir le véhicule et activer l’autorisation (`step2_*`)
Titre de l’écran : « Activer l’autorisation » (`step2_title`). Il comporte **deux parties** :

1. **Choix du véhicule** : grille de modèles regroupés par marque ou série, avec photo et nom (`brand_model_count` pour le nombre de modèles de chaque groupe), champ de recherche (`step2_search_hint`), modèle sélectionné mis en évidence (`step2_selected`). Si le modèle n’est pas listé : `step2_model_missing` (le poste sera alors traité comme « non validé »). La liste vient de `vehicles.json` (voir `integration-autoprodz.md`). Le choix sert à afficher la **procédure propre au modèle** et est comparé à ce que l’étape 4 détectera (`step2_model_mismatch`).
2. **Activation de l’autorisation ADB** : texte explicatif (`step2_body`) et avertissement (`step2_warning`). **L’application ne cherche, ne génère ni ne stocke aucun mot de passe** : l’utilisateur le tient de son revendeur ou du constructeur (`step2_password_help`). Le bouton `step2_button_done` reste grisé tant qu’aucun véhicule n’est choisi (`step2_none_selected`) et que la confirmation `step2_confirm` n’est pas cochée.

### Étape 3 — Connexion (`step3_*`, `connect_*`)
Deux modes en onglets : USB-OTG et Wi-Fi. Wi-Fi : adresse (mémoriser la dernière), port (5555 par défaut), code de jumelage facultatif. États : en cours, succès, échec. Associer chaque cause d’échec à son message :

| Cause détectée | Texte |
|---|---|
| Délai dépassé | `connect_fail_timeout` |
| Clé non autorisée | `connect_fail_unauthorized` |
| Port fermé / ADB inactif | `connect_fail_no_adb` |
| Autre | `connect_fail_generic` |
| Perte en cours d’opération | `connect_lost` |

### Étape 4 — Contrôle du poste (`step4_*`, `precheck_*`, `compat_*`)
**Lecture seule.** Lire : modèle, `ro.board.platform`, version d’Android, empreinte de build. Comparer à la **liste blanche** (JSON du serveur) :

| Statut | Comportement |
|---|---|
| `validated` | Continuer |
| `untested` | Avertissement, bouton `precheck_continue_untested`, sauvegarde obligatoire |
| `blocked` | Étape 5 verrouillée, afficher `compat_blocked` et la raison |

### Étape 5 — Installation (`step5_*`, `catalog_*`, `app_*`, `install_*`)
Liste du catalogue : nom, version, taille, source, indicateur « empreinte vérifiée ». Sélection multiple (`selected_count`). Pour chaque application, dans l’ordre : sauvegarde si elle existe déjà, téléchargement, **vérification SHA-256**, installation, contrôle du résultat. Afficher la progression par application et `install_dont_disconnect`. À la fin : `install_summary`. Un échec n’arrête pas les autres applications de la sélection.

### Étape 6 — Terminé (`step6_*`)
Résumé, note de redémarrage éventuelle, accès au journal, à la restauration et à une nouvelle installation.

### Onglet « Fonctions supplémentaires » (`extras_*`)
Grille de tuiles (titre + courte description). Une tuile dont le droit n’est pas activé est grisée avec un cadenas et le texte `extras_locked`.

| Tuile | Contenu | Textes |
|---|---|---|
| Guides et accessoires | Guides, liens de l’auteur | `extras_guides*` |
| Boutique d’applications | Le catalogue vérifié (même module que l’étape 5) | `extras_store*` |
| Télécommande Bluetooth | Périphérique HID, nécessite le Bluetooth du téléphone et un jumelage préalable | `extras_bt_remote*`, `bt_*` |
| Télécommande du poste | Précédent, lecture/pause, suivant, accueil, retour | `extras_remote*`, `remote_*` |
| Appareils jumelés | Liste des postes jumelés, suppression de l’empreinte (nouveau code à 6 chiffres ensuite) | `extras_paired*`, `paired_*` |
| Outils système | **Lecture seule** : état du poste, stockage, nombre d’applications | `extras_system_tools*`, `tools_*` |
| Sauvegardes et restauration | Sauvegardes créées avant installation | `extras_backups`, `restore_*` |
| Journal et diagnostic | Journal exportable, test de connexion | `log_*`, `extras_diagnostic` |

### Onglet « Moi » (`me_*`, `rights_*`, `license_*`)
- **Détails des droits** (`rights_title`) : code de l’appareil (copiable), liste de **chaque fonction** avec son état (`rights_free`, `rights_active` ou `rights_inactive`, noms `feature_*`), date d’expiration (`rights_expiry` ou `rights_permanent`), boutons « Actualiser » et « Activer maintenant ».
- Activation par clé (`me_activate`, `license_*`) : **vérifiée côté serveur** ; la liste des droits vient aussi du serveur.
- Aide à l’installation (`me_help`), langue, à propos, support, confidentialité.

## 4. Données

```kotlin
data class DeviceInfo(val model: String, val platform: String, val androidRelease: String, val buildFingerprint: String)
enum class Compat { VALIDATED, UNTESTED, BLOCKED }
data class CatalogApp(val id: String, val name: String, val packageName: String,
                      val versionName: String, val sizeBytes: Long, val source: String,
                      val sha256: String, val apkUrl: String, val minSdk: Int)
data class Vehicle(val id: String, val brand: String, val series: String, val name: String,
                   val imageUrl: String?, val adbSteps: List<String>)
data class Rights(val deviceCode: String, val features: Map<String, FeatureState>, val expiresAt: Long?)
enum class FeatureState { FREE, ACTIVE, INACTIVE }
data class Backup(val id: String, val packageName: String, val versionName: String,
                  val sha256: String, val createdAt: Long, val path: String)
```

## 5. Ce que l’application ne fait pas (v1)

Volontairement laissés de côté, car ils touchent aux protections du constructeur ou à des données personnelles : le **calcul ou la récupération du mot de passe du mode ingénierie** (y compris à partir du numéro VIN), le **déverrouillage régional**, la **modification de la langue du poste**, le flash de firmware.

À étudier plus tard, **un par un et sur un vrai poste** : fond d’écran personnalisé, configuration dynamique du bureau, pointage automatique, profil du véhicule, connexion directe au véhicule.

## 6. Tests obligatoires (JUnit)

- **Parité des textes** : toutes les variables (`%1$s`, `%2$d`, `%%`) identiques entre `values/` et chaque langue.
- Vérification du SHA-256 : bon fichier accepté, fichier altéré refusé.
- Étape 5 verrouillée si le poste est `BLOCKED`.
- Sauvegarde créée avant remplacement, puis restauration réussie (avec un faux `AdbClient`).
- Messages d’erreur de connexion : chaque cause renvoie le bon texte.
- Étape 2 : « Suivant » reste bloqué sans véhicule choisi ; un poste détecté différent du véhicule choisi déclenche `step2_model_mismatch`.
- Une fonction dont le droit est `INACTIVE` n’ouvre jamais son écran.

## 7. Jalons

1. Squelette : navigation, trois onglets, consentement, `strings.xml`, test de parité.
2. Étape 1, étape 2 (grille de véhicules et activation) et étape 3 en **Wi-Fi**.
3. Étape 4 : lecture des informations et liste blanche.
4. Étape 5 : catalogue, SHA-256, installation, sauvegarde.
5. Restauration, journal, onglet « Moi » avec le détail des droits, puis les tuiles des fonctions supplémentaires.
6. Mode USB-OTG.
7. Test sur un **vrai poste** (un modèle) avant toute mise en vente.

## 8. Façon de livrer le code

- **Petits correctifs ciblés**, une fonction à la fois : ne jamais recoller un bloc entier à la fin d’un fichier (risque de fonctions en double).
- Après chaque étape : le projet **compile** et les tests passent sur GitHub Actions.
- Ne jamais désactiver un test pour le faire passer.
