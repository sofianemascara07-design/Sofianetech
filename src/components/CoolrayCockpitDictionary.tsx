import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Search,
  AlertTriangle,
  ExternalLink,
  Download,
  ShieldCheck,
  Car,
  FileSpreadsheet,
  Camera,
  Upload,
  Video,
  X,
  Sparkles,
  RefreshCw,
  Image as ImageIcon,
  Lock,
} from 'lucide-react';
import coolrayGlossaryRaw from '../data/coolrayGlossary.json';
import masterChineseDictRaw from '../data/masterChineseDict.json';
import { apiFetch } from '../utils/apiBridge';
import { LicenseSession } from '../types/automotive';
import {
  assertAppDownloadPermission,
  hasAppDownloadPermission,
} from '../utils/downloadPermission';

interface CoolrayCockpitDictionaryProps {
  licenseSession?: LicenseSession;
  downloadsRequirePermission?: boolean;
  onOpenLicenseModal?: () => void;
}

type CockpitEntryType = 'voyant' | 'message' | 'menu' | 'clim' | 'dico';
type CockpitLangKey = 'francais' | 'english' | 'arabe';

interface CoolrayEntry {
  type: CockpitEntryType;
  categorie: string;
  chinois: string;
  pinyin: string;
  francais: string;
  english: string;
  arabe: string;
  statut: string;
  notes: string;
}

interface MasterDictEntry {
  zh: string;
  fr: string;
}

interface PhotoDetectedItem {
  chinois: string;
  pinyin: string;
  francais: string;
  english: string;
  arabe: string;
  category?: string;
  severity?: string;
  advice?: string;
}

interface PhotoAnalysisResult {
  detectedItems: PhotoDetectedItem[];
  summaryFr: string;
  safetyUrgency: 'normal' | 'attention' | 'urgent';
  provider?: string;
}

const COOLRAY_COCKPIT_DATA = coolrayGlossaryRaw as CoolrayEntry[];
const MASTER_DICTIONARY_DATA: CoolrayEntry[] = (masterChineseDictRaw as MasterDictEntry[]).map((item) => ({
  type: 'dico',
  categorie: 'Menu Master',
  chinois: item.zh,
  pinyin: '',
  francais: item.fr,
  english: '',
  arabe: '',
  statut: 'Master',
  notes: '',
}));
const ALL_COCKPIT_AND_MASTER_DATA: CoolrayEntry[] = [...COOLRAY_COCKPIT_DATA, ...MASTER_DICTIONARY_DATA];

const TYPE_FILTERS: Array<{ key: 'all' | CockpitEntryType; label: string }> = [
  { key: 'all', label: `Tout Coolray (${COOLRAY_COCKPIT_DATA.length})` },
  { key: 'voyant', label: 'Voyants' },
  { key: 'message', label: 'Messages' },
  { key: 'menu', label: 'Écran central' },
  { key: 'clim', label: 'Climatisation' },
  { key: 'dico', label: `Menus Master (${MASTER_DICTIONARY_DATA.length})` },
];

const LANG_OPTIONS: Array<{ key: CockpitLangKey; label: string }> = [
  { key: 'francais', label: 'Français' },
  { key: 'english', label: 'English' },
  { key: 'arabe', label: 'العربية' },
];

function normalizeText(value: string): string {
  return (value || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();
}

async function compressImageFileToJpeg(file: Blob, maxSide = 1280, quality = 0.82): Promise<string> {
  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('Impossible de lire cette image.'));
      el.src = objectUrl;
    });

    const scale = Math.min(1, maxSide / Math.max(img.width || 1, img.height || 1));
    const targetW = Math.max(1, Math.round((img.width || 640) * scale));
    const targetH = Math.max(1, Math.round((img.height || 480) * scale));

    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Canvas indisponible pour traiter la photo.');
    ctx.drawImage(img, 0, 0, targetW, targetH);
    return canvas.toDataURL('image/jpeg', quality);
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

