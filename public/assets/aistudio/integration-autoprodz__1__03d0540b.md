# Intégrer le module « Pont » dans AutoProdz

Je n’ai pas accès à votre dépôt ni à votre site : ce plan indique **où** et **dans quel ordre** intégrer, pour que Google AI Studio le fasse par petits correctifs.

## 0. Avant de commencer (obligatoire)

1. **Le build de Studio doit être vert.** À corriger d’abord : les fonctions en double dans `MainActivity.kt` (`shareMissingStrings`, `importCustomDictionary`) et le test `6 contre 8`.
2. Travailler sur une **branche** (`feature/pont`), pas sur la branche principale. On fusionne seulement quand le build passe.
3. Ne jamais recoller un gros bloc de code en fin de fichier : une fonction à la fois.

## 1. Où mettre le module : dans l’application Studio existante

Le plus simple et le plus solide : **ne pas créer une seconde application**. Le Pont devient une section de AutoPro Cockpit Studio.

| Avantage | Pourquoi |
|---|---|
| Un seul APK à compiler et à publier | Votre chaîne GitHub Actions → site existe déjà (étape « Sync APK to AutoPro… ») |
| Licence déjà en place | `LicenseManager` et le système de clés `AUTOPRO-…` |
| Connexion ADB Wi-Fi déjà testée | Le diagnostic `192.168.43.100:5555` et le bouton « Installer sur Poste » existent |

**Règle anti-doublon :** avant de coder une fonction (connexion ADB, installation, hash), chercher dans le dépôt si elle existe déjà (`fun connect`, `fun install`, `sha256`) et la **réutiliser** derrière l’interface `AdbClient`.

## 2. Textes

Utilisez `strings_pont.xml` (fourni) : tous les noms commencent par `pont_`, donc aucune collision avec les textes existants de Studio. Dans le cahier des charges, lire `consent_title` comme `pont_consent_title`, etc. Ignorez `pont_app_name` (inutilisé dans Studio). Copier le fichier dans `app/src/main/res/values-fr/`.

## 3. Côté application : jalons d’intégration

1. **Entrée dans la navigation** : un nouvel élément « Pont » dans Studio, qui ouvre un écran vide `PontScreen`. Build vert.
2. Consentement (`pont_consent_*`) + étapes 1 et 2.
3. Étape 3 : brancher sur la connexion ADB Wi-Fi **existante**.
4. Étape 4 : lecture du poste + liste blanche.
5. Étape 5 : catalogue, SHA-256, sauvegarde, installation.
6. Sauvegardes, journal, restauration.
7. Mode câble OTG (selon la bibliothèque ADB choisie).
8. Test sur un vrai poste, puis fusion de la branche.

## 4. Côté site et serveur

Le site sert **deux fichiers JSON** et la page de téléchargement. Le plus simple : les héberger sur Firebase Hosting avec le site, par exemple `https://autoprodz-a7071.web.app/pont/catalog.json` et `…/pont/whitelist.json`.

**`catalog.json`** (applications installables) :

```json
{
  "version": 3,
  "generatedAt": "2026-12-10T20:00:00Z",
  "apps": [
    {
      "id": "exemple-nav",
      "name": "Nom de l’application",
      "packageName": "com.exemple.nav",
      "versionName": "1.2.3",
      "sizeBytes": 18400000,
      "source": "Site officiel de l’éditeur",
      "apkUrl": "https://…/exemple-nav-1.2.3.apk",
      "sha256": "<empreinte à 64 caractères hexadécimaux>",
      "minSdk": 24
    }
  ],
  "signature": "<signature Ed25519 du contenu>"
}
```

**`whitelist.json`** (postes validés) :

```json
{
  "version": 2,
  "devices": [
    { "platform": "<ro.board.platform>", "model": "<ro.product.model>",
      "androidRelease": "<ex. 10>", "status": "validated", "note": "Testé le 2026-12-20" },
    { "platform": "<…>", "model": "<…>", "status": "blocked", "note": "Raison du blocage" }
  ],
  "signature": "<signature Ed25519>"
}
```

**`vehicles.json`** (grille de l’étape 2) :

```json
{
  "version": 1,
  "vehicles": [
    { "id": "marque-serie-modele", "brand": "Marque", "series": "Série",
      "name": "Nom du modèle", "imageUrl": "https://…/modele.webp",
      "adbSteps": ["Étape 1 propre à ce modèle", "Étape 2…"] }
  ],
  "signature": "<signature Ed25519>"
}
```

