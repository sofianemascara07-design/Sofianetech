import React, { useState, useEffect, useCallback, useMemo } from 'react';
import {
  Lock,
  Unlock,
  Upload,
  Download,
  ShieldCheck,
  ShieldAlert,
  Trash2,
  PauseCircle,
  PlayCircle,
  FileArchive,
  Smartphone,
  Cpu,
  CheckCircle2,
  AlertTriangle,
  RefreshCw,
  Search,
  Send,
  KeyRound,
  Copy,
  Check,
  Layers,
  Sparkles,
  ChevronDown,
  ChevronUp,
  Car,
  X,
  UserPlus,
  Users,
  Laptop,
  Terminal,
  Power,
  PowerOff,
  ExternalLink,
} from 'lucide-react';
import {
  LicenseSession,
  LicenseTier,
  SubscriberRecord,
  SubscriberVaultPackage,
  VaultFileCategory,
  VaultPaidTier,
} from '../types/automotive';
import { apiFetch, apiUrl } from '../utils/apiBridge';
import { getAuthToken } from '../utils/authSession';
import { VaultSecurityLookup } from './VaultSecurityLookup';
import {
  assertAppDownloadPermission,
  getDownloadLockedMessage,
  hasAppDownloadPermission,
} from '../utils/downloadPermission';

interface VaultDownloadsPanelProps {
  licenseSession: LicenseSession;
  downloadsRequirePermission?: boolean;
  onOpenLicenseModal?: () => void;
  onOpenAdminPanel?: () => void;
}

interface PackAppItemManifest {
  repo: string;
  label: string;
  fileName: string;
  sizeBytes?: number | null;
  version?: string | null;
  cachedInVault?: boolean;
  excludeFromZip?: boolean;
  officialReleasesUrl: string;
}

interface LauncherPackManifest {
  id: string;
  packNumber: number;
  title: string;
  shortTitle: string;
  zipFileName: string;
  badge: string;
  launcherRepo: string;
  launcherLabel: string;
  compatibility: {
    androidVersions: string;
    hardwareTargets: string;
    ramMinimum: string;
    compatibilityMessage: string;
  };
  totalApps: number;
  totalItems: number;
  items: PackAppItemManifest[];
}

const PACK_COMMON_APPS_FALLBACK: PackAppItemManifest[] = [
  { repo: 'organicmaps/organicmaps', label: 'Organic Maps GPS Hors-Ligne Algérie', fileName: 'OrganicMaps.apk', officialReleasesUrl: 'https://github.com/organicmaps/organicmaps/releases' },
  { repo: 'fdroid/net.osmand.plus', label: 'OsmAnd~ Pro (GPS Hors-Ligne Algérie 58 Wilayas)', fileName: 'osmand_plus.apk', officialReleasesUrl: 'https://f-droid.org/packages/net.osmand.plus/' },
  { repo: 'fdroid/us.spotco.maps', label: 'GMaps WV (Google Maps Sans Play Services)', fileName: 'spotco_maps.apk', officialReleasesUrl: 'https://f-droid.org/packages/us.spotco.maps/' },
  { repo: 'fdroid/com.aurora.store', label: 'Aurora Store (Google Maps & Waze Officiels)', fileName: 'aurora_store.apk', officialReleasesUrl: 'https://f-droid.org/packages/com.aurora.store/' },
  { repo: 'team-spotube/spotube', label: 'Spotube (Spotify Sans Pub)', fileName: 'Spotube.apk', officialReleasesUrl: 'https://github.com/team-spotube/spotube/releases' },
  { repo: 'OuterTune/OuterTune', label: 'OuterTune (YouTube Music + MP3)', fileName: 'OuterTune.apk', officialReleasesUrl: 'https://github.com/OuterTune/OuterTune/releases' },
  { repo: 'yuliskov/SmartTube', label: 'SmartTube (YouTube Sans Pub)', fileName: 'SmartTube_universal.apk', officialReleasesUrl: 'https://github.com/yuliskov/SmartTube/releases' },
  { repo: 'AbuZar-Ansarii/Jarvis', label: 'Jarvis Assistant Vocal', fileName: 'Jarvis.apk', officialReleasesUrl: 'https://github.com/AbuZar-Ansarii/Jarvis/releases' },
  { repo: 'RikkaApps/Shizuku', label: 'Shizuku (Pont allEQ)', fileName: 'Shizuku.apk', officialReleasesUrl: 'https://github.com/RikkaApps/Shizuku/releases' },
  { repo: 'omixin/allEQ', label: 'allEQ Equalizer 10 Bandes', fileName: 'allEQ.apk', officialReleasesUrl: 'https://github.com/omixin/allEQ/releases' },
  { repo: 'Turbofan3360/OpenEQ', label: 'OpenEQ Equalizer Sans Root', fileName: 'OpenEQ.apk', officialReleasesUrl: 'https://github.com/Turbofan3360/OpenEQ/releases' },
  { repo: 'muntahics/ELK-BLEDOM', label: 'ELK-BLEDOM Lumière Ambiance BLE', fileName: 'ELK-BLEDOM.apk', officialReleasesUrl: 'https://github.com/muntahics/ELK-BLEDOM/releases' },
  { repo: 'Moustachauve/WLED-App', label: 'WLED Lumière Ambiance Wi-Fi', fileName: 'WLED.apk', officialReleasesUrl: 'https://github.com/Moustachauve/WLED-App/releases' },
  { repo: 'ramysami/quran-kareem-radio-tv', label: 'Coran Karim Radio & TV', fileName: 'QuranKareemRadioTV.apk', officialReleasesUrl: 'https://github.com/ramysami/quran-kareem-radio-tv/releases' },
  { repo: 'quran/quran_android', label: 'Quran Android Auto', fileName: 'QuranAndroid.apk', officialReleasesUrl: 'https://github.com/quran/quran_android/releases' },
  { repo: 'oxyroid/M3UAndroid', label: 'M3UAndroid IPTV Coran & TV DZ', fileName: 'M3UAndroid.apk', officialReleasesUrl: 'https://github.com/oxyroid/M3UAndroid/releases' },
  { repo: 'segler-alex/RadioDroid', label: 'RadioDroid Radio Algérienne', fileName: 'RadioDroid.apk', officialReleasesUrl: 'https://github.com/segler-alex/RadioDroid/releases' },
  { repo: 'osmand/algeria-offline-map', label: 'Carte Algérie Hors-Ligne OsmAnd (58 Wilayas · ~289 Mo)', fileName: 'Algeria_africa_2.obf.zip', sizeBytes: 302678261, excludeFromZip: true, officialReleasesUrl: 'https://download.osmand.net/list.php' },
];

const PACK_AUTOPRODZ_ESSENTIEL_FALLBACK: PackAppItemManifest[] = [
  { repo: 'organicmaps/organicmaps', label: 'Organic Maps (GPS & Cartes Hors-Ligne)', fileName: 'OrganicMaps.apk', officialReleasesUrl: 'https://github.com/organicmaps/organicmaps/releases' },
  { repo: 'fdroid/net.osmand.plus', label: 'OsmAnd~ Pro (Navigation Maps Hors-Ligne)', fileName: 'osmand_plus.apk', officialReleasesUrl: 'https://f-droid.org/packages/net.osmand.plus/' },
  { repo: 'fdroid/us.spotco.maps', label: 'GMaps WV (Google Maps Léger)', fileName: 'spotco_maps.apk', officialReleasesUrl: 'https://f-droid.org/packages/us.spotco.maps/' },
  { repo: 'segler-alex/RadioDroid', label: 'RadioDroid (Radio Algérienne & Webradio)', fileName: 'RadioDroid.apk', officialReleasesUrl: 'https://github.com/segler-alex/RadioDroid/releases' },
  { repo: 'yuliskov/SmartTube', label: 'SmartTube (YouTube Sans Pub)', fileName: 'SmartTube_universal.apk', officialReleasesUrl: 'https://github.com/yuliskov/SmartTube/releases' },
  { repo: 'AbuZar-Ansarii/Jarvis', label: 'Jarvis (Assistant Vocal Auto)', fileName: 'Jarvis.apk', officialReleasesUrl: 'https://github.com/AbuZar-Ansarii/Jarvis/releases' },
  { repo: 'RikkaApps/Shizuku', label: 'Shizuku (Pont Audio allEQ)', fileName: 'Shizuku.apk', officialReleasesUrl: 'https://github.com/RikkaApps/Shizuku/releases' },
  { repo: 'omixin/allEQ', label: 'allEQ (Equalizer Pro 10 Bandes)', fileName: 'allEQ.apk', officialReleasesUrl: 'https://github.com/omixin/allEQ/releases' },
  { repo: 'Turbofan3360/OpenEQ', label: 'OpenEQ (Equalizer Sans Root)', fileName: 'OpenEQ.apk', officialReleasesUrl: 'https://github.com/Turbofan3360/OpenEQ/releases' },
  { repo: 'muntahics/ELK-BLEDOM', label: 'ELK-BLEDOM (Lumière Ambiance LED BLE)', fileName: 'ELK-BLEDOM.apk', officialReleasesUrl: 'https://github.com/muntahics/ELK-BLEDOM/releases' },
  { repo: 'Moustachauve/WLED-App', label: 'WLED (Lumière Ambiance LED Wi-Fi)', fileName: 'WLED.apk', officialReleasesUrl: 'https://github.com/Moustachauve/WLED-App/releases' },
];

function makeFallbackPack(
  id: string,
  packNumber: number,
  title: string,
  shortTitle: string,
  zipFileName: string,
  badge: string,
  launcher: { repo: string; label: string; fileName: string; officialReleasesUrl: string },
  compatibility: LauncherPackManifest['compatibility'],
  customApps?: PackAppItemManifest[]
): LauncherPackManifest {
  const items: PackAppItemManifest[] = [launcher, ...(customApps || PACK_COMMON_APPS_FALLBACK)];
  return {
    id,
    packNumber,
    title,
    shortTitle,
    zipFileName,
    badge,
    launcherRepo: launcher.repo,
    launcherLabel: launcher.label,
    compatibility,
    totalApps: items.filter((it) => !it.excludeFromZip).length,
    totalItems: items.length,
    items,
  };
}