export const CoolrayCockpitDictionary: React.FC<CoolrayCockpitDictionaryProps> = ({
  licenseSession,
  downloadsRequirePermission = true,
  onOpenLicenseModal,
}) => {
  const canDownload = hasAppDownloadPermission(licenseSession, downloadsRequirePermission);
  const [downloadNotice, setDownloadNotice] = useState<string | null>(null);
  const [busyDownloadFile, setBusyDownloadFile] = useState<string | null>(null);

  const [query, setQuery] = useState('');
  const [typeFilter, setTypeFilter] = useState<'all' | CockpitEntryType>('all');
  const [primaryLang, setPrimaryLang] = useState<CockpitLangKey>('francais');
  const [visibleLimit, setVisibleLimit] = useState(80);

  // Caméra & Transfert Photo states
  const [isDragOver, setIsDragOver] = useState(false);
  const [isCameraOpen, setIsCameraOpen] = useState(false);
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [photoPreviewUrl, setPhotoPreviewUrl] = useState<string | null>(null);
  const [isAnalyzingPhoto, setIsAnalyzingPhoto] = useState(false);
  const [photoError, setPhotoError] = useState<string | null>(null);
  const [photoResult, setPhotoResult] = useState<PhotoAnalysisResult | null>(null);

  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);

  const stopCameraStream = () => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setIsCameraOpen(false);
  };

  useEffect(() => {
    return () => {
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((track) => track.stop());
      }
    };
  }, []);

  const handleProtectedDownload = async (fileName: string) => {
    setDownloadNotice(null);
    if (!canDownload || !assertAppDownloadPermission(fileName)) {
      setDownloadNotice(
        `Téléchargement de « ${fileName} » bloqué : la traduction cockpit reste ouverte, mais aucun fichier ne peut être téléchargé sans la permission de l'administrateur.`
      );
      onOpenLicenseModal?.();
      return;
    }

    setBusyDownloadFile(fileName);
    try {
      const res = await apiFetch(`/api/downloads/coolray/${encodeURIComponent(fileName)}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({}),
      });
      if (!res.ok) {
        const errData = await res.json().catch(() => ({}));
        setDownloadNotice(errData?.error || 'Téléchargement refusé par le serveur.');
        if (res.status === 401 || res.status === 403) {
          onOpenLicenseModal?.();
        }
        return;
      }
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = fileName;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(url), 1500);
    } catch {
      setDownloadNotice('Erreur réseau lors du téléchargement protégé.');
    } finally {
      setBusyDownloadFile(null);
    }
  };

  const analyzeDataUrl = async (dataUrl: string) => {
    setPhotoPreviewUrl(dataUrl);
    setPhotoError(null);
    setPhotoResult(null);
    setIsAnalyzingPhoto(true);

    try {
      let res: Response | null = null;
      let data: any = {};
      for (let attempt = 0; attempt < 3; attempt++) {
        res = await apiFetch('/api/translate/cockpit-photo', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            imageBase64: dataUrl,
            mimeType: 'image/jpeg',
            vehicleHint: 'Geely Coolray / Cockpit & Écran Chinois',
          }),
          timeoutMs: 42000,
        });
        data = await res.json().catch(() => ({}));
        if (
          res.ok ||
          ![429, 502, 503, 504].includes(res.status) ||
          /non configurée|indisponible/i.test(data?.error || '')
        ) {
          break;
        }
        if (attempt < 2) {
          await new Promise((r) => setTimeout(r, 1500 * (attempt + 1)));
        }
      }

      if (!res || !res.ok) {
        const rawErr = String(data?.error || '');
        if (/^\s*[{\[]/.test(rawErr) || /UNAVAILABLE|high demand/i.test(rawErr)) {
          throw new Error('Service de lecture photo très sollicité. Réessayez dans quelques secondes.');
        }
        throw new Error(rawErr || `Erreur serveur (${res?.status || 503})`);
      }

      setPhotoResult({
        detectedItems: Array.isArray(data?.detectedItems) ? data.detectedItems : [],
        summaryFr: data?.summaryFr || 'Analyse terminée.',
        safetyUrgency: data?.safetyUrgency || 'normal',
        provider: data?.provider,
      });
    } catch (err: any) {
      setPhotoError(
        err?.message || 'Impossible d’analyser la photo pour le moment. Vérifiez la connexion ou utilisez le glossaire ci-dessous.'
      );
    } finally {
      setIsAnalyzingPhoto(false);
    }
  };

  const handleImageFile = async (file: File | undefined | null) => {
    if (!file) return;
    if (!file.type.startsWith('image/')) {
      setPhotoError('Veuillez sélectionner une image (JPEG, PNG ou WebP).');
      return;
    }
    try {
      const compressed = await compressImageFileToJpeg(file);
      await analyzeDataUrl(compressed);
    } catch (err: any) {
      setPhotoError(err?.message || 'Erreur lors de la lecture de la photo.');
    }
  };

  const handleOpenLiveCamera = async () => {
    setCameraError(null);
    setPhotoError(null);

    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      setCameraError('Caméra en direct indisponible sur ce navigateur. Utilisez le bouton « Appareil Photo Smartphone ».');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } },
        audio: false,
      });
      streamRef.current = stream;
      setIsCameraOpen(true);
      requestAnimationFrame(() => {
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          void videoRef.current.play().catch(() => {});
        }
      });
    } catch {
      setCameraError(
        'Accès caméra bloqué ou refusé. Autorisez la caméra ou utilisez le bouton « Appareil Photo Smartphone ».'
      );
    }
  };

  const handleCaptureLiveFrame = async () => {
    const video = videoRef.current;
    if (!video || !video.videoWidth || !video.videoHeight) {
      setCameraError('Flux caméra en cours d’initialisation, réessayez dans 1 seconde.');
      return;
    }

    const scale = Math.min(1, 1280 / Math.max(video.videoWidth, video.videoHeight));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(video.videoWidth * scale));
    canvas.height = Math.max(1, Math.round(video.videoHeight * scale));
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    const jpegUrl = canvas.toDataURL('image/jpeg', 0.84);
    stopCameraStream();
    await analyzeDataUrl(jpegUrl);
  };

  const filteredEntries = useMemo(() => {
    const q = normalizeText(query.trim());
    return ALL_COCKPIT_AND_MASTER_DATA.filter((entry) => {
      if (typeFilter === 'dico') {
        if (entry.type !== 'dico') return false;
      } else if (typeFilter === 'all') {
        if (entry.type === 'dico' && q.length < 2) return false;
      } else if (entry.type !== typeFilter) {
        return false;
      }

      if (!q) return true;
      const haystack = normalizeText(
        [
          entry.chinois,
          entry.pinyin,
          entry.francais,
          entry.english,
          entry.arabe,
          entry.categorie,
          entry.notes,
        ].join(' ')
      );
      return haystack.includes(q);
    });
  }, [query, typeFilter]);

  const displayedEntries = useMemo(
    () => filteredEntries.slice(0, visibleLimit),
    [filteredEntries, visibleLimit]
  );

  const getBorderClass = (entry: CoolrayEntry) => {
    if (entry.type === 'voyant') {
      if (entry.categorie === 'Rouge') return 'border-l-rose-500';
      if (entry.categorie === 'Orange') return 'border-l-amber-400';
      if (entry.categorie === 'Vert') return 'border-l-emerald-400';
    }
    if (entry.type === 'dico') return 'border-l-cyan-400';
    if (entry.type === 'menu') return 'border-l-cyan-500';
    if (entry.type === 'clim') return 'border-l-sky-400';
    return 'border-l-slate-600';
  };

  const getSeverityBorder = (severity?: string) => {
    const s = (severity || '').toLowerCase();
    if (s.includes('rouge')) return 'border-l-rose-500';
    if (s.includes('orange')) return 'border-l-amber-400';
    if (s.includes('vert')) return 'border-l-emerald-400';
    return 'border-l-cyan-400';
  };

  return (
    <div className="p-4 sm:p-5 rounded-2xl bg-slate-900/75 border border-amber-500/35 space-y-4 shadow-lg">
      {/* En-tête + Badges de vérification & liens PWA / Excel / CSV */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 pb-3 border-b border-slate-800">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <Car className="w-5 h-5 text-amber-400 shrink-0" />
            <h2 className="text-base sm:text-lg font-extrabold text-white">
              Cockpit Coolray : Traducteur Chinois (Photo, Caméra &amp; Glossaire)
            </h2>
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-emerald-500/15 border border-emerald-500/40 text-[10px] font-bold text-emerald-300">
              <ShieldCheck className="w-3 h-3" />
              PWA Vérifiée · {COOLRAY_COCKPIT_DATA.length} Coolray + {MASTER_DICTIONARY_DATA.length} Master
            </span>
          </div>
          <p className="text-xs text-slate-400">
            Prenez une photo du compteur/écran chinois ou recherchez hors-ligne dans les {COOLRAY_COCKPIT_DATA.length} fiches Coolray et les {MASTER_DICTIONARY_DATA.length} menus Master APK/système.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2 shrink-0">
          <a
            href="/cockpit-coolray/index.html"
            target="_blank"
            rel="noopener noreferrer"
            className="px-3.5 py-2 rounded-xl bg-amber-500 hover:bg-amber-400 text-slate-950 font-extrabold text-xs flex items-center gap-1.5 transition-colors shadow-sm"
          >
            <ExternalLink className="w-3.5 h-3.5" />
            <span>Ouvrir App PWA Mobile</span>
          </a>

          <button
            type="button"
            disabled={busyDownloadFile === 'Glossaire_Coolray_cockpit.xlsx'}
            onClick={() => void handleProtectedDownload('Glossaire_Coolray_cockpit.xlsx')}
            className={`px-3 py-2 rounded-xl border font-bold text-xs flex items-center gap-1.5 transition-colors cursor-pointer ${
              canDownload
                ? 'bg-emerald-950/60 hover:bg-emerald-900/60 border-emerald-500/40 text-emerald-300'
                : 'bg-slate-900 border-amber-500/40 text-amber-300 hover:bg-slate-800'
            }`}
          >
            {canDownload ? <FileSpreadsheet className="w-3.5 h-3.5" /> : <Lock className="w-3.5 h-3.5" />}
            <span>Excel</span>
          </button>

          <button
            type="button"
            disabled={busyDownloadFile === 'Glossaire_Coolray_cockpit.csv'}
            onClick={() => void handleProtectedDownload('Glossaire_Coolray_cockpit.csv')}
            className={`px-3 py-2 rounded-xl border font-bold text-xs flex items-center gap-1.5 transition-colors cursor-pointer ${
              canDownload
                ? 'bg-slate-800 hover:bg-slate-700 border-slate-700 text-slate-200'
                : 'bg-slate-900 border-amber-500/40 text-amber-300 hover:bg-slate-800'
            }`}
          >
            {canDownload ? <Download className="w-3.5 h-3.5 text-cyan-400" /> : <Lock className="w-3.5 h-3.5" />}
            <span>CSV</span>
          </button>

          <button
            type="button"
            disabled={busyDownloadFile === 'Cockpit-Coolray-PWA.zip'}
            onClick={() => void handleProtectedDownload('Cockpit-Coolray-PWA.zip')}
            className={`px-3 py-2 rounded-xl border font-bold text-xs flex items-center gap-1.5 transition-colors cursor-pointer ${
              canDownload
                ? 'bg-slate-800 hover:bg-slate-700 border-slate-700 text-slate-200'
                : 'bg-slate-900 border-amber-500/40 text-amber-300 hover:bg-slate-800'
            }`}
          >
            {canDownload ? <Download className="w-3.5 h-3.5 text-amber-400" /> : <Lock className="w-3.5 h-3.5" />}
            <span>.ZIP</span>
          </button>
        </div>
      </div>

      {downloadNotice && (
        <div className="p-3 rounded-xl bg-amber-950/45 border border-amber-500/45 text-xs text-amber-200 flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Lock className="w-4 h-4 text-amber-400 shrink-0" />
            <span>{downloadNotice}</span>
          </div>
          {onOpenLicenseModal && (
            <button
              type="button"
              onClick={onOpenLicenseModal}
              className="px-3 py-1 rounded-lg bg-amber-500 hover:bg-amber-400 text-slate-950 font-bold text-[11px] shrink-0 cursor-pointer"
            >
              Clé Pass / Admin
            </button>
          )}
        </div>
      )}

      {/* Fenêtre Caméra & Transfert de Photo Cockpit */}
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setIsDragOver(true);
        }}
        onDragLeave={() => setIsDragOver(false)}
        onDrop={(e) => {
          e.preventDefault();
          setIsDragOver(false);
          const dropped = e.dataTransfer.files?.[0];
          void handleImageFile(dropped);
        }}
        className={`p-4 rounded-xl border-2 border-dashed transition-colors space-y-3 ${
          isDragOver
            ? 'border-amber-400 bg-amber-950/25'
            : 'border-cyan-500/40 bg-slate-950/75'
        }`}
      >
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
          <div className="space-y-0.5">
            <div className="text-xs sm:text-sm font-extrabold text-cyan-300 flex items-center gap-2">
              <Camera className="w-4 h-4 text-amber-400 shrink-0" />
              <span>Fenêtre Photo &amp; Caméra Cockpit Chinois (Smartphone / Tablette)</span>
            </div>
            <p className="text-[11px] text-slate-400">
              Filmez un voyant/menu chinois ou déposez ici une photo reçue de votre client pour lecture &amp; traduction immédiate (FR / EN / AR).
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            <label className="px-3.5 py-2 rounded-xl bg-amber-500 hover:bg-amber-400 text-slate-950 font-extrabold text-xs flex items-center gap-1.5 cursor-pointer transition-colors shadow-sm">
              <Camera className="w-4 h-4" />
              <span>Appareil Photo Smartphone</span>
              <input
                type="file"
                accept="image/*"
                capture="environment"
                className="hidden"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  e.target.value = '';
                  void handleImageFile(file);
                }}
              />
            </label>

            <button
              type="button"
              onClick={() => (isCameraOpen ? stopCameraStream() : void handleOpenLiveCamera())}
              className={`px-3.5 py-2 rounded-xl border text-xs font-bold flex items-center gap-1.5 cursor-pointer transition-colors ${
                isCameraOpen
                  ? 'bg-rose-600/25 border-rose-500 text-rose-200 hover:bg-rose-600/35'
                  : 'bg-cyan-500/15 border-cyan-500/50 text-cyan-200 hover:bg-cyan-500/25'
              }`}
            >
              <Video className="w-4 h-4" />
              <span>{isCameraOpen ? 'Fermer Caméra' : 'Caméra Live'}</span>
            </button>

            <label className="px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-200 font-bold text-xs flex items-center gap-1.5 cursor-pointer transition-colors">
              <Upload className="w-4 h-4 text-emerald-400" />
              <span>Transférer Photo</span>
              <input
                type="file"
                accept="image/*"
                className="hidden"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  e.target.value = '';
                  void handleImageFile(file);
                }}
              />
            </label>
          </div>
        </div>

        {/* Viseur Caméra Live WebRTC */}
        {isCameraOpen && (
          <div className="p-3 rounded-xl bg-black/80 border border-cyan-500/50 space-y-3">
            <video
              ref={videoRef}
              autoPlay
              playsInline
              muted
              className="w-full max-h-[320px] rounded-lg object-cover bg-slate-950"
            />
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-[11px] text-slate-300">
                Cadrez nettement le texte chinois du compteur ou de l&apos;écran central.
              </span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => void handleCaptureLiveFrame()}
                  className="px-4 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-extrabold text-xs flex items-center gap-1.5 cursor-pointer"
                >
                  <Camera className="w-4 h-4" />
                  <span>Capturer &amp; Traduire</span>
                </button>
                <button
                  type="button"
                  onClick={stopCameraStream}
                  className="px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-bold cursor-pointer"
                >
                  Annuler
                </button>
              </div>
            </div>
          </div>
        )}

        {cameraError && (
          <div className="p-2.5 rounded-lg bg-amber-950/50 border border-amber-500/40 text-xs text-amber-200">
            {cameraError}
          </div>
        )}

        {/* Aperçu Photo & Résultat Lecture IA */}
        {(photoPreviewUrl || isAnalyzingPhoto || photoError || photoResult) && (
          <div className="pt-2 border-t border-slate-800/90 space-y-3">
            <div className="flex flex-col sm:flex-row gap-3 items-start">
              {photoPreviewUrl && (
                <div className="relative shrink-0">
                  <img
                    src={photoPreviewUrl}
                    alt="Photo cockpit transférée"
                    className="w-36 h-24 object-cover rounded-lg border border-slate-700"
                  />
                  <button
                    type="button"
                    onClick={() => {
                      setPhotoPreviewUrl(null);
                      setPhotoResult(null);
                      setPhotoError(null);
                    }}
                    title="Effacer la photo"
                    className="absolute -top-2 -right-2 w-6 h-6 rounded-full bg-slate-900 border border-slate-600 text-slate-200 hover:bg-rose-600 flex items-center justify-center cursor-pointer"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}

              <div className="flex-1 min-w-0 space-y-2 w-full">
                {isAnalyzingPhoto && (
                  <div className="p-3 rounded-xl bg-cyan-950/40 border border-cyan-500/40 text-xs text-cyan-200 flex items-center gap-2">
                    <RefreshCw className="w-4 h-4 animate-spin text-cyan-400 shrink-0" />
                    <span>Lecture des caractères chinois sur la photo et traduction en cours...</span>
                  </div>
                )}

                {photoError && (
                  <div className="p-3 rounded-xl bg-rose-950/40 border border-rose-500/40 text-xs text-rose-200 flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-start gap-2">
                      <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
                      <span>{photoError}</span>
                    </div>
                    {photoPreviewUrl && (
                      <button
                        type="button"
                        onClick={() => void analyzeDataUrl(photoPreviewUrl)}
                        className="px-2.5 py-1 rounded-lg bg-slate-900 border border-slate-700 text-[11px] font-bold text-cyan-300 hover:border-cyan-400 cursor-pointer"
                      >
                        Réessayer
                      </button>
                    )}
                  </div>
                )}

                {photoResult && (
                  <div className="space-y-2.5">
                    <div
                      className={`p-3 rounded-xl border text-xs flex flex-wrap items-center justify-between gap-2 ${
                        photoResult.safetyUrgency === 'urgent'
                          ? 'bg-rose-950/50 border-rose-500/60 text-rose-200'
                          : photoResult.safetyUrgency === 'attention'
                            ? 'bg-amber-950/50 border-amber-500/60 text-amber-200'
                            : 'bg-emerald-950/40 border-emerald-500/40 text-emerald-200'
                      }`}
                    >
                      <div className="flex items-center gap-2 font-semibold">
                        <Sparkles className="w-4 h-4 shrink-0" />
                        <span>{photoResult.summaryFr}</span>
                      </div>
                      {photoPreviewUrl && (
                        <button
                          type="button"
                          onClick={() => void analyzeDataUrl(photoPreviewUrl)}
                          className="px-2.5 py-1 rounded-lg bg-slate-900/80 border border-slate-700 text-[11px] text-slate-200 hover:border-cyan-400 cursor-pointer flex items-center gap-1"
                        >
                          <ImageIcon className="w-3 h-3" />
                          <span>Relancer l&apos;analyse</span>
                        </button>
                      )}
                    </div>

                    {photoResult.detectedItems.length > 0 && (
                      <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                        {photoResult.detectedItems.map((item, idx) => (
                          <div
                            key={`${item.chinois}-${idx}`}
                            className={`p-3 rounded-xl bg-slate-900/95 border border-slate-700 border-l-4 ${getSeverityBorder(
                              item.severity
                            )} space-y-1.5`}
                          >
                            <div className="flex items-start justify-between gap-2">
                              <div>
                                <div className="text-base font-extrabold text-white" lang="zh">
                                  {item.chinois}
                                </div>
                                {item.pinyin && (
                                  <div className="text-[11px] font-mono text-slate-400">{item.pinyin}</div>
                                )}
                              </div>
                              <span className="px-2 py-0.5 rounded bg-slate-950 border border-slate-700 text-[10px] font-bold text-slate-300 shrink-0">
                                {item.severity || item.category || 'Info'}
                              </span>
                            </div>

                            <div className="text-sm font-bold text-amber-300">{item.francais}</div>
                            {item.english && <div className="text-xs text-slate-400">{item.english}</div>}
                            {item.arabe && (
                              <div dir="rtl" lang="ar" className="text-xs text-slate-300 text-right">
                                {item.arabe}
                              </div>
                            )}

                            {item.advice && (
                              <div className="text-[11px] text-cyan-200/90 pt-1 border-t border-slate-800">
                                {item.advice}
                              </div>
                            )}

                            <button
                              type="button"
                              onClick={() => setQuery(item.chinois || item.francais)}
                              className="mt-1 px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-[10px] font-bold text-cyan-300 cursor-pointer"
                            >
                              Chercher dans le glossaire
                            </button>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Barre de recherche & filtres */}
      <div className="space-y-2.5">
        <div className="relative">
          <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="search"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              setVisibleLimit(80);
            }}
            placeholder="Ex : huile, airbag, 安全气囊, 360, ventilation, ADB, Flyme, TBox..."
            aria-label="Rechercher un voyant, menu ou climatisation Coolray"
            className="w-full pl-10 pr-4 py-3 rounded-xl bg-slate-950 border border-slate-700 focus:border-amber-400 outline-none text-sm text-white placeholder:text-slate-500"
          />
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Filtrer par catégorie">
            {TYPE_FILTERS.map((f) => {
              const active = typeFilter === f.key;
              return (
                <button
                  key={f.key}
                  type="button"
                  onClick={() => {
                    setTypeFilter(f.key);
                    setVisibleLimit(80);
                  }}
                  className={`px-3.5 py-1.5 rounded-xl text-xs font-bold border transition-colors cursor-pointer ${
                    active
                      ? 'bg-amber-500 border-amber-400 text-slate-950'
                      : 'bg-slate-950 border-slate-700 text-slate-300 hover:border-slate-500'
                  }`}
                >
                  {f.label}
                </button>
              );
            })}
          </div>

          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Langue principale">
            {LANG_OPTIONS.map((l) => {
              const active = primaryLang === l.key;
              return (
                <button
                  key={l.key}
                  type="button"
                  onClick={() => setPrimaryLang(l.key)}
                  className={`px-3.5 py-1.5 rounded-xl text-xs font-bold border transition-colors cursor-pointer ${
                    active
                      ? 'bg-cyan-500 border-cyan-400 text-slate-950'
                      : 'bg-slate-950 border-slate-700 text-slate-300 hover:border-slate-500'
                  }`}
                >
                  {l.label}
                </button>
              );
            })}
          </div>
        </div>
      </div>

      <div className="text-[11px] font-semibold text-slate-400">
        {filteredEntries.length} résultat{filteredEntries.length > 1 ? 's' : ''}
        {filteredEntries.length > displayedEntries.length ? ` (${displayedEntries.length} affichés)` : ''}
        {' · '}
        Base : {ALL_COCKPIT_AND_MASTER_DATA.length} entrées (Coolray + Master)
      </div>

      {/* Grille des cartes */}
      {filteredEntries.length === 0 ? (
        <div className="p-6 text-center rounded-xl bg-slate-950/60 border border-slate-800 text-xs text-slate-400">
          Aucun résultat. Essayez un autre mot-clé, le pinyin ou prenez une photo ci-dessus.
        </div>
      ) : (
        <div className="space-y-3">
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3 max-h-[540px] overflow-y-auto pr-1">
            {displayedEntries.map((entry, idx) => {
              const isMaster = entry.type === 'dico';
              const effectiveMainLang: CockpitLangKey = isMaster ? 'francais' : primaryLang;
              const otherLangs = isMaster ? [] : LANG_OPTIONS.filter((l) => l.key !== effectiveMainLang);
              const mainText = entry[effectiveMainLang];
              const isMainRtl = effectiveMainLang === 'arabe';

              return (
                <article
                  key={`${entry.type}-${entry.chinois}-${idx}`}
                  className={`p-3.5 rounded-xl bg-slate-950/90 border border-slate-800 border-l-4 ${getBorderClass(
                    entry
                  )} space-y-2`}
                >
                  <div>
                    <div className="text-lg font-extrabold text-white break-words" lang="zh">
                      {entry.chinois}
                    </div>
                    {entry.pinyin && <div className="text-xs text-slate-400 font-mono">{entry.pinyin}</div>}
                  </div>

                  <div
                    dir={isMainRtl ? 'rtl' : 'ltr'}
                    lang={isMainRtl ? 'ar' : undefined}
                    className={`text-sm font-bold text-amber-300 ${isMainRtl ? 'text-right text-base' : ''}`}
                  >
                    {mainText}
                  </div>

                  {otherLangs.length > 0 && (
                    <div className="space-y-0.5 text-xs text-slate-400">
                      {otherLangs.map((lang) => (
                        <div
                          key={lang.key}
                          dir={lang.key === 'arabe' ? 'rtl' : 'ltr'}
                          lang={lang.key === 'arabe' ? 'ar' : undefined}
                          className={lang.key === 'arabe' ? 'text-right' : ''}
                        >
                          {entry[lang.key]}
                        </div>
                      ))}
                    </div>
                  )}

                  <div className="flex flex-wrap items-center gap-1.5 pt-1 text-[10px]">
                    <span className="px-2 py-0.5 rounded bg-slate-900 border border-slate-700 text-slate-300 font-semibold">
                      {entry.type === 'voyant'
                        ? `Voyant ${entry.categorie.toLowerCase()}`
                        : entry.categorie}
                    </span>
                    {entry.statut === 'À vérifier' && (
                      <span className="px-2 py-0.5 rounded bg-amber-950/60 border border-amber-500/50 text-amber-300 font-bold">
                        À vérifier
                      </span>
                    )}
                    {entry.notes && <span className="text-slate-400">{entry.notes}</span>}
                  </div>
                </article>
              );
            })}
          </div>

          {filteredEntries.length > displayedEntries.length && (
            <button
              type="button"
              onClick={() => setVisibleLimit((prev) => prev + 100)}
              className="w-full py-2.5 rounded-xl bg-slate-800 hover:bg-slate-700 border border-cyan-500/40 text-xs font-bold text-cyan-300 cursor-pointer transition-colors"
            >
              Afficher +100 résultats ({filteredEntries.length - displayedEntries.length} restants)
            </button>
          )}
        </div>
      )}

      <div className="p-3 rounded-xl bg-slate-950/70 border border-slate-800 text-[11px] text-slate-400 flex items-start gap-2">
        <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0 mt-0.5" />
        <span>
          Aide à la lecture uniquement. Pour un voyant rouge, arrêtez-vous en lieu sûr et consultez le manuel ou un garage. Les entrées marquées « À vérifier » sont à confirmer selon l&apos;année/version du Coolray.
        </span>
      </div>
    </div>
  );
};
