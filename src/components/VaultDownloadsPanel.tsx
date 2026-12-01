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
} from 'lucide-react';
import {
  LicenseSession,
  SubscriberVaultPackage,
  VaultFileCategory,
  VaultPaidTier,
} from '../types/automotive';
import { apiFetch, apiUrl } from '../utils/apiBridge';
import { getAuthToken } from '../utils/authSession';
import { VaultSecurityLookup } from './VaultSecurityLookup';

interface VaultDownloadsPanelProps {
  licenseSession: LicenseSession;
  onOpenLicenseModal?: () => void;
}

interface Pack4ManifestApp {
  repo: string;
  label: string;
  fileName: string;
  sizeBytes?: number | null;
  version?: string | null;
  cachedInVault?: boolean;
  excludeFromZip?: boolean;
  officialReleasesUrl: string;
}

const PACK4_CLIENT_APPS_FALLBACK: Pack4ManifestApp[] = [
  { repo: 'lordnordic-debug/StradaOS', label: 'Strada OS Launcher', fileName: 'StradaOS.apk', officialReleasesUrl: 'https://github.com/lordnordic-debug/StradaOS/releases' },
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
  onOpenLicenseModal,
}) => {
  const isAdmin = Boolean(licenseSession.isAdmin);
  const isDemo = licenseSession.tier === 'demo';
  const isOpenSource = licenseSession.tier === 'open_source';
  const requiresPaidPass = (isDemo || isOpenSource) && !isAdmin;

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
  const [pack4ManifestApps, setPack4ManifestApps] = useState<Pack4ManifestApp[]>(
    PACK4_CLIENT_APPS_FALLBACK
  );
  const [showPack4IndividualList, setShowPack4IndividualList] = useState<boolean>(false);
  const [pack4BusyRepo, setPack4BusyRepo] = useState<string | null>(null);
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

  const fetchItems = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const endpoint = isAdmin ? '/api/admin/vault/items' : '/api/vault/items';
      const [itemsRes, pack4Res] = await Promise.all([
        apiFetch(endpoint),
        apiFetch('/api/vault/pack4-manifest').catch(() => null),
      ]);
      const data = await itemsRes.json();
      if (!itemsRes.ok || !data?.success) {
        throw new Error(data?.error || 'Impossible de charger le Coffre Téléchargements.');
      }
      setItems(Array.isArray(data.items) ? data.items : []);

      if (pack4Res && pack4Res.ok) {
        try {
          const p4Data = await pack4Res.json();
          if (p4Data?.success && Array.isArray(p4Data.items) && p4Data.items.length > 0) {
            setPack4ManifestApps(p4Data.items);
          }
        } catch {
          // Keep static fallback manifest quietly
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
  }, [fetchItems]);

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

    if (requiresPaidPass) {
      setErrorMsg(
        'Téléchargement bloqué : l’application est Open-Source gratuite, mais le téléchargement des APK et applications tierces nécessite un Pass à prix symbolique. Contactez Sofiane au 05 57 76 78 04.'
      );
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

  const PACK4_KEYWORDS = [
    '[pack4_strada_os]',
    'stradaos',
    'organicmaps',
    'osmand',
    'spotco.maps',
    'gmaps',
    'aurora.store',
    'spotube',
    'outertune',
    'smarttube',
    'jarvis',
    'shizuku',
    'alleq',
    'openeq',
    'elk-bledom',
    'wled',
    'qurankareem',
    'quran',
    'm3uandroid',
    'radiodroid',
  ];

  const pack4VaultItems = useMemo(() => {
    return items.filter((item) => {
      const itemActive = item.isActive ?? true;
      if (!itemActive && !isAdmin) return false;
      const hay = `${item.title} ${item.fileName} ${item.notes || ''}`.toLowerCase();
      return PACK4_KEYWORDS.some((kw) => hay.includes(kw));
    });
  }, [items, isAdmin]);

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
      const res = await apiFetch('/api/admin/vault/import-pack4', {
        method: 'POST',
        timeoutMs: 300_000,
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ allowedTiers }),
      });
      const data = await res.json();
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || 'Échec de l’importation Pack 4 dans le Coffre.');
      }
      await fetchItems();
      const imported = Number(data.importedCount || 0);
      const skipped = Number(data.skippedCount || 0);
      const failedCount = Array.isArray(data.failedRepos) ? data.failedRepos.length : 0;
      setStatusMsg(
        `Pack 4 Strada OS publié dans le Coffre : ${imported} nouvel(s) APK ajouté(s), ${skipped} déjà présent(s)${
          failedCount > 0 ? `, ${failedCount} en échec` : ''
        }. Vos clients avec Pass peuvent maintenant tout télécharger en 1 clic.`
      );
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur lors de la publication du Pack 4.');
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

  const handleDownloadPack4OneClick = async () => {
    setErrorMsg(null);
    setStatusMsg(null);
    if (requiresPaidPass) {
      setErrorMsg(
        'Téléchargement Pack 4 bloqué : activez un Pass à prix symbolique pour télécharger les 15 APK en 1 clic.'
      );
      onOpenLicenseModal?.();
      return;
    }

    setPack4BusyRepo('__ZIP__');
    try {
      const ticketRes = await apiFetch('/api/vault/pack4/create-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({}),
      });

      if (ticketRes.status === 403) {
        const errData = await ticketRes.json().catch(() => ({}));
        setErrorMsg(
          errData?.message ||
            errData?.error ||
            'Pass Téléchargement requis pour télécharger le Pack 4 Strada OS.'
        );
        onOpenLicenseModal?.();
        return;
      }

      if (ticketRes.ok) {
        const ticketData = await ticketRes.json();
        if (ticketData?.success && ticketData?.downloadPath) {
          triggerNativeBrowserDownload(
            apiUrl(ticketData.downloadPath),
            ticketData.fileName || 'Pack4_StradaOS_Complet.zip'
          );
          setStatusMsg(
            'Téléchargement de Pack4_StradaOS_Complet.zip (15 APK + Installer_ADB_WiFi_Pack4.bat) lancé dans votre navigateur ! Vérifiez la barre Téléchargements.'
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
          'Votre serveur distant n’a pas encore été redéployé avec le ZIP direct. Utilisez les 15 boutons individuels ci-dessous pour télécharger chaque APK immédiatement.'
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
          `Pack 4 Strada OS : ${downloadedOk}/${eligiblePack4Items.length} APK téléchargé(s) dans votre dossier Téléchargements !`
        );
      }
    } catch (err: any) {
      setErrorMsg(err?.message || 'Impossible de lancer le téléchargement du Pack 4.');
    } finally {
      setPack4BusyRepo(null);
    }
  };

  const handleDownloadPack4SingleApp = async (app: Pack4ManifestApp) => {
    setErrorMsg(null);
    setStatusMsg(null);
    if (requiresPaidPass) {
      setErrorMsg(
        `Téléchargement de "${app.label}" bloqué : activez un Pass à prix symbolique pour débloquer le Pack 4.`
      );
      onOpenLicenseModal?.();
      return;
    }

    setPack4BusyRepo(app.repo);
    try {
      const ticketRes = await apiFetch('/api/vault/pack4/create-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ repo: app.repo }),
      });

      if (ticketRes.status === 403) {
        const errData = await ticketRes.json().catch(() => ({}));
        setErrorMsg(errData?.message || errData?.error || 'Pass Téléchargement requis.');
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
              <span>Pass Téléchargement Apps Tiers (Prix Symbolique)</span>
            </div>
            <p className="text-xs text-slate-200 leading-relaxed max-w-2xl">
              Tous les modules de diagnostic et d&apos;atelier sont gratuits et ouverts. Pour télécharger directement
              les applications tierces (<strong>APK Android &amp; packs</strong>) hébergées ici, activez un{' '}
              <strong>Pass Téléchargement à prix symbolique</strong>.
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

      {/* PACK 4 · STRADA OS COMPLET (1-CLIC CLIENT & ADMIN) */}
      <div className="p-4 sm:p-5 rounded-2xl bg-gradient-to-r from-violet-950/60 via-slate-900/95 to-cyan-950/50 border border-violet-500/45 space-y-3 shadow-lg">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2 flex-wrap">
              <span className="px-2.5 py-0.5 rounded-full text-[10px] font-extrabold bg-violet-500/20 text-violet-300 border border-violet-500/40 flex items-center gap-1">
                <Sparkles className="w-3 h-3" />
                <span>Pack 4 Tout-en-Un · Strada OS</span>
              </span>
              <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-emerald-950/80 text-emerald-300 border border-emerald-500/40">
                {pack4ManifestApps.filter((a) => !a.excludeFromZip).length} APK + Carte Algérie prêts
              </span>
              {(isAdmin || pack4VaultItems.length > 0) && (
                <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-slate-950 text-cyan-300 border border-slate-700">
                  {pack4VaultItems.length}/18 en cache serveur
                </span>
              )}
            </div>
            <h2 className="text-sm sm:text-base font-extrabold text-white flex items-center gap-2">
              <Layers className="w-4 h-4 text-violet-400 shrink-0" />
              <span>Pack 4 · Strada OS + Google Maps + GPS Hors-Ligne Algérie + Spotify + YouTube + Jarvis + Equalizer + LED + Coran + Radio DZ</span>
            </h2>
            <p className="text-xs text-slate-300 leading-relaxed max-w-3xl">
              Télécharge tout le Pack 4 (<strong>{pack4ManifestApps.filter((a) => !a.excludeFromZip).length} APK dont Google Maps sans Play Services &amp; GPS Hors-Ligne Algérie + script ADB Wi-Fi</strong>) en{' '}
              <strong>1 seul fichier .ZIP</strong> directement dans votre dossier{' '}
              <code className="text-cyan-300">Téléchargements</code> — plus la carte Algérie hors-ligne OsmAnd (~289 Mo) accessible dans la liste.
            </p>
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
                    <span>Mettre en Cache ({pack4VaultItems.length}/18)</span>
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
            ) : requiresPaidPass ? (
              <button
                type="button"
                onClick={() => onOpenLicenseModal?.()}
                className="px-4 py-2.5 rounded-xl bg-amber-950/80 hover:bg-amber-900/80 border border-amber-500/50 text-amber-200 text-xs font-extrabold flex items-center gap-2 cursor-pointer"
              >
                <Lock className="w-4 h-4 text-amber-400" />
                <span>Débloquer Pack 4 (Pass Symbolique)</span>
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
                      Télécharger Pack 4 (.ZIP · {pack4ManifestApps.filter((a) => !a.excludeFromZip).length} APK en 1 Clic)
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
              <span>Choisir APK / Carte DZ ({pack4ManifestApps.length})</span>
              {showPack4IndividualList ? (
                <ChevronUp className="w-4 h-4 text-cyan-400" />
              ) : (
                <ChevronDown className="w-4 h-4 text-cyan-400" />
              )}
            </button>
          </div>
        </div>

        {showPack4IndividualList && (
          <div className="pt-3 border-t border-slate-800/80 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2.5">
            {pack4ManifestApps.map((app, index) => {
              const isBusy = pack4BusyRepo === app.repo;
              const isMapFile = Boolean(app.excludeFromZip);
              return (
                <div
                  key={app.repo}
                  className={`p-3 rounded-xl border flex items-center justify-between gap-2.5 ${
                    isMapFile
                      ? 'bg-emerald-950/35 border-emerald-500/45'
                      : 'bg-slate-950/85 border-slate-800'
                  }`}
                >
                  <div className="min-w-0 space-y-0.5">
                    <div className="flex items-center gap-1.5">
                      <span className="text-[10px] font-mono text-violet-300 font-bold">
                        #{String(index + 1).padStart(2, '0')}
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

                  {requiresPaidPass ? (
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
    </div>
  );
};
