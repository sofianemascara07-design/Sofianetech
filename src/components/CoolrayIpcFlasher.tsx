import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  AlertOctagon,
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Cpu,
  Download,
  Gauge,
  KeyRound,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Terminal,
  Usb,
  XCircle,
} from 'lucide-react';
import { LicenseSession } from '../types/automotive';
import { apiFetch } from '../utils/apiBridge';
import {
  CoolrayJ2534Adapter,
  CoolrayPackId,
  CoolrayPackStatus,
  CoolrayStreamEvent,
  downloadSelfExtractingWindowsInstallerBat,
  fetchCoolrayJ2534FromAgent,
  fetchCoolrayPacksFromAgent,
  getOrCreateAgentPairToken,
  probeCoolrayClusterViaAgent,
  probeLocalPcAgent,
  streamCoolrayFlashViaAgent,
  streamCoolrayRecoverBlackViaAgent,
} from '../utils/localPcAgent';

interface CoolrayIpcFlasherProps {
  licenseSession?: LicenseSession;
  onOpenLicenseModal?: () => void;
}

const EXPECTED_SW_ID = '0007211C20';
const EXPECTED_MODEL = 'GEELY_SX11_A5';

const DEFAULT_PACKS: CoolrayPackStatus[] = [
  {
    id: 'SPORT-RU',
    title: 'SPORT-RU',
    themes: ['GT', 'Trek', 'Turbo'],
    themesRu: ['GT', 'Трек', 'Турбо'],
    featured: false,
    accent: '#EF4444',
    present: false,
    valid: false,
    error: 'Fichier .bin absent du dossier sécurisé',
  },
  {
    id: 'LUXE-RU',
    title: 'LUXE-RU',
    themes: ['Roy', 'Almaz', 'Saphir'],
    themesRu: ['Роял', 'Алмаз', 'Сапфир'],
    featured: false,
    accent: '#D4AF37',
    present: false,
    valid: false,
    error: 'Fichier .bin absent du dossier sécurisé',
  },
  {
    id: 'NEON-RU',
    title: 'NEON-RU',
    themes: ['Cyber', 'Laser', 'Tokyo'],
    themesRu: ['Кибер', 'Лазер', 'Токио'],
    featured: false,
    accent: '#A855F7',
    present: false,
    valid: false,
    error: 'Fichier .bin absent du dossier sécurisé',
  },
  {
    id: 'DZAIR-RU',
    title: 'DZAIR-RU',
    themes: ['Sahara', 'Djurdjura', 'Kasba'],
    themesRu: ['Сахара', 'Джурджура', 'Касба'],
    featured: true,
    accent: '#F59E0B',
    present: false,
    valid: false,
    error: 'Fichier .bin absent du dossier sécurisé',
  },
];

const PACK_BADGE_CLASSES: Record<CoolrayPackId, string> = {
  'SPORT-RU': 'bg-red-500',
  'LUXE-RU': 'bg-amber-400',
  'NEON-RU': 'bg-purple-500',
  'DZAIR-RU': 'bg-amber-500',
};

const PACK_SELECTED_CLASSES: Record<CoolrayPackId, string> = {
  'SPORT-RU': 'border-red-500 bg-red-950/20 ring-1 ring-red-500/40',
  'LUXE-RU': 'border-amber-400 bg-amber-950/20 ring-1 ring-amber-400/40',
  'NEON-RU': 'border-purple-500 bg-purple-950/20 ring-1 ring-purple-500/40',
  'DZAIR-RU': 'border-amber-500 bg-amber-950/25 ring-1 ring-amber-500/50',
};

type LogEntry = {
  id: number;
  time: string;
  level: 'info' | 'warn' | 'error' | 'ok';
  message: string;
};

type SwStatus = 'not_connected' | 'compatible' | 'incompatible';