const LAUNCHER_PACKS_FALLBACK: LauncherPackManifest[] = [
  makeFallbackPack(
    'pack1_autoprodz', 1,
    'Pack 1 · AutoProdz Launcher Pro v1.0 (Complet) + Maps + GPS Algérie + Multimédia & Coran DZ',
    'Pack 1 · AutoProdz Pro', 'Pack1_AutoProdzLauncher_Pro_Complet.zip', 'Officiel Pro · Android 5.0–16',
    {
      repo: 'sofianemascara07-design/Sofianetech',
      label: 'AutoProdz Launcher Pro v1.0 (Thèmes 3D + OBD2 Pro + TPMS)',
      fileName: 'AutoProdzLauncher-Pro.apk',
      officialReleasesUrl: '',
    },
    {
      androidVersions: 'Android 5.0 à 16 (API 21+)',
      hardwareTargets: 'Autoradios & tablettes 6"–14" + OBD2 BT/BLE/Wi-Fi + Capteurs Pneus BLE',
      ramMinimum: '1 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Officielle AutoPro DZ Pro v1.0 (Android 5.0 à 16) : Thèmes Cockpit 3D + 9 couleurs + Mode Jour/Nuit Auto + capteur pression pneus TPMS BLE léger + OBD2 Pro.',
    }
  ),
  makeFallbackPack(
    'pack_autoprodz_essentiel', 2,
    'Pack 2 · AutoProdz Launcher Pro 3D + Maps + Radio Algérienne + YouTube Sans Pub + Jarvis + Equalizer + Lumière Ambiance',
    'Pack 2 · Essentiel DZ (12 Apps)', 'Pack_AutoProdz_Pro_Essentiel_DZ.zip', 'Sur Mesure Pro · 12 Apps',
    {
      repo: 'sofianemascara07-design/Sofianetech',
      label: 'AutoProdz Launcher Pro v1.0 (3D · Couleurs · Jour/Nuit · TPMS + OBD2)',
      fileName: 'AutoProdzLauncher-Pro.apk',
      officialReleasesUrl: '',
    },
    {
      androidVersions: 'Android 5.0 à 16 (API 21+)',
      hardwareTargets: 'Autoradios Android, Tablettes voiture 6"–14" + Bandeau LED BLE/Wi-Fi + OBD2',
      ramMinimum: '1 Go RAM minimum',
      compatibilityMessage: 'Pack Essentiel Sur Mesure DZ (12 APK) : AutoProdz Launcher Pro v1.0 (3D + Couleurs + Jour/Nuit + OBD2 + TPMS) + Maps + Radio Algérienne (RadioDroid) + YouTube Sans Pub (SmartTube) + Jarvis + Equalizer (allEQ/OpenEQ) + Lumière d’ambiance (ELK-BLEDOM/WLED).',
    },
    PACK_AUTOPRODZ_ESSENTIEL_FALLBACK
  ),
  makeFallbackPack(
    'pack4_strada_os', 4,
    'Pack 4 · Strada OS + Google Maps + GPS Algérie + Multimédia & Coran DZ',
    'Pack 4 · Strada OS', 'Pack4_StradaOS_Complet.zip', 'Universel · Android 4.1–14',
    { repo: 'lordnordic-debug/StradaOS', label: 'Strada OS Car Launcher', fileName: 'StradaOS.apk', officialReleasesUrl: 'https://github.com/lordnordic-debug/StradaOS/releases' },
    {
      androidVersions: 'Android 4.1 à 14',
      hardwareTargets: 'Tous autoradios chinois & tablettes Android (7" à 12")',
      ramMinimum: '1 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Universelle (Android 4.1 à 14 · 1 Go RAM+) : fonctionne sur quasiment tous les autoradios et tablettes chinoises sans Google Play Services.',
    }
  ),
  makeFallbackPack(
    'pack5_openlauncher', 5,
    'Pack 5 · OpenLauncher Auto OEM+ + Google Maps + GPS DZ & Multimédia',
    'Pack 5 · OpenLauncher', 'Pack5_OpenLauncher_Complet.zip', 'OEM+ · Android 8.0–14',
    { repo: 'dw2lam/openlauncher', label: 'OpenLauncher Auto (Thèmes OEM+ & CarPlay/AA)', fileName: 'openlauncher.apk', officialReleasesUrl: 'https://github.com/dw2lam/openlauncher/releases' },
    {
      androidVersions: 'Android 8.0 à 14',
      hardwareTargets: 'Autoradios chinois universels (Topway TS10/TS18, FYT, tablettes 2+32 Go / 4+64 Go)',
      ramMinimum: '2 Go RAM recommandés',
      compatibilityMessage: 'Compatibilité OpenLauncher (Android 8.0 à 14 · 2 Go RAM+) : conçu pour postes chinois et tablettes grand format sans Play Services avec thèmes OEM+ et CarPlay/AA.',
    }
  ),
  makeFallbackPack(
    'pack6_bg_carhome', 6,
    'Pack 6 · BG Car Home (Geely / GKUI) + Google Maps + GPS DZ & Multimédia',
    'Pack 6 · BG Car Home', 'Pack6_BG_CarHome_Complet.zip', 'Geely Coolray / X50 · OEM',
    { repo: 'IgnatovichStanislav/belgee-x50-carhome-launcher', label: 'BG Car Home (Geely Coolray / Belgee X50)', fileName: 'bg-car-home.apk', officialReleasesUrl: 'https://github.com/IgnatovichStanislav/belgee-x50-carhome-launcher/releases' },
    {
      androidVersions: 'Android 8.1 à 13',
      hardwareTargets: 'Geely Coolray / Belgee X50 / Binyue (système GKUI) & postes chinois compatibles',
      ramMinimum: '2 Go RAM minimum',
      compatibilityMessage: 'Compatibilité BG Car Home (Android 8.1 à 13) : optimisé pour Geely Coolray / Belgee X50 (GKUI) avec tuiles clim et CarPlay/AA.',
    }
  ),
  makeFallbackPack(
    'pack7_cleandash', 7,
    'Pack 7 · CleanDash (Topway · FYT · Microntek) + Google Maps + GPS DZ',
    'Pack 7 · CleanDash', 'Pack7_CleanDash_Complet.zip', 'Topway TS10/TS18 · FYT',
    { repo: 'donnyyu/CleanDash', label: 'CleanDash (Topway TS10/TS18 · FYT · Microntek)', fileName: 'CleanDash.apk', officialReleasesUrl: 'https://github.com/donnyyu/CleanDash/releases' },
    {
      androidVersions: 'Android 8.0 à 14',
      hardwareTargets: 'Topway TS10 / TS18, FYT UIS7862 / UIS8581 & Microntek',
      ramMinimum: '2 Go RAM minimum',
      compatibilityMessage: 'Compatibilité CleanDash (Android 8.0 à 14) : idéal pour postes Topway TS10/TS18, FYT et Microntek (0,4 Mo) avec 6 thèmes Jour/Nuit.',
    }
  ),
  makeFallbackPack(
    'pack8_dashwheel', 8,
    'Pack 8 · Dashwheel Pro (FYT · QF · Microntek) + Google Maps + GPS DZ',
    'Pack 8 · Dashwheel', 'Pack8_Dashwheel_Complet.zip', 'FYT / QF / OBD2 · Android 9+',
    { repo: 'deviloufr-ai/Dashwheel', label: 'Dashwheel Pro (55+ Widgets CAN/OBD2)', fileName: 'Dashwheel.apk', officialReleasesUrl: 'https://github.com/deviloufr-ai/Dashwheel/releases' },
    {
      androidVersions: 'Android 9.0 à 14',
      hardwareTargets: 'Postes chinois FYT, QF, Microntek, ROCO K706 & tablettes 10"–13"',
      ramMinimum: '3 Go à 4 Go RAM recommandés',
      compatibilityMessage: 'Compatibilité Dashwheel Pro (Android 9.0+ · 3+ Go RAM) : pensé pour postes FYT, QF, Microntek et ROCO K706 avec 55+ widgets CAN/OBD2.',
    }
  ),
  makeFallbackPack(
    'pack9_fyt_mod', 9,
    'Pack 9 · FYT Launcher Mod (UIS7862 / UIS8581) + Google Maps + GPS DZ',
    'Pack 9 · FYT UIS7862', 'Pack9_FYT_UIS7862_Complet.zip', 'Teyes / Mekede / Navifly',
    { repo: 'vasyl91/FYT-Launcher-Mod', label: 'FYT Launcher Mod (UIS7862 / UIS8581)', fileName: 'fyt_release.apk', officialReleasesUrl: 'https://github.com/vasyl91/FYT-Launcher-Mod/releases' },
    {
      androidVersions: 'Android 10 à 13',
      hardwareTargets: 'Plateformes FYT UIS7862 & UIS8581 (Teyes CC3, Mekede, Navifly, Joying)',
      ramMinimum: '3 Go RAM minimum',
      compatibilityMessage: 'Compatibilité FYT Mod (Android 10–13 · UIS7862/UIS8581 uniquement) : développé spécialement pour Teyes, Mekede, Navifly et Joying à puce FYT.',
    }
  ),
  makeFallbackPack(
    'pack10_rehome_360', 10,
    'Pack 10 · Rehome Go (Caméra 360° & Universel Chinois) + Maps & Multimédia',
    'Pack 10 · Rehome 360°', 'Pack10_Rehome360_Complet.zip', 'Caméra 360° · Chinois',
    { repo: 'shr-hm-t/rehome-launcher-for-car', label: 'Rehome Go (Caméra 360° OEM)', fileName: 'Rehome-Go.apk', officialReleasesUrl: 'https://github.com/shr-hm-t/rehome-launcher-for-car/releases' },
    {
      androidVersions: 'Android 8.0 à 14',
      hardwareTargets: 'Véhicules & autoradios chinois avec Caméra 360° d’origine',
      ramMinimum: '2 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Rehome Go (Android 8.0 à 14) : préserve le déclenchement rapide de la Caméra 360° / marche arrière sur autoradios chinois.',
    }
  ),
  makeFallbackPack(
    'pack11_dash_carplay', 11,
    'Pack 11 · Dash CarPlay Ultra-Léger (1–2 Go RAM) + Maps & Multimédia',
    'Pack 11 · Dash CarPlay', 'Pack11_Dash_CarPlay_Complet.zip', '1–2 Go RAM · Style CarPlay',
    { repo: 'debashisn94/dash-car-launcher', label: 'Dash Car Launcher (Style CarPlay · 2,1 Mo)', fileName: 'dash.apk', officialReleasesUrl: 'https://github.com/debashisn94/dash-car-launcher/releases' },
    {
      androidVersions: 'Android 7.0 à 14',
      hardwareTargets: 'Petits autoradios chinois d’entrée de gamme 1–2 Go RAM (AC8227L, MTK, T3)',
      ramMinimum: '1 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Dash CarPlay (Android 7.0+ · 1–2 Go RAM) : interface ultra-rapide style CarPlay sans latence sur autoradios AC8227L / MTK / T3.',
    }
  ),
  makeFallbackPack(
    'pack12_fazz_topway', 12,
    'Pack 12 · Fazz Launcher (Topway T9 / TS10 · 3 Thèmes) + Maps & Coran',
    'Pack 12 · Fazz Topway', 'Pack12_Fazz_Topway_Complet.zip', 'Topway T9/TS10 · Prières',
    { repo: 'fazrilamin/fazzlauncher', label: 'Fazz Launcher (Topway T9 / TS10)', fileName: 'FazzLauncher.apk', officialReleasesUrl: 'https://github.com/fazrilamin/fazzlauncher/releases' },
    {
      androidVersions: 'Android 8.0 à 13',
      hardwareTargets: 'Autoradios chinois Topway T9, TS10, TS18',
      ramMinimum: '2 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Fazz Launcher (Android 8.0–13) : testé sur Topway T9/TS10 avec 3 thèmes (OEM, Cluster, Maps) et horaires de prière.',
    }
  ),
  makeFallbackPack(
    'pack13_autoos_legacy', 13,
    'Pack 13 · AutoOS Launcher (Anciens Postes Android 6.0+) + Maps & Sono',
    'Pack 13 · AutoOS 6.0+', 'Pack13_AutoOS_Android6_Complet.zip', 'Android 6.0+ · RK3326/T3',
    { repo: 'MertCicen/AutoOSLauncher', label: 'AutoOS Launcher (dès Android 6.0)', fileName: 'AutoOSLauncher.apk', officialReleasesUrl: 'https://github.com/MertCicen/AutoOSLauncher/releases' },
    {
      androidVersions: 'Android 6.0 à 13',
      hardwareTargets: 'Anciens autoradios chinois Android 6 / 7 / 8 (RK3326, Allwinner T3)',
      ramMinimum: '1 Go RAM minimum',
      compatibilityMessage: 'Compatibilité AutoOS Anciens Postes (dès Android 6.0 · 1 Go RAM+) : idéal pour rajeunir d’anciens postes chinois lents sans Play Services.',
    }
  ),
  makeFallbackPack(
    'pack14_femto_m3', 14,
    'Pack 14 · Femto Car Launcher (Material 3 · Android 13+) + Maps & Média',
    'Pack 14 · Femto M3', 'Pack14_Femto_Android13_Complet.zip', 'Android 13–14 Uniquement',
    { repo: 'seijikohara/femto-car-launcher', label: 'Femto Car Launcher (Material 3)', fileName: 'femto-car-launcher.apk', officialReleasesUrl: 'https://github.com/seijikohara/femto-car-launcher/releases' },
    {
      androidVersions: 'Android 13 et Android 14 uniquement',
      hardwareTargets: 'Tablettes & postes chinois récents Android 13/14 (4–8 Go RAM)',
      ramMinimum: '4 Go RAM recommandés',
      compatibilityMessage: 'ATTENTION Compatibilité Femto (Android 13 / 14 UNIQUEMENT) : ne s’installe pas sous Android 8 à 12. Conçu pour tablettes récentes Material 3.',
    }
  ),
  makeFallbackPack(
    'pack15_esmer_byd', 15,
    'Pack 15 · ESMER UI (BYD DiLink 3.0 Cockpit) + Google Maps & Multimédia',
    'Pack 15 · ESMER BYD', 'Pack15_ESMER_BYD_Complet.zip', 'BYD DiLink 3.0 OEM',
    { repo: 'akyuznet/ESMER-UI', label: 'ESMER UI (Cockpit BYD DiLink 3.0)', fileName: 'ESMER-UI.apk', officialReleasesUrl: 'https://github.com/akyuznet/ESMER-UI/releases' },
    {
      androidVersions: 'Android 10 à 13',
      hardwareTargets: 'BYD DiLink 3.0 (Atto 3, Dolphin, Seal, Song Plus, Han, Tang)',
      ramMinimum: '4 Go RAM',
      compatibilityMessage: 'Compatibilité ESMER UI (BYD DiLink 3.0 · Android 10–13) : launcher OEM BYD avec barres latérale/inférieure ancrables, clim et télémétrie véhicule.',
    }
  ),
  makeFallbackPack(
    'pack16_impulse_haval', 16,
    'Pack 16 · Impulse Home 3D (Haval H6 SA8155) + Google Maps & Multimédia',
    'Pack 16 · Impulse Haval H6', 'Pack16_Impulse_HavalH6_Complet.zip', 'Haval H6 · 1920×720',
    { repo: 'netseek/impulse-home', label: 'Impulse Home 3D (Cockpit Haval H6)', fileName: 'impulse-home.apk', officialReleasesUrl: 'https://github.com/netseek/impulse-home/releases' },
    {
      androidVersions: 'Android 9 à 12',
      hardwareTargets: 'Haval H6 (Qualcomm SA8155 · écran 1920×720)',
      ramMinimum: '4 Go RAM · Résolution 1920×720',
      compatibilityMessage: 'Compatibilité Impulse Home 3D (Haval H6 SA8155 · 1920×720 uniquement) : cockpit 3D temps réel type BG Car Home avec bus véhicule Haval H6.',
    }
  ),
  makeFallbackPack(
    'pack17_carlauncher_paysage', 17,
    'Pack 17 · Car Launcher Paysage (Universel Tablettes 7"–14") + Maps',
    'Pack 17 · Car Launcher', 'Pack17_CarLauncher_Complet.zip', 'Tablettes Paysage · 7"–14"',
    { repo: 'wpfyorg/car-launcher', label: 'Car Launcher Paysage (Clair/Sombre)', fileName: 'car-launcher.apk', officialReleasesUrl: 'https://github.com/wpfyorg/car-launcher/releases' },
    {
      androidVersions: 'Android 8.0 à 14',
      hardwareTargets: 'Tablettes Android montées au tableau de bord & grands écrans 10"–14"',
      ramMinimum: '2 Go RAM minimum',
      compatibilityMessage: 'Compatibilité Car Launcher Paysage (Android 8.0 à 14 · 2 Go RAM+) : idéal pour tablettes voiture grand écran en mode paysage Jour/Nuit.',
    }
  ),
];

const PAID_TIER_OPTIONS: { id: VaultPaidTier; label: string; short: string }[] = [
  { id: 'master', label: 'Pack Master DZ', short: 'Master' },
  { id: 'tablette_chinois', label: 'Tablette Chinois', short: 'Tablette CN' },
  { id: 'reprog', label: 'Reprog Pro', short: 'Reprog' },
  { id: 'standard', label: 'Diagnostic Std', short: 'Diag Std' },
];

function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 Ko';
  if (bytes >= 1024 * 1024) {
    return `${(bytes / (1024 * 1024)).toFixed(2)} Mo`;
  }
  return `${Math.max(1, Math.round(bytes / 1024))} Ko`;
}

