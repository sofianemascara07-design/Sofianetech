# Lanceur cockpit AutoPro : cahier des charges (application originale)

Inspiré de ce que fait StradaOS (lanceur pour autoradios Android), mais **entièrement original** : code, interface, icônes, images de voitures et textes sont à vous. À donner à Google AI Studio, par jalons, avec les règles de la section 9.

## 1. Ce qu’est StradaOS (d’après son APK, sans copier)

- Un **lanceur** (écran d’accueil, catégorie `HOME`) pour autoradios Android, avec une activité `FakeHome` qui sert à se faire reconnaître comme accueil par certains postes, et un démarrage automatique au lancement du poste.
- Un **module OBD** (écran + service) avec guides et tables de codes défaut en plusieurs langues : diagnostic par adaptateur ELM327.
- **Thèmes** par couleur de voiture (deux familles de visuels), **12 langues**, écoute des notifications et de la musique, service d’accessibilité, nettoyage des tâches, installation et désinstallation d’APK.
- Compatible avec de très vieux Android (`minSdk` 16, `targetSdk` 28), ce qui explique sa large couverture de postes.

**À ne pas copier** : son code, ses images de voitures et de phares, ses 76 icônes, ses fichiers de textes et ses tables de codes. Prenez les **idées de fonctions**, pas les contenus.

**À éviter chez vous** : le service d’accessibilité, la lecture des notifications par défaut, la fermeture des applications en arrière-plan, l’activité d’accueil exportée sans nécessité, le trafic non chiffré autorisé et l’absence de `allowBackup=false`. Chaque permission sensible doit être demandée seulement quand l’utilisateur active la fonction concernée, avec une explication.

## 2. Compatibilité Coolray Super Max, Livan et autres : la vérité technique

Je n’ai ni la liste des systèmes de ces postes ni aucun de ces véhicules. **Rien n’est garanti avant d’avoir lu leur profil et fait un essai réel.** Ce qui est vrai en général :

- Les postes de ces voitures peuvent avoir des versions d’Android, des résolutions et des règles différentes (un poste peut imposer son propre accueil ou masquer le choix de l’application d’accueil).
- Les données du véhicule (portes, climatisation, bus CAN) passent par des services du constructeur, réservés aux applications signées avec sa clé. **Une application tierce ne peut pas les lire.** Il ne faut donc pas bâtir la compatibilité là-dessus.

**Stratégie en trois couches :**

| Couche | Contenu | Dépend du poste ? |
|---|---|---|
| A. Android standard | Accueil `HOME`, tiroir d’applications, lecteur multimédia (sessions média), Bluetooth, GPS | Peu |
| B. OBD-II par adaptateur ELM327 | Données moteur, codes défaut en lecture seule (voir `mode6_lspi.py`) | **Non** : indépendant du poste |
| C. Profils de compatibilité | Fichier JSON par poste : résolution, densité, barre d’état, démarrage, particularités | Oui, par poste validé |

Un poste **non validé** doit fonctionner en mode standard (A + B) avec un avertissement, jamais en promettant les réglages du profil.

## 3. Collecter les profils des postes

Sur chaque poste (le vôtre d’abord), en ADB Wi-Fi :

```bash
bash diag_compat.sh 192.168.43.100:5555
```

Le script (lecture seule, fourni) produit un fichier JSON : modèle, plateforme, version d’Android, résolution, densité, application d’accueil actuelle, lanceurs et paquets du constructeur installés, présence des services Google. Rassemblez-en un par modèle : c’est la base de votre liste « Coolray Super Max, Livan, autres ».

Pour chaque modèle, complétez à la main après essai : l’application d’accueil peut-elle être remplacée ? le démarrage automatique fonctionne-t-il ? l’affichage est-il correct ? Statut : `non_valide`, `valide` ou `bloque`.

## 4. Fonctions de la version 1

1. **Accueil** : horloge, lecteur multimédia (musique en cours), raccourcis vers vos applications, bouton de navigation.
2. **Tiroir d’applications**, grilles adaptées à la résolution du profil.
3. **Thèmes** : jour/nuit, couleurs d’accentuation, silhouette de voiture **vectorielle dessinée par vous** (pas de photos de constructeurs).
4. **OBD** : connexion ELM327 (Bluetooth ou Wi-Fi), lecture des codes défaut, quelques données en direct, **lecture seule** (liste blanche de services, comme dans `mode6_lspi.py`). Mode 6 et indicateur de vigilance : module facultatif plus tard.
5. **Langues** : français, arabe (écriture de droite à gauche) et anglais d’abord ; les autres ensuite.
6. **Aide à l’installation** : lien vers le Pont et Studio de votre écosystème.

