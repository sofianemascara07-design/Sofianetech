import React, { useState, useEffect, useCallback, useRef, useMemo } from 'react';
import {
  Wifi,
  WifiOff,
  RefreshCw,
  FolderOpen,
  Smartphone,
  Terminal,
  Play,
  CheckSquare,
  Square,
  Search,
  Copy,
  Check,
  Trash2,
  AlertTriangle,
  CheckCircle2,
  Package,
  Download,
  Layers,
  Lock,
} from 'lucide-react';
import { LicenseSession } from '../types/automotive';
import {
  assertAppDownloadPermission,
  getDownloadLockedMessage,
  hasAppDownloadPermission,
} from '../utils/downloadPermission';

interface ChineseAutoDeployerProps {
  licenseSession?: LicenseSession;
  downloadsRequirePermission?: boolean;
  onOpenLicenseModal?: () => void;
}

const DEFAULT_BRIDGE_URL = 'http://127.0.0.1:8080';

function isAllowedLocalBridgeUrl(raw: string): boolean {
  try {
    const parsed = new URL(raw.trim());
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return false;
    const host = parsed.hostname.toLowerCase();
    if (host === '127.0.0.1' || host === 'localhost' || host === '::1') return true;
    if (/^192\.168\.\d{1,3}\.\d{1,3}$/.test(host)) return true;
    if (/^10\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(host)) return true;
    const m172 = host.match(/^172\.(\d{1,3})\.\d{1,3}\.\d{1,3}$/);
    if (m172) {
      const second = Number(m172[1]);
      if (second >= 16 && second <= 31) return true;
    }
    return false;
  } catch {
    return false;
  }
}

function isValidAdbIpTarget(raw: string): boolean {
  const trimmed = raw.trim();
  const match = trimmed.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?$/);
  if (!match) return false;
  for (let i = 1; i <= 4; i++) {
    const octet = Number(match[i]);
    if (octet < 0 || octet > 255) return false;
  }
  if (match[5] !== undefined) {
    const port = Number(match[5]);
    if (port < 1 || port > 65535) return false;
  }
  return true;
}