export const VaultDownloadsPanel: React.FC<VaultDownloadsPanelProps> = ({
  licenseSession,
  downloadsRequirePermission = true,
  onOpenLicenseModal,
  onOpenAdminPanel,
}) => {
  const isAdmin = Boolean(licenseSession.isAdmin);
  const isDemo = licenseSession.tier === 'demo';
  const isOpenSource = licenseSession.tier === 'open_source';
  const canDownload = hasAppDownloadPermission(licenseSession, downloadsRequirePermission);
  const requiresPaidPass = !canDownload;
  const isAutoProdzPaidLocked =
    !isAdmin &&
    (requiresPaidPass ||
      !licenseSession.isValid ||
      isDemo ||
      isOpenSource);

  const [items, setItems] = useState<SubscriberVaultPackage[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  // Filters
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [categoryFilter, setCategoryFilter] = useState<'Tous' | VaultFileCategory>('Tous');

  // Download state
  const [downloadingId, setDownloadingId] = useState<string | null>(null);
  const [copiedHashId, setCopiedHashId] = useState<string | null>(null);
  const [importingPack4, setImportingPack4] = useState<boolean>(false);
  const [launcherPacks, setLauncherPacks] = useState<LauncherPackManifest[]>(LAUNCHER_PACKS_FALLBACK);
  const [selectedPackId, setSelectedPackId] = useState<string>('pack1_autoprodz');
  const [showPack4IndividualList, setShowPack4IndividualList] = useState<boolean>(false);
  const [pack4BusyRepo, setPack4BusyRepo] = useState<string | null>(null);
  const [downloadingAutoProdzApk, setDownloadingAutoProdzApk] = useState<boolean>(false);
  const [downloadingStandardApk, setDownloadingStandardApk] = useState<boolean>(false);
  const [showCarModelsModal, setShowCarModelsModal] = useState<boolean>(false);
  const [pack4Progress, setPack4Progress] = useState<{
    active: boolean;
    current: number;
    total: number;
    fileName: string;
  } | null>(null);
  const pack4CancelRef = React.useRef<boolean>(false);

  // Admin Upload Form State
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [uploadTitle, setUploadTitle] = useState<string>('');
  const [uploadVersion, setUploadVersion] = useState<string>('v1.0');
  const [uploadCategory, setUploadCategory] = useState<VaultFileCategory>('APK Android');
  const [uploadNotes, setUploadNotes] = useState<string>('');
  const [allowedTiers, setAllowedTiers] = useState<VaultPaidTier[]>([
    'master',
    'tablette_chinois',
    'reprog',
    'standard',
  ]);
  const [uploading, setUploading] = useState<boolean>(false);
  const [uploadProgressPct, setUploadProgressPct] = useState<number>(0);
  const [busyItemId, setBusyItemId] = useState<string | null>(null);

  // Admin Key Generator State (directly in Coffre)
  const [keyGenMode, setKeyGenMode] = useState<'subscriber' | 'offline'>('subscriber');
  const [subClientName, setSubClientName] = useState<string>('');
  const [subPhone, setSubPhone] = useState<string>('');
  const [subTier, setSubTier] = useState<LicenseTier>('tablette_chinois');
  const [subBoundHwid, setSubBoundHwid] = useState<string>('');
  const [subNotes, setSubNotes] = useState<string>('');
  const [subDemoMinutes, setSubDemoMinutes] = useState<number>(10);
  const [creatingSubKey, setCreatingSubKey] = useState<boolean>(false);
  const [createdSubResult, setCreatedSubResult] = useState<SubscriberRecord | null>(null);

  const [offlineDeviceId, setOfflineDeviceId] = useState<string>('*');
  const [offlineDays, setOfflineDays] = useState<number>(0);
  const [issuingOfflineKey, setIssuingOfflineKey] = useState<boolean>(false);
  const [issuedOfflineResult, setIssuedOfflineResult] = useState<{
    deviceId: string;
    offlineKey: string;
    publicSpkiB64: string;
    expEpochSec: number;
  } | null>(null);
  const [copiedKeyTag, setCopiedKeyTag] = useState<string | null>(null);
  const [studioStatus, setStudioStatus] = useState<{
    enabled: boolean;
    canDownload: boolean;
    variants: Record<
      string,
      {
        fileName: string;
        downloadFileName?: string;
        version?: string;
        updatedAt?: string;
        title: string;
        inVault: boolean;
        sizeBytes: number;
        compiledOnGithub: boolean;
        readyToDownload: boolean;
      }
    >;
  } | null>(null);
  const [togglingStudioRemote, setTogglingStudioRemote] = useState<boolean>(false);
  const [downloadingStudioVariant, setDownloadingStudioVariant] = useState<string | null>(null);

  const copyTextWithBadge = (tag: string, value: string) => {
    navigator.clipboard.writeText(value);
    setCopiedKeyTag(tag);
    setTimeout(() => setCopiedKeyTag((prev) => (prev === tag ? null : prev)), 2000);
  };

  const handleGenerateVaultSubscriberKey = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!isAdmin) return;
    if (!subClientName.trim()) {
      setErrorMsg('Saisissez le nom du client ou du garage pour générer sa clé.');
      return;
    }
    setCreatingSubKey(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await apiFetch('/api/admin/subscribers', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          clientName: subClientName.trim(),
          phone: subPhone.trim(),
          tier: subTier,
          maxDemoMinutes: subTier === 'demo' ? subDemoMinutes : null,
          boundHwid: subBoundHwid.trim() || null,
          notes: subNotes.trim() || 'Créé depuis le Coffre AutoPro',
        }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success || !data?.subscriber) {
        throw new Error(data?.error || 'Impossible de générer la clé abonné.');
      }
      setCreatedSubResult(data.subscriber);
      setSubClientName('');
      setSubPhone('');
      setSubBoundHwid('');
      setSubNotes('');
      setStatusMsg(`Clé abonné générée pour ${data.subscriber.clientName} : ${data.subscriber.licenseKey}`);
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur réseau lors de la création de la clé abonné.');
    } finally {
      setCreatingSubKey(false);
    }
  };

  const handleGenerateOfflineLauncherKey = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!isAdmin) return;
    const cleanDevice = offlineDeviceId.trim().toUpperCase() || '*';
    setIssuingOfflineKey(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await apiFetch('/api/admin/launcher-license/issue', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          deviceId: cleanDevice,
          tier: 'pro',
          expiresDays: offlineDays,
        }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success || !data?.offlineKey) {
        throw new Error(data?.error || 'Impossible de signer la clé hors-ligne AP2.');
      }
      setIssuedOfflineResult({
        deviceId: data.deviceId,
        offlineKey: data.offlineKey,
        publicSpkiB64: data.publicSpkiB64 || '',
        expEpochSec: Number(data.expEpochSec || 0),
      });
      setStatusMsg(`Clé hors-ligne Pro signée pour ${data.deviceId} !`);
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur réseau lors de la génération de la clé hors-ligne.');
    } finally {
      setIssuingOfflineKey(false);
    }
  };

  const buildSubscriberWhatsAppUrl = (sub: SubscriberRecord) => {
    const cleanPhone = (sub.phone || '').replace(/[^0-9]/g, '');
    const intlPhone = cleanPhone.startsWith('0')
      ? `213${cleanPhone.slice(1)}`
      : cleanPhone;
    const flashUrl = `https://autoprodz-a7071.web.app/?flash=${encodeURIComponent(sub.licenseKey)}`;
    const msg = encodeURIComponent(
      `Salam ${sub.clientName},\nVoici votre accès officiel AutoProdz Coffre & Logiciel Flash Cockpit :\n\n1️⃣ Lien direct téléchargement (.APK Android OU Pack PC .exe) :\n${flashUrl}\n\n2️⃣ Votre Clé Licence (${sub.tier.toUpperCase()}) :\n🔑 ${sub.licenseKey}\n\nℹ️ Sur Android, téléchargez AutoProCockpitStudio.apk directement en 1 clic. Sur PC, téléchargez le Pack Windows (.zip).`
    );
    return intlPhone
      ? `https://api.whatsapp.com/send?phone=${intlPhone}&text=${msg}`
      : `https://api.whatsapp.com/send?text=${msg}`;
  };

  const fetchStudioStatus = useCallback(async () => {
    try {
      const res = await apiFetch(`/api/vault/cockpit-studio/status?_ts=${Date.now()}`, {
        cache: 'no-store',
      });
      if (res.ok) {
        const data = await res.json();
        if (data?.success) {
          setStudioStatus({
            enabled: data.enabled !== false,
            canDownload: Boolean(data.canDownload),
            variants: data.variants || {},
          });
        }
      }
    } catch {
      // Quietly preserve previous studio status
    }
  }, []);

  const handleToggleStudioRemote = async () => {
    if (!isAdmin) return;
    const nextEnabled = !(studioStatus?.enabled ?? true);
    setTogglingStudioRemote(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await apiFetch('/api/admin/security', {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ cockpitStudioDownloadsEnabled: nextEnabled }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || 'Impossible de modifier le contrôle à distance.');
      }
      setStudioStatus((prev) => (prev ? { ...prev, enabled: nextEnabled } : prev));
      setStatusMsg(
        nextEnabled
          ? 'Distribution du Logiciel Flash PC/Termux activée (ON) pour vos clients.'
          : 'Distribution du Logiciel Flash PC/Termux coupée à distance (OFF) pour tous les clients.'
      );
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur lors du basculement ON/OFF.');
    } finally {
      setTogglingStudioRemote(false);
    }
  };

  const handleDownloadCockpitStudio = async (
    variant: 'win64-pack' | 'win64-exe' | 'linux' | 'termux' | 'android-apk',
    fallbackFileName: string
  ) => {
    setErrorMsg(null);
    setStatusMsg(null);
    if (isAutoProdzPaidLocked) {
      setErrorMsg(
        'Le Logiciel Flash AutoPro Cockpit Studio est réservé aux clients titulaires d’une licence payante active (ou à l’Administrateur).'
      );
      onOpenLicenseModal?.();
      return;
    }
    if (studioStatus && !studioStatus.enabled && !isAdmin) {
      setErrorMsg('Distribution du Logiciel Flash désactivée à distance par l’administrateur.');
      return;
    }

    setDownloadingStudioVariant(variant);
    try {
      const res = await apiFetch(
        `/api/vault/cockpit-studio/download?variant=${encodeURIComponent(variant)}&_ts=${Date.now()}`,
        { timeoutMs: 300_000, cache: 'no-store' }
      );
      if (!res.ok) {
        const errData = await res.json().catch(() => ({}));
        throw new Error(errData?.error || `Erreur serveur (HTTP ${res.status})`);
      }
      const contentType = (res.headers.get('content-type') || '').toLowerCase();
      if (contentType.includes('application/json') || contentType.includes('text/html')) {
        const errData = await res.json().catch(() => ({}));
        throw new Error(errData?.error || 'Binaire non encore synchronisé dans le Coffre.');
      }
      const disp = res.headers.get('content-disposition') || '';
      const dispMatch = /filename\*?=(?:UTF-8''|"?)([^";\r\n]+)"?/i.exec(disp);
      const resolvedFileName =
        (dispMatch ? decodeURIComponent(dispMatch[1].trim()) : '') ||
        studioStatus?.variants?.[variant]?.downloadFileName ||
        fallbackFileName;
      const blob = await res.blob();
      if (blob.size < 1024) {
        throw new Error('Fichier reçu vide ou invalide.');
      }
      const url = URL.createObjectURL(blob);
      triggerNativeBrowserDownload(url, resolvedFileName);
      setTimeout(() => URL.revokeObjectURL(url), 5000);
      setStatusMsg(`Téléchargement de "${resolvedFileName}" terminé !`);
      void fetchStudioStatus();
    } catch (err: any) {
      setErrorMsg(err?.message || `Impossible de télécharger ${fallbackFileName}.`);
      void fetchStudioStatus();
    } finally {
      setDownloadingStudioVariant(null);
    }
  };

  const fetchItems = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const endpoint = isAdmin ? '/api/admin/vault/items' : '/api/vault/items';
      const [itemsRes, packsRes] = await Promise.all([
        apiFetch(endpoint),
        apiFetch('/api/vault/packs').catch(() => null),
      ]);
      const data = await itemsRes.json();
      if (!itemsRes.ok || !data?.success) {
        throw new Error(data?.error || 'Impossible de charger le Coffre Téléchargements.');
      }
      setItems(Array.isArray(data.items) ? data.items : []);

      if (packsRes && packsRes.ok) {
        try {
          const packsData = await packsRes.json();
          if (packsData?.success && Array.isArray(packsData.packs) && packsData.packs.length > 0) {
            setLauncherPacks(packsData.packs);
          }
        } catch {
          // Keep static fallback packs quietly
        }
      }
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur réseau lors du chargement du Coffre.');
    } finally {
      setLoading(false);
    }
  }, [isAdmin]);

  useEffect(() => {
    void fetchItems();
    void fetchStudioStatus();
  }, [fetchItems, fetchStudioStatus]);

  const MAX_VAULT_BYTES = 250 * 1024 * 1024;

  const handleFilePick = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (file.size > MAX_VAULT_BYTES) {
      setSelectedFile(null);
      setErrorMsg('Ce fichier dépasse la limite maximale autorisée de 250 Mo.');
      return;
    }
    setSelectedFile(file);
    setErrorMsg(null);
    setStatusMsg(null);

    const lower = file.name.toLowerCase();
    const isStdUpload =
      /autoprodz.*standard/i.test(lower) || /app-standard-debug/i.test(lower);
    const isProUpload =
      /autoprodz.*pro/i.test(lower) || /app-pro-debug/i.test(lower);

    if (isStdUpload) {
      setUploadTitle('AutoProdz Launcher Standard');
      setUploadVersion('v1.0-standard');
      setUploadCategory('APK Android');
      setUploadNotes('Build officiel Standard (Sans 3D, Sans TPMS, Sans OBD2) · [AUTOPRODZ_STANDARD]');
      return;
    }
    if (isProUpload) {
      setUploadTitle('AutoProdz Launcher Pro (Officiel)');
      setUploadVersion('v1.0-pro');
      setUploadCategory('APK Android');
      setUploadNotes('Build officiel PRO sécurisé (sofianemascara07-design/Sofianetech) · [AUTOPRODZ_PRO] · Accès Payant Clients / Admin');
      return;
    }

    const baseTitle = file.name.replace(/\.(apk|bin|zip|eep|hex)$/i, '');
    setUploadTitle(baseTitle);
    if (lower.endsWith('.apk')) {
      setUploadCategory('APK Android');
    } else if (lower.endsWith('.bin') || lower.endsWith('.eep') || lower.endsWith('.hex')) {
      setUploadCategory('Firmware / .BIN');
    } else {
      setUploadCategory('Pack Atelier');
    }
  };

  const handleSelectVerifiedFileForUpload = (
    file: File,
    sha256: string,
    releaseTag?: string
  ) => {
    setSelectedFile(file);
    const lower = file.name.toLowerCase();
    const baseTitle = file.name.replace(/\.(apk|bin|zip|eep|hex)$/i, '');
    setUploadTitle(baseTitle);
    if (lower.endsWith('.apk')) {
      setUploadCategory('APK Android');
    } else if (lower.endsWith('.bin') || lower.endsWith('.eep') || lower.endsWith('.hex')) {
      setUploadCategory('Firmware / .BIN');
    } else {
      setUploadCategory('Pack Atelier');
    }
    if (releaseTag) {
      setUploadVersion(releaseTag);
    }
    setUploadNotes(`Vérifié SHA-256 : ${sha256.slice(0, 16)}...`);
    setStatusMsg(
      `Fichier "${file.name}" chargé dans le formulaire d’import ci-dessus avec son empreinte SHA-256 vérifiée.`
    );
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const toggleAllowedTier = (tier: VaultPaidTier) => {
    setAllowedTiers((prev) =>
      prev.includes(tier) ? prev.filter((t) => t !== tier) : [...prev, tier]
    );
  };

  const handleAdminUpload = async (e: React.FormEvent) => {
    e.preventDefault();
    const token = getAuthToken();
    if (!isAdmin || !token) {
      setErrorMsg('Session Administrateur requise pour importer un fichier.');
      return;
    }
    if (!selectedFile) {
      setErrorMsg('Choisissez d’abord un fichier (.apk, .bin, .zip, .eep ou .hex).');
      return;
    }
    if (selectedFile.size > MAX_VAULT_BYTES) {
      setErrorMsg('Taille maximale autorisée : 250 Mo par fichier.');
      return;
    }
    if (allowedTiers.length === 0) {
      setErrorMsg('Sélectionnez au moins une formule payante autorisée à télécharger ce fichier.');
      return;
    }

    setUploading(true);
    setUploadProgressPct(0);
    setErrorMsg(null);
    setStatusMsg(null);

    const cleanTitle = uploadTitle.trim() || selectedFile.name;
    const cleanVersion = uploadVersion.trim() || 'v1.0';
    const cleanNotes = uploadNotes.trim();
    const CHUNK_THRESHOLD = 20 * 1024 * 1024;
    const CHUNK_SIZE = 16 * 1024 * 1024;

    try {
      let resultItem: SubscriberVaultPackage;

      if (selectedFile.size <= CHUNK_THRESHOLD) {
        const targetUrl = apiUrl('/api/admin/vault/upload');
        resultItem = await new Promise<SubscriberVaultPackage>((resolve, reject) => {
          const xhr = new XMLHttpRequest();
          xhr.open('POST', targetUrl, true);
          xhr.setRequestHeader('Content-Type', 'application/octet-stream');
          xhr.setRequestHeader('Authorization', `Bearer ${token}`);
          xhr.setRequestHeader('X-Vault-File-Name', encodeURIComponent(selectedFile.name));
          xhr.setRequestHeader('X-Vault-Title', encodeURIComponent(cleanTitle));
          xhr.setRequestHeader('X-Vault-Version', encodeURIComponent(cleanVersion));
          xhr.setRequestHeader('X-Vault-Category', encodeURIComponent(uploadCategory));
          xhr.setRequestHeader('X-Vault-Tiers', encodeURIComponent(allowedTiers.join(',')));
          xhr.setRequestHeader('X-Vault-Notes', encodeURIComponent(cleanNotes));

          xhr.upload.onprogress = (evt) => {
            if (evt.lengthComputable && evt.total > 0) {
              setUploadProgressPct(Math.round((evt.loaded / evt.total) * 100));
            }
          };

          xhr.onload = () => {
            try {
              const parsed = JSON.parse(xhr.responseText || '{}');
              if (xhr.status >= 200 && xhr.status < 300 && parsed.success && parsed.item) {
                resolve(parsed.item);
              } else {
                reject(new Error(parsed.error || `Échec upload (HTTP ${xhr.status})`));
              }
            } catch {
              reject(new Error(`Réponse serveur invalide (HTTP ${xhr.status})`));
            }
          };

          xhr.onerror = () => reject(new Error('Erreur réseau pendant l’envoi du fichier.'));
          xhr.send(selectedFile);
        });
      } else {
        const uploadId =
          typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
            ? crypto.randomUUID()
            : Array.from({ length: 32 }, () => Math.floor(Math.random() * 16).toString(16)).join('');
        const totalChunks = Math.ceil(selectedFile.size / CHUNK_SIZE);
        const chunkUrl = apiUrl('/api/admin/vault/upload-chunk');

        for (let idx = 0; idx < totalChunks; idx++) {
          const start = idx * CHUNK_SIZE;
          const end = Math.min(selectedFile.size, start + CHUNK_SIZE);
          const slice = selectedFile.slice(start, end);

          await new Promise<void>((resolve, reject) => {
            const xhr = new XMLHttpRequest();
            xhr.open('POST', chunkUrl, true);
            xhr.setRequestHeader('Content-Type', 'application/octet-stream');
            xhr.setRequestHeader('Authorization', `Bearer ${token}`);
            xhr.setRequestHeader('X-Vault-Upload-Id', uploadId);
            xhr.setRequestHeader('X-Vault-Chunk-Index', String(idx));
            xhr.setRequestHeader('X-Vault-Total-Chunks', String(totalChunks));

            xhr.upload.onprogress = (evt) => {
              if (evt.lengthComputable && evt.total > 0) {
                const overallLoaded = start + evt.loaded;
                const pct = Math.min(97, Math.round((overallLoaded / selectedFile.size) * 97));
                setUploadProgressPct(pct);
              }
            };

            xhr.onload = () => {
              try {
                const parsed = JSON.parse(xhr.responseText || '{}');
                if (xhr.status >= 200 && xhr.status < 300 && parsed.success) {
                  resolve();
                } else {
                  reject(new Error(parsed.error || `Échec fragment ${idx + 1}/${totalChunks} (HTTP ${xhr.status})`));
                }
              } catch {
                reject(new Error(`Réponse invalide sur fragment ${idx + 1}/${totalChunks} (HTTP ${xhr.status})`));
              }
            };

            xhr.onerror = () => reject(new Error(`Erreur réseau sur le fragment ${idx + 1}/${totalChunks}.`));
            xhr.send(slice);
          });
        }

        setUploadProgressPct(98);
        const completeRes = await apiFetch('/api/admin/vault/upload-complete', {
          method: 'POST',
          timeoutMs: 120_000,
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            uploadId,
            fileName: selectedFile.name,
            title: cleanTitle,
            version: cleanVersion,
            category: uploadCategory,
            allowedTiers,
            notes: cleanNotes,
          }),
        });
        const completeData = await completeRes.json();
        if (!completeRes.ok || !completeData?.success || !completeData?.item) {
          throw new Error(completeData?.error || 'Impossible de finaliser le fichier importé.');
        }
        resultItem = completeData.item;
      }

      setItems((prev) => [resultItem, ...prev]);
      setSelectedFile(null);
      setUploadTitle('');
      setUploadNotes('');
      setUploadProgressPct(100);
      setStatusMsg(
        `"${resultItem.fileName}" ajouté au Coffre Payant (SHA-256 vérifié). Les comptes Démo restent strictement bloqués.`
      );
    } catch (err: any) {
      setErrorMsg(err?.message || 'Impossible d’importer le fichier.');
    } finally {
      setUploading(false);
    }
  };

  const handleToggleItemActive = async (item: SubscriberVaultPackage) => {
    if (!isAdmin) return;
    setBusyItemId(item.id);
    setErrorMsg(null);
    try {
      const nextActive = !(item.isActive ?? true);
      const res = await apiFetch(`/api/admin/vault/${encodeURIComponent(item.id)}`, {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ isActive: nextActive }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || 'Mise à jour impossible.');
      }
      setItems((prev) => prev.map((it) => (it.id === item.id ? data.item : it)));
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur lors de la mise à jour.');
    } finally {
      setBusyItemId(null);
    }
  };

  const handleDeleteItem = async (item: SubscriberVaultPackage) => {
    if (!isAdmin) return;
    setBusyItemId(item.id);
    setErrorMsg(null);
    try {
      const res = await apiFetch(`/api/admin/vault/${encodeURIComponent(item.id)}`, {
        method: 'DELETE',
      });
      const data = await res.json();
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || 'Suppression impossible.');
      }
      setItems((prev) => prev.filter((it) => it.id !== item.id));
      setStatusMsg(`Fichier "${item.fileName}" supprimé du Coffre.`);
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur lors de la suppression.');
    } finally {
      setBusyItemId(null);
    }
  };

  const handleDownload = async (item: SubscriberVaultPackage) => {
    setErrorMsg(null);
    setStatusMsg(null);

    if (requiresPaidPass || !assertAppDownloadPermission(item.fileName)) {
      setErrorMsg(getDownloadLockedMessage(item.fileName));
      onOpenLicenseModal?.();
      return;
    }

    setDownloadingId(item.id);
    try {
      const res = await apiFetch(`/api/vault/download/${encodeURIComponent(item.id)}`, {
        method: 'POST',
        timeoutMs: 300_000,
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({}),
      });

      if (!res.ok) {
        const errData = await res.json().catch(() => ({}));
        throw new Error(
          errData?.message ||
            errData?.error ||
            'Accès refusé : abonnement payant requis pour télécharger ce fichier.'
        );
      }

      const contentType = (res.headers.get('content-type') || '').toLowerCase();
      if (contentType.includes('text/html') || contentType.includes('application/json')) {
        throw new Error(
          'Réponse invalide reçue au lieu du fichier APK/.BIN. Vérifiez votre connexion et réessayez.'
        );
      }

      const blob = await res.blob();
      if (blob.size < 4) {
        throw new Error('Fichier téléchargé vide ou incomplet. Réessayez.');
      }
      if (item.extension === '.apk' || item.extension === '.zip') {
        const headBytes = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
        const hasPkHeader =
          headBytes[0] === 0x50 &&
          headBytes[1] === 0x4b &&
          ((headBytes[2] === 0x03 && headBytes[3] === 0x04) ||
            (headBytes[2] === 0x05 && headBytes[3] === 0x06));
        if (!hasPkHeader) {
          throw new Error(
            'Le fichier APK reçu est corrompu ou incomplet (en-tête PK absent). Relancez le téléchargement.'
          );
        }
      }

      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = item.fileName;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(url), 5000);

      if (isAdmin) {
        setItems((prev) =>
          prev.map((it) =>
            it.id === item.id ? { ...it, downloadCount: (it.downloadCount ?? 0) + 1 } : it
          )
        );
      }

      setStatusMsg(
        item.extension === '.apk'
          ? `"${item.fileName}" téléchargé sur votre appareil ! Ouvrez vos Téléchargements (ou ZArchiver) pour installer l'APK ou le copier sur clé USB FAT32.`
          : `"${item.fileName}" téléchargé avec succès (intégrité SHA-256 vérifiée).`
      );
    } catch (err: any) {
      setErrorMsg(err?.message || 'Téléchargement impossible.');
    } finally {
      setDownloadingId(null);
    }
  };

  const handleCopyHash = (id: string, sha: string) => {
    navigator.clipboard.writeText(sha);
    setCopiedHashId(id);
    setTimeout(() => setCopiedHashId(null), 1800);
  };

  const selectedPack = useMemo(
    () => launcherPacks.find((p) => p.id === selectedPackId) || launcherPacks[0],
    [launcherPacks, selectedPackId]
  );

  const pack4VaultItems = useMemo(() => {
    const repoNeedles = selectedPack.items.map((it) => it.repo.toLowerCase());
    return items.filter((item) => {
      const itemActive = item.isActive ?? true;
      if (!itemActive && !isAdmin) return false;
      const hay = `${item.title} ${item.fileName} ${item.notes || ''}`.toLowerCase();
      return repoNeedles.some((repo) => hay.includes(repo));
    });
  }, [items, isAdmin, selectedPack]);

  const eligiblePack4Items = useMemo(() => {
    return pack4VaultItems.filter((item) => {
      if (isAdmin) return true;
      if (requiresPaidPass) return false;
      return item.isEligible !== undefined
        ? Boolean(item.isEligible)
        : Boolean(item.allowedTiers?.includes(licenseSession.tier as VaultPaidTier));
    });
  }, [pack4VaultItems, isAdmin, requiresPaidPass, licenseSession.tier]);

  const handleImportPack4ToVault = async () => {
    if (!isAdmin) return;
    setImportingPack4(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await apiFetch('/api/admin/vault/import-pack', {
        method: 'POST',
        timeoutMs: 300_000,
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ packId: selectedPack.id, allowedTiers }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || `Échec de l’importation ${selectedPack.shortTitle} dans le Coffre.`);
      }
      await fetchItems();
      const imported = Number(data.importedCount || 0);
      const skipped = Number(data.skippedCount || 0);
      const failedCount = Array.isArray(data.failedRepos) ? data.failedRepos.length : 0;
      setStatusMsg(
        `${selectedPack.shortTitle} mis en cache dans le Coffre : ${imported} nouvel(s) APK ajouté(s), ${skipped} déjà présent(s)${
          failedCount > 0 ? `, ${failedCount} en échec` : ''
        }.`
      );
    } catch (err: any) {
      setErrorMsg(err?.message || `Erreur lors de la mise en cache du ${selectedPack.shortTitle}.`);
    } finally {
      setImportingPack4(false);
    }
  };

  const triggerNativeBrowserDownload = (href: string, fileName?: string, openBlank = false) => {
    const a = document.createElement('a');
    a.href = href;
    if (fileName) {
      a.download = fileName;
    }
    if (openBlank) {
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
    }
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  const handleDownloadPack4OneClick = async (overridePack?: LauncherPackManifest) => {
    const targetPack = overridePack || selectedPack;
    if (overridePack && overridePack.id !== selectedPack.id) {
      setSelectedPackId(overridePack.id);
    }
    setErrorMsg(null);
    setStatusMsg(null);
    if (requiresPaidPass || !assertAppDownloadPermission(targetPack.shortTitle)) {
      setErrorMsg(getDownloadLockedMessage(targetPack.shortTitle));
      onOpenLicenseModal?.();
      return;
    }

    setPack4BusyRepo('__ZIP__');
    try {
      const ticketRes = await apiFetch('/api/vault/pack/create-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ packId: targetPack.id }),
      });

      if (ticketRes.status === 403) {
        const errData = await ticketRes.json().catch(() => ({}));
        setErrorMsg(
          errData?.message ||
            errData?.error ||
            `Pass Téléchargement requis pour télécharger le ${targetPack.shortTitle}.`
        );
        onOpenLicenseModal?.();
        return;
      }

      if (ticketRes.ok) {
        const ticketData = await ticketRes.json();
        if (ticketData?.success && ticketData?.downloadPath) {
          triggerNativeBrowserDownload(
            apiUrl(ticketData.downloadPath),
            ticketData.fileName || targetPack.zipFileName
          );
          setStatusMsg(
            `Téléchargement de ${targetPack.zipFileName} (${targetPack.totalApps} APK + notice compatibilité + script ADB Wi-Fi) lancé dans votre navigateur !`
          );
          return;
        }
      }

      // Fallback when connected to an older backend before redeploy (404)
      if (ticketRes.status !== 404) {
        const errData = await ticketRes.json().catch(() => ({}));
        throw new Error(errData?.error || `Erreur serveur (HTTP ${ticketRes.status})`);
      }

      if (eligiblePack4Items.length === 0) {
        setShowPack4IndividualList(true);
        setStatusMsg(
          'Votre serveur distant n’a pas encore été redéployé avec les nouveaux Packs ZIP directs. Utilisez les boutons individuels ci-dessous pour télécharger chaque APK immédiatement.'
        );
        return;
      }

      pack4CancelRef.current = false;
      let downloadedOk = 0;

      for (let i = 0; i < eligiblePack4Items.length; i++) {
        if (pack4CancelRef.current) break;
        const item = eligiblePack4Items[i];
        setPack4Progress({
          active: true,
          current: i + 1,
          total: eligiblePack4Items.length,
          fileName: item.fileName,
        });
        setDownloadingId(item.id);

        try {
          const res = await apiFetch(`/api/vault/download/${encodeURIComponent(item.id)}`, {
            method: 'POST',
            timeoutMs: 300_000,
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({}),
          });
          if (!res.ok) {
            throw new Error(`HTTP ${res.status} sur ${item.fileName}`);
          }
          const blob = await res.blob();
          if (blob.size < 4) {
            throw new Error(`Fichier vide : ${item.fileName}`);
          }
          const url = URL.createObjectURL(blob);
          triggerNativeBrowserDownload(url, item.fileName);
          setTimeout(() => URL.revokeObjectURL(url), 5000);
          downloadedOk++;
          await new Promise((r) => setTimeout(r, 400));
        } catch (err: any) {
          setErrorMsg(`Erreur sur ${item.fileName} : ${err?.message || 'échec téléchargement'}`);
        }
      }

      setDownloadingId(null);
      setPack4Progress(null);
      if (downloadedOk > 0) {
        setStatusMsg(
          `${selectedPack.shortTitle} : ${downloadedOk}/${eligiblePack4Items.length} APK téléchargé(s) !`
        );
      }
    } catch (err: any) {
      setErrorMsg(err?.message || `Impossible de lancer le téléchargement du ${selectedPack.shortTitle}.`);
    } finally {
      setPack4BusyRepo(null);
    }
  };

  const handleDownloadPack4SingleApp = async (app: PackAppItemManifest) => {
    setErrorMsg(null);
    setStatusMsg(null);
    if (requiresPaidPass || !assertAppDownloadPermission(app.label)) {
      setErrorMsg(getDownloadLockedMessage(app.label));
      onOpenLicenseModal?.();
      return;
    }

    setPack4BusyRepo(app.repo);
    try {
      const ticketRes = await apiFetch('/api/vault/pack/create-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ packId: selectedPack.id, repo: app.repo }),
      });

      if (ticketRes.status === 403 || ticketRes.status === 401) {
        const errData = await ticketRes.json().catch(() => ({}));
        setErrorMsg(errData?.message || errData?.error || getDownloadLockedMessage(app.label));
        onOpenLicenseModal?.();
        return;
      }

      if (ticketRes.ok) {
        const ticketData = await ticketRes.json();
        if (ticketData?.success && ticketData?.downloadPath) {
          triggerNativeBrowserDownload(apiUrl(ticketData.downloadPath), app.fileName);
          setStatusMsg(
            `Téléchargement de "${app.fileName}" (${app.label}) lancé dans votre navigateur !`
          );
          return;
        }
      }

      if (ticketRes.status === 404) {
        const isPrivateAutoProdz =
          app.repo.toLowerCase() === 'sofianemascara07-design/sofianetech';
        if (isPrivateAutoProdz || !canDownload || !app.officialReleasesUrl) {
          setErrorMsg(
            isPrivateAutoProdz
              ? 'AutoProdzLauncher-Pro.apk est protégé dans le Coffre privé et ne peut pas être téléchargé hors ligne.'
              : getDownloadLockedMessage(app.label)
          );
          if (!isPrivateAutoProdz) {
            onOpenLicenseModal?.();
          }
          return;
        }
        triggerNativeBrowserDownload(app.officialReleasesUrl, undefined, true);
        setStatusMsg(`Ouverture du téléchargement officiel vérifié pour ${app.label}.`);
        return;
      }

      const errData = await ticketRes.json().catch(() => ({}));
      throw new Error(errData?.error || `Erreur serveur (HTTP ${ticketRes.status})`);
    } catch (err: any) {
      setErrorMsg(err?.message || `Impossible de télécharger ${app.label}.`);
    } finally {
      setPack4BusyRepo(null);
    }
  };

  const handleDownloadStandardApk = async () => {
    setErrorMsg(null);
    setStatusMsg(null);
    setDownloadingStandardApk(true);
    try {
      const apkRes = await apiFetch('/api/vault/launcher-standard/download');
      if (apkRes.ok) {
        const contentType = (apkRes.headers.get('content-type') || '').toLowerCase();
        if (!contentType.includes('application/json') && !contentType.includes('text/html')) {
          const blob = await apkRes.blob();
          if (blob.size > 1024) {
            const url = URL.createObjectURL(blob);
            triggerNativeBrowserDownload(url, 'AutoProdzLauncher-Standard.apk');
            setTimeout(() => URL.revokeObjectURL(url), 5000);
            setStatusMsg(
              'Téléchargement de "AutoProdzLauncher-Standard.apk" (sans thèmes 3D, sans TPMS, sans OBD2) terminé ! Ouvrez le fichier sur votre tablette ou autoradio Android.'
            );
            return;
          }
        }
      }

      const errData = await apkRes.json().catch(() => ({}));
      const vaultStd = items.find(
        (it) =>
          it.extension === '.apk' &&
          ((it.notes || '').toLowerCase().includes('[autoprodz_standard]') ||
            /autoprodz.*standard/i.test(`${it.fileName} ${it.title}`))
      );
      if (vaultStd && !requiresPaidPass) {
        await handleDownload(vaultStd);
        return;
      }

      setErrorMsg(
        errData?.error ||
          (isAdmin
            ? 'AutoProdzLauncher-Standard.apk n’est pas encore présent dans le Coffre. Lancez le build GitHub Actions ou importez le fichier .APK ci-dessus.'
            : 'AutoProdzLauncher-Standard.apk est en cours de synchronisation dans le Coffre. Réessayez dans un instant.')
      );
    } catch (err: any) {
      setErrorMsg(err?.message || 'Impossible de télécharger AutoProdzLauncher-Standard.apk.');
    } finally {
      setDownloadingStandardApk(false);
    }
  };

  const handleDownloadAutoProdzApk = async () => {
    setErrorMsg(null);
    setStatusMsg(null);
    if (isAutoProdzPaidLocked) {
      setErrorMsg(
        'AutoProdzLauncher-Pro.apk est réservé aux clients titulaires d’un Pass Payant actif (ou à l’Administrateur).'
      );
      onOpenLicenseModal?.();
      return;
    }

    setDownloadingAutoProdzApk(true);
    try {
      const ticketRes = await apiFetch('/api/vault/pack/create-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          packId: 'pack1_autoprodz',
          repo: 'sofianemascara07-design/Sofianetech',
        }),
      });

      if (ticketRes.status === 403 || ticketRes.status === 401) {
        const errData = await ticketRes.json().catch(() => ({}));
        setErrorMsg(
          errData?.message || errData?.error || getDownloadLockedMessage('AutoProdzLauncher-Pro.apk')
        );
        onOpenLicenseModal?.();
        return;
      }

      if (ticketRes.ok) {
        const ticketData = await ticketRes.json();
        if (ticketData?.success && ticketData?.downloadPath) {
          const apkRes = await fetch(apiUrl(ticketData.downloadPath));
          if (apkRes.ok) {
            const contentType = (apkRes.headers.get('content-type') || '').toLowerCase();
            if (!contentType.includes('application/json') && !contentType.includes('text/html')) {
              const blob = await apkRes.blob();
              if (blob.size > 1024) {
                const url = URL.createObjectURL(blob);
                triggerNativeBrowserDownload(url, 'AutoProdzLauncher-Pro.apk');
                setTimeout(() => URL.revokeObjectURL(url), 5000);
                setStatusMsg(
                  'Téléchargement de "AutoProdzLauncher-Pro.apk" terminé ! Ouvrez le fichier sur votre tablette / autoradio Android pour installer la version Pro.'
                );
                return;
              }
            }
          }
          const apkErr = await apkRes.json().catch(() => ({}));
          if (apkErr?.error) {
            setErrorMsg(apkErr.error);
            return;
          }
        }
      }

      const vaultApk = items.find(
        (it) =>
          it.extension === '.apk' &&
          !(it.notes || '').toLowerCase().includes('[autoprodz_standard]') &&
          !/autoprodz.*standard/i.test(`${it.fileName} ${it.title}`) &&
          /autoprodz.*launcher/i.test(`${it.fileName} ${it.title}`)
      );
      if (vaultApk) {
        await handleDownload(vaultApk);
        return;
      }

      const errData = await ticketRes.json().catch(() => ({}));
      setErrorMsg(
        errData?.error ||
          (isAdmin
            ? 'AutoProdzLauncher-Pro.apk n’est pas encore présent dans le Coffre privé. Importez le fichier .APK ci-dessus (ou configurez GITHUB_TOKEN / VAULT_CI_UPLOAD_TOKEN sur Render).'
            : 'AutoProdzLauncher-Pro.apk est en cours de synchronisation dans le Coffre privé. Contactez Sofiane si besoin.')
      );
    } catch (err: any) {
      setErrorMsg(
        err?.message || 'Impossible de télécharger AutoProdzLauncher-Pro.apk depuis le Coffre privé.'
      );
    } finally {
      setDownloadingAutoProdzApk(false);
    }
  };

  const filteredItems = useMemo(() => {
    return items.filter((item) => {
      const catOk = categoryFilter === 'Tous' || item.category === categoryFilter;
      const q = searchQuery.trim().toLowerCase();
      const qOk =
        !q ||
        item.title.toLowerCase().includes(q) ||
        item.fileName.toLowerCase().includes(q) ||
        (item.notes || '').toLowerCase().includes(q);
      return catOk && qOk;
    });
  }, [items, categoryFilter, searchQuery]);

  const paidUnlockWhatsAppUrl = `https://wa.me/213557767804?text=${encodeURIComponent(
    `Salam Sofiane, j'utilise AutoPro Open-Source (${licenseSession.clientName || 'Atelier'}). Je souhaite obtenir un Pass Téléchargement Apps Tiers (prix symbolique) pour télécharger les APK / packs du Coffre.`
  )}`;

  return (
    <div className="space-y-6">
      {/* Header Banner */}
      <div className="p-5 rounded-2xl bg-slate-900/90 border border-slate-800 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <div className="space-y-1.5">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/40 flex items-center gap-1.5">
              <Lock className="w-3 h-3" />
              <span>Coffre Apps Tiers · Prix Symbolique</span>
            </span>
            {isAdmin ? (
              <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/40">
                Mode Admin · Dépôt &amp; Contrôle
              </span>
            ) : isOpenSource ? (
              <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/40">
                App Open-Source Gratuite · Téléchargements sur Pass
              </span>
            ) : isDemo ? (
              <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-rose-500/20 text-rose-300 border border-rose-500/50">
                Compte Démo · Téléchargements Verrouillés
              </span>
            ) : (
              <span className="px-2.5 py-0.5 rounded-full text-[11px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/40 flex items-center gap-1">
                <Unlock className="w-3 h-3" />
                <span>Pass Apps Tiers Actif ({licenseSession.tier.toUpperCase()})</span>
              </span>
            )}
          </div>

          <h1 className="text-xl sm:text-2xl font-extrabold text-white tracking-tight">
            Coffre Applications Tierces (APK Android &amp; Packs)
          </h1>
          <p className="text-xs text-slate-300 max-w-3xl leading-relaxed">
            La suite AutoPro est <strong className="text-emerald-300">100% Open-Source et accessible gratuitement</strong>.
            Seul le téléchargement direct des <strong className="text-amber-300">applications tierces</strong>{' '}
            (launchers, <code className="text-cyan-300">AA-Bridge.apk</code>, utilitaires autoradio, packs) demande un{' '}
            <strong className="text-emerald-300">Pass Téléchargement à prix symbolique</strong>.
          </p>
        </div>

        <button
          type="button"
          onClick={() => void fetchItems()}
          disabled={loading}
          className="px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-xs font-semibold text-slate-200 flex items-center gap-2 self-start lg:self-center cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 text-cyan-400 ${loading ? 'animate-spin' : ''}`} />
          <span>Actualiser</span>
        </button>
      </div>

      {/* Symbolic Price Paywall Banner for Open-Source / Demo Visitors */}
      {requiresPaidPass && (
        <div className="p-5 rounded-2xl bg-gradient-to-r from-amber-950/60 via-slate-900 to-cyan-950/50 border-2 border-amber-500/50 flex flex-col lg:flex-row lg:items-center justify-between gap-4 shadow-lg">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 text-amber-300 font-extrabold text-sm">
              <ShieldAlert className="w-5 h-5 text-amber-400 shrink-0" />
              <span>Téléchargements Protégés · Permission Admin Requise</span>
            </div>
            <p className="text-xs text-slate-200 leading-relaxed max-w-2xl">
              La traduction cockpit &amp; le diagnostic restent <strong>100 % ouverts</strong>, mais{' '}
              <strong>tout téléchargement (APK, packs, scripts, binaires)</strong> est bloqué sans{' '}
              <strong>autorisation Admin ou Clé Pass active</strong>.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2.5 shrink-0">
            <a
              href={paidUnlockWhatsAppUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="px-4 py-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-extrabold flex items-center gap-2 shadow-lg"
            >
              <Send className="w-4 h-4" />
              <span>Obtenir Pass Prix Symbolique (WhatsApp)</span>
            </a>
            {onOpenLicenseModal && (
              <button
                type="button"
                onClick={onOpenLicenseModal}
                className="px-4 py-2.5 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-600 text-amber-300 text-xs font-bold flex items-center gap-2 cursor-pointer"
              >
                <KeyRound className="w-4 h-4" />
                <span>Entrer ma Clé Pass / Admin</span>
              </button>
            )}
          </div>
        </div>
      )}

      {/* Feedback Alerts */}
      {errorMsg && (
        <div className="p-3.5 rounded-xl bg-rose-950/60 border border-rose-500/60 text-rose-200 text-xs flex items-start gap-2.5">
          <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
          <span>{errorMsg}</span>
        </div>
      )}
      {statusMsg && (
        <div className="p-3.5 rounded-xl bg-emerald-950/60 border border-emerald-500/60 text-emerald-200 text-xs flex items-start gap-2.5">
          <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
          <span>{statusMsg}</span>
        </div>
      )}

      {/* ADMIN KEY GENERATOR PANEL DIRECTLY IN COFFRE */}
      {isAdmin && (
        <div className="p-5 rounded-2xl bg-gradient-to-br from-emerald-950/50 via-slate-900 to-cyan-950/40 border border-emerald-500/45 space-y-4 shadow-lg">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div>
              <h2 className="text-sm font-extrabold text-emerald-300 flex items-center gap-2">
                <KeyRound className="w-4 h-4 text-emerald-400" />
                <span>Générer une Clé Abonné depuis le Coffre</span>
              </h2>
              <p className="text-[11px] text-slate-300 mt-0.5">
                Créez ici soit une <strong>Clé Abonné (AUTOPRO-...)</strong> pour le Coffre + Launcher Pro en ligne,
                soit une <strong>Clé Hors-Ligne (AP2-...)</strong> pour poste sans Internet.
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2 shrink-0">
              <button
                type="button"
                onClick={() => setKeyGenMode('subscriber')}
                className={`px-3 py-1.5 rounded-lg text-[11px] font-bold border cursor-pointer transition-colors ${
                  keyGenMode === 'subscriber'
                    ? 'bg-emerald-500 text-slate-950 border-emerald-400'
                    : 'bg-slate-950 text-slate-300 border-slate-700 hover:border-slate-500'
                }`}
              >
                Clé Abonné (AUTOPRO)
              </button>
              <button
                type="button"
                onClick={() => setKeyGenMode('offline')}
                className={`px-3 py-1.5 rounded-lg text-[11px] font-bold border cursor-pointer transition-colors ${
                  keyGenMode === 'offline'
                    ? 'bg-cyan-400 text-slate-950 border-cyan-300'
                    : 'bg-slate-950 text-slate-300 border-slate-700 hover:border-slate-500'
                }`}
              >
                Clé Hors-Ligne Poste (AP2)
              </button>
              {onOpenAdminPanel && (
                <button
                  type="button"
                  onClick={onOpenAdminPanel}
                  className="px-3 py-1.5 rounded-lg text-[11px] font-bold bg-slate-800 hover:bg-slate-700 text-amber-300 border border-amber-500/40 flex items-center gap-1.5 cursor-pointer"
                >
                  <Users className="w-3.5 h-3.5" />
                  <span>Liste Abonnés</span>
                </button>
              )}
            </div>
          </div>

          {keyGenMode === 'subscriber' ? (
            <form onSubmit={handleGenerateVaultSubscriberKey} className="space-y-3">
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
                <div>
                  <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                    Nom Client / Garage *
                  </label>
                  <input
                    type="text"
                    value={subClientName}
                    onChange={(e) => setSubClientName(e.target.value)}
                    placeholder="Ex: Sofiane Auto Mascara"
                    className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-white focus:border-emerald-400 outline-none"
                  />
                </div>
                <div>
                  <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                    Téléphone / WhatsApp
                  </label>
                  <input
                    type="text"
                    value={subPhone}
                    onChange={(e) => setSubPhone(e.target.value)}
                    placeholder="Ex: 0557XXXXXX"
                    className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-white font-mono focus:border-emerald-400 outline-none"
                  />
                </div>
                <div>
                  <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                    Formule d&apos;accès
                  </label>
                  <select
                    value={subTier}
                    onChange={(e) => setSubTier(e.target.value as LicenseTier)}
                    className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-white focus:border-emerald-400 outline-none"
                  >
                    <option value="tablette_chinois">Pass Apps Tiers · Coffre APK + Launcher Pro</option>
                    <option value="master">Pass MASTER DZ (Tous Modules + Coffre)</option>
                    <option value="standard">Pass Standard (Coffre APK)</option>
                    <option value="reprog">Pass Reprog Pro (Coffre APK)</option>
                    <option value="demo">Pass Démo Limité (Sans Téléchargement)</option>
                  </select>
                </div>
                {subTier === 'demo' ? (
                  <div>
                    <label className="block text-[11px] font-semibold text-amber-300 mb-1">
                      Durée Démo (min)
                    </label>
                    <select
                      value={subDemoMinutes}
                      onChange={(e) => setSubDemoMinutes(Number(e.target.value))}
                      className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-amber-500/50 text-amber-300 font-bold focus:border-amber-400 outline-none"
                    >
                      <option value={5}>5 min</option>
                      <option value={10}>10 min</option>
                      <option value={15}>15 min</option>
                      <option value={30}>30 min</option>
                    </select>
                  </div>
                ) : (
                  <div>
                    <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                      ID Poste (optionnel)
                    </label>
                    <input
                      type="text"
                      value={subBoundHwid}
                      onChange={(e) => setSubBoundHwid(e.target.value)}
                      placeholder="APDZ-XXXX-XXXX ou vide"
                      className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-cyan-300 font-mono focus:border-emerald-400 outline-none"
                    />
                  </div>
                )}
              </div>

              <div className="flex flex-col sm:flex-row gap-3 items-stretch sm:items-center">
                <input
                  type="text"
                  value={subNotes}
                  onChange={(e) => setSubNotes(e.target.value)}
                  placeholder="Note / Wilaya / Paiement (optionnel)"
                  className="flex-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs text-slate-200 focus:border-emerald-400 outline-none"
                />
                <button
                  type="submit"
                  disabled={creatingSubKey}
                  className="px-5 py-2.5 rounded-xl bg-gradient-to-r from-emerald-500 to-cyan-500 hover:from-emerald-400 hover:to-cyan-400 disabled:opacity-50 text-slate-950 font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer shrink-0 shadow-lg"
                >
                  <UserPlus className="w-4 h-4" />
                  <span>{creatingSubKey ? 'Génération...' : 'Générer Clé Abonné'}</span>
                </button>
              </div>

              {createdSubResult && (
                <div className="p-3.5 rounded-xl bg-slate-950/90 border border-emerald-500/50 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div className="space-y-0.5 min-w-0">
                    <div className="text-[11px] font-bold text-emerald-300">
                      Clé prête pour {createdSubResult.clientName} ({createdSubResult.tier}) :
                    </div>
                    <div className="text-sm font-mono font-extrabold text-white select-all break-all">
                      {createdSubResult.licenseKey}
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2 shrink-0">
                    <button
                      type="button"
                      onClick={() => copyTextWithBadge('sub-key', createdSubResult.licenseKey)}
                      className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-cyan-300 border border-slate-600 text-xs font-bold flex items-center gap-1.5 cursor-pointer"
                    >
                      {copiedKeyTag === 'sub-key' ? (
                        <Check className="w-3.5 h-3.5 text-emerald-400" />
                      ) : (
                        <Copy className="w-3.5 h-3.5" />
                      )}
                      <span>{copiedKeyTag === 'sub-key' ? 'Copié' : 'Copier'}</span>
                    </button>
                    <a
                      href={buildSubscriberWhatsAppUrl(createdSubResult)}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-bold flex items-center gap-1.5"
                    >
                      <Send className="w-3.5 h-3.5" />
                      <span>WhatsApp</span>
                    </a>
                  </div>
                </div>
              )}
            </form>
          ) : (
            <form onSubmit={handleGenerateOfflineLauncherKey} className="space-y-3">
              <div className="grid grid-cols-1 sm:grid-cols-12 gap-3 text-xs items-end">
                <div className="sm:col-span-6">
                  <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                    ID Poste affiché dans AutoProdz Launcher (* = universel)
                  </label>
                  <input
                    type="text"
                    value={offlineDeviceId}
                    onChange={(e) => setOfflineDeviceId(e.target.value.toUpperCase())}
                    placeholder="APDZ-XXXX-XXXX ou *"
                    className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-cyan-300 font-mono focus:border-cyan-400 outline-none"
                  />
                </div>
                <div className="sm:col-span-3">
                  <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                    Validité
                  </label>
                  <select
                    value={offlineDays}
                    onChange={(e) => setOfflineDays(Number(e.target.value))}
                    className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-white focus:border-cyan-400 outline-none"
                  >
                    <option value={0}>À vie (Illimitée)</option>
                    <option value={30}>30 jours</option>
                    <option value={90}>90 jours</option>
                    <option value={365}>1 an (365 jours)</option>
                  </select>
                </div>
                <div className="sm:col-span-3">
                  <button
                    type="submit"
                    disabled={issuingOfflineKey}
                    className="w-full py-2.5 px-4 rounded-xl bg-cyan-400 hover:bg-cyan-300 disabled:opacity-50 text-slate-950 font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer shadow-lg"
                  >
                    <ShieldCheck className="w-4 h-4" />
                    <span>{issuingOfflineKey ? 'Signature...' : 'Signer Clé AP2'}</span>
                  </button>
                </div>
              </div>

              {issuedOfflineResult && (
                <div className="p-3.5 rounded-xl bg-slate-950/90 border border-cyan-500/50 space-y-2.5">
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-[11px] font-bold text-cyan-300">
                        Clé Hors-Ligne signée ({issuedOfflineResult.deviceId}) :
                      </div>
                      <div className="text-xs font-mono font-bold text-white break-all select-all mt-0.5">
                        {issuedOfflineResult.offlineKey}
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => copyTextWithBadge('ap2-key', issuedOfflineResult.offlineKey)}
                      className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-cyan-300 border border-slate-600 text-xs font-bold flex items-center gap-1.5 cursor-pointer shrink-0"
                    >
                      {copiedKeyTag === 'ap2-key' ? (
                        <Check className="w-3.5 h-3.5 text-emerald-400" />
                      ) : (
                        <Copy className="w-3.5 h-3.5" />
                      )}
                      <span>{copiedKeyTag === 'ap2-key' ? 'Copié' : 'Copier Clé AP2'}</span>
                    </button>
                  </div>
                  {issuedOfflineResult.publicSpkiB64 && (
                    <div className="pt-2 border-t border-slate-800 flex items-center justify-between gap-2 text-[10px]">
                      <span className="text-slate-400 truncate font-mono">
                        Clé publique APK (LAUNCHER_LICENSE_PUBLIC_KEY) : {issuedOfflineResult.publicSpkiB64}
                      </span>
                      <button
                        type="button"
                        onClick={() => copyTextWithBadge('pub-spki', issuedOfflineResult.publicSpkiB64)}
                        className="px-2 py-1 rounded bg-slate-900 hover:bg-slate-800 text-slate-300 border border-slate-700 shrink-0 cursor-pointer"
                      >
                        {copiedKeyTag === 'pub-spki' ? 'Copié' : 'Copier PubKey'}
                      </button>
                    </div>
                  )}
                </div>
              )}
            </form>
          )}
        </div>
      )}

      {/* ADMIN UPLOAD PANEL */}
      {isAdmin && (
        <form
          onSubmit={handleAdminUpload}
          className="p-5 rounded-2xl bg-slate-900/95 border border-amber-500/40 space-y-4 shadow-lg"
        >
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-extrabold text-amber-300 flex items-center gap-2">
                <Upload className="w-4 h-4 text-amber-400" />
                <span>Déposer un fichier dans le Coffre Abonnés (APK / .BIN / .ZIP)</span>
              </h2>
              <p className="text-[11px] text-slate-400 mt-0.5">
                Importez par exemple <code className="text-cyan-300">AA-Bridge.apk</code> depuis votre téléphone : seuls
                les abonnés payants cochés ci-dessous pourront le télécharger.
              </p>
            </div>
            <span className="px-2.5 py-1 rounded-lg bg-rose-950/60 border border-rose-500/40 text-[10px] font-bold text-rose-300 shrink-0">
              Comptes Démo : Bloqués d&apos;office
            </span>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-12 gap-3">
            <div className="md:col-span-5">
              <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                1. Choisir le fichier (.apk, .bin, .zip, .eep, .hex — max 250 Mo)
              </label>
              <label className="w-full min-h-[42px] px-3 py-2 rounded-xl bg-slate-950 border border-dashed border-cyan-500/50 hover:border-cyan-400 text-xs text-slate-200 flex items-center justify-between gap-2 cursor-pointer">
                <span className="truncate font-mono">
                  {selectedFile
                    ? `${selectedFile.name} (${formatFileSize(selectedFile.size)})`
                    : 'Toucher pour choisir AA-Bridge.apk ou .bin...'}
                </span>
                <Upload className="w-4 h-4 text-cyan-400 shrink-0" />
                <input
                  type="file"
                  accept=".apk,.bin,.zip,.eep,.hex"
                  onChange={handleFilePick}
                  className="hidden"
                />
              </label>
            </div>

            <div className="md:col-span-3">
              <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                2. Nom affiché aux abonnés
              </label>
              <input
                type="text"
                value={uploadTitle}
                onChange={(e) => setUploadTitle(e.target.value)}
                placeholder="Ex: AA-Bridge Android Auto"
                className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs text-white focus:border-cyan-400 outline-none"
              />
            </div>

            <div className="md:col-span-2">
              <label className="block text-[11px] font-semibold text-slate-300 mb-1">Version</label>
              <input
                type="text"
                value={uploadVersion}
                onChange={(e) => setUploadVersion(e.target.value)}
                placeholder="v1.0"
                className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs text-cyan-300 font-mono focus:border-cyan-400 outline-none"
              />
            </div>

            <div className="md:col-span-2">
              <label className="block text-[11px] font-semibold text-slate-300 mb-1">Catégorie</label>
              <select
                value={uploadCategory}
                onChange={(e) => setUploadCategory(e.target.value as VaultFileCategory)}
                className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs text-white focus:border-cyan-400 outline-none"
              >
                <option value="APK Android">APK Android</option>
                <option value="Firmware / .BIN">Firmware / .BIN</option>
                <option value="Pack Atelier">Pack Atelier</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-1 lg:grid-cols-12 gap-3 items-end">
            <div className="lg:col-span-6 space-y-1.5">
              <label className="block text-[11px] font-semibold text-slate-300">
                3. Abonnés payants autorisés à télécharger :
              </label>
              <div className="flex flex-wrap gap-2">
                {PAID_TIER_OPTIONS.map((t) => {
                  const active = allowedTiers.includes(t.id);
                  return (
                    <button
                      key={t.id}
                      type="button"
                      onClick={() => toggleAllowedTier(t.id)}
                      className={`px-3 py-1.5 rounded-lg text-[11px] font-bold border transition-colors cursor-pointer ${
                        active
                          ? 'bg-emerald-600/25 border-emerald-500 text-emerald-300'
                          : 'bg-slate-950 border-slate-700 text-slate-400 hover:text-slate-200'
                      }`}
                    >
                      {active ? '✓ ' : '+ '}
                      {t.label}
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="lg:col-span-4">
              <label className="block text-[11px] font-semibold text-slate-300 mb-1">
                Note d&apos;installation (optionnel)
              </label>
              <input
                type="text"
                value={uploadNotes}
                onChange={(e) => setUploadNotes(e.target.value)}
                placeholder="Ex: Testé sur autoradio Android 10-13"
                className="w-full px-3 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs text-slate-200 focus:border-cyan-400 outline-none"
              />
            </div>

            <div className="lg:col-span-2">
              <button
                type="submit"
                disabled={uploading || !selectedFile}
                className="w-full py-2.5 px-4 rounded-xl bg-amber-500 hover:bg-amber-400 disabled:opacity-50 text-slate-950 font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer shadow-lg"
              >
                {uploading ? (
                  <>
                    <RefreshCw className="w-4 h-4 animate-spin" />
                    <span>{uploadProgressPct}%</span>
                  </>
                ) : (
                  <>
                    <Upload className="w-4 h-4" />
                    <span>Publier</span>
                  </>
                )}
              </button>
            </div>
          </div>

          {uploading && (
            <div className="w-full h-2 rounded-full bg-slate-950 overflow-hidden border border-slate-800">
              <div
                className="h-full bg-gradient-to-r from-amber-400 to-emerald-400 transition-all duration-200"
                style={{ width: `${uploadProgressPct}%` }}
              />
            </div>
          )}
        </form>
      )}

      {/* CARTE LOGICIEL FLASH COMMERCIAL PC (.EXE) & TERMUX · CONTRÔLE ON/OFF & ENVOI WHATSAPP */}
      <div className="p-5 sm:p-6 rounded-2xl bg-gradient-to-br from-slate-900 via-slate-950 to-amber-950/35 border-2 border-amber-400/70 shadow-xl shadow-amber-500/10 space-y-5">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 flex-wrap">
              <span className="px-2.5 py-1 rounded-full text-[11px] font-extrabold uppercase tracking-wider bg-amber-400 text-slate-950 flex items-center gap-1.5 shadow">
                <Laptop className="w-3.5 h-3.5" />
                <span>AUTOPRO COCKPIT STUDIO · LOGICIEL FLASH PC &amp; TERMUX</span>
              </span>
              <span
                className={`px-2.5 py-0.5 rounded-full text-[11px] font-bold border flex items-center gap-1 ${
                  studioStatus?.enabled ?? true
                    ? 'bg-emerald-500/20 text-emerald-300 border-emerald-400/50'
                    : 'bg-red-500/20 text-red-300 border-red-400/50'
                }`}
              >
                {studioStatus?.enabled ?? true ? (
                  <>
                    <Power className="w-3 h-3" />
                    <span>Distribution Clients : ON</span>
                  </>
                ) : (
                  <>
                    <PowerOff className="w-3 h-3" />
                    <span>Distribution Clients : COUPÉE (OFF)</span>
                  </>
                )}
              </span>
            </div>
            <h2 className="text-lg sm:text-xl font-extrabold text-white tracking-tight">
              Logiciel Exécutable de Traduction &amp; Flash Cockpit (.EXE Windows + Termux)
            </h2>
            <p className="text-xs text-slate-300 max-w-3xl">
              Outil vendable protégé par clé HWID à distance : traduit et recompile vos APK cockpit (<code className="text-amber-300">AutoProCockpitStudio.exe</code> + <code className="text-cyan-300">adb</code> + <code className="text-cyan-300">apktool</code> + <code className="text-cyan-300">uber-apk-signer</code> + dictionnaires anti-brick §3/§10).
            </p>
          </div>

          {isAdmin && (
            <div className="flex flex-wrap items-center gap-2 shrink-0">
              <button
                type="button"
                disabled={togglingStudioRemote}
                onClick={() => void handleToggleStudioRemote()}
                className={`px-3.5 py-2 rounded-xl text-xs font-extrabold border flex items-center gap-2 cursor-pointer transition-all ${
                  studioStatus?.enabled ?? true
                    ? 'bg-emerald-500/20 hover:bg-red-500/20 text-emerald-300 hover:text-red-200 border-emerald-400/60 hover:border-red-400/60'
                    : 'bg-red-500/25 hover:bg-emerald-500/25 text-red-200 hover:text-emerald-200 border-red-400/60 hover:border-emerald-400/60'
                }`}
              >
                {studioStatus?.enabled ?? true ? (
                  <>
                    <Power className="w-4 h-4" />
                    <span>{togglingStudioRemote ? 'Mise à jour...' : 'Activé (ON) · Couper'}</span>
                  </>
                ) : (
                  <>
                    <PowerOff className="w-4 h-4" />
                    <span>{togglingStudioRemote ? 'Mise à jour...' : 'Coupé (OFF) · Réactiver'}</span>
                  </>
                )}
              </button>
              <a
                href="https://github.com/sofianemascara07-design/Sofianetech/actions/workflows/build-cockpit-labo.yml"
                target="_blank"
                rel="noopener noreferrer"
                className="px-3 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 border border-slate-700 text-[11px] font-mono text-cyan-300 flex items-center gap-1.5"
              >
                <ExternalLink className="w-3.5 h-3.5" />
                <span>Builds GitHub Actions</span>
              </a>
            </div>
          )}
        </div>

        {isAdmin && (
          <div className="p-3.5 rounded-xl bg-slate-900/90 border border-emerald-500/35 text-xs text-slate-200 flex flex-col sm:flex-row sm:items-center justify-between gap-2">
            <div>
              <span className="font-bold text-emerald-300">Vente facile via WhatsApp :</span> Créez une clé client ci-dessus (ou dans <span className="font-semibold text-white">Abonnés</span>) puis cliquez sur <span className="font-semibold text-emerald-300">WhatsApp</span> : le client reçoit son lien direct <code className="text-cyan-300">https://autoprodz-a7071.web.app/?flash=CLE</code>. Le téléchargement sur téléphone ne verrouille pas son PC ; vous pouvez suspendre le client à tout moment pour couper à la fois le lien et son <code className="text-amber-300">.exe</code>.
            </div>
            {createdSubResult && (
              <button
                type="button"
                onClick={() =>
                  copyTextWithBadge(
                    'flash-url',
                    `https://autoprodz-a7071.web.app/?flash=${encodeURIComponent(createdSubResult.licenseKey)}`
                  )
                }
                className="px-3 py-1.5 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-extrabold text-[11px] flex items-center gap-1.5 shrink-0 cursor-pointer"
              >
                {copiedKeyTag === 'flash-url' ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copiedKeyTag === 'flash-url' ? 'Lien Copié !' : 'Copier Lien ?flash='}</span>
              </button>
            )}
          </div>
        )}

        {studioStatus && !studioStatus.enabled && !isAdmin ? (
          <div className="p-4 rounded-xl bg-red-950/50 border border-red-500/50 text-xs text-red-200 flex items-center gap-2.5">
            <ShieldAlert className="w-5 h-5 text-red-400 shrink-0" />
            <span>
              Le téléchargement du Logiciel Flash est temporairement désactivé à distance par l&apos;administrateur AutoPro DZ.
            </span>
          </div>
        ) : (
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            {/* PACK COMPLET WINDOWS 64-BIT */}
            <div className="p-4 rounded-xl bg-slate-950/85 border border-amber-400/50 flex flex-col justify-between gap-3">
              <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-2 flex-wrap">
                  <span className="px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-amber-400/20 text-amber-300 border border-amber-400/50 flex items-center gap-1">
                    <Laptop className="w-3 h-3" />
                    <span>PC Windows 10/11 (64-bit) · Clé en main</span>
                  </span>
                  <span className="text-[11px] font-mono text-slate-400">
                    {studioStatus?.variants?.['win64-pack']?.sizeBytes
                      ? formatFileSize(studioStatus.variants['win64-pack'].sizeBytes)
                      : studioStatus?.variants?.['win64-pack']?.readyToDownload
                        ? 'Prêt (GitHub Vault)'
                        : 'Pack complet ZIP'}
                  </span>
                </div>
                <h3 className="text-base font-extrabold text-white">
                  AutoProCockpitStudio-Win64-Pack.zip
                </h3>
                <p className="text-xs text-slate-300 leading-relaxed">
                  Contient <code className="text-amber-300">AutoProCockpitStudio.exe</code> + <code className="text-slate-200">adb.exe</code> + <code className="text-slate-200">apktool.jar</code> + <code className="text-slate-200">uber-apk-signer.jar</code> + dictionnaires hors-ligne (Coolray + Master 1427 entrées) + Kit Clé USB.
                </p>
              </div>
              <div className="flex flex-col sm:flex-row gap-2">
                <button
                  type="button"
                  disabled={downloadingStudioVariant === 'win64-pack'}
                  onClick={() =>
                    void handleDownloadCockpitStudio('win64-pack', 'AutoProCockpitStudio-Win64-Pack.zip')
                  }
                  className="flex-1 px-4 py-3 rounded-xl bg-amber-400 hover:bg-amber-300 disabled:opacity-50 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-amber-500/20"
                >
                  {downloadingStudioVariant === 'win64-pack' ? (
                    <>
                      <RefreshCw className="w-4 h-4 animate-spin" />
                      <span>Téléchargement...</span>
                    </>
                  ) : (
                    <>
                      <Download className="w-4 h-4" />
                      <span>Télécharger Pack PC (.ZIP)</span>
                    </>
                  )}
                </button>
                <button
                  type="button"
                  disabled={downloadingStudioVariant === 'win64-exe'}
                  onClick={() =>
                    void handleDownloadCockpitStudio('win64-exe', 'AutoProCockpitStudio.exe')
                  }
                  className="px-3.5 py-3 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-50 text-amber-200 border border-amber-400/40 text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                  title="Télécharger uniquement l'exécutable .exe"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>{downloadingStudioVariant === 'win64-exe' ? '...' : '.EXE seul'}</span>
                </button>
              </div>
            </div>

            {/* BUNDLE TERMUX ANDROID + LINUX */}
            <div className="p-4 rounded-xl bg-slate-950/85 border border-cyan-500/45 flex flex-col justify-between gap-3">
              <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-2 flex-wrap">
                  <span className="px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-cyan-500/20 text-cyan-300 border border-cyan-400/50 flex items-center gap-1">
                    <Terminal className="w-3 h-3" />
                    <span>Android Termux (Sans PC) &amp; Linux</span>
                  </span>
                  <span className="text-[11px] font-mono text-slate-400">
                    {studioStatus?.variants?.termux?.sizeBytes
                      ? formatFileSize(studioStatus.variants.termux.sizeBytes)
                      : studioStatus?.variants?.termux?.readyToDownload
                        ? 'Prêt (GitHub Vault)'
                        : 'Bundle ZIP'}
                  </span>
                </div>
                <h3 className="text-base font-extrabold text-white">
                  autopro-labo-termux-bundle.zip &amp; Binaire Linux
                </h3>
                <p className="text-xs text-slate-300 leading-relaxed">
                  Déploiement direct depuis téléphone Android via Termux (<code className="text-cyan-300">install_termux.sh</code> + ADB Wi-Fi) ou poste atelier Linux avec toutes les protections anti-brick et signature APK automatique.
                </p>
                {studioStatus?.variants?.['android-apk']?.downloadFileName && (
                  <div className="text-[11px] font-mono text-emerald-300/95 bg-emerald-950/50 border border-emerald-500/30 rounded-lg px-2.5 py-1.5 flex items-center justify-between gap-2 flex-wrap">
                    <span>APK prêt : {studioStatus.variants['android-apk'].downloadFileName}</span>
                    {studioStatus.variants['android-apk'].sizeBytes > 0 && (
                      <span className="text-slate-300">
                        {formatFileSize(studioStatus.variants['android-apk'].sizeBytes)}
                      </span>
                    )}
                  </div>
                )}
              </div>
              <div className="flex flex-col sm:flex-row gap-2">
                <button
                  type="button"
                  disabled={downloadingStudioVariant === 'android-apk'}
                  onClick={() =>
                    void handleDownloadCockpitStudio(
                      'android-apk',
                      studioStatus?.variants?.['android-apk']?.downloadFileName || 'AutoProCockpitStudio.apk'
                    )
                  }
                  className="flex-1 px-4 py-3 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-50 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-emerald-500/20"
                >
                  {downloadingStudioVariant === 'android-apk' ? (
                    <>
                      <RefreshCw className="w-4 h-4 animate-spin" />
                      <span>Téléchargement...</span>
                    </>
                  ) : (
                    <>
                      <Smartphone className="w-4 h-4" />
                      <span>
                        {studioStatus?.variants?.['android-apk']?.version
                          ? `Télécharger Studio (.APK · ${studioStatus.variants['android-apk'].version})`
                          : 'Télécharger Studio (.APK)'}
                      </span>
                    </>
                  )}
                </button>
                <button
                  type="button"
                  disabled={downloadingStudioVariant === 'termux'}
                  onClick={() =>
                    void handleDownloadCockpitStudio('termux', 'autopro-labo-termux-bundle.zip')
                  }
                  className="px-3.5 py-3 rounded-xl bg-cyan-500 hover:bg-cyan-400 disabled:opacity-50 text-slate-950 text-xs font-extrabold flex items-center justify-center gap-1.5 cursor-pointer"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>{downloadingStudioVariant === 'termux' ? '...' : 'Termux .ZIP'}</span>
                </button>
                <button
                  type="button"
                  disabled={downloadingStudioVariant === 'linux'}
                  onClick={() =>
                    void handleDownloadCockpitStudio('linux', 'AutoProCockpitStudio-Linux')
                  }
                  className="px-3.5 py-3 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-50 text-cyan-200 border border-cyan-500/40 text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                  title="Télécharger l'exécutable Linux"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>{downloadingStudioVariant === 'linux' ? '...' : 'Linux'}</span>
                </button>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* CARTE VEDETTE BIEN APPARENTE · AUTOPRODZ LAUNCHER DZ (2 ÉDITIONS : STANDARD & PRO) */}
      <div className="p-5 sm:p-6 rounded-2xl bg-gradient-to-r from-cyan-950/85 via-slate-900 to-emerald-950/75 border-2 border-cyan-400/75 shadow-xl shadow-cyan-500/15 space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 flex-wrap">
              <span className="px-2.5 py-1 rounded-full text-[11px] font-extrabold uppercase tracking-wider bg-cyan-400 text-slate-950 flex items-center gap-1.5 shadow">
                <Smartphone className="w-3.5 h-3.5" />
                <span>2 ÉDITIONS AUTOPRODZ LAUNCHER v1.0</span>
              </span>
              <span className="px-2.5 py-0.5 rounded-full text-[11px] font-mono font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-400/50">
                Android 5.0 à 16 (API 21+)
              </span>
            </div>
            <h2 className="text-lg sm:text-xl font-extrabold text-white tracking-tight">
              AutoProdz Launcher Standard (Ouverte) &amp; Pro (Complète Payante)
            </h2>
          </div>

          {isAdmin && (
            <a
              href="https://github.com/sofianemascara07-design/Sofianetech/actions/workflows/build-launcher.yml"
              target="_blank"
              rel="noopener noreferrer"
              className="text-[11px] font-mono text-cyan-300 hover:text-cyan-200 underline shrink-0"
            >
              GitHub Actions · Build Standard &amp; Pro APK
            </a>
          )}
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          {/* ÉDITION STANDARD (OUVERTE · SANS 3D, SANS TPMS, SANS OBD2) */}
          <div className="p-4 sm:p-5 rounded-xl bg-slate-950/85 border border-emerald-500/45 flex flex-col justify-between gap-4">
            <div className="space-y-2">
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <span className="px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-emerald-500/20 text-emerald-300 border border-emerald-400/50 flex items-center gap-1">
                  <Unlock className="w-3 h-3" />
                  <span>Édition Standard · Gratuite / Ouverte</span>
                </span>
                <span className="text-[11px] font-mono text-slate-400">v1.0-standard</span>
              </div>
              <h3 className="text-base font-extrabold text-white">
                AutoProdz Launcher Standard (.APK)
              </h3>
              <p className="text-xs text-slate-300 leading-relaxed">
                Première version cockpit <strong className="text-emerald-300">2D rapide et légère</strong> pour tous autoradios &amp; tablettes : compteur vitesse GPS, heure/date, Wi-Fi/BT, sélecteur <code className="text-cyan-300">P R N D</code>, barre clim, dock &amp; tiroir d&apos;applications.{' '}
                <strong className="text-slate-200">Sans thèmes 3D · Sans pression pneus TPMS · Sans OBD2.</strong>
              </p>
            </div>

            <button
              type="button"
              disabled={downloadingStandardApk || pack4BusyRepo === '__ZIP__'}
              onClick={() => void handleDownloadStandardApk()}
              className="w-full px-4 py-3 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-50 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-emerald-500/20"
            >
              {downloadingStandardApk ? (
                <>
                  <RefreshCw className="w-4 h-4 animate-spin" />
                  <span>Téléchargement Standard APK...</span>
                </>
              ) : (
                <>
                  <Download className="w-4 h-4" />
                  <span>Télécharger Standard (.APK)</span>
                </>
              )}
            </button>
          </div>

          {/* ÉDITION PRO (PAYANTE CLIENTS · OUVERTE ADMIN) */}
          <div className="p-4 sm:p-5 rounded-xl bg-slate-950/85 border border-cyan-400/55 flex flex-col justify-between gap-4">
            <div className="space-y-2">
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <span className="px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-amber-500/20 text-amber-300 border border-amber-400/50 flex items-center gap-1">
                  <Lock className="w-3 h-3" />
                  <span>{isAdmin ? 'Édition Pro · Ouverte Admin' : 'Édition Pro · Payante Clients'}</span>
                </span>
                <span className="text-[11px] font-mono text-cyan-300">v1.0-pro</span>
              </div>
              <h3 className="text-base font-extrabold text-white">
                AutoProdz Launcher Pro (.APK)
              </h3>
              <p className="text-xs text-slate-200 leading-relaxed">
                Cockpit <strong className="text-amber-300">3D avec plateau showroom</strong>,{' '}
                <strong className="text-cyan-300">9 couleurs &amp; Mode Jour/Nuit Auto</strong>,{' '}
                <strong className="text-emerald-300">pression pneus TPMS BLE</strong>,{' '}
                <strong className="text-cyan-300">Matrice Vocale IA (Jarvis/Darija/AR/FR)</strong>,{' '}
                <strong className="text-cyan-300">modèles réels HD</strong> et{' '}
                <strong className="text-emerald-300">OBD2 Pro (BT/BLE/Wi-Fi + Codes DTC)</strong>.
              </p>
            </div>

            <div className="flex flex-col gap-2">
              {isAutoProdzPaidLocked ? (
                <button
                  type="button"
                  onClick={() => onOpenLicenseModal?.()}
                  className="w-full px-4 py-3 rounded-xl bg-amber-500 hover:bg-amber-400 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer shadow-lg"
                >
                  <Lock className="w-4 h-4" />
                  <span>Pass Payant Requis · Débloquer Pro APK</span>
                </button>
              ) : (
                <>
                  <button
                    type="button"
                    disabled={downloadingAutoProdzApk || pack4BusyRepo === '__ZIP__'}
                    onClick={() => void handleDownloadAutoProdzApk()}
                    className="w-full px-4 py-3 rounded-xl bg-gradient-to-r from-cyan-400 via-teal-400 to-emerald-400 hover:opacity-95 disabled:opacity-50 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-cyan-500/25"
                  >
                    {downloadingAutoProdzApk ? (
                      <>
                        <RefreshCw className="w-4 h-4 animate-spin" />
                        <span>Téléchargement Pro APK...</span>
                      </>
                    ) : (
                      <>
                        <Download className="w-4 h-4" />
                        <span>Télécharger Pro (.APK)</span>
                      </>
                    )}
                  </button>

                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                    <button
                      type="button"
                      disabled={pack4BusyRepo === '__ZIP__' || downloadingAutoProdzApk}
                      onClick={() => {
                        const pEss = launcherPacks.find((p) => p.id === 'pack_autoprodz_essentiel');
                        void handleDownloadPack4OneClick(pEss);
                      }}
                      className="px-3 py-2 rounded-xl bg-emerald-950/90 hover:bg-emerald-900 border border-emerald-400/60 text-emerald-200 text-[11px] font-extrabold flex items-center justify-center gap-1.5 cursor-pointer"
                    >
                      <FileArchive className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                      <span>Pack Essentiel DZ (.ZIP)</span>
                    </button>

                    <button
                      type="button"
                      disabled={pack4BusyRepo === '__ZIP__' || downloadingAutoProdzApk}
                      onClick={() => {
                        const p1 = launcherPacks.find((p) => p.id === 'pack1_autoprodz');
                        void handleDownloadPack4OneClick(p1);
                      }}
                      className="px-3 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 border border-cyan-400/50 text-cyan-200 text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                    >
                      <FileArchive className="w-3.5 h-3.5 text-cyan-400 shrink-0" />
                      <span>Pack 1 Pro (.ZIP · 18 Apps)</span>
                    </button>
                  </div>

                  <button
                    type="button"
                    onClick={() => setShowCarModelsModal(true)}
                    className="w-full px-3 py-2 rounded-xl bg-slate-900 hover:bg-slate-800 border border-amber-400/50 text-amber-200 text-[11px] font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                  >
                    <Car className="w-3.5 h-3.5 text-amber-400" />
                    <span>Catalogue Modèles Réels (.PNG)</span>
                  </button>
                </>
              )}
            </div>
          </div>
        </div>
      </div>

      {/* PACKS TOUT-EN-UN · LAUNCHERS + APPS PACK 4 (1-CLIC CLIENT & ADMIN) */}
      <div className="p-4 sm:p-5 rounded-2xl bg-gradient-to-r from-violet-950/60 via-slate-900/95 to-cyan-950/50 border border-violet-500/45 space-y-4 shadow-lg">
        {/* Sélecteur des 14 Packs Launchers + Apps Pack 4 */}
        <div className="space-y-2">
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <span className="text-[11px] font-extrabold uppercase tracking-wider text-violet-300 flex items-center gap-1.5">
              <Layers className="w-3.5 h-3.5 text-cyan-400" />
              <span>Choisissez votre Pack Launcher + Apps Complètes ({launcherPacks.length} Packs prêts) :</span>
            </span>
            <span className="text-[10px] font-mono text-slate-400">
              Tous incluent Maps · GPS DZ · Spotube · YouTube · Jarvis · Equalizer · LED · Coran · Radio DZ
            </span>
          </div>

          <div className="flex flex-wrap gap-1.5">
            {launcherPacks.map((pack) => {
              const active = pack.id === selectedPack.id;
              return (
                <button
                  key={pack.id}
                  type="button"
                  onClick={() => {
                    setSelectedPackId(pack.id);
                    setErrorMsg(null);
                  }}
                  className={`px-2.5 py-1.5 rounded-xl text-[11px] font-bold border transition-all cursor-pointer flex items-center gap-1.5 ${
                    active
                      ? 'bg-gradient-to-r from-violet-500 to-cyan-500 text-slate-950 border-cyan-300 shadow-md shadow-cyan-500/20'
                      : 'bg-slate-950/80 hover:bg-slate-800 text-slate-200 border-slate-700/80'
                  }`}
                >
                  <span>{pack.shortTitle}</span>
                </button>
              );
            })}
          </div>
        </div>

        {/* En-tête du Pack Sélectionné */}
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4 pt-2 border-t border-slate-800/80">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 flex-wrap">
              <span className="px-2.5 py-0.5 rounded-full text-[10px] font-extrabold bg-violet-500/20 text-violet-300 border border-violet-500/40 flex items-center gap-1">
                <Sparkles className="w-3 h-3" />
                <span>{selectedPack.badge}</span>
              </span>
              <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-emerald-950/80 text-emerald-300 border border-emerald-500/40">
                {selectedPack.totalApps} APK{selectedPack.items.some((i) => i.excludeFromZip) ? ' + Carte Algérie' : ''} prêts
              </span>
              {(isAdmin || pack4VaultItems.length > 0) && (
                <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-slate-950 text-cyan-300 border border-slate-700">
                  {pack4VaultItems.length}/{selectedPack.totalApps} en cache serveur
                </span>
              )}
            </div>
            <h2 className="text-sm sm:text-base font-extrabold text-white flex items-center gap-2">
              <Layers className="w-4 h-4 text-violet-400 shrink-0" />
              <span>{selectedPack.title}</span>
            </h2>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 shrink-0">
            {isAdmin && (
              <button
                type="button"
                disabled={importingPack4 || Boolean(pack4Progress?.active)}
                onClick={() => void handleImportPack4ToVault()}
                className="px-3.5 py-2.5 rounded-xl bg-amber-500 hover:bg-amber-400 disabled:opacity-50 text-slate-950 text-xs font-extrabold flex items-center gap-2 cursor-pointer shadow-lg"
              >
                {importingPack4 ? (
                  <>
                    <RefreshCw className="w-4 h-4 animate-spin" />
                    <span>Import Sources → Coffre...</span>
                  </>
                ) : (
                  <>
                    <Upload className="w-4 h-4" />
                    <span>Mettre en Cache ({pack4VaultItems.length}/{selectedPack.totalApps})</span>
                  </>
                )}
              </button>
            )}

            {pack4Progress?.active ? (
              <button
                type="button"
                onClick={() => {
                  pack4CancelRef.current = true;
                }}
                className="px-4 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-xs font-extrabold flex items-center gap-2 cursor-pointer"
              >
                <RefreshCw className="w-4 h-4 animate-spin" />
                <span>
                  Stop ({pack4Progress.current}/{pack4Progress.total})
                </span>
              </button>
            ) : (selectedPack.launcherRepo.toLowerCase() === 'sofianemascara07-design/sofianetech' ? isAutoProdzPaidLocked : requiresPaidPass) ? (
              <button
                type="button"
                onClick={() => onOpenLicenseModal?.()}
                className="px-4 py-2.5 rounded-xl bg-amber-950/80 hover:bg-amber-900/80 border border-amber-500/50 text-amber-200 text-xs font-extrabold flex items-center gap-2 cursor-pointer"
              >
                <Lock className="w-4 h-4 text-amber-400" />
                <span>Débloquer {selectedPack.shortTitle} (Pass)</span>
              </button>
            ) : (
              <button
                type="button"
                disabled={pack4BusyRepo === '__ZIP__' || Boolean(downloadingId)}
                onClick={() => void handleDownloadPack4OneClick()}
                className="px-4 py-2.5 rounded-xl bg-gradient-to-r from-violet-500 via-cyan-500 to-emerald-500 hover:opacity-95 disabled:opacity-50 text-slate-950 text-xs font-extrabold flex items-center gap-2 cursor-pointer shadow-lg shadow-cyan-500/20"
              >
                {pack4BusyRepo === '__ZIP__' ? (
                  <>
                    <RefreshCw className="w-4 h-4 animate-spin" />
                    <span>Préparation du .ZIP...</span>
                  </>
                ) : (
                  <>
                    <Download className="w-4 h-4" />
                    <span>
                      Télécharger {selectedPack.shortTitle} (.ZIP · {selectedPack.totalApps} APK)
                    </span>
                  </>
                )}
              </button>
            )}

            <button
              type="button"
              onClick={() => setShowPack4IndividualList((prev) => !prev)}
              className="px-3.5 py-2.5 rounded-xl bg-slate-900 hover:bg-slate-800 border border-slate-700 text-xs font-bold text-slate-200 flex items-center gap-1.5 cursor-pointer"
            >
              <span>Choisir APK / Carte DZ ({selectedPack.items.length})</span>
              {showPack4IndividualList ? (
                <ChevronUp className="w-4 h-4 text-cyan-400" />
              ) : (
                <ChevronDown className="w-4 h-4 text-cyan-400" />
              )}
            </button>
          </div>
        </div>

        {/* Message de Compatibilité Obligatoire */}
        <div className="p-3.5 rounded-xl bg-slate-950/85 border border-cyan-500/40 flex flex-col sm:flex-row sm:items-start gap-3">
          <Cpu className="w-5 h-5 text-cyan-400 shrink-0 mt-0.5" />
          <div className="space-y-1 text-xs leading-relaxed">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-extrabold text-cyan-300 uppercase tracking-wide text-[11px]">
                Message Compatibilité :
              </span>
              <span className="px-2 py-0.5 rounded bg-cyan-500/15 text-cyan-200 border border-cyan-500/30 text-[10px] font-mono">
                {selectedPack.compatibility.androidVersions}
              </span>
              <span className="px-2 py-0.5 rounded bg-violet-500/15 text-violet-200 border border-violet-500/30 text-[10px] font-mono">
                {selectedPack.compatibility.ramMinimum}
              </span>
            </div>
            <p className="text-slate-200">
              <strong className="text-amber-300">Matériel ciblé :</strong>{' '}
              {selectedPack.compatibility.hardwareTargets}
            </p>
            <p className="text-slate-300">{selectedPack.compatibility.compatibilityMessage}</p>
          </div>
        </div>

        {showPack4IndividualList && (
          <div className="pt-3 border-t border-slate-800/80 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2.5">
            {selectedPack.items.map((app, index) => {
              const isBusy = pack4BusyRepo === app.repo;
              const isMapFile = Boolean(app.excludeFromZip);
              const isMainLauncher = index === 0;
              return (
                <div
                  key={`${selectedPack.id}:${app.repo}`}
                  className={`p-3 rounded-xl border flex items-center justify-between gap-2.5 ${
                    isMainLauncher
                      ? 'bg-violet-950/45 border-violet-400/60'
                      : isMapFile
                      ? 'bg-emerald-950/35 border-emerald-500/45'
                      : 'bg-slate-950/85 border-slate-800'
                  }`}
                >
                  <div className="min-w-0 space-y-0.5">
                    <div className="flex items-center gap-1.5">
                      <span className="text-[10px] font-mono text-violet-300 font-bold">
                        {isMainLauncher ? 'LAUNCHER' : `#${String(index + 1).padStart(2, '0')}`}
                      </span>
                      <span className="text-xs font-bold text-white truncate">{app.label}</span>
                    </div>
                    <div className="flex items-center gap-1.5 text-[10px] text-slate-400 font-mono truncate">
                      <span className="truncate">{app.fileName}</span>
                      {app.sizeBytes ? (
                        <span className="text-cyan-400 shrink-0">· {formatFileSize(app.sizeBytes)}</span>
                      ) : null}
                      {app.cachedInVault && (
                        <span className="text-emerald-400 shrink-0">· En cache</span>
                      )}
                    </div>
                  </div>

                  {(app.repo.toLowerCase() === 'sofianemascara07-design/sofianetech' ? isAutoProdzPaidLocked : requiresPaidPass) ? (
                    <button
                      type="button"
                      onClick={() => onOpenLicenseModal?.()}
                      className="px-2.5 py-1.5 rounded-lg bg-amber-950/70 border border-amber-500/40 text-amber-300 text-[11px] font-bold flex items-center gap-1 shrink-0 cursor-pointer"
                    >
                      <Lock className="w-3 h-3" />
                      <span>Pass</span>
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={isBusy || pack4BusyRepo === '__ZIP__'}
                      onClick={() => void handleDownloadPack4SingleApp(app)}
                      className={`px-2.5 py-1.5 rounded-lg border disabled:opacity-50 text-[11px] font-bold flex items-center gap-1 shrink-0 cursor-pointer ${
                        isMapFile
                          ? 'bg-emerald-500/20 hover:bg-emerald-500/30 border-emerald-500/50 text-emerald-200'
                          : isMainLauncher
                          ? 'bg-violet-500/25 hover:bg-violet-500/35 border-violet-400/60 text-violet-100'
                          : 'bg-cyan-500/15 hover:bg-cyan-500/25 border-cyan-500/40 text-cyan-200'
                      }`}
                    >
                      {isBusy ? (
                        <RefreshCw className="w-3 h-3 animate-spin" />
                      ) : (
                        <Download className="w-3 h-3" />
                      )}
                      <span>{isMapFile ? 'Carte DZ' : 'APK'}</span>
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        )}

        {pack4Progress?.active && (
          <div className="space-y-1.5 pt-2 border-t border-slate-800/80">
            <div className="flex items-center justify-between text-[11px] font-mono text-cyan-300">
              <span className="truncate">
                Téléchargement {pack4Progress.current}/{pack4Progress.total} : {pack4Progress.fileName}
              </span>
              <span>{Math.round((pack4Progress.current / pack4Progress.total) * 100)}%</span>
            </div>
            <div className="w-full h-2 rounded-full bg-slate-950 overflow-hidden border border-slate-800">
              <div
                className="h-full bg-gradient-to-r from-violet-400 via-cyan-400 to-emerald-400 transition-all duration-300"
                style={{
                  width: `${Math.round((pack4Progress.current / pack4Progress.total) * 100)}%`,
                }}
              />
            </div>
          </div>
        )}
      </div>

      {/* Search + Category Bar */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {(['Tous', 'APK Android', 'Firmware / .BIN', 'Pack Atelier'] as const).map((cat) => (
            <button
              key={cat}
              type="button"
              onClick={() => setCategoryFilter(cat)}
              className={`px-3 py-1.5 rounded-xl text-xs font-bold border cursor-pointer transition-colors ${
                categoryFilter === cat
                  ? 'bg-cyan-500 text-slate-950 border-cyan-400'
                  : 'bg-slate-900 text-slate-300 border-slate-800 hover:border-slate-700'
              }`}
            >
              {cat}
            </button>
          ))}
        </div>

        <div className="relative w-full sm:w-72">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Rechercher AA-Bridge, .bin..."
            className="w-full pl-9 pr-3 py-2 rounded-xl bg-slate-900 border border-slate-800 text-xs text-white focus:border-cyan-500 outline-none"
          />
        </div>
      </div>

      {/* Vault File Cards */}
      {loading ? (
        <div className="p-8 rounded-2xl bg-slate-900/70 border border-slate-800 text-center text-xs text-slate-400 flex items-center justify-center gap-2">
          <RefreshCw className="w-4 h-4 animate-spin text-cyan-400" />
          <span>Chargement du Coffre Téléchargements...</span>
        </div>
      ) : filteredItems.length === 0 ? (
        <div className="p-8 rounded-2xl bg-slate-900/70 border border-slate-800 text-center space-y-2">
          <FileArchive className="w-8 h-8 text-slate-500 mx-auto" />
          <p className="text-sm font-bold text-slate-200">
            Aucun fichier disponible dans le Coffre pour le moment.
          </p>
          <p className="text-xs text-slate-400 max-w-md mx-auto">
            {isAdmin
              ? 'Utilisez le formulaire ci-dessus pour déposer votre fichier AA-Bridge.apk ou un pack .bin.'
              : 'L’administrateur n’a pas encore publié de fichier APK ou .BIN dans cette catégorie.'}
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {filteredItems.map((item) => {
            const itemActive = item.isActive ?? true;
            const tierAllowed =
              isAdmin ||
              (!requiresPaidPass &&
                (item.isEligible !== undefined
                  ? Boolean(item.isEligible)
                  : Boolean(item.allowedTiers?.includes(licenseSession.tier as VaultPaidTier))));
            const isDownloading = downloadingId === item.id;
            const isBusy = busyItemId === item.id;

            return (
              <div
                key={item.id}
                className={`p-4 rounded-2xl bg-slate-900/90 border flex flex-col justify-between gap-4 ${
                  !itemActive
                    ? 'border-slate-800 opacity-75'
                    : requiresPaidPass || !tierAllowed
                    ? 'border-amber-500/35'
                    : 'border-slate-700/80 hover:border-cyan-500/50'
                }`}
              >
                <div className="space-y-2.5">
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-start gap-3 min-w-0">
                      <div className="w-10 h-10 rounded-xl bg-slate-950 border border-slate-800 flex items-center justify-center shrink-0">
                        {item.extension === '.apk' ? (
                          <Smartphone className="w-5 h-5 text-cyan-400" />
                        ) : item.extension === '.zip' ? (
                          <FileArchive className="w-5 h-5 text-amber-400" />
                        ) : (
                          <Cpu className="w-5 h-5 text-emerald-400" />
                        )}
                      </div>
                      <div className="min-w-0">
                        <div className="flex items-center gap-2 flex-wrap">
                          <h3 className="text-sm font-extrabold text-white truncate">
                            {item.title}
                          </h3>
                          <span className="px-2 py-0.5 rounded text-[10px] font-mono font-bold bg-cyan-950 text-cyan-300 border border-cyan-500/30">
                            {item.version}
                          </span>
                          {!itemActive && (
                            <span className="px-2 py-0.5 rounded text-[10px] font-bold bg-amber-950 text-amber-300 border border-amber-500/40">
                              EN PAUSE
                            </span>
                          )}
                        </div>
                        <p className="text-[11px] font-mono text-slate-400 truncate mt-0.5">
                          {item.fileName} · {formatFileSize(item.sizeBytes)}
                        </p>
                      </div>
                    </div>

                    {isAdmin && typeof item.downloadCount === 'number' && (
                      <span className="px-2 py-0.5 rounded-lg bg-slate-950 border border-slate-800 text-[10px] font-bold text-slate-300 shrink-0">
                        {item.downloadCount} téléch.
                      </span>
                    )}
                  </div>

                  {item.notes && (
                    <p className="text-xs text-slate-300 leading-relaxed bg-slate-950/60 px-3 py-2 rounded-xl border border-slate-800/80">
                      {item.notes}
                    </p>
                  )}

                  {isAdmin && Array.isArray(item.allowedTiers) && item.allowedTiers.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1.5 text-[10px]">
                      <span className="text-slate-400 font-semibold">Formules autorisées :</span>
                      {item.allowedTiers.map((t) => {
                        const info = PAID_TIER_OPTIONS.find((x) => x.id === t);
                        return (
                          <span
                            key={t}
                            className="px-2 py-0.5 rounded bg-emerald-950/60 border border-emerald-700/40 text-emerald-300 font-bold"
                          >
                            {info?.short || t}
                          </span>
                        );
                      })}
                    </div>
                  )}

                  {isAdmin && item.sha256 && (
                    <div className="flex items-center justify-between gap-2 text-[10px] font-mono text-slate-400 bg-slate-950 px-2.5 py-1.5 rounded-lg border border-slate-800">
                      <span className="truncate flex items-center gap-1.5">
                        <ShieldCheck className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                        <span>SHA-256 : {item.sha256.slice(0, 20)}...</span>
                      </span>
                      <button
                        type="button"
                        onClick={() => handleCopyHash(item.id, item.sha256!)}
                        className="text-cyan-300 hover:text-cyan-200 flex items-center gap-1 shrink-0 cursor-pointer"
                      >
                        {copiedHashId === item.id ? (
                          <>
                            <Check className="w-3 h-3 text-emerald-400" />
                            <span>Copié</span>
                          </>
                        ) : (
                          <>
                            <Copy className="w-3 h-3" />
                            <span>Hash</span>
                          </>
                        )}
                      </button>
                    </div>
                  )}
                </div>

                {/* Action Footer */}
                <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-slate-800/80">
                  {requiresPaidPass ? (
                    <button
                      type="button"
                      onClick={() => onOpenLicenseModal?.()}
                      className="flex-1 py-2.5 px-3 rounded-xl bg-amber-950/70 hover:bg-amber-900/70 border border-amber-500/50 text-amber-200 text-xs font-extrabold flex items-center justify-center gap-2 cursor-pointer"
                    >
                      <Lock className="w-3.5 h-3.5 text-amber-400" />
                      <span>Débloquer Téléchargement (Prix Symbolique)</span>
                    </button>
                  ) : !tierAllowed ? (
                    <div className="flex-1 py-2.5 px-3 rounded-xl bg-amber-950/50 border border-amber-500/40 text-amber-200 text-xs font-bold flex items-center justify-center gap-2">
                      <Lock className="w-3.5 h-3.5 text-amber-400" />
                      <span>Réservé à une formule supérieure</span>
                    </div>
                  ) : (
                    <button
                      type="button"
                      disabled={isDownloading || (!itemActive && !isAdmin)}
                      onClick={() => void handleDownload(item)}
                      className="flex-1 py-2.5 px-4 rounded-xl bg-gradient-to-r from-cyan-500 to-emerald-500 hover:from-cyan-400 hover:to-emerald-400 disabled:opacity-50 text-slate-950 font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-cyan-500/15"
                    >
                      {isDownloading ? (
                        <>
                          <RefreshCw className="w-4 h-4 animate-spin" />
                          <span>Téléchargement...</span>
                        </>
                      ) : (
                        <>
                          <Download className="w-4 h-4" />
                          <span>Télécharger ({item.extension.toUpperCase()})</span>
                        </>
                      )}
                    </button>
                  )}

                  {isAdmin && (
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => void handleToggleItemActive(item)}
                        className="p-2 rounded-xl bg-slate-950 hover:bg-slate-800 border border-slate-700 text-slate-200 cursor-pointer"
                        title={itemActive ? 'Mettre en pause' : 'Réactiver'}
                      >
                        {itemActive ? (
                          <PauseCircle className="w-4 h-4 text-amber-400" />
                        ) : (
                          <PlayCircle className="w-4 h-4 text-emerald-400" />
                        )}
                      </button>
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => void handleDeleteItem(item)}
                        className="p-2 rounded-xl bg-slate-950 hover:bg-rose-950 border border-slate-700 hover:border-rose-600 text-slate-400 hover:text-rose-400 cursor-pointer"
                        title="Supprimer du Coffre"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </div>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Recherche Ressources Sécurisées (Admin uniquement) */}
      {isAdmin && (
        <VaultSecurityLookup
          vaultItems={items}
          isAdmin={isAdmin}
          onSelectVerifiedFileForUpload={handleSelectVerifiedFileForUpload}
          onVaultItemImported={(newItem, repoName) => {
            setItems((prev) => [newItem, ...prev]);
            setStatusMsg(
              `"${newItem.fileName}" importé automatiquement depuis ${repoName} dans votre Coffre Payant (SHA-256 vérifié).`
            );
          }}
        />
      )}
      {/* Modale Catalogue Modèles de Voitures Réels (.PNG) */}
      {showCarModelsModal && (
        <div className="fixed inset-0 z-50 bg-slate-950/85 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-4xl max-h-[88vh] overflow-y-auto rounded-2xl bg-slate-900 border border-cyan-500/40 shadow-2xl p-5 space-y-4">
            <div className="flex items-center justify-between gap-3 border-b border-slate-800 pb-3">
              <div>
                <h3 className="text-base sm:text-lg font-extrabold text-white flex items-center gap-2">
                  <Car className="w-5 h-5 text-cyan-400" />
                  <span>Modèles de Voitures Réels · Studio AutoProdz</span>
                </h3>
                <p className="text-xs text-slate-400 mt-0.5">
                  Tous inclus dans AutoProdz Launcher v0.7 ou téléchargeables directement en PNG détouré pour importer dans votre cockpit.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowCarModelsModal(false)}
                className="p-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
              {[
                { name: 'Geely Coolray / Belgee X50', cat: 'SUV Sport · Inclus v0.7', file: 'coolray_x50.png' },
                { name: 'Volkswagen Golf 8 R-Line', cat: 'Compacte Sport · Inclus v0.7', file: 'golf8_r.png' },
                { name: 'Renault Megane RS-Line', cat: 'Berline / Crossover · Inclus v0.7', file: 'megane_rs.png' },
                { name: 'Peugeot 3008 GT', cat: 'SUV i-Cockpit · Inclus v0.7', file: 'peugeot_3008.png' },
                { name: 'Chery Tiggo 8 Pro', cat: 'SUV Luxe · Inclus v0.7', file: 'tiggo8_pro.png' },
                { name: 'Mercedes-Benz Classe C AMG', cat: 'Berline AMG · Inclus v0.7', file: 'mercedes_amg.png' },
                { name: 'Dacia Duster Extreme', cat: 'SUV 4x4 · Téléchargeable', file: 'dacia_duster.png' },
              ].map((car) => (
                <div
                  key={car.file}
                  className="rounded-xl bg-slate-950/90 border border-slate-800 overflow-hidden flex flex-col justify-between"
                >
                  <div className="bg-[#0B0F17] p-2">
                    <img
                      src={`/car-models/${car.file}`}
                      alt={car.name}
                      referrerPolicy="no-referrer"
                      className="w-full h-32 object-contain"
                    />
                  </div>
                  <div className="p-3 space-y-2 border-t border-slate-800/80">
                    <div>
                      <div className="text-xs font-bold text-white">{car.name}</div>
                      <div className="text-[11px] text-slate-400">{car.cat}</div>
                    </div>
                    <a
                      href={`/car-models/${car.file}`}
                      download={car.file}
                      className="w-full py-1.5 px-3 rounded-lg bg-cyan-500/20 hover:bg-cyan-500/30 border border-cyan-400/50 text-cyan-200 text-xs font-bold flex items-center justify-center gap-1.5"
                    >
                      <Download className="w-3.5 h-3.5" />
                      <span>Télécharger .PNG</span>
                    </a>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