export const CoolrayIpcFlasher: React.FC<CoolrayIpcFlasherProps> = ({
  licenseSession,
  onOpenLicenseModal,
}) => {
  const [pairToken] = useState<string>(() => getOrCreateAgentPairToken());
  const [agentConnected, setAgentConnected] = useState<boolean>(false);
  const [agentChecking, setAgentChecking] = useState<boolean>(false);
  const [agentHostname, setAgentHostname] = useState<string>('');

  const [adapters, setAdapters] = useState<CoolrayJ2534Adapter[]>([]);
  const [selectedAdapter, setSelectedAdapter] = useState<string>('');
  const [adapterNotice, setAdapterNotice] = useState<string>('');

  const [packs, setPacks] = useState<CoolrayPackStatus[]>(DEFAULT_PACKS);
  const [packsDir, setPacksDir] = useState<string>('protected_downloads/cockpit-coolray/');
  const [sblPresent, setSblPresent] = useState<boolean>(false);
  const [sblError, setSblError] = useState<string | null>(
    'driver.bin manquant dans protected_downloads/cockpit-coolray/.'
  );
  const [selectedPackId, setSelectedPackId] = useState<CoolrayPackId>('DZAIR-RU');

  const [swStatus, setSwStatus] = useState<SwStatus>('not_connected');
  const [detectedSwId, setDetectedSwId] = useState<string>('');

  const [chkIgn, setChkIgn] = useState<boolean>(false);
  const [chkCharger, setChkCharger] = useState<boolean>(false);
  const [chkAppsClosed, setChkAppsClosed] = useState<boolean>(false);

  const [isBusy, setIsBusy] = useState<boolean>(false);
  const [isWriting, setIsWriting] = useState<boolean>(false);
  const [progressPercent, setProgressPercent] = useState<number>(0);
  const [progressStage, setProgressStage] = useState<string>('En attente — aucune écriture lancée.');
  const [statusError, setStatusError] = useState<string | null>(null);
  const [statusSuccess, setStatusSuccess] = useState<string | null>(null);

  const [blackOpen, setBlackOpen] = useState<boolean>(false);
  const [confirmBlackText, setConfirmBlackText] = useState<string>('');

  const [logs, setLogs] = useState<LogEntry[]>([]);
  const logIdRef = useRef(1);
  const consoleEndRef = useRef<HTMLDivElement | null>(null);

  const appendLog = useCallback((level: LogEntry['level'], message: string) => {
    const time = new Date().toLocaleTimeString('fr-FR');
    setLogs((prev) => [
      ...prev.slice(-199),
      { id: logIdRef.current++, time, level, message },
    ]);
  }, []);

  useEffect(() => {
    consoleEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [logs.length]);

  const loadServerPacks = useCallback(async () => {
    try {
      const res = await apiFetch('/api/coolray-ipc/packs', { method: 'GET' });
      if (!res.ok) return;
      const data = await res.json();
      if (Array.isArray(data.packs) && data.packs.length > 0) {
        setPacks(data.packs);
      }
      setSblPresent(Boolean(data.sblPresent));
      setSblError(data.sblError ? String(data.sblError) : null);
    } catch {
      // Keep default catalog with honest missing statuses
    }
  }, []);

  const refreshAgentAndHardware = useCallback(async () => {
    setAgentChecking(true);
    setAdapterNotice('');
    try {
      const status = await probeLocalPcAgent(pairToken);
      if (!status?.connected) {
        setAgentConnected(false);
        setAgentHostname('');
        await loadServerPacks();
        return;
      }
      setAgentConnected(true);
      setAgentHostname(status.hostname || 'PC local');

      const [j2534Res, packsRes] = await Promise.all([
        fetchCoolrayJ2534FromAgent(pairToken).catch(() => null),
        fetchCoolrayPacksFromAgent(pairToken).catch(() => null),
      ]);

      if (j2534Res) {
        setAdapters(j2534Res.adapters);
        if (j2534Res.adapters.length > 0) {
          setSelectedAdapter((cur) => cur || j2534Res.adapters[0].name);
        }
        if (j2534Res.message) setAdapterNotice(j2534Res.message);
      }
      if (packsRes && packsRes.packs.length > 0) {
        setPacks(packsRes.packs);
        setSblPresent(Boolean(packsRes.sblPresent));
        setSblError(packsRes.sblError ?? null);
        if (packsRes.packsDir) setPacksDir(packsRes.packsDir);
      } else {
        await loadServerPacks();
      }
    } finally {
      setAgentChecking(false);
    }
  }, [loadServerPacks, pairToken]);

  useEffect(() => {
    void loadServerPacks();
    void refreshAgentAndHardware();
  }, [loadServerPacks, refreshAgentAndHardware]);

  const handleStreamEvent = useCallback(
    (evt: CoolrayStreamEvent) => {
      if (evt.event === 'log') {
        appendLog(evt.level, evt.message);
      } else if (evt.event === 'progress') {
        setProgressPercent(Math.max(0, Math.min(100, evt.percent)));
        setProgressStage(evt.stage);
      }
    },
    [appendLog]
  );

  const handleProbeCluster = async () => {
    if (!agentConnected) {
      setStatusError("Agent PC local non connecté. Lancez d'abord l'agent Windows.");
      return;
    }
    const adapter = selectedAdapter.trim();
    if (!adapter) {
      setStatusError('Sélectionnez une interface J2534 (OpenPort 2.0 / Scanmatik SM2 Pro).');
      return;
    }
    setIsBusy(true);
    setStatusError(null);
    setStatusSuccess(null);
    setProgressStage(`Lecture seule ID logiciel (0x22 F189) via ${adapter}...`);
    appendLog('info', `Sonde lecture seule (0x22 F189) via ${adapter}...`);

    try {
      const res = await probeCoolrayClusterViaAgent(pairToken, adapter, handleStreamEvent);
      const nextStatus: SwStatus = res.status || (res.ok ? 'compatible' : 'not_connected');
      setSwStatus(nextStatus);
      setDetectedSwId(res.softwareId || '');
      if (nextStatus === 'compatible') {
        const msg = res.message || `Compteur compatible détecté (${res.softwareId || EXPECTED_SW_ID}).`;
        setStatusSuccess(msg);
        setProgressStage(msg);
        appendLog('ok', msg);
      } else {
        const err = res.message || res.error || 'Vérification du compteur échouée.';
        setStatusError(err);
        setProgressStage(err);
        appendLog('error', err);
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Erreur communication Agent PC.';
      setSwStatus('not_connected');
      setStatusError(msg);
      appendLog('error', msg);
    } finally {
      setIsBusy(false);
    }
  };

  const authorizeWithServer = async (pack: CoolrayPackId): Promise<boolean> => {
    try {
      const res = await apiFetch('/api/coolray-ipc/authorize-flash', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          pack,
          chkIgn,
          chkCharger,
          chkAppsClosed,
        }),
      });
      const data = await res.json();
      if (!res.ok || !data?.authorized) {
        setStatusError(
          String(
            data?.error ||
              'Licence active ou compte administrateur requis pour lancer le flashage IPC.'
          )
        );
        if (res.status === 401 || res.status === 403) {
          onOpenLicenseModal?.();
        }
        return false;
      }
      return true;
    } catch {
      setStatusError("Impossible de vérifier l'autorisation serveur avant écriture.");
      return false;
    }
  };

  const handleStartFlash = async (recoverBlack: boolean) => {
    if (!agentConnected || !selectedAdapter.trim()) return;
    setStatusError(null);
    setStatusSuccess(null);

    const authorized = await authorizeWithServer(selectedPackId);
    if (!authorized) return;

    setIsBusy(true);
    setIsWriting(true);
    setProgressPercent(0);
    setProgressStage(
      recoverBlack
        ? 'Mode récupération BLACK — initialisation...'
        : 'Vérification stricte 0007211C20 & préparation...'
    );
    appendLog(
      recoverBlack ? 'warn' : 'info',
      recoverBlack
        ? `Démarrage Mode BLACK (${selectedPackId}) via ${selectedAdapter}`
        : `Démarrage flashage ${selectedPackId} via ${selectedAdapter}`
    );

    try {
      const res = recoverBlack
        ? await streamCoolrayRecoverBlackViaAgent(
            pairToken,
            {
              pack: selectedPackId,
              adapter: selectedAdapter.trim(),
              chkIgn,
              chkCharger,
              chkAppsClosed,
              confirmBlack: confirmBlackText.trim().toUpperCase(),
            },
            handleStreamEvent
          )
        : await streamCoolrayFlashViaAgent(
            pairToken,
            {
              pack: selectedPackId,
              adapter: selectedAdapter.trim(),
              chkIgn,
              chkCharger,
              chkAppsClosed,
            },
            handleStreamEvent
          );

      if (res.ok) {
        setProgressPercent(100);
        const msg = res.message || 'Flashage terminé. Le compteur redémarre automatiquement.';
        setProgressStage(msg);
        setStatusSuccess(msg);
        appendLog('ok', msg);
      } else {
        const err =
          res.error || 'Écriture interrompue. Ne coupez PAS le contact et utilisez le Mode BLACK.';
        setProgressStage(err);
        setStatusError(err);
        appendLog('error', err);
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Erreur flux flashage.';
      setStatusError(msg);
      appendLog('error', msg);
    } finally {
      setIsBusy(false);
      setIsWriting(false);
    }
  };

  const selectedPack = packs.find((p) => p.id === selectedPackId) || packs[0];
  const checklistOk = chkIgn && chkCharger && chkAppsClosed;
  const filesReady = Boolean(selectedPack?.valid && sblPresent);

  const canFlash =
    !isBusy &&
    agentConnected &&
    selectedAdapter.trim().length > 0 &&
    swStatus === 'compatible' &&
    filesReady &&
    checklistOk;

  const canRecoverBlack =
    !isBusy &&
    agentConnected &&
    selectedAdapter.trim().length > 0 &&
    filesReady &&
    checklistOk &&
    confirmBlackText.trim().toUpperCase() === 'BLACK';

  return (
    <div className="space-y-4 min-w-0 w-full">
      {/* Header */}
      <div className="p-4 rounded-xl bg-slate-900/70 border border-slate-800 flex flex-col md:flex-row md:items-center justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <Gauge className="w-5 h-5 text-amber-400 shrink-0" />
            <h2 className="text-base sm:text-lg font-extrabold text-white">
              Geely Coolray SX11 — Thèmes Compteur (IPC)
            </h2>
            <span className="px-2 py-0.5 rounded bg-slate-800 border border-slate-700 text-[10px] font-mono font-bold text-cyan-300">
              {EXPECTED_MODEL}
            </span>
            <span className="px-2 py-0.5 rounded bg-slate-800 border border-amber-500/40 text-[10px] font-mono font-bold text-amber-300">
              SW {EXPECTED_SW_ID}
            </span>
          </div>
          <p className="text-xs text-slate-400 mt-1">
            Flashing non-interactif via J2534 (Tactrix OpenPort 2.0 / Scanmatik SM2 Pro) et wrapper Python sécurisé.
          </p>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          {swStatus === 'compatible' && (
            <span className="px-3 py-1.5 rounded-lg bg-emerald-950/70 border border-emerald-500/50 text-emerald-300 text-xs font-bold flex items-center gap-1.5">
              <ShieldCheck className="w-4 h-4 shrink-0" />
              <span>Compatible · {detectedSwId || EXPECTED_SW_ID}</span>
            </span>
          )}
          {swStatus === 'incompatible' && (
            <span className="px-3 py-1.5 rounded-lg bg-rose-950/70 border border-rose-500/50 text-rose-300 text-xs font-bold flex items-center gap-1.5">
              <XCircle className="w-4 h-4 shrink-0" />
              <span>Incompatible · {detectedSwId || 'INCONNU'}</span>
            </span>
          )}
          {swStatus === 'not_connected' && (
            <span className="px-3 py-1.5 rounded-lg bg-amber-950/60 border border-amber-500/40 text-amber-300 text-xs font-bold flex items-center gap-1.5">
              <AlertTriangle className="w-4 h-4 shrink-0" />
              <span>Non connecté</span>
            </span>
          )}
        </div>
      </div>

      {/* Local Agent & J2534 Control Row */}
      <div className="p-4 rounded-xl bg-slate-900/60 border border-slate-800 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-xs">
            <Cpu className={`w-4 h-4 ${agentConnected ? 'text-emerald-400' : 'text-amber-400'}`} />
            <span className="font-bold text-slate-200">
              Agent PC local (127.0.0.1:38450) :
            </span>
            {agentConnected ? (
              <span className="text-emerald-300 font-semibold">
                Connecté ({agentHostname})
              </span>
            ) : (
              <span className="text-amber-300 font-semibold">
                Hors ligne — lancez l’agent Windows
              </span>
            )}
            <span className="px-2 py-0.5 rounded bg-slate-800 border border-slate-700 font-mono text-[10px] text-cyan-300">
              {pairToken}
            </span>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {!agentConnected && (
              <button
                type="button"
                onClick={() => downloadSelfExtractingWindowsInstallerBat(pairToken)}
                className="px-2.5 py-1.5 rounded-lg bg-amber-500/15 hover:bg-amber-500/25 border border-amber-500/40 text-amber-300 text-xs font-bold flex items-center gap-1.5 cursor-pointer"
              >
                <Download className="w-3.5 h-3.5" />
                <span>Installer Agent Windows (.bat)</span>
              </button>
            )}
            <button
              type="button"
              onClick={() => void refreshAgentAndHardware()}
              disabled={agentChecking || isBusy}
              className="px-2.5 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-200 text-xs font-bold flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${agentChecking ? 'animate-spin' : ''}`} />
              <span>Actualiser</span>
            </button>
          </div>
        </div>

        <div className="flex flex-col sm:flex-row gap-2">
          <div className="flex-1 flex items-center gap-2">
            <Usb className="w-4 h-4 text-cyan-400 shrink-0" />
            <select
              value={selectedAdapter}
              onChange={(e) => setSelectedAdapter(e.target.value)}
              disabled={isBusy}
              className="flex-1 px-3 py-2 rounded-lg bg-slate-950 border border-slate-700 text-xs text-white focus:outline-none focus:border-cyan-500"
            >
              <option value="">Sélectionner une interface J2534...</option>
              {adapters.map((a) => (
                <option key={a.name} value={a.name}>
                  {a.name}
                </option>
              ))}
            </select>
            <input
              type="text"
              value={selectedAdapter}
              onChange={(e) => setSelectedAdapter(e.target.value)}
              placeholder="Ou nom PassThru manuel (ex: OpenPort 2.0)"
              disabled={isBusy}
              className="hidden md:block w-60 px-3 py-2 rounded-lg bg-slate-950 border border-slate-700 text-xs text-slate-200 placeholder:text-slate-500 focus:outline-none focus:border-cyan-500"
            />
          </div>

          <button
            type="button"
            onClick={() => void handleProbeCluster()}
            disabled={!agentConnected || !selectedAdapter.trim() || isBusy}
            className="px-4 py-2 rounded-lg bg-cyan-500 hover:bg-cyan-400 text-slate-950 text-xs font-extrabold flex items-center justify-center gap-1.5 cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed shrink-0"
          >
            <ShieldCheck className="w-4 h-4 shrink-0" />
            <span>Identifier le compteur ({EXPECTED_SW_ID})</span>
          </button>
        </div>

        {adapterNotice && (
          <p className="text-[11px] text-slate-400">{adapterNotice}</p>
        )}
      </div>

      {/* 4 Theme Packs Grid */}
      <div className="space-y-2">
        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <span className="font-bold text-slate-200">
            Catalogue des 4 packs (Mode Classique + 3 thèmes · Jour/Nuit · couleur véhicule dans Paramètres du compteur)
          </span>
          <span className="font-mono text-[10px] text-slate-400">{packsDir}</span>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
          {packs.map((pack) => {
            const isSelected = pack.id === selectedPackId;
            return (
              <button
                key={pack.id}
                type="button"
                onClick={() => setSelectedPackId(pack.id)}
                disabled={isBusy}
                className={`text-left p-3.5 rounded-xl border transition-all cursor-pointer flex flex-col gap-2 ${
                  isSelected
                    ? PACK_SELECTED_CLASSES[pack.id]
                    : 'border-slate-800 bg-slate-900/60 hover:border-slate-600'
                }`}
              >
                <div className={`h-1 w-full rounded-full ${PACK_BADGE_CLASSES[pack.id]}`} />
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-extrabold text-white">{pack.title}</span>
                  {pack.featured && (
                    <span className="px-1.5 py-0.5 rounded bg-amber-500/20 border border-amber-500/40 text-[9px] font-bold text-amber-300">
                      Recommandé
                    </span>
                  )}
                </div>

                <div className="text-[11px] text-slate-300 leading-relaxed">
                  Classique +{' '}
                  {pack.themes
                    .map((fr, idx) =>
                      pack.themesRu[idx] && pack.themesRu[idx] !== fr
                        ? `${fr} (${pack.themesRu[idx]})`
                        : fr
                    )
                    .join(' · ')}
                </div>

                <div className="mt-auto pt-1">
                  {pack.valid ? (
                    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-emerald-950/70 border border-emerald-500/40 text-[10px] font-bold text-emerald-300">
                      <CheckCircle2 className="w-3 h-3 shrink-0" />
                      <span>Présent &amp; valide</span>
                    </span>
                  ) : pack.present ? (
                    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-rose-950/70 border border-rose-500/40 text-[10px] font-bold text-rose-300">
                      <XCircle className="w-3 h-3 shrink-0" />
                      <span>Invalide</span>
                    </span>
                  ) : (
                    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-amber-950/60 border border-amber-500/40 text-[10px] font-bold text-amber-300">
                      <AlertTriangle className="w-3 h-3 shrink-0" />
                      <span>Fichier .bin absent</span>
                    </span>
                  )}
                  {pack.fileName && (
                    <div className="mt-1 font-mono text-[9px] text-slate-400 truncate">
                      {pack.fileName}
                    </div>
                  )}
                </div>
              </button>
            );
          })}
        </div>

        <div
          className={`px-3 py-2 rounded-lg border text-[11px] font-mono flex items-center gap-2 ${
            sblPresent
              ? 'bg-emerald-950/30 border-emerald-500/30 text-emerald-300'
              : 'bg-amber-950/30 border-amber-500/30 text-amber-300'
          }`}
        >
          {sblPresent ? (
            <CheckCircle2 className="w-3.5 h-3.5 shrink-0" />
          ) : (
            <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
          )}
          <span>
            {sblPresent
              ? 'Driver SBL (driver.bin) : présent & CRC32 valide (0xA26A7CB3)'
              : `Driver SBL : ${sblError || 'driver.bin manquant — placez les fichiers .bin et driver.bin dans protected_downloads/cockpit-coolray/ sur le PC atelier.'}`}
          </span>
        </div>
      </div>

      {/* Permanent Warnings Banner */}
      <div className="p-3.5 rounded-xl bg-rose-950/30 border border-rose-500/40 space-y-1.5">
        <div className="flex items-center gap-2 text-xs font-extrabold text-rose-300">
          <ShieldAlert className="w-4 h-4 shrink-0" />
          <span>Avertissements permanents de sécurité</span>
        </div>
        <ul className="text-[11px] text-rose-200/90 space-y-1 list-disc pl-5">
          <li>
            <strong>Aucun firmware d’origine (stock) inclus</strong> : retour arrière impossible sans fichier d’usine.
          </li>
          <li>
            <strong>Langues après flash : Français, Anglais, Russe uniquement</strong> (pas d’Arabe sur le compteur).
          </li>
          <li>
            L’affichage d’ouverture de porte conserve l’image d’usine.
          </li>
          <li>
            Pack Souqbiza × VCS gratuit (non commercial) — vérifié sur ordinateur, non encore testé sur véhicule réel.
          </li>
        </ul>
      </div>

      {/* Mandatory 3-item checklist + Flash button */}
      <div className="p-4 rounded-xl bg-slate-900/60 border border-slate-800 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs font-extrabold text-cyan-300">
            Checklist pré-flash obligatoire (3/3 requises)
          </span>
          {!licenseSession?.isValid && onOpenLicenseModal && (
            <button
              type="button"
              onClick={onOpenLicenseModal}
              className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 border border-amber-500/40 text-amber-300 text-[11px] font-bold flex items-center gap-1.5 cursor-pointer"
            >
              <KeyRound className="w-3.5 h-3.5" />
              <span>Activer ma licence</span>
            </button>
          )}
        </div>

        <div className="space-y-2 text-xs text-slate-200">
          <label className="flex items-start gap-2.5 cursor-pointer">
            <input
              type="checkbox"
              checked={chkIgn}
              onChange={(e) => setChkIgn(e.target.checked)}
              disabled={isBusy}
              className="mt-0.5 accent-cyan-500"
            />
            <span>1. Moteur éteint, contact mis (IGN ON).</span>
          </label>
          <label className="flex items-start gap-2.5 cursor-pointer">
            <input
              type="checkbox"
              checked={chkCharger}
              onChange={(e) => setChkCharger(e.target.checked)}
              disabled={isBusy}
              className="mt-0.5 accent-cyan-500"
            />
            <span>2. Chargeur de maintien 12 V branché sur la batterie.</span>
          </label>
          <label className="flex items-start gap-2.5 cursor-pointer">
            <input
              type="checkbox"
              checked={chkAppsClosed}
              onChange={(e) => setChkAppsClosed(e.target.checked)}
              disabled={isBusy}
              className="mt-0.5 accent-cyan-500"
            />
            <span>3. Tous les autres logiciels de diagnostic Windows fermés.</span>
          </label>
        </div>

        <button
          type="button"
          onClick={() => void handleStartFlash(false)}
          disabled={!canFlash}
          className="w-full py-3 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 transition-colors cursor-pointer disabled:bg-slate-800 disabled:text-slate-500 disabled:cursor-not-allowed"
        >
          <Gauge className="w-4 h-4 shrink-0" />
          <span>Lancer le flashage du compteur ({selectedPackId})</span>
        </button>

        {!canFlash && !isBusy && (
          <p className="text-[11px] text-slate-400">
            Requis pour activer le flash : agent PC connecté, interface J2534 sélectionnée, ID compteur vérifié ({EXPECTED_SW_ID}), fichier .bin et driver.bin valides, et 3 confirmations cochées.
          </p>
        )}
      </div>

      {/* Active flash banner + progress bar + live console */}
      <div className="p-4 rounded-xl bg-slate-950/80 border border-slate-800 space-y-2.5">
        {isWriting && (
          <div className="px-3 py-2 rounded-lg bg-red-600/20 border border-red-500 text-red-200 text-xs font-extrabold text-center animate-pulse">
            NE PAS DÉBRANCHER LE CÂBLE NI COUPER LE CONTACT
          </div>
        )}

        {statusError && (
          <div className="px-3 py-2 rounded-lg bg-rose-950/60 border border-rose-500/40 text-rose-200 text-xs font-semibold flex items-start gap-2">
            <XCircle className="w-4 h-4 shrink-0 mt-0.5 text-rose-400" />
            <span>{statusError}</span>
          </div>
        )}

        {statusSuccess && (
          <div className="px-3 py-2 rounded-lg bg-emerald-950/60 border border-emerald-500/40 text-emerald-200 text-xs font-semibold flex items-start gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5 text-emerald-400" />
            <span>{statusSuccess}</span>
          </div>
        )}

        <div className="space-y-1">
          <div className="flex items-center justify-between text-[11px] font-mono">
            <span className="text-slate-300 truncate">{progressStage}</span>
            <span className="text-cyan-400 font-bold shrink-0">{progressPercent}%</span>
          </div>
          <div className="h-2.5 w-full rounded-full bg-slate-800 overflow-hidden">
            <div
              className="h-full bg-gradient-to-r from-cyan-500 to-emerald-400 transition-all duration-300"
              style={{ width: `${progressPercent}%` }}
            />
          </div>
        </div>

        <div className="pt-1">
          <div className="flex items-center justify-between mb-1">
            <span className="text-[10px] font-bold uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
              <Terminal className="w-3.5 h-3.5" />
              <span>Journal en temps réel</span>
            </span>
            {logs.length > 0 && (
              <button
                type="button"
                onClick={() => setLogs([])}
                className="text-[10px] text-slate-400 hover:text-white cursor-pointer"
              >
                Effacer
              </button>
            )}
          </div>
          <div className="h-40 overflow-y-auto rounded-lg bg-black/70 border border-slate-800 p-2.5 font-mono text-[11px] space-y-1">
            {logs.length === 0 ? (
              <div className="text-slate-500">Aucun événement pour le moment.</div>
            ) : (
              logs.map((entry) => (
                <div
                  key={entry.id}
                  className={
                    entry.level === 'error'
                      ? 'text-rose-300'
                      : entry.level === 'warn'
                      ? 'text-amber-300'
                      : entry.level === 'ok'
                      ? 'text-emerald-300'
                      : 'text-slate-300'
                  }
                >
                  <span className="text-slate-500 mr-2">[{entry.time}]</span>
                  <span>{entry.message}</span>
                </div>
              ))
            )}
            <div ref={consoleEndRef} />
          </div>
        </div>
      </div>

      {/* Collapsible Emergency BLACK Mode */}
      <div className="rounded-xl bg-amber-950/20 border border-amber-500/40 overflow-hidden">
        <button
          type="button"
          onClick={() => setBlackOpen((v) => !v)}
          className="w-full px-4 py-3 flex items-center justify-between text-left cursor-pointer hover:bg-amber-950/30 transition-colors"
        >
          <span className="flex items-center gap-2 text-xs font-extrabold text-amber-300">
            <AlertOctagon className="w-4 h-4 shrink-0" />
            <span>Récupération Écran Noir (Mode BLACK)</span>
          </span>
          {blackOpen ? (
            <ChevronDown className="w-4 h-4 text-amber-300" />
          ) : (
            <ChevronRight className="w-4 h-4 text-amber-300" />
          )}
        </button>

        {blackOpen && (
          <div className="px-4 pb-4 pt-1 border-t border-amber-500/30 space-y-3">
            <p className="text-[11px] text-amber-100/90 leading-relaxed">
              À utiliser <strong>uniquement</strong> si un flash a été interrompu et que le compteur reste noir.
              La sonde d’identification {EXPECTED_SW_ID} est ignorée pour joindre le bootloader : ne coupez{' '}
              <strong>jamais</strong> le contact 12 V et utilisez le même pack.
            </p>
            <div className="flex flex-col sm:flex-row gap-2">
              <input
                type="text"
                value={confirmBlackText}
                onChange={(e) => setConfirmBlackText(e.target.value)}
                placeholder="Tapez exactement BLACK pour confirmer"
                disabled={isBusy}
                className="flex-1 px-3 py-2 rounded-lg bg-slate-950 border border-amber-500/50 text-xs font-mono text-amber-200 placeholder:text-slate-500 focus:outline-none focus:border-amber-400"
              />
              <button
                type="button"
                onClick={() => void handleStartFlash(true)}
                disabled={!canRecoverBlack}
                className="px-4 py-2 rounded-lg bg-amber-500 hover:bg-amber-400 text-slate-950 text-xs font-extrabold cursor-pointer disabled:bg-slate-800 disabled:text-slate-500 disabled:cursor-not-allowed shrink-0"
              >
                Lancer récupération Mode BLACK
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
