import React, { useCallback, useEffect, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  KeyRound,
  Laptop,
  Lock,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Smartphone,
  Terminal,
  ArrowRight,
} from 'lucide-react';
import { apiFetch, apiUrl } from '../utils/apiBridge';

interface VariantStatus {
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

interface StudioStatusResponse {
  success: boolean;
  enabled: boolean;
  canDownload: boolean;
  keyCheck: {
    valid: boolean;
    message: string;
    clientName?: string;
    tier?: string;
    maskedKey?: string;
  } | null;
  variants: Record<'win64-pack' | 'win64-exe' | 'linux' | 'termux' | 'android-apk', VariantStatus>;
}

interface FlashStudioClientPortalProps {
  flashKey: string;
  onContinueToApp: () => void;
}

export const FlashStudioClientPortal: React.FC<FlashStudioClientPortalProps> = ({
  flashKey,
  onContinueToApp,
}) => {
  const [loading, setLoading] = useState(true);
  const [status, setStatus] = useState<StudioStatusResponse | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [copiedKey, setCopiedKey] = useState(false);
  const [busyVariant, setBusyVariant] = useState<string | null>(null);

  const loadStatus = useCallback(async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const res = await apiFetch(
        `/api/vault/cockpit-studio/status?key=${encodeURIComponent(flashKey)}&_ts=${Date.now()}`,
        { cache: 'no-store' }
      );
      const data = await res.json();
      setStatus(data);
      if (!res.ok) {
        setErrorMsg(data?.error || 'Impossible de vérifier votre lien de téléchargement.');
      }
    } catch {
      setErrorMsg('Serveur AutoPro DZ momentannément indisponible. Réessayez dans quelques secondes.');
    } finally {
      setLoading(false);
    }
  }, [flashKey]);

  useEffect(() => {
    void loadStatus();
  }, [loadStatus]);

  const handleCopyKey = () => {
    void navigator.clipboard.writeText(flashKey).catch(() => {});
    setCopiedKey(true);
    setTimeout(() => setCopiedKey(false), 1800);
  };

  const handleDownload = async (variant: 'win64-pack' | 'win64-exe' | 'termux' | 'linux' | 'android-apk', fallbackName: string) => {
    setBusyVariant(variant);
    setErrorMsg(null);
    try {
      const endpoint = `/api/vault/cockpit-studio/download?variant=${encodeURIComponent(
        variant
      )}&key=${encodeURIComponent(flashKey)}&_ts=${Date.now()}`;
      const res = await fetch(apiUrl(endpoint), { cache: 'no-store' });
      if (!res.ok) {
        const data = await res.json().catch(() => ({}));
        throw new Error(data?.error || `Téléchargement refusé (${res.status})`);
      }
      const disp = res.headers.get('content-disposition') || '';
      const dispMatch = /filename\*?=(?:UTF-8''|"?)([^";\r\n]+)"?/i.exec(disp);
      const headerName = dispMatch ? decodeURIComponent(dispMatch[1].trim()) : '';
      const resolvedName =
        headerName || status?.variants?.[variant]?.downloadFileName || fallbackName;
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = resolvedName;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(url), 2000);
    } catch (err: any) {
      setErrorMsg(err?.message || 'Erreur lors du téléchargement.');
      void loadStatus();
    } finally {
      setBusyVariant(null);
    }
  };

  const isGlobalDisabled = status && !status.enabled;
  const isKeyValid = Boolean(status?.keyCheck?.valid);
  const canDownload = Boolean(status?.enabled && isKeyValid);

  return (
    <div className="min-h-screen bg-[#070B12] text-slate-100 flex items-center justify-center p-4">
      <div className="w-full max-w-2xl rounded-2xl bg-slate-900/95 border border-cyan-500/40 shadow-2xl shadow-cyan-500/10 p-6 sm:p-8 space-y-6">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-slate-800 pb-4">
          <div>
            <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[11px] font-extrabold bg-cyan-500/15 text-cyan-300 border border-cyan-400/40 mb-2">
              <ShieldCheck className="w-3.5 h-3.5" />
              <span>PORTAIL CLIENT OFFICIEL · AUTOPRO DZ</span>
            </span>
            <h1 className="text-xl sm:text-2xl font-extrabold text-white">
              Logiciel Flash &amp; Traduction Cockpit
            </h1>
            <p className="text-xs text-slate-400 mt-1">
              Téléchargez le logiciel PC Windows (.exe) ou le pack Android Termux puis activez-le avec votre clé.
            </p>
          </div>
          <button
            type="button"
            onClick={() => void loadStatus()}
            className="self-start px-3 py-1.5 rounded-xl bg-slate-800 hover:bg-slate-700 text-xs font-bold text-cyan-300 flex items-center gap-1.5 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            <span>Actualiser</span>
          </button>
        </div>

        {/* Statut d'activation */}
        {loading ? (
          <div className="p-4 rounded-xl bg-slate-950 border border-slate-800 text-xs text-cyan-300 flex items-center gap-2">
            <RefreshCw className="w-4 h-4 animate-spin" />
            <span>Vérification sécurisée de votre accès en cours...</span>
          </div>
        ) : isGlobalDisabled ? (
          <div className="p-4 rounded-xl bg-rose-950/60 border border-rose-500/50 text-sm text-rose-200 flex items-start gap-3">
            <Lock className="w-5 h-5 text-rose-400 shrink-0 mt-0.5" />
            <div>
              <div className="font-extrabold">Téléchargement désactivé à distance</div>
              <p className="text-xs text-rose-200/80 mt-1">
                L&apos;administrateur AutoPro DZ a temporairement fermé l&apos;accès aux téléchargements. Contactez Sofiane au 05 57 76 78 04.
              </p>
            </div>
          </div>
        ) : !isKeyValid ? (
          <div className="p-4 rounded-xl bg-rose-950/60 border border-rose-500/50 text-sm text-rose-200 flex items-start gap-3">
            <ShieldAlert className="w-5 h-5 text-rose-400 shrink-0 mt-0.5" />
            <div>
              <div className="font-extrabold">Accès bloqué ou licence suspendue</div>
              <p className="text-xs text-rose-200/80 mt-1">
                {status?.keyCheck?.message || 'Clé invalide ou désactivée par AutoPro DZ.'}
              </p>
            </div>
          </div>
        ) : (
          <div className="p-4 rounded-xl bg-emerald-950/45 border border-emerald-500/45 text-xs text-emerald-200 flex flex-col sm:flex-row sm:items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <ShieldCheck className="w-5 h-5 text-emerald-400 shrink-0" />
              <div>
                <div className="font-extrabold text-sm text-white">
                  Accès activé pour {status?.keyCheck?.clientName}
                </div>
                <div className="text-emerald-300/90">
                  Téléchargement autorisé · La clé sera liée à votre PC dès le premier lancement.
                </div>
              </div>
            </div>
          </div>
        )}

        {/* Clé prête à copier */}
        <div className="p-4 rounded-xl bg-slate-950 border border-slate-800 space-y-2">
          <div className="text-[11px] font-bold text-slate-400 flex items-center gap-1.5">
            <KeyRound className="w-3.5 h-3.5 text-amber-400" />
            <span>Votre clé d&apos;activation (à coller dans le logiciel après installation) :</span>
          </div>
          <div className="flex items-center justify-between gap-2 bg-slate-900 px-3 py-2.5 rounded-lg border border-slate-700">
            <code className="text-sm font-mono font-extrabold text-cyan-300 break-all select-all">
              {flashKey}
            </code>
            <button
              type="button"
              onClick={handleCopyKey}
              className="px-3 py-1.5 rounded-lg bg-cyan-500 hover:bg-cyan-400 text-slate-950 text-xs font-extrabold flex items-center gap-1.5 shrink-0 cursor-pointer"
            >
              {copiedKey ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copiedKey ? 'Copié' : 'Copier'}</span>
            </button>
          </div>
        </div>

        {errorMsg && (
          <div className="p-3 rounded-xl bg-rose-950/70 border border-rose-500/50 text-xs text-rose-200 font-semibold">
            {errorMsg}
          </div>
        )}

        {/* Boutons de téléchargement */}
        <div className="space-y-3">
          <button
            type="button"
            disabled={!canDownload || busyVariant !== null}
            onClick={() =>
              void handleDownload(
                'android-apk',
                status?.variants?.['android-apk']?.downloadFileName || 'AutoProCockpitStudio.apk'
              )
            }
            className="w-full p-4 rounded-xl bg-gradient-to-r from-emerald-500 to-cyan-400 hover:opacity-95 disabled:opacity-40 text-slate-950 text-left space-y-1 cursor-pointer shadow-lg shadow-emerald-500/20"
          >
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Smartphone className="w-5 h-5" />
                <span className="px-2 py-0.5 rounded-full text-[10px] font-extrabold bg-slate-950 text-emerald-300">
                  PLUS SIMPLE · SANS PC
                </span>
                {status?.variants?.['android-apk']?.version && (
                  <span className="px-2 py-0.5 rounded-full text-[10px] font-mono font-bold bg-slate-950/80 text-cyan-200">
                    {status.variants['android-apk'].version}
                  </span>
                )}
              </div>
              <Download className="w-4 h-4" />
            </div>
            <div className="text-sm sm:text-base font-extrabold">
              {busyVariant === 'android-apk'
                ? 'Téléchargement APK en cours...'
                : `Télécharger Application Android (${status?.variants?.['android-apk']?.downloadFileName || 'AutoProCockpitStudio.apk'})`}
            </div>
            <div className="text-[11px] font-semibold text-slate-900">
              Installation directe 1 clic sur téléphone ou tablette Android · Traduction + Signature + Envoi WhatsApp
            </div>
          </button>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <button
              type="button"
              disabled={!canDownload || busyVariant !== null}
              onClick={() =>
                void handleDownload('win64-pack', 'AutoProCockpitStudio-Win64-Pack.zip')
              }
              className="p-4 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-40 border border-amber-400/50 text-white text-left space-y-1.5 cursor-pointer"
            >
              <div className="flex items-center justify-between text-amber-300">
                <Laptop className="w-5 h-5" />
                <Download className="w-4 h-4" />
              </div>
              <div className="text-sm font-extrabold text-amber-200">
                {busyVariant === 'win64-pack'
                  ? 'Téléchargement en cours...'
                  : 'Télécharger Pack PC Windows (.ZIP)'}
              </div>
              <div className="text-[11px] text-slate-300">
                AutoProCockpitStudio.exe + ADB + Apktool + Signer
              </div>
            </button>

            <button
              type="button"
              disabled={!canDownload || busyVariant !== null}
              onClick={() =>
                void handleDownload('termux', 'autopro-labo-termux-bundle.zip')
              }
              className="p-4 rounded-xl bg-slate-800 hover:bg-slate-700 disabled:opacity-40 border border-cyan-500/45 text-white text-left space-y-1.5 cursor-pointer"
            >
              <div className="flex items-center justify-between text-cyan-300">
                <Terminal className="w-5 h-5" />
                <Download className="w-4 h-4" />
              </div>
              <div className="text-sm font-extrabold text-cyan-200">
                {busyVariant === 'termux'
                  ? 'Téléchargement en cours...'
                  : 'Télécharger Pack Termux Android (.ZIP)'}
              </div>
              <div className="text-[11px] text-slate-300">
                Version CLI avancée pour Termux (ADB Wi-Fi)
              </div>
            </button>
          </div>
        </div>

        <div className="flex flex-col sm:flex-row items-center justify-between gap-3 pt-2 border-t border-slate-800 text-xs">
          <span className="text-slate-400">
            Support technique AutoPro DZ : <strong className="text-slate-200">05 57 76 78 04</strong>
          </span>
          <button
            type="button"
            onClick={onContinueToApp}
            className="px-4 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-cyan-300 font-bold flex items-center gap-1.5 cursor-pointer"
          >
            <span>Ouvrir la plateforme web complète</span>
            <ArrowRight className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
    </div>
  );
};