function isSafeApkRelativePath(raw: string): boolean {
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > 260) return false;
  if (trimmed.includes('..') || trimmed.startsWith('/') || trimmed.startsWith('\\')) return false;
  if (/[;|&$`><\r\n\0"']/.test(trimmed)) return false;
  return trimmed.toLowerCase().endsWith('.apk');
}

interface ApkFolderGroup {
  folder: string;
  files: { id: string; name: string; path: string }[];
}

interface LogLine {
  id: string;
  timestamp: string;
  level: 'info' | 'success' | 'error';
  text: string;
}

function nowTimeLabel(): string {
  return new Date().toLocaleTimeString('fr-FR', {
    hour12: false,
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

function makeLogId(): string {
  return `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function buildApkPath(folder: string, fileName: string): string {
  const cleanName = fileName.trim();
  if (!folder || folder === 'Racine' || cleanName.includes('/')) {
    return cleanName;
  }
  return `${folder.replace(/\/+$/, '')}/${cleanName}`;
}

function normalizePacksPayload(payload: unknown): ApkFolderGroup[] {
  if (!payload || typeof payload !== 'object') return [];
  const obj = payload as Record<string, unknown>;
  const rawPacks =
    obj.packs ?? obj.folders ?? obj.directories ?? obj.apks ?? obj.files ?? obj.data ?? null;

  if (!rawPacks) return [];

  if (Array.isArray(rawPacks)) {
    // Array of { folder / name / title, files / apks / items }
    if (
      rawPacks.length > 0 &&
      typeof rawPacks[0] === 'object' &&
      rawPacks[0] !== null
    ) {
      return rawPacks
        .map((entry) => {
          const item = entry as Record<string, unknown>;
          const folder = String(
            item.folder ?? item.name ?? item.dir ?? item.title ?? 'Pack APK'
          ).trim();
          const listRaw = item.files ?? item.apks ?? item.items ?? [];
          const list = Array.isArray(listRaw)
            ? listRaw
                .map((f) =>
                  typeof f === 'string'
                    ? f
                    : typeof f === 'object' && f !== null
                    ? String((f as Record<string, unknown>).name ?? (f as Record<string, unknown>).file ?? (f as Record<string, unknown>).path ?? '')
                    : ''
                )
                .filter((s) => s.trim().length > 0)
            : [];
          return {
            folder,
            files: list.map((fName) => {
              const path = buildApkPath(folder, fName);
              const shortName = path.split('/').pop() || fName;
              return { id: path, name: shortName, path };
            }),
          };
        })
        .filter((g) => g.files.length > 0);
    }

    // Flat array of string file paths
    const grouped = new Map<string, { id: string; name: string; path: string }[]>();
    for (const entry of rawPacks) {
      if (typeof entry !== 'string' || !entry.trim()) continue;
      const cleanPath = entry.trim();
      const parts = cleanPath.split('/').filter(Boolean);
      const folder = parts.length > 1 ? parts.slice(0, -1).join('/') : 'Racine';
      const fileName = parts[parts.length - 1] || cleanPath;
      const arr = grouped.get(folder) ?? [];
      arr.push({ id: cleanPath, name: fileName, path: cleanPath });
      grouped.set(folder, arr);
    }
    return Array.from(grouped.entries()).map(([folder, files]) => ({ folder, files }));
  }

  // Object map: { "AndroidAuto": ["fermata.apk", ...], ... }
  if (typeof rawPacks === 'object') {
    const groups: ApkFolderGroup[] = [];
    for (const [folderKey, val] of Object.entries(rawPacks as Record<string, unknown>)) {
      if (!Array.isArray(val)) continue;
      const files = val
        .map((f) =>
          typeof f === 'string'
            ? f
            : typeof f === 'object' && f !== null
            ? String((f as Record<string, unknown>).name ?? (f as Record<string, unknown>).path ?? '')
            : ''
        )
        .filter((s) => s.trim().length > 0)
        .map((fName) => {
          const path = buildApkPath(folderKey, fName);
          const shortName = path.split('/').pop() || fName;
          return { id: path, name: shortName, path };
        });
      if (files.length > 0) {
        groups.push({ folder: folderKey, files });
      }
    }
    return groups;
  }

  return [];
}

function extractLogsFromJson(payload: unknown): string[] {
  if (!payload || typeof payload !== 'object') return [];
  const obj = payload as Record<string, unknown>;
  const rawLogs = obj.logs ?? obj.log ?? obj.output;
  if (Array.isArray(rawLogs)) {
    return rawLogs.map((l) => (typeof l === 'string' ? l : JSON.stringify(l)));
  }
  if (typeof rawLogs === 'string' && rawLogs.trim()) {
    return rawLogs.split(/\r?\n/).filter((line) => line.trim().length > 0);
  }
  if (typeof obj.message === 'string' && obj.message.trim()) {
    return [obj.message.trim()];
  }
  return [];
}

interface WorkshopPackRepoSpec {
  repo: string;
  folder: string;
  assetHint?: string;
  label: string;
}

interface WorkshopProfitPack {
  id: string;
  title: string;
  priceDzd: string;
  targetVehicles: string;
  compatibilityMessage: string;
  badgeColor: string;
  includeStep1: boolean;
  matchKeywords: string[];
  summary: string;
  repos: WorkshopPackRepoSpec[];
}

const PACK4_SHARED_APPS: { repo: string; assetHint?: string; label: string }[] = [
  { repo: 'organicmaps/organicmaps', label: 'Organic Maps (GPS Algérie Hors-Ligne)' },
  { repo: 'fdroid/net.osmand.plus', label: 'OsmAnd~ Pro (GPS Hors-Ligne Algérie 58 Wilayas)' },
  { repo: 'fdroid/us.spotco.maps', label: 'GMaps WV (Google Maps Sans Play Services)' },
  { repo: 'fdroid/com.aurora.store', label: 'Aurora Store (Google Maps & Waze Officiels)' },
  { repo: 'team-spotube/spotube', label: 'Spotube (Spotify Sans Pub)' },
  { repo: 'OuterTune/OuterTune', label: 'OuterTune (YouTube Music + MP3)' },
  { repo: 'yuliskov/SmartTube', assetHint: 'universal', label: 'SmartTube (YouTube Sans Pub)' },
  { repo: 'AbuZar-Ansarii/Jarvis', label: 'Jarvis (Assistant Vocal)' },
  { repo: 'RikkaApps/Shizuku', label: 'Shizuku (Pont Equalizer allEQ)' },
  { repo: 'omixin/allEQ', label: 'allEQ (Equalizer 10 Bandes)' },
  { repo: 'Turbofan3360/OpenEQ', label: 'OpenEQ (Equalizer Sans Root)' },
  { repo: 'muntahics/ELK-BLEDOM', label: 'ELK-BLEDOM (Lumière Ambiance BLE)' },
  { repo: 'Moustachauve/WLED-App', label: 'WLED (Lumière Ambiance Wi-Fi)' },
  { repo: 'ramysami/quran-kareem-radio-tv', label: 'Coran Karim Radio & TV' },
  { repo: 'quran/quran_android', assetHint: 'no-google', label: 'Quran Android (Audio Auto)' },
  { repo: 'oxyroid/M3UAndroid', assetHint: 'universal', label: 'M3UAndroid (Chaîne 5 Coran TV & DZ)' },
  { repo: 'segler-alex/RadioDroid', assetHint: 'free-release', label: 'RadioDroid (Radio Algérienne Live)' },
];

const PACK4_SHARED_KEYWORDS = [
  'organicmaps',
  'osmand',
  'spotco.maps',
  'aurora.store',
  'spotube',
  'outertune',
  'smarttube',
  'jarvis',
  'alleq',
  'openeq',
  'shizuku',
  'elk-bledom',
  'wled',
  'qurankareemradio',
  'quran-',
  'm3uandroid',
  'radiodroid',
];

function makeLauncherFullPack(cfg: {
  id: string;
  folder: string;
  title: string;
  priceDzd: string;
  targetVehicles: string;
  compatibilityMessage: string;
  badgeColor: string;
  launcherRepo: string;
  launcherAssetHint?: string;
  launcherLabel: string;
  launcherKeywords: string[];
}): WorkshopProfitPack {
  return {
    id: cfg.id,
    title: cfg.title,
    priceDzd: cfg.priceDzd,
    targetVehicles: cfg.targetVehicles,
    compatibilityMessage: cfg.compatibilityMessage,
    badgeColor: cfg.badgeColor,
    includeStep1: true,
    matchKeywords: [...cfg.launcherKeywords, ...PACK4_SHARED_KEYWORDS],
    summary: `${cfg.launcherLabel} + Google Maps (GMaps WV + Aurora) + GPS Hors-Ligne Algérie (Organic Maps + OsmAnd~) + Spotify + YouTube + Jarvis + Equalizer + LED + Coran TV + Radio DZ.`,
    repos: [
      {
        repo: cfg.launcherRepo,
        folder: cfg.folder,
        assetHint: cfg.launcherAssetHint,
        label: cfg.launcherLabel,
      },
      ...PACK4_SHARED_APPS.map((app) => ({ ...app, folder: cfg.folder })),
    ],
  };
}

const WORKSHOP_PROFIT_PACKS: WorkshopProfitPack[] = [
  {
    id: 'pack_essentiel_fr_gps',
    title: 'Pack 1 · Débridage FR + GPS DZ',
    priceDzd: '5 000 – 6 000 DA',
    targetVehicles: 'Tous écrans chinois / Geely / Changan',
    compatibilityMessage:
      'Compatible Android 6.0 à 14 · Postes chinois sans Play Services (1 Go RAM+). Débridage FR + Traducteur + GPS DZ.',
    badgeColor: 'text-amber-300 border-amber-500/40 bg-amber-950/50',
    includeStep1: true,
    matchKeywords: [
      'screen-translator',
      'screen-trans',
      'organicmaps',
      'gnss-client',
      'one button',
      'back button',
    ],
    summary: 'Étape 1 FR + Traducteur hors-ligne + GPS Algérie hors-ligne.',
    repos: [
      {
        repo: 'ervareza/screen-translator',
        folder: '01_Pack_FR_GPS',
        label: 'Screen Translator (32/64-bit)',
      },
      {
        repo: 'Tensorlong/screen-trans',
        folder: '01_Pack_FR_GPS',
        assetHint: 'screen-trans',
        label: 'Screen Trans Android 6+',
      },
      {
        repo: 'organicmaps/organicmaps',
        folder: '01_Pack_FR_GPS',
        label: 'Organic Maps (GPS DZ)',
      },
    ],
  },
  {
    id: 'pack_aacp_pro',
    title: 'Pack 2 · Android Auto & CarPlay Pro',
    priceDzd: '10 000 – 12 000 DA',
    targetVehicles: 'Geely Coolray / Cityray / Jetour / VW CN',
    compatibilityMessage:
      'Compatible Android 8.0 à 14 · 2 Go RAM+ recommandés. Idéal postes sans Android Auto natif (F-Auto + Headunit Revived).',
    badgeColor: 'text-cyan-300 border-cyan-500/40 bg-cyan-950/50',
    includeStep1: true,
    matchKeywords: [
      'headunitrevived',
      'f-auto',
      'shizuku',
      'fermata',
      'smarttube',
      'carplaygate',
      'androidautoshortcut',
      'organicmaps',
      'screen-translator',
    ],
    summary: 'Pack 1 + Headunit Revived + F-Auto + Shizuku + Fermata + SmartTube.',
    repos: [
      {
        repo: 'andreknieriem/open-headunit',
        folder: '02_Pack_AA_CarPlay',
        assetHint: 'beta2.apk',
        label: 'Headunit Revived 4.1',
      },
      {
        repo: 'malashhab/F-Auto',
        folder: '02_Pack_AA_CarPlay',
        label: 'F-Auto (Sans GMS)',
      },
      {
        repo: 'RikkaApps/Shizuku',
        folder: '02_Pack_AA_CarPlay',
        label: 'Shizuku',
      },
      {
        repo: 'AndreyPavlenko/Fermata',
        folder: '02_Pack_AA_CarPlay',
        assetHint: 'arm64',
        label: 'Fermata Auto',
      },
      {
        repo: 'yuliskov/SmartTube',
        folder: '02_Pack_AA_CarPlay',
        assetHint: 'universal',
        label: 'SmartTube Sans Pub',
      },
    ],
  },
  {
    id: 'pack_coolray_vip',
    title: 'Pack 3 · VIP Coolray (Thème + Sono + TPMS)',
    priceDzd: '15 000 – 20 000 DA',
    targetVehicles: 'Geely Coolray / Belgee X50 / Postes Android',
    compatibilityMessage:
      'Compatible Android 8.1 à 13 · Spécial Geely Coolray / Belgee X50 (GKUI) & postes chinois avec OBD2 ELM327.',
    badgeColor: 'text-emerald-300 border-emerald-500/40 bg-emerald-950/50',
    includeStep1: true,
    matchKeywords: [
      'bg-car-home',
      'belgee',
      'openeq',
      'alleq',
      'litedash',
      'dicio',
      'headunitrevived',
      'f-auto',
      'shizuku',
      'fermata',
      'smarttube',
      'organicmaps',
      'screen-translator',
    ],
    summary: 'Pack 2 + Thème Coolray + Égaliseur Sono + TPMS/OBD2 + Voix FR.',
    repos: [
      {
        repo: 'IgnatovichStanislav/belgee-x50-carhome-launcher',
        folder: '03_Pack_VIP_Coolray',
        label: 'Coolray CarHome Launcher',
      },
      {
        repo: 'Turbofan3360/OpenEQ',
        folder: '03_Pack_VIP_Coolray',
        label: 'OpenEQ Sono',
      },
      {
        repo: 'omixin/allEQ',
        folder: '03_Pack_VIP_Coolray',
        label: 'allEQ 10 Bandes',
      },
      {
        repo: 'IrvingGuerra/litedash',
        folder: '03_Pack_VIP_Coolray',
        assetHint: 'litedash-',
        label: 'LiteDash TPMS/OBD2',
      },
      {
        repo: 'DicioTeam/dicio-android',
        folder: '03_Pack_VIP_Coolray',
        label: 'Dicio Voix FR Hors-Ligne',
      },
    ],
  },
  makeLauncherFullPack({
    id: 'pack_strada_os_allinone',
    folder: '04_Pack_StradaOS_Complet',
    title: 'Pack 4 · Strada OS + Google Maps + GPS Algérie + Multimédia & Coran DZ',
    priceDzd: '12 000 – 18 000 DA',
    targetVehicles: 'Tous autoradios chinois (Android 4.1 à 14) & Tablettes',
    compatibilityMessage:
      'Compatibilité Universelle (Android 4.1 à 14 · 1 Go RAM+) : fonctionne sur presque tous les postes chinois et tablettes sans Play Services.',
    badgeColor: 'text-violet-300 border-violet-500/40 bg-violet-950/50',
    launcherRepo: 'lordnordic-debug/StradaOS',
    launcherLabel: 'Strada OS Launcher (+ OSM Maps)',
    launcherKeywords: ['stradaos'],
  }),
  makeLauncherFullPack({
    id: 'pack5_openlauncher_allinone',
    folder: '05_Pack_OpenLauncher_Complet',
    title: 'Pack 5 · OpenLauncher Auto OEM+ + Apps Complètes Pack 4',
    priceDzd: '12 000 – 18 000 DA',
    targetVehicles: 'Autoradios chinois universels (Topway, FYT) · 2–4 Go RAM',
    compatibilityMessage:
      'Compatibilité OpenLauncher (Android 8.0 à 14 · 2 Go RAM+) : sans Play Services, thèmes OEM+, widgets musique & raccourcis CarPlay/AA.',
    badgeColor: 'text-cyan-300 border-cyan-500/40 bg-cyan-950/50',
    launcherRepo: 'dw2lam/openlauncher',
    launcherLabel: 'OpenLauncher Auto (Thèmes OEM+ & CarPlay/AA)',
    launcherKeywords: ['openlauncher'],
  }),
  makeLauncherFullPack({
    id: 'pack6_bg_carhome_allinone',
    folder: '06_Pack_BG_CarHome_Complet',
    title: 'Pack 6 · BG Car Home (Geely / GKUI) + Apps Complètes Pack 4',
    priceDzd: '15 000 – 20 000 DA',
    targetVehicles: 'Geely Coolray / Belgee X50 / Binyue (GKUI) & postes compatibles',
    compatibilityMessage:
      'Compatibilité BG Car Home (Android 8.1 à 13 · 2 Go RAM+) : conçu pour Geely Coolray / Belgee X50 (GKUI) avec tuiles clim Jour/Nuit et média.',
    badgeColor: 'text-emerald-300 border-emerald-500/40 bg-emerald-950/50',
    launcherRepo: 'IgnatovichStanislav/belgee-x50-carhome-launcher',
    launcherLabel: 'BG Car Home (Coolray / Belgee X50)',
    launcherKeywords: ['bg-car-home', 'belgee'],
  }),
  makeLauncherFullPack({
    id: 'pack7_cleandash_allinone',
    folder: '07_Pack_CleanDash_Complet',
    title: 'Pack 7 · CleanDash (Topway · FYT · Microntek) + Apps Complètes Pack 4',
    priceDzd: '12 000 – 18 000 DA',
    targetVehicles: 'Topway TS10 / TS18 · FYT UIS7862 · Microntek',
    compatibilityMessage:
      'Compatibilité CleanDash (Android 8.0 à 14 · 2 Go RAM+) : optimisé Topway TS10/TS18, FYT & Microntek (0,4 Mo), 6 thèmes Jour/Nuit.',
    badgeColor: 'text-sky-300 border-sky-500/40 bg-sky-950/50',
    launcherRepo: 'donnyyu/CleanDash',
    launcherLabel: 'CleanDash (Topway TS10/TS18 · FYT)',
    launcherKeywords: ['cleandash'],
  }),
  makeLauncherFullPack({
    id: 'pack8_dashwheel_allinone',
    folder: '08_Pack_Dashwheel_Complet',
    title: 'Pack 8 · Dashwheel Pro (FYT · QF · Microntek) + Apps Complètes Pack 4',
    priceDzd: '15 000 – 20 000 DA',
    targetVehicles: 'FYT · QF · Microntek · ROCO K706 (3+ Go RAM)',
    compatibilityMessage:
      'Compatibilité Dashwheel Pro (Android 9.0 à 14 · 3 Go RAM+) : 55+ widgets CAN/OBD2, carte & météo pour FYT, QF, Microntek et ROCO K706.',
    badgeColor: 'text-indigo-300 border-indigo-500/40 bg-indigo-950/50',
    launcherRepo: 'deviloufr-ai/Dashwheel',
    launcherLabel: 'Dashwheel Pro (55+ Widgets CAN/OBD2)',
    launcherKeywords: ['dashwheel'],
  }),
  makeLauncherFullPack({
    id: 'pack9_fyt_mod_allinone',
    folder: '09_Pack_FYT_UIS7862_Complet',
    title: 'Pack 9 · FYT Launcher Mod (UIS7862 / UIS8581) + Apps Complètes Pack 4',
    priceDzd: '14 000 – 19 000 DA',
    targetVehicles: 'Teyes CC3 · Mekede M6 Pro · Navifly · Joying (FYT)',
    compatibilityMessage:
      'Compatibilité FYT Mod (Android 10 à 13 · puces UIS7862 / UIS8581 uniquement) : dédié Teyes, Mekede, Navifly, Joying.',
    badgeColor: 'text-amber-300 border-amber-500/40 bg-amber-950/50',
    launcherRepo: 'vasyl91/FYT-Launcher-Mod',
    launcherAssetHint: 'fyt_release',
    launcherLabel: 'FYT Launcher Mod (UIS7862 / UIS8581)',
    launcherKeywords: ['fyt_release', 'fyt-launcher'],
  }),
  makeLauncherFullPack({
    id: 'pack10_rehome_360_allinone',
    folder: '10_Pack_Rehome360_Complet',
    title: 'Pack 10 · Rehome Go (Caméra 360° OEM & Chinois) + Apps Complètes Pack 4',
    priceDzd: '14 000 – 18 000 DA',
    targetVehicles: 'Véhicules & postes chinois avec Caméra 360° (Chery, Geely, MG, Haval)',
    compatibilityMessage:
      'Compatibilité Rehome Go (Android 8.0 à 14 · 2 Go RAM+) : préserve le basculement rapide de la caméra 360° et marche arrière d’origine.',
    badgeColor: 'text-teal-300 border-teal-500/40 bg-teal-950/50',
    launcherRepo: 'shr-hm-t/rehome-launcher-for-car',
    launcherLabel: 'Rehome Go (Compatible Caméra 360°)',
    launcherKeywords: ['rehome'],
  }),
  makeLauncherFullPack({
    id: 'pack11_dash_carplay_allinone',
    folder: '11_Pack_DashCarPlay_Complet',
    title: 'Pack 11 · Dash CarPlay (1–2 Go RAM Ultra-Léger) + Apps Complètes Pack 4',
    priceDzd: '10 000 – 15 000 DA',
    targetVehicles: 'Petits autoradios chinois 1–2 Go RAM (AC8227L, MTK, Allwinner T3)',
    compatibilityMessage:
      'Compatibilité Dash CarPlay (Android 7.0 à 14 · 1–2 Go RAM) : interface fluide (2,1 Mo) sans lag sur postes d’entrée de gamme.',
    badgeColor: 'text-rose-300 border-rose-500/40 bg-rose-950/50',
    launcherRepo: 'debashisn94/dash-car-launcher',
    launcherLabel: 'Dash Car Launcher (Style CarPlay · 2,1 Mo)',
    launcherKeywords: ['dash-v', 'dash-car'],
  }),
  makeLauncherFullPack({
    id: 'pack12_fazz_topway_allinone',
    folder: '12_Pack_FazzTopway_Complet',
    title: 'Pack 12 · Fazz Launcher (Topway T9 / TS10 · 3 Thèmes) + Apps Complètes Pack 4',
    priceDzd: '12 000 – 17 000 DA',
    targetVehicles: 'Topway T9 / TS10 / TS18 · Écrans paysage 1024×600 / 1280×720',
    compatibilityMessage:
      'Compatibilité Fazz Launcher (Android 8.0 à 13 · Topway T9/TS10) : 3 thèmes OEM/Cluster/Maps + lecteur média et horaires de prière.',
    badgeColor: 'text-amber-300 border-amber-500/40 bg-amber-950/50',
    launcherRepo: 'fazrilamin/fazzlauncher',
    launcherLabel: 'Fazz Launcher (Topway T9 / TS10)',
    launcherKeywords: ['fazzlauncher'],
  }),
  makeLauncherFullPack({
    id: 'pack13_autoos_legacy_allinone',
    folder: '13_Pack_AutoOS6_Complet',
    title: 'Pack 13 · AutoOS Launcher (Anciens Postes Android 6.0+) + Apps Pack 4',
    priceDzd: '10 000 – 14 000 DA',
    targetVehicles: 'Anciens autoradios chinois Android 6 / 7 / 8 (RK3326, Allwinner T3)',
    compatibilityMessage:
      'Compatibilité AutoOS Anciens Postes (dès Android 6.0 · 1 Go RAM+) : redonne vie aux anciens écrans chinois lents sans Play Services.',
    badgeColor: 'text-orange-300 border-orange-500/40 bg-orange-950/50',
    launcherRepo: 'MertCicen/AutoOSLauncher',
    launcherLabel: 'AutoOS Launcher (dès Android 6.0)',
    launcherKeywords: ['autooslauncher'],
  }),
  makeLauncherFullPack({
    id: 'pack14_femto_m3_allinone',
    folder: '14_Pack_FemtoAndroid13_Complet',
    title: 'Pack 14 · Femto Material 3 (Android 13–14) + Apps Complètes Pack 4',
    priceDzd: '15 000 – 22 000 DA',
    targetVehicles: 'Tablettes & autoradios récents Android 13 / 14 (4–8 Go RAM)',
    compatibilityMessage:
      'ATTENTION Compatibilité Femto (Android 13 / 14 UNIQUEMENT · 4 Go RAM+) : incompatible Android 8 à 12. Interface moderne Material 3.',
    badgeColor: 'text-fuchsia-300 border-fuchsia-500/40 bg-fuchsia-950/50',
    launcherRepo: 'seijikohara/femto-car-launcher',
    launcherAssetHint: 'femto-car-launcher-v',
    launcherLabel: 'Femto Car Launcher (Material 3 · Android 13+)',
    launcherKeywords: ['femto-car-launcher'],
  }),
  makeLauncherFullPack({
    id: 'pack15_esmer_byd_allinone',
    folder: '15_Pack_ESMER_BYD_Complet',
    title: 'Pack 15 · ESMER UI (BYD DiLink 3.0 OEM) + Apps Complètes Pack 4',
    priceDzd: '18 000 – 25 000 DA',
    targetVehicles: 'BYD DiLink 3.0 (Atto 3, Dolphin, Seal, Song Plus, Han, Tang)',
    compatibilityMessage:
      'Compatibilité ESMER UI (BYD DiLink 3.0 · Android 10–13) : launcher OEM BYD avec barres ancrables, commandes clim et télémétrie BYD.',
    badgeColor: 'text-cyan-300 border-cyan-500/40 bg-cyan-950/50',
    launcherRepo: 'akyuznet/ESMER-UI',
    launcherLabel: 'ESMER UI (Cockpit BYD DiLink 3.0)',
    launcherKeywords: ['esmer-ui'],
  }),
  makeLauncherFullPack({
    id: 'pack16_impulse_haval_allinone',
    folder: '16_Pack_Impulse_HavalH6_Complet',
    title: 'Pack 16 · Impulse Home 3D (Haval H6 SA8155) + Apps Complètes Pack 4',
    priceDzd: '18 000 – 25 000 DA',
    targetVehicles: 'Haval H6 (Qualcomm SA8155 · écran 1920×720 uniquement)',
    compatibilityMessage:
      'ATTENTION Compatibilité Impulse Home 3D (Haval H6 SA8155 · 1920×720 uniquement) : cockpit 3D temps réel type BG Car Home relié au bus Haval.',
    badgeColor: 'text-emerald-300 border-emerald-500/40 bg-emerald-950/50',
    launcherRepo: 'netseek/impulse-home',
    launcherLabel: 'Impulse Home 3D (Haval H6 SA8155)',
    launcherKeywords: ['impulse-home'],
  }),
  makeLauncherFullPack({
    id: 'pack17_carlauncher_allinone',
    folder: '17_Pack_CarLauncher_Complet',
    title: 'Pack 17 · Car Launcher Paysage (Grandes Tablettes 7"–14") + Apps Pack 4',
    priceDzd: '12 000 – 18 000 DA',
    targetVehicles: 'Tablettes Android tableau de bord & grands écrans 10"–14"',
    compatibilityMessage:
      'Compatibilité Car Launcher Paysage (Android 8.0 à 14 · 2 Go RAM+) : adapté aux tablettes en mode paysage avec thèmes Clair/Sombre.',
    badgeColor: 'text-blue-300 border-blue-500/40 bg-blue-950/50',
    launcherRepo: 'wpfyorg/car-launcher',
    launcherLabel: 'Car Launcher Paysage (Clair/Sombre + GPS)',
    launcherKeywords: ['car-launcher'],
  }),
];

function buildTermuxPackDownloadCommand(packsToInclude: WorkshopProfitPack[]): string {
  const specs = packsToInclude.flatMap((p) => p.repos);
  const uniqueSpecs = Array.from(
    new Map(specs.map((s) => [`${s.folder}:${s.repo}`, s])).values()
  );
  const specJson = JSON.stringify(
    uniqueSpecs.map((s) => [s.repo, s.folder, s.assetHint || ''])
  );

  return `python3 - << 'PY'
import json, os, urllib.request

PACKS_ROOT = os.path.expanduser("~/autopro_packs")
SPECS = json.loads('${specJson}')

for repo, folder, hint in SPECS:
    dest_dir = os.path.join(PACKS_ROOT, folder)
    os.makedirs(dest_dir, exist_ok=True)
    try:
        if repo.startswith("fdroid/"):
            pkg = repo.split("/", 1)[1]
            req = urllib.request.Request(f"https://f-droid.org/api/v1/packages/{pkg}", headers={"User-Agent": "AutoPro-Termux-Pack/1.0"})
            with urllib.request.urlopen(req, timeout=20) as r:
                meta = json.loads(r.read().decode())
            ver = meta.get("suggestedVersionCode")
            if not ver:
                print(f"[SKIP] Version F-Droid introuvable pour {pkg}")
                continue
            dl_url = f"https://f-droid.org/repo/{pkg}_{ver}.apk"
            safe_name = f"{pkg.replace('.', '_')}_v{ver}.apk"
        else:
            url = f"https://api.github.com/repos/{repo}/releases?per_page=3"
            req = urllib.request.Request(url, headers={"User-Agent": "AutoPro-Termux-Pack/1.0"})
            with urllib.request.urlopen(req, timeout=20) as r:
                releases = json.loads(r.read().decode())
            apks = [
                a for rel in releases for a in rel.get("assets", [])
                if a.get("name", "").lower().endswith(".apk")
                and str(a.get("browser_download_url", "")).startswith("https://github.com/")
            ]
            if not apks:
                print(f"[SKIP] Aucun APK trouve sur {repo}")
                continue
            chosen = next((a for a in apks if hint and hint.lower() in a["name"].lower()), apks[0])
            raw_name = chosen["name"]
            repo_short = repo.split("/")[-1]
            needs_prefix = raw_name.lower() in ("app-release.apk", "app-debug.apk", "app-release-signed.apk") or raw_name[0].isdigit()
            safe_name = f"{repo_short}_{raw_name}" if needs_prefix else raw_name
            dl_url = chosen["browser_download_url"]
        out_path = os.path.join(dest_dir, safe_name)
        if os.path.exists(out_path) and os.path.getsize(out_path) > 10000:
            print(f"[OK deja present] {folder}/{safe_name}")
            continue
        print(f"[DL] {folder}/{safe_name}...")
        dl_req = urllib.request.Request(dl_url, headers={"User-Agent": "AutoPro-Termux-Pack/1.0"})
        with urllib.request.urlopen(dl_req, timeout=180) as dl, open(out_path, "wb") as f:
            while True:
                chunk = dl.read(65536)
                if not chunk:
                    break
                f.write(chunk)
        print(f"[OK] {folder}/{safe_name}")
    except Exception as e:
        print(f"[ERR] {repo}: {e}")
print("Termine ! Cliquez sur 'Actualiser le pont' dans AutoPro.")
PY`;
}

function downloadAdbWifiPackBat(pack: WorkshopProfitPack, targetIp: string) {
  if (!assertAppDownloadPermission(`Script ADB Wi-Fi (${pack.title})`)) {
    return;
  }
  const cleanIp = isValidAdbIpTarget(targetIp) ? targetIp.trim() : '192.168.43.100:5555';
  const ipWithPort = cleanIp.includes(':') ? cleanIp : `${cleanIp}:5555`;
  const folderName = pack.repos[0]?.folder || pack.id;
  const repoRows = pack.repos
    .map((r) => {
      const url = r.repo.startsWith('fdroid/')
        ? `https://f-droid.org/packages/${r.repo.split('/', 2)[1]}/`
        : `https://github.com/${r.repo}/releases`;
      return `echo   - ${r.label} [${url}]`;
    })
    .join('\r\n');

  const batContent = `@echo off
title AutoPro DZ - Installateur ADB Sans Fil : ${pack.title}
color 0B
echo ===========================================================================
echo   ${pack.title}
echo   Compatibilite : ${pack.compatibilityMessage}
echo   Cible ADB Wi-Fi : ${ipWithPort}
echo ===========================================================================
echo Contenu du pack :
${repoRows}
echo.
set /p ADB_TARGET="Confirmez IP:5555 autoradio [Defaut ${ipWithPort}] : "
if "%ADB_TARGET%"=="" set ADB_TARGET=${ipWithPort}
echo.
echo [1/3] Connexion ADB Sans Fil a %ADB_TARGET%...
adb connect %ADB_TARGET%
adb devices
echo.
echo [2/3] Activation Multi-Ecran et Fluidite tablettes chinoises...
adb -s %ADB_TARGET% shell settings put global force_resizable_activities 1
adb -s %ADB_TARGET% shell settings put global enable_freeform_support 1
adb -s %ADB_TARGET% shell settings put global window_animation_scale 0.5
echo.
echo [3/3] Installation de tous les APK presents dans ce dossier (${folderName})...
for %%f in (*.apk) do (
  echo Deploiement %%f...
  adb -s %ADB_TARGET% install -r -g "%%f"
)
echo.
echo Pack installe ! Pensez a choisir Strada OS comme Ecran d'accueil par defaut.
pause
`;
  const blob = new Blob([batContent], { type: 'application/x-bat;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `AutoPro_ADB_WiFi_${folderName}.bat`;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}


const TERMUX_BRIDGE_8080_COMMAND = `pkg update -y && pkg install -y python android-tools
mkdir -p ~/autopro_packs
cat << 'PY' > ~/autopro_bridge.py
import http.server, json, os, re, socket, subprocess, concurrent.futures

PACKS_ROOT = os.path.expanduser("~/autopro_packs")
STATE = {"target": None}

def run_cmd(args, timeout=25):
    try:
        p = subprocess.run(args, capture_output=True, text=True, timeout=timeout)
        return p.returncode, (p.stdout or "").strip(), (p.stderr or "").strip()
    except Exception as e:
        return 1, "", str(e)

def get_connected_device():
    code, out, _ = run_cmd(["adb", "devices"], 8)
    devs = []
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            devs.append(parts[0])
    if STATE["target"] in devs:
        return STATE["target"]
    return devs[0] if devs else STATE["target"]

def list_packs():
    os.makedirs(PACKS_ROOT, exist_ok=True)
    packs = {}
    for root, _, files in os.walk(PACKS_ROOT):
        apks = sorted(f for f in files if f.lower().endswith(".apk"))
        if apks:
            rel = os.path.relpath(root, PACKS_ROOT).replace("\\\\", "/")
            packs["Racine" if rel == "." else rel] = apks
    return packs

def scan_wifi_5555():
    logs = ["Scan ADB Wi-Fi (port 5555) en cours..."]
    dev = get_connected_device()
    if dev:
        logs.append(f"[OK] Appareil deja connecte : {dev}")
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        local_ip = s.getsockname()[0]
    except Exception:
        local_ip = "192.168.43.1"
    finally:
        s.close()
    prefix = ".".join(local_ip.split(".")[:3])
    def probe(i):
        ip = f"{prefix}.{i}"
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.settimeout(0.35)
        ok = sock.connect_ex((ip, 5555)) == 0
        sock.close()
        return ip if ok else None
    found = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=40) as ex:
        for res in ex.map(probe, range(1, 255)):
            if res:
                found.append(res)
    for ip in found:
        target = f"{ip}:5555"
        _, out, err = run_cmd(["adb", "connect", target], 8)
        msg = out or err
        logs.append(f"[{ip}] {msg}")
        if "connected" in msg.lower():
            STATE["target"] = target
    if not found:
        logs.append("Aucun port 5555 ouvert detecte sur " + prefix + ".0/24 (entrez l'IP manuellement).")
    return STATE["target"], logs

class Handler(http.server.BaseHTTPRequestHandler):
    def _cors(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Accept")
        self.send_header("Access-Control-Allow-Private-Network", "true")

    def _json(self, code, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self._cors()
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self._cors()
        self.end_headers()

    def do_GET(self):
        dev = get_connected_device()
        self._json(200, {
            "packs": list_packs(),
            "ip": dev,
            "logs": [f"Pont Termux AutoPro actif sur :8080 (Cible: {dev or 'aucune'})"]
        })

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        raw = self.rfile.read(length) if length > 0 else b"{}"
        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception:
            return self._json(400, {"error": "JSON invalide"})
        action = data.get("action")
        if action == "scan":
            ip, logs = scan_wifi_5555()
            return self._json(200, {"ip": ip, "packs": list_packs(), "logs": logs})
        if action == "connect":
            raw_ip = str(data.get("ip", "")).strip()
            if not re.match(r"^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?$", raw_ip):
                return self._json(400, {"error": "IP invalide"})
            target = raw_ip if ":" in raw_ip else f"{raw_ip}:5555"
            _, out, err = run_cmd(["adb", "connect", target], 10)
            msg = out or err or "Termine"
            if "connected" in msg.lower():
                STATE["target"] = target
            return self._json(200, {"ip": STATE["target"] or target, "logs": [f"[ADB CONNECT] {msg}"]})
        dev = get_connected_device()
        if not dev:
            return self._json(400, {"error": "Aucun appareil ADB connecte. Scannez ou connectez IP:5555 d'abord."})
        if action == "step1":
            cmds = [
                ["adb", "-s", dev, "shell", "settings", "put", "global", "force_resizable_activities", "1"],
                ["adb", "-s", dev, "shell", "settings", "put", "global", "enable_freeform_support", "1"],
                ["adb", "-s", dev, "shell", "settings", "put", "global", "window_animation_scale", "0.5"],
                ["adb", "-s", dev, "shell", "settings", "put", "global", "transition_animation_scale", "0.5"]
            ]
            logs = ["[ETAPE 1] Debridage Multi-Ecran & fluidite sur " + dev]
            for c in cmds:
                code, out, err = run_cmd(c, 10)
                logs.append(f"{'OK' if code == 0 else 'WARN'}: {' '.join(c[4:])} {out or err}".strip())
            return self._json(200, {"ip": dev, "logs": logs})
        if action == "install":
            apks = data.get("apks") or []
            root_real = os.path.realpath(PACKS_ROOT)
            logs = []
            for rel in apks:
                full = os.path.realpath(os.path.join(PACKS_ROOT, str(rel)))
                if not full.startswith(root_real + os.sep) or not os.path.isfile(full):
                    logs.append(f"[ERR] Chemin invalide : {rel}")
                    continue
                logs.append(f"[INSTALL] {rel} -> {dev}...")
                code, out, err = run_cmd(["adb", "-s", dev, "install", "-r", "-g", full], 180)
                logs.append(f"[{'OK' if code == 0 else 'ERR'}] {rel} : {out or err}")
            return self._json(200, {"ip": dev, "packs": list_packs(), "logs": logs})
        return self._json(400, {"error": f"Action inconnue : {action}"})

    def log_message(self, *args):
        pass

print("AutoPro Pont Termux en ecoute sur http://127.0.0.1:8080")
http.server.ThreadingHTTPServer(("127.0.0.1", 8080), Handler).serve_forever()
PY
python3 ~/autopro_bridge.py`;

export const ChineseAutoDeployer: React.FC<ChineseAutoDeployerProps> = ({
  licenseSession,
  downloadsRequirePermission = true,
  onOpenLicenseModal,
}) => {
  const canDownload = hasAppDownloadPermission(licenseSession, downloadsRequirePermission);
  const [bridgeUrl, setBridgeUrl] = useState<string>(DEFAULT_BRIDGE_URL);
  const [bridgeConnected, setBridgeConnected] = useState<boolean>(false);
  const [checkingBridge, setCheckingBridge] = useState<boolean>(true);
  const [bridgeError, setBridgeError] = useState<string | null>(null);

  const [packGroups, setPackGroups] = useState<ApkFolderGroup[]>([]);
  const [selectedApks, setSelectedApks] = useState<string[]>([]);
  const [manualIp, setManualIp] = useState<string>('');
  const [connectedTarget, setConnectedTarget] = useState<string | null>(null);

  const [busyAction, setBusyAction] = useState<
    null | 'refresh' | 'scan' | 'connect' | 'step1' | 'install'
  >(null);
  const [logs, setLogs] = useState<LogLine[]>([]);
  const [copiedLogs, setCopiedLogs] = useState<boolean>(false);
  const [copiedPackScriptId, setCopiedPackScriptId] = useState<string | null>(null);
  const [showScriptPackId, setShowScriptPackId] = useState<string | null>(null);
  const [copiedBridge8080, setCopiedBridge8080] = useState<boolean>(false);
  const [showBridge8080Cmd, setShowBridge8080Cmd] = useState<boolean>(false);

  const logsEndRef = useRef<HTMLDivElement | null>(null);

  const appendLog = useCallback((level: LogLine['level'], text: string) => {
    setLogs((prev) => [
      ...prev.slice(-250),
      {
        id: makeLogId(),
        timestamp: nowTimeLabel(),
        level,
        text,
      },
    ]);
  }, []);

  const appendJsonLogs = useCallback(
    (payload: unknown, fallbackSummary?: string) => {
      const extracted = extractLogsFromJson(payload);
      if (extracted.length > 0) {
        extracted.forEach((line) => {
          const lower = line.toLowerCase();
          const lvl: LogLine['level'] =
            lower.includes('erreur') || lower.includes('error') || lower.includes('fail')
              ? 'error'
              : lower.includes('ok') || lower.includes('succ') || lower.includes('connect')
              ? 'success'
              : 'info';
          appendLog(lvl, line);
        });
      } else if (fallbackSummary) {
        appendLog('info', fallbackSummary);
      } else {
        appendLog('info', JSON.stringify(payload));
      }
    },
    [appendLog]
  );

  useEffect(() => {
    logsEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [logs]);

  const normalizedBaseUrl = useMemo(
    () => bridgeUrl.trim().replace(/\/+$/, '') || DEFAULT_BRIDGE_URL,
    [bridgeUrl]
  );

  const fetchBridgeState = useCallback(
    async (silent = false) => {
      if (!silent) {
        setBusyAction('refresh');
      }
      setCheckingBridge(true);
      setBridgeError(null);

      if (!isAllowedLocalBridgeUrl(normalizedBaseUrl)) {
        const msg =
          'Adresse bloquée par sécurité : seule une passerelle locale (127.0.0.1, localhost ou réseau privé 192.168.x.x / 10.x.x.x) est autorisée.';
        setBridgeConnected(false);
        setCheckingBridge(false);
        setBusyAction((curr) => (curr === 'refresh' ? null : curr));
        setBridgeError(msg);
        appendLog('error', msg);
        return;
      }

      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 8000);
        let res = await fetch(`${normalizedBaseUrl}/`, {
          method: 'GET',
          headers: { Accept: 'application/json' },
          signal: controller.signal,
        });
        if (res.status === 404) {
          const fallbackPaths = ['/packs', '/status', '/list'];
          for (const sub of fallbackPaths) {
            const alt = await fetch(`${normalizedBaseUrl}${sub}`, {
              method: 'GET',
              headers: { Accept: 'application/json' },
              signal: controller.signal,
            });
            if (alt.ok) {
              res = alt;
              break;
            }
          }
        }
        clearTimeout(timer);

        if (!res.ok) {
          throw new Error(
            res.status === 404
              ? `HTTP 404 sur GET ${normalizedBaseUrl}/ : votre script Python Termux répond bien sur le port 8080, mais il manque la route do_GET (et do_OPTIONS CORS) pour renvoyer {"packs": ..., "logs": ...}.`
              : `HTTP ${res.status} reçu depuis ${normalizedBaseUrl}/`
          );
        }

        const data = await res.json();
        setBridgeConnected(true);

        const parsedGroups = normalizePacksPayload(data);
        setPackGroups(parsedGroups);

        const validPaths = new Set(parsedGroups.flatMap((g) => g.files.map((f) => f.path)));
        setSelectedApks((prev) => prev.filter((p) => validPaths.has(p)));

        const detectedIp =
          typeof data?.ip === 'string'
            ? data.ip
            : typeof data?.device === 'string'
            ? data.device
            : typeof data?.connectedIp === 'string'
            ? data.connectedIp
            : null;
        if (detectedIp) {
          setConnectedTarget(detectedIp);
        }

        const totalFiles = parsedGroups.reduce((sum, g) => sum + g.files.length, 0);
        appendLog(
          'success',
          `Pont Termux Connecté (${normalizedBaseUrl}) — ${parsedGroups.length} dossier(s), ${totalFiles} APK détecté(s).`
        );
        const jsonLogs = extractLogsFromJson(data);
        jsonLogs.forEach((line) => appendLog('info', line));
      } catch (err: any) {
        setBridgeConnected(false);
        const msg =
          err?.name === 'AbortError'
            ? `Délai dépassé sur ${normalizedBaseUrl}. Vérifiez que le serveur Termux est lancé.`
            : typeof err?.message === 'string' && err.message.startsWith('HTTP ')
            ? err.message
            : `Pont Termux inaccessible sur ${normalizedBaseUrl}. Démarrez votre API locale sur le port 8080 (avec CORS autorisé).`;
        setBridgeError(msg);
        appendLog('error', msg);
      } finally {
        setCheckingBridge(false);
        setBusyAction((curr) => (curr === 'refresh' ? null : curr));
      }
    },
    [normalizedBaseUrl, appendLog]
  );

  useEffect(() => {
    void fetchBridgeState(true);
  }, [fetchBridgeState]);

  const postAction = async (
    actionKind: 'scan' | 'connect' | 'step1' | 'install',
    body: Record<string, unknown>,
    startMessage: string
  ) => {
    setBusyAction(actionKind);
    setBridgeError(null);

    if (!isAllowedLocalBridgeUrl(normalizedBaseUrl)) {
      const msg =
        'Action bloquée : seule une URL locale sécurisée (http://127.0.0.1:8080 ou LAN privé) est autorisée.';
      setBridgeError(msg);
      appendLog('error', msg);
      setBusyAction(null);
      return;
    }

    appendLog('info', startMessage);

    try {
      const controller = new AbortController();
      const timeoutMs = actionKind === 'install' || actionKind === 'step1' ? 180_000 : 30_000;
      const timer = setTimeout(() => controller.abort(), timeoutMs);

      const res = await fetch(`${normalizedBaseUrl}/`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        signal: controller.signal,
      });
      clearTimeout(timer);

      const rawText = await res.text();
      let data: Record<string, unknown>;
      try {
        data = JSON.parse(rawText || '{}');
      } catch {
        data = { logs: rawText ? [rawText] : [] };
      }

      if (!res.ok) {
        appendJsonLogs(data, `Erreur HTTP ${res.status}`);
        throw new Error(
          String(data?.error || data?.message || `Échec action "${actionKind}" (HTTP ${res.status})`)
        );
      }

      setBridgeConnected(true);

      if (typeof data?.ip === 'string' && data.ip.trim()) {
        setConnectedTarget(data.ip.trim());
      } else if (actionKind === 'connect' && typeof body.ip === 'string') {
        setConnectedTarget(body.ip);
      }

      const maybeUpdatedPacks = normalizePacksPayload(data);
      if (maybeUpdatedPacks.length > 0) {
        setPackGroups(maybeUpdatedPacks);
      }

      appendJsonLogs(
        data,
        `Action "${String(body.action)}" terminée avec succès.`
      );
    } catch (err: any) {
      const errText =
        err?.name === 'AbortError'
          ? `Délai dépassé lors de l'action "${actionKind}".`
          : err?.message || `Impossible de joindre ${normalizedBaseUrl}.`;
      setBridgeError(errText);
      appendLog('error', errText);
    } finally {
      setBusyAction(null);
    }
  };

  const handleScanWifi = () => {
    void postAction('scan', { action: 'scan' }, 'POST / {"action": "scan"} — Scan Auto Wi-Fi ADB lancé...');
  };

  const handleConnectIp = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanIp = manualIp.trim();
    if (!isValidAdbIpTarget(cleanIp)) {
      const err =
        'IP invalide : entrez une adresse IPv4 valide (ex : 192.168.43.100 ou 192.168.1.50:5555).';
      setBridgeError(err);
      appendLog('error', err);
      return;
    }
    void postAction(
      'connect',
      { action: 'connect', ip: cleanIp },
      `POST / {"action": "connect", "ip": "${cleanIp}"}...`
    );
  };

  const handleStep1 = () => {
    void postAction(
      'step1',
      { action: 'step1' },
      'POST / {"action": "step1"} — Étape 1 : Débridage & Langue FR en cours...'
    );
  };

  const handleStep2Install = () => {
    if (selectedApks.length === 0) {
      setBridgeError('Cochez au moins un fichier APK avant de lancer le déploiement.');
      return;
    }
    const safeApks = selectedApks.filter(isSafeApkRelativePath);
    if (safeApks.length !== selectedApks.length) {
      const err =
        'Sélection bloquée par sécurité : un chemin APK contient des caractères non autorisés.';
      setBridgeError(err);
      appendLog('error', err);
      return;
    }
    void postAction(
      'install',
      { action: 'install', apks: safeApks },
      `POST / {"action": "install", "apks": [${safeApks.length} fichier(s)]}...`
    );
  };

  const toggleApkPath = (path: string) => {
    setSelectedApks((prev) =>
      prev.includes(path) ? prev.filter((p) => p !== path) : [...prev, path]
    );
  };

  const toggleFolder = (group: ApkFolderGroup) => {
    const groupPaths = group.files.map((f) => f.path);
    const allSelected = groupPaths.every((p) => selectedApks.includes(p));
    if (allSelected) {
      setSelectedApks((prev) => prev.filter((p) => !groupPaths.includes(p)));
    } else {
      setSelectedApks((prev) => Array.from(new Set([...prev, ...groupPaths])));
    }
  };

  const allApkPaths = useMemo(
    () => packGroups.flatMap((g) => g.files.map((f) => f.path)),
    [packGroups]
  );

  const toggleSelectAll = () => {
    if (allApkPaths.length === 0) return;
    if (selectedApks.length === allApkPaths.length) {
      setSelectedApks([]);
    } else {
      setSelectedApks(allApkPaths);
    }
  };

  const handleCopyLogs = () => {
    const formatted = logs.map((l) => `[${l.timestamp}] ${l.text}`).join('\n');
    navigator.clipboard.writeText(formatted);
    setCopiedLogs(true);
    setTimeout(() => setCopiedLogs(false), 1800);
  };

  const handleSelectProfitPack = (pack: WorkshopProfitPack) => {
    const matched = allApkPaths.filter((p) => {
      const lower = p.toLowerCase();
      return pack.matchKeywords.some((kw) => lower.includes(kw.toLowerCase()));
    });

    if (matched.length === 0) {
      appendLog(
        'error',
        `${pack.title} : aucun APK correspondant trouvé dans Termux. Utilisez "Télécharger dans Termux" ci-dessous puis actualisez le pont.`
      );
      setShowScriptPackId(pack.id);
      return;
    }

    setSelectedApks(matched);
    appendLog(
      'success',
      `${pack.title} (${pack.priceDzd}) sélectionné : ${matched.length} APK coché(s). ${
        pack.includeStep1 ? "Pensez à lancer l'Étape 1 FR avant l'Étape 2." : ''
      }`
    );
  };

  const handleCopyPackScript = (packsList: WorkshopProfitPack[], scriptId: string, label: string) => {
    if (!canDownload || !assertAppDownloadPermission(label)) {
      const msg = getDownloadLockedMessage(label);
      setBridgeError(msg);
      appendLog('error', msg);
      onOpenLicenseModal?.();
      return;
    }
    const cmd = buildTermuxPackDownloadCommand(packsList);
    navigator.clipboard.writeText(cmd);
    setCopiedPackScriptId(scriptId);
    setShowScriptPackId(scriptId);
    appendLog(
      'info',
      `Commande Termux copiée pour "${label}". Collez-la dans Termux puis cliquez sur "Actualiser le pont".`
    );
    setTimeout(() => setCopiedPackScriptId((curr) => (curr === scriptId ? null : curr)), 2200);
  };

  return (
    <div className="space-y-6">
      {/* Header & Bridge Status */}
      <div className="p-5 sm:p-6 rounded-2xl bg-slate-900/90 border border-slate-800 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
        <div className="space-y-2">
          <div className="flex flex-wrap items-center gap-3 text-xs">
            <span
              className={`inline-flex items-center gap-2 px-3 py-1 rounded-lg font-bold border ${
                bridgeConnected
                  ? 'bg-emerald-950/70 border-emerald-500/50 text-emerald-300'
                  : 'bg-rose-950/70 border-rose-500/50 text-rose-300'
              }`}
            >
              {bridgeConnected ? (
                <Wifi className="w-4 h-4 text-emerald-400 shrink-0" />
              ) : (
                <WifiOff className="w-4 h-4 text-rose-400 shrink-0" />
              )}
              <span>
                {bridgeConnected ? 'Pont Termux Connecté' : 'Pont Termux Hors-Ligne'}
              </span>
            </span>

            <span className="text-slate-400 font-mono tabular-nums">
              {normalizedBaseUrl}
              {connectedTarget ? ` · Cible ADB : ${connectedTarget}` : ''}
            </span>
          </div>

          <h1 className="text-xl sm:text-2xl font-bold text-white tracking-tight">
            Déploiement Android Auto &amp; CarPlay Chinois
          </h1>
          <p className="text-sm text-slate-300 max-w-3xl leading-relaxed">
            Pilotez votre passerelle locale Termux sur{' '}
            <code className="text-cyan-300 font-mono">{DEFAULT_BRIDGE_URL}</code> pour scanner
            l&apos;autoradio en Wi-Fi, appliquer le débridage FR et déployer vos packs APK en
            quelques clics.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2 shrink-0">
          <input
            type="url"
            value={bridgeUrl}
            onChange={(e) => setBridgeUrl(e.target.value)}
            aria-label="Adresse du pont Termux local"
            className="px-3 py-2.5 rounded-xl bg-slate-950 border border-slate-700 text-xs font-mono text-cyan-300 w-52 focus:border-cyan-400 outline-none"
          />
          <button
            type="button"
            disabled={checkingBridge || busyAction !== null}
            onClick={() => void fetchBridgeState(false)}
            className="min-h-[42px] px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-50 border border-slate-700 text-xs font-semibold text-white flex items-center gap-2 whitespace-nowrap shrink-0 cursor-pointer transition-colors"
          >
            <RefreshCw className={`w-4 h-4 text-cyan-400 ${checkingBridge ? 'animate-spin' : ''}`} />
            <span>Actualiser le pont</span>
          </button>
          <button
            type="button"
            onClick={() => {
              navigator.clipboard.writeText(TERMUX_BRIDGE_8080_COMMAND);
              setCopiedBridge8080(true);
              setShowBridge8080Cmd(true);
              appendLog('info', 'Commande serveur Termux :8080 copiée. Collez-la dans Termux puis actualisez le pont.');
              setTimeout(() => setCopiedBridge8080(false), 2500);
            }}
            className="min-h-[42px] px-4 py-2 rounded-xl bg-cyan-500/15 hover:bg-cyan-500/25 border border-cyan-500/50 text-xs font-bold text-cyan-300 flex items-center gap-2 whitespace-nowrap shrink-0 cursor-pointer transition-colors"
          >
            {copiedBridge8080 ? (
              <Check className="w-4 h-4 text-emerald-400" />
            ) : (
              <Terminal className="w-4 h-4 text-cyan-400" />
            )}
            <span>{copiedBridge8080 ? 'Commande :8080 copiée !' : 'Activer Termux :8080'}</span>
          </button>
        </div>
      </div>

      {showBridge8080Cmd && (
        <div className="p-4 rounded-xl bg-slate-950 border border-cyan-500/40 space-y-2">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-semibold text-cyan-300">
              Collez cette commande dans Termux pour démarrer l&apos;écoute sur le port 8080 (ADB Wi-Fi + ~/autopro_packs) :
            </span>
            <button
              type="button"
              onClick={() => setShowBridge8080Cmd(false)}
              className="text-xs text-slate-400 hover:text-white cursor-pointer"
            >
              Fermer
            </button>
          </div>
          <pre className="max-h-48 overflow-auto text-[11px] font-mono text-slate-300 bg-slate-900/90 p-3 rounded-lg border border-slate-800 whitespace-pre-wrap break-all">
            {TERMUX_BRIDGE_8080_COMMAND}
          </pre>
        </div>
      )}

      {bridgeError && (
        <div className="p-4 rounded-xl bg-rose-950/60 border border-rose-500/50 text-rose-200 text-xs sm:text-sm flex items-start justify-between gap-3">
          <div className="flex items-start gap-2.5">
            <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
            <span>{bridgeError}</span>
          </div>
          <button
            type="button"
            onClick={() => {
              navigator.clipboard.writeText(TERMUX_BRIDGE_8080_COMMAND);
              setCopiedBridge8080(true);
              setShowBridge8080Cmd(true);
              setTimeout(() => setCopiedBridge8080(false), 2500);
            }}
            className="px-3 py-1.5 rounded-lg bg-rose-900/60 hover:bg-rose-800/70 border border-rose-400/40 text-xs font-bold text-white whitespace-nowrap shrink-0 cursor-pointer"
          >
            Copier script :8080
          </button>
        </div>
      )}

      {/* Top Controls Row: Wi-Fi Scan / Manual IP + Step 1 */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
        {/* Connection Panel */}
        <div className="lg:col-span-7 p-5 rounded-2xl bg-slate-900/90 border border-slate-800 space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
              <Search className="w-4 h-4 text-cyan-400" />
              <span>Connexion Autoradio (Wi-Fi ADB)</span>
            </h2>
            <span className="text-xs font-mono text-slate-400">
              {connectedTarget ? `Connecté : ${connectedTarget}` : 'Aucune IP ciblée'}
            </span>
          </div>

          <div className="flex flex-col sm:flex-row gap-3">
            <button
              type="button"
              disabled={busyAction !== null}
              onClick={handleScanWifi}
              className="min-h-[44px] px-4 py-2.5 rounded-xl bg-cyan-500 hover:bg-cyan-400 disabled:opacity-50 text-slate-950 font-bold text-xs sm:text-sm flex items-center justify-center gap-2 whitespace-nowrap shrink-0 cursor-pointer transition-colors"
            >
              <RefreshCw className={`w-4 h-4 ${busyAction === 'scan' ? 'animate-spin' : ''}`} />
              <span>Scan Auto Wi-Fi</span>
            </button>

            <form onSubmit={handleConnectIp} className="flex-1 flex flex-col sm:flex-row gap-2">
              <input
                type="text"
                value={manualIp}
                onChange={(e) => setManualIp(e.target.value)}
                placeholder="IP manuelle autoradio (ex: 192.168.43.100)"
                className="flex-1 min-h-[44px] px-3.5 py-2 rounded-xl bg-slate-950 border border-slate-700 text-xs sm:text-sm font-mono text-white placeholder:text-slate-500 focus:border-cyan-400 outline-none"
              />
              <button
                type="submit"
                disabled={busyAction !== null}
                className="min-h-[44px] px-4 py-2.5 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-50 border border-slate-600 text-xs sm:text-sm font-semibold text-white whitespace-nowrap shrink-0 cursor-pointer transition-colors"
              >
                {busyAction === 'connect' ? 'Connexion...' : 'Connecter IP'}
              </button>
            </form>
          </div>
        </div>

        {/* Step 1 Panel */}
        <div className="lg:col-span-5 p-5 rounded-2xl bg-slate-900/90 border border-slate-800 flex flex-col justify-between gap-4">
          <div className="space-y-1">
            <h2 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
              <Smartphone className="w-4 h-4 text-amber-400" />
              <span>Préparation Tablette Chinoise</span>
            </h2>
            <p className="text-xs text-slate-400 leading-relaxed">
              Débloque les installations APK tierces et applique les réglages de langue française
              via le pont Termux avant le déploiement.
            </p>
          </div>

          <button
            type="button"
            disabled={busyAction !== null}
            onClick={handleStep1}
            className="w-full min-h-[44px] px-4 py-2.5 rounded-xl bg-amber-500 hover:bg-amber-400 disabled:opacity-50 text-slate-950 font-bold text-xs sm:text-sm flex items-center justify-center gap-2 whitespace-nowrap cursor-pointer transition-colors"
          >
            {busyAction === 'step1' ? (
              <RefreshCw className="w-4 h-4 animate-spin" />
            ) : (
              <Play className="w-4 h-4" />
            )}
            <span>Étape 1 : Débridage &amp; Langue FR</span>
          </button>
        </div>
      </div>

      {/* Profitable Workshop Packs (0 DA license cost, 100% workshop margin) */}
      <div className="p-5 rounded-2xl bg-slate-900/90 border border-slate-800 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pb-3 border-b border-slate-800">
          <div>
            <h2 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
              <Layers className="w-4 h-4 text-emerald-400" />
              <span>Packs Atelier Prêts à Facturer (0 DA de licence · 100 % marge)</span>
            </h2>
            <p className="text-xs text-slate-400 mt-0.5">
              Cochez automatiquement un pack client ou téléchargez les APK officiels GitHub directement dans{' '}
              <code className="text-cyan-300 font-mono">~/autopro_packs</code> en 1 commande Termux.
            </p>
          </div>

          <button
            type="button"
            onClick={() =>
              handleCopyPackScript(
                WORKSHOP_PROFIT_PACKS,
                'all_packs',
                `Tous les ${WORKSHOP_PROFIT_PACKS.length} Packs Atelier`
              )
            }
            className={`min-h-[40px] px-4 py-2 rounded-xl font-bold text-xs flex items-center justify-center gap-2 whitespace-nowrap shrink-0 cursor-pointer transition-colors ${
              canDownload
                ? 'bg-emerald-500 hover:bg-emerald-400 text-slate-950'
                : 'bg-amber-950/80 hover:bg-amber-900/80 border border-amber-500/50 text-amber-200'
            }`}
          >
            {!canDownload ? (
              <Lock className="w-4 h-4 text-amber-400" />
            ) : copiedPackScriptId === 'all_packs' ? (
              <Check className="w-4 h-4" />
            ) : (
              <Download className="w-4 h-4" />
            )}
            <span>
              {!canDownload
                ? 'Débloquer Packs Termux (Pass Admin)'
                : copiedPackScriptId === 'all_packs'
                ? 'Commande Packs copiée !'
                : `Télécharger les ${WORKSHOP_PROFIT_PACKS.length} Packs dans Termux`}
            </span>
          </button>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {WORKSHOP_PROFIT_PACKS.map((pack) => {
            const matchedCount = allApkPaths.filter((p) => {
              const lower = p.toLowerCase();
              return pack.matchKeywords.some((kw) => lower.includes(kw.toLowerCase()));
            }).length;

            return (
              <div
                key={pack.id}
                className="p-4 rounded-xl bg-slate-950/80 border border-slate-800 flex flex-col justify-between gap-3"
              >
                <div className="space-y-2">
                  <div className="flex items-start justify-between gap-2">
                    <h3 className="text-sm font-bold text-white leading-snug">{pack.title}</h3>
                    <span
                      className={`px-2.5 py-1 rounded-lg text-[11px] font-bold border whitespace-nowrap shrink-0 ${pack.badgeColor}`}
                    >
                      {pack.priceDzd}
                    </span>
                  </div>
                  <p className="text-[11px] font-medium text-cyan-300">{pack.targetVehicles}</p>
                  <p className="text-xs text-slate-300 leading-relaxed">{pack.summary}</p>
                  <div className="p-2.5 rounded-lg bg-slate-900/90 border border-cyan-500/30 text-[11px] text-amber-200 leading-relaxed">
                    <strong className="text-cyan-300">Message Compatibilité :</strong>{' '}
                    {pack.compatibilityMessage}
                  </div>
                  <div className="text-[11px] font-mono text-slate-400 pt-1">
                    {matchedCount > 0 ? (
                      <span className="text-emerald-400">
                        ● {matchedCount} APK prêt(s) dans votre pont Termux
                      </span>
                    ) : (
                      <span>○ Non encore téléchargé dans ~/autopro_packs</span>
                    )}
                  </div>
                </div>

                <div className="flex flex-wrap gap-2 pt-2 border-t border-slate-800/80">
                  <button
                    type="button"
                    onClick={() => handleSelectProfitPack(pack)}
                    className="flex-1 min-h-[38px] px-3 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-xs font-semibold text-white whitespace-nowrap cursor-pointer transition-colors"
                  >
                    Sélectionner ce Pack
                  </button>
                  <button
                    type="button"
                    onClick={() => handleCopyPackScript([pack], pack.id, pack.title)}
                    className={`min-h-[38px] px-3 py-2 rounded-lg border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap cursor-pointer transition-colors ${
                      canDownload
                        ? 'bg-slate-900 hover:bg-slate-800 border-slate-700 text-cyan-300'
                        : 'bg-amber-950/60 hover:bg-amber-900/60 border-amber-500/40 text-amber-300'
                    }`}
                    title="Copier la commande Termux pour télécharger ce pack"
                  >
                    {!canDownload ? (
                      <Lock className="w-3.5 h-3.5 text-amber-400" />
                    ) : copiedPackScriptId === pack.id ? (
                      <Check className="w-3.5 h-3.5 text-emerald-400" />
                    ) : (
                      <Copy className="w-3.5 h-3.5" />
                    )}
                    <span>
                      {!canDownload ? 'Pass requis' : copiedPackScriptId === pack.id ? 'Copié' : 'Script Termux'}
                    </span>
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      if (!canDownload || !assertAppDownloadPermission(pack.title)) {
                        const msg = getDownloadLockedMessage(pack.title);
                        setBridgeError(msg);
                        appendLog('error', msg);
                        onOpenLicenseModal?.();
                        return;
                      }
                      downloadAdbWifiPackBat(pack, manualIp || connectedTarget || '');
                      appendLog('info', `Script ADB Sans Fil (.bat) téléchargé pour "${pack.title}".`);
                    }}
                    className={`min-h-[38px] px-3 py-2 rounded-lg border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap cursor-pointer transition-colors ${
                      canDownload
                        ? 'bg-slate-900 hover:bg-slate-800 border-emerald-500/40 text-emerald-300'
                        : 'bg-amber-950/60 hover:bg-amber-900/60 border-amber-500/40 text-amber-300'
                    }`}
                    title="Télécharger le script ADB Wi-Fi (.bat) pour installer ce pack"
                  >
                    {canDownload ? <Download className="w-3.5 h-3.5" /> : <Lock className="w-3.5 h-3.5 text-amber-400" />}
                    <span>ADB Wi-Fi .bat</span>
                  </button>
                </div>
              </div>
            );
          })}
        </div>

        {showScriptPackId && canDownload && (
          <div className="p-3.5 rounded-xl bg-slate-950 border border-cyan-500/30 space-y-2">
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-cyan-300">
                Collez cette commande dans Termux (télécharge les APK officiels GitHub dans ~/autopro_packs) :
              </span>
              <button
                type="button"
                onClick={() => setShowScriptPackId(null)}
                className="text-xs text-slate-400 hover:text-white cursor-pointer"
              >
                Fermer
              </button>
            </div>
            <pre className="max-h-40 overflow-auto text-[11px] font-mono text-slate-300 bg-slate-900/90 p-2.5 rounded-lg border border-slate-800 whitespace-pre-wrap break-all">
              {buildTermuxPackDownloadCommand(
                showScriptPackId === 'all_packs'
                  ? WORKSHOP_PROFIT_PACKS
                  : WORKSHOP_PROFIT_PACKS.filter((p) => p.id === showScriptPackId)
              )}
            </pre>
          </div>
        )}
      </div>

      {/* Main Split: APK Folders (Left) + Live JSON Terminal Logs (Right) */}
      <div className="grid grid-cols-1 xl:grid-cols-12 gap-5 items-stretch">
        {/* APK Folder Selection & Step 2 Deploy */}
        <div className="xl:col-span-7 p-5 rounded-2xl bg-slate-900/90 border border-slate-800 flex flex-col justify-between gap-4">
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3 pb-3 border-b border-slate-800">
              <div>
                <h2 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
                  <Package className="w-4 h-4 text-emerald-400" />
                  <span>Dossiers &amp; Fichiers APK (Packs Termux)</span>
                </h2>
                <p className="text-xs text-slate-400 font-mono tabular-nums mt-0.5">
                  {packGroups.length} dossier(s) · {allApkPaths.length} APK disponible(s) ·{' '}
                  {selectedApks.length} sélectionné(s)
                </p>
              </div>

              {allApkPaths.length > 0 && (
                <button
                  type="button"
                  onClick={toggleSelectAll}
                  className="px-3 py-1.5 rounded-lg bg-slate-950 hover:bg-slate-800 border border-slate-700 text-xs font-semibold text-slate-200 flex items-center gap-1.5 whitespace-nowrap cursor-pointer"
                >
                  {selectedApks.length === allApkPaths.length ? (
                    <CheckSquare className="w-3.5 h-3.5 text-cyan-400" />
                  ) : (
                    <Square className="w-3.5 h-3.5 text-slate-400" />
                  )}
                  <span>
                    {selectedApks.length === allApkPaths.length
                      ? 'Tout désélectionner'
                      : 'Tout sélectionner'}
                  </span>
                </button>
              )}
            </div>

            {checkingBridge && packGroups.length === 0 ? (
              <div className="py-10 text-center text-xs text-slate-400 flex items-center justify-center gap-2">
                <RefreshCw className="w-4 h-4 animate-spin text-cyan-400" />
                <span>Lecture des dossiers APK sur {normalizedBaseUrl}...</span>
              </div>
            ) : packGroups.length === 0 ? (
              <div className="py-10 px-4 rounded-xl bg-slate-950/70 border border-slate-800 text-center space-y-3">
                <FolderOpen className="w-8 h-8 text-slate-500 mx-auto" />
                <div className="space-y-1">
                  <p className="text-sm font-semibold text-slate-200">
                    Aucun dossier APK reçu du pont Termux
                  </p>
                  <p className="text-xs text-slate-400 max-w-md mx-auto">
                    Vérifiez que votre serveur local écoute sur{' '}
                    <code className="text-cyan-300 font-mono">{normalizedBaseUrl}</code> et retourne
                    vos dossiers dans <code className="text-cyan-300 font-mono">packs</code>.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => void fetchBridgeState(false)}
                  className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-xs font-semibold text-white cursor-pointer"
                >
                  Interroger à nouveau
                </button>
              </div>
            ) : (
              <div className="space-y-3 max-h-[460px] overflow-y-auto pr-1">
                {packGroups.map((group) => {
                  const groupSelectedCount = group.files.filter((f) =>
                    selectedApks.includes(f.path)
                  ).length;
                  const allGroupChecked =
                    group.files.length > 0 && groupSelectedCount === group.files.length;

                  return (
                    <div
                      key={group.folder}
                      className="rounded-xl bg-slate-950/80 border border-slate-800 overflow-hidden"
                    >
                      <div className="px-3.5 py-2.5 bg-slate-950 border-b border-slate-800/80 flex items-center justify-between gap-2">
                        <button
                          type="button"
                          onClick={() => toggleFolder(group)}
                          className="flex items-center gap-2 text-left text-xs sm:text-sm font-bold text-cyan-300 hover:text-cyan-200 cursor-pointer"
                        >
                          {allGroupChecked ? (
                            <CheckSquare className="w-4 h-4 text-cyan-400 shrink-0" />
                          ) : (
                            <Square className="w-4 h-4 text-slate-500 shrink-0" />
                          )}
                          <FolderOpen className="w-4 h-4 text-amber-400 shrink-0" />
                          <span className="truncate">{group.folder}</span>
                        </button>
                        <span className="text-xs font-mono tabular-nums text-slate-400 shrink-0">
                          {groupSelectedCount}/{group.files.length}
                        </span>
                      </div>

                      <div className="divide-y divide-slate-800/60">
                        {group.files.map((file) => {
                          const checked = selectedApks.includes(file.path);
                          return (
                            <label
                              key={file.id}
                              className="px-3.5 py-2.5 flex items-center justify-between gap-3 hover:bg-slate-900/60 cursor-pointer transition-colors"
                            >
                              <div className="flex items-center gap-2.5 min-w-0">
                                <input
                                  type="checkbox"
                                  checked={checked}
                                  onChange={() => toggleApkPath(file.path)}
                                  className="w-4 h-4 rounded accent-cyan-500 cursor-pointer shrink-0"
                                />
                                <span
                                  className={`text-xs font-mono truncate ${
                                    checked ? 'text-white font-semibold' : 'text-slate-300'
                                  }`}
                                >
                                  {file.name}
                                </span>
                              </div>
                              {checked && (
                                <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                              )}
                            </label>
                          );
                        })}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          <div className="pt-3 border-t border-slate-800 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <span className="text-xs font-mono tabular-nums text-slate-300">
              Sélection prête : <strong className="text-cyan-300">{selectedApks.length}</strong>{' '}
              fichier(s) APK
            </span>

            <button
              type="button"
              disabled={busyAction !== null || selectedApks.length === 0}
              onClick={handleStep2Install}
              className="min-h-[44px] px-5 py-2.5 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-50 text-slate-950 font-bold text-xs sm:text-sm flex items-center justify-center gap-2 whitespace-nowrap shrink-0 cursor-pointer transition-colors"
            >
              {busyAction === 'install' ? (
                <RefreshCw className="w-4 h-4 animate-spin" />
              ) : (
                <Play className="w-4 h-4" />
              )}
              <span>Étape 2 : Déployer la sélection ({selectedApks.length})</span>
            </button>
          </div>
        </div>

        {/* Live Logs Terminal */}
        <div className="xl:col-span-5 p-5 rounded-2xl bg-slate-900/90 border border-slate-800 flex flex-col justify-between gap-3">
          <div className="flex items-center justify-between gap-2 pb-3 border-b border-slate-800">
            <h2 className="text-sm sm:text-base font-bold text-white flex items-center gap-2">
              <Terminal className="w-4 h-4 text-cyan-400" />
              <span>Terminal de Logs en Direct</span>
            </h2>

            <div className="flex items-center gap-2 shrink-0">
              <button
                type="button"
                disabled={logs.length === 0}
                onClick={handleCopyLogs}
                className="px-2.5 py-1.5 rounded-lg bg-slate-950 hover:bg-slate-800 disabled:opacity-40 border border-slate-700 text-xs font-semibold text-slate-300 flex items-center gap-1 cursor-pointer"
              >
                {copiedLogs ? (
                  <>
                    <Check className="w-3.5 h-3.5 text-emerald-400" />
                    <span>Copié</span>
                  </>
                ) : (
                  <>
                    <Copy className="w-3.5 h-3.5" />
                    <span>Copier</span>
                  </>
                )}
              </button>
              <button
                type="button"
                disabled={logs.length === 0}
                onClick={() => setLogs([])}
                className="px-2.5 py-1.5 rounded-lg bg-slate-950 hover:bg-slate-800 disabled:opacity-40 border border-slate-700 text-xs font-semibold text-slate-300 flex items-center gap-1 cursor-pointer"
                title="Effacer les logs"
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Vider</span>
              </button>
            </div>
          </div>

          <div
            className="flex-1 min-h-[340px] max-h-[480px] overflow-y-auto rounded-xl bg-slate-950 border border-slate-800 p-3.5 font-mono text-xs tabular-nums space-y-1.5"
            role="log"
            aria-live="polite"
          >
            {logs.length === 0 ? (
              <p className="text-slate-500">
                En attente des réponses JSON <code className="text-slate-400">logs</code> du pont
                Termux...
              </p>
            ) : (
              logs.map((entry) => (
                <div key={entry.id} className="leading-relaxed break-words">
                  <span className="text-slate-500 mr-2">[{entry.timestamp}]</span>
                  <span
                    className={
                      entry.level === 'error'
                        ? 'text-rose-400'
                        : entry.level === 'success'
                        ? 'text-emerald-300'
                        : 'text-slate-200'
                    }
                  >
                    {entry.text}
                  </span>
                </div>
              ))
            )}
            <div ref={logsEndRef} />
          </div>
        </div>
      </div>
    </div>
  );
};