Les photos doivent être **vos propres images ou des images libres de droits**, pas des copies de photos de constructeurs ou d’autres applications. Sans photo, afficher le nom seul.

**Sécurité du catalogue (essentiel) :** l’application embarque la **clé publique** et **refuse** tout JSON dont la signature est invalide. Sans cela, si votre site est piraté, un pirate peut faire installer n’importe quoi chez tous vos clients. Garder la clé privée **hors** du dépôt et du site (par exemple dans un secret GitHub, jamais dans le code).

## 5. Droits de redistribution

Votre « Coffre APK » héberge des applications d’autres éditeurs. Pour chaque application du catalogue :
- **Préférer un lien vers la source officielle** de l’éditeur, avec le SHA-256 que vous avez vérifié, plutôt que de ré-héberger l’APK.
- N’héberger vous-même que ce dont la licence l’autorise.
- Ne pas redistribuer d’applications payantes ou modifiées d’un tiers.

## 6. Licence et vente

- Ajouter une **formule « Pont »** dans vos formules d’accès (comme « Pass Apps Tiers · Coffre APK + Launcher Pro »).
- La **vérification de la clé se fait côté serveur** (Render), jamais seulement dans l’APK.
- Le serveur Render gère le réveil lent : garder le délai long et la nouvelle tentative déjà mis en place pour le cloud.

## 7. Page de téléchargement du site

Pas de nouvelle carte si le Pont est dans Studio : la carte existante « Télécharger Studio (.APK) » suffit. Ajouter sur la page :
- une ligne décrivant le Pont (parcours en 6 étapes, vérification SHA-256, sauvegarde),
- une liste « Postes validés » (alimentée par `whitelist.json`),
- la mention : « Aucune modification du MCU, du bus CAN ni du bootloader ».
Éviter « anti-brick » : écrire « vérifications de sécurité avant installation ».

## 8. Avant la mise en vente

1. Un **vrai poste** testé de bout en bout (connexion, contrôle, installation, restauration), noté dans la liste blanche.
2. Le build GitHub passe avec les tests actifs (parité des textes, SHA-256, blocage d’un poste `blocked`).
3. Le catalogue signé est vérifié par l’application (essai avec un JSON altéré : l’application doit le refuser).
4. Les textes affichés au client ne promettent rien d’absolu.

---

## Message à coller dans Google AI Studio

À envoyer **après** avoir joint les fichiers : `autopro-pont-ecrans.md`, `strings_pont.xml`, `otg_cables.svg`, `integration-autoprodz.md`.

```
Contexte : application Android "AutoPro Cockpit Studio" (Kotlin, Jetpack Compose,
Gradle 8.7, JDK 17), dépôt GitHub Sofianetech, build par GitHub Actions.

Objectif : y ajouter un module "Pont" (assistant d'installation en 6 étapes, 3 onglets).
Fichiers joints : cahier des charges (autopro-pont-ecrans.md), textes français préfixés
pont_ (strings_pont.xml), illustration (otg_cables.svg), plan d'intégration.

Règles :
1. Aucune écriture sur MCU, CAN, bootloader, radio ou modem. Aucune installation silencieuse.
2. Travaille sur une branche feature/pont. Le build doit compiler et tous les tests passer
   avant chaque nouvelle étape. Ne désactive aucun test.
3. Avant de créer une fonction, cherche si elle existe déjà (connexion ADB, installation,
   SHA-256) et réutilise-la. Pas de doublons.
4. Donne des correctifs ciblés (fichier + fonction), jamais un fichier entier recollé.
5. Ne touche pas à LicenseManager ni au moteur de traduction.
6. Tous les textes viennent de strings_pont.xml. Rien en dur dans le code.

Travail demandé maintenant : JALON 1 uniquement.
- une entrée "Pont" dans la navigation qui ouvre un PontScreen vide,
- copier strings_pont.xml dans res/values-fr/,
- un test JUnit de parité des variables (%1$s, %2$d, %%) pour ces textes.

Avant d'écrire du code : dis-moi la liste exacte des fichiers du dépôt que tu veux voir
(navigation, build.gradle, workflow) et je te les colle.
```