## 5. Architecture

Kotlin, Jetpack Compose (`minSdk` 21, `targetSdk` selon vos postes les plus anciens) ; si un poste a Android 5 ou 6 avec un WebView ancien, prévoir des écrans simples. Un module par fonction, un fichier `profils_postes.json` signé et téléchargé depuis votre site (comme `whitelist.json`). Tous les textes dans `strings.xml`, sans texte dans les images.

## 6. Permissions

| Permission | Quand | Pourquoi |
|---|---|---|
| Accueil (`HOME`) | Toujours | C’est un lanceur |
| Bluetooth, localisation | À l’activation de l’OBD | Rechercher l’adaptateur ELM327 |
| Lecture des notifications | **Option**, à l’activation du widget musique | Afficher la pochette |
| Démarrage automatique | Option | Ouvrir l’application au démarrage du poste |
| Accessibilité, fermeture des tâches | **Jamais en v1** | Trop intrusif et inutile |

## 7. Sécurité et conduite

- OBD en **lecture seule** ; aucun effacement de codes, aucune écriture.
- Pas de vidéo, de saisie ni d’écran de détail en roulant (vitesse par OBD PID `0D` ou GPS).
- `allowBackup=false`, trafic HTTPS uniquement, composants non exportés sauf l’accueil.
- Aucune clé d’API ni secret dans l’application.

## 8. Jalons

1. Collecte de **2 profils réels** minimum avec `diag_compat.sh`.
2. Squelette : accueil `HOME`, thème, trois langues, test de parité des textes.
3. Widgets (musique, horloge, raccourcis) et tiroir d’applications.
4. OBD : connexion, codes défaut, données en direct.
5. Profils de postes, avertissement pour les postes non validés.
6. **Essai sur un vrai poste** de chaque modèle annoncé, avant toute mention de compatibilité.
7. Intégration avec le Pont et Studio.

## 9. Message à coller dans Google AI Studio

```
Je veux créer un lanceur Android ORIGINAL pour autoradios (Coolray Super Max, Livan et d'autres),
dans l'écosystème AutoPro. Cahier des charges joint : cockpit-launcher-spec.md.
Règles : aucun code, texte, icône ni image copiés d'une autre application ; permissions minimales,
pas de service d'accessibilité ; OBD en lecture seule ; build vert avant chaque étape ;
aucun test désactivé ; corrections ciblées ; chercher si une fonction existe avant d'en créer une.
Travail demandé : JALON 2 uniquement (squelette HOME, thème jour/nuit, français/arabe/anglais,
test de parité des textes). Avant de coder, dis-moi quels fichiers tu veux voir.
```

## 10. Décision à prendre

Vous avez déjà **AutoProdz Launcher Pro** (v1.2, avec radio, caméra, Bluetooth). Il est plus rapide de **le faire évoluer** vers ce cahier des charges que de repartir de zéro. Gardez le nouveau projet séparé uniquement si vous voulez changer de base technique.

## 11. Photos de véhicules (Coolray, Jetour, GAC, etc.)

- **Chaque image a une licence vérifiée** dans un manifeste (`images/manifest.json`) : licence, auteur, source, date de vérification. Contrôle automatique avec `vehicle_images.py check`, qui **refuse** toute image sans licence, ou sous licence NC/ND, ou avec personnes ou plaque lisibles.
- Sources acceptables : vos propres photos, images **CC0, domaine public, CC BY ou CC BY-SA** (Wikimedia Commons, en lisant la fiche de chaque fichier), ou images fournies avec **autorisation écrite** du constructeur ou du concessionnaire. Jamais d'images copiées d'un site d'actualité, d'une autre application (MyCar, StradaOS) ou d'une recherche d'images.
- **Écran « Crédits »** dans l'application, généré avec `vehicle_images.py credits`, avec la mention « marques citées appartenant à leurs propriétaires, aucune affiliation ».
- **Pas de logo de constructeur** dans les visuels ni dans l'icône de l'application, sauf autorisation écrite.
- **Poids** : images préparées avec `vehicle_images.py prepare` (WebP, 1 280 px de large, sans métadonnées GPS), **téléchargées à la demande** depuis votre site et mises en cache, pas embarquées dans l'APK.
- Un modèle sans photo autorisée affiche la silhouette vectorielle générique.
