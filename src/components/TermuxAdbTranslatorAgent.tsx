import React, { useMemo, useState } from 'react';
import {
  Terminal,
  Wifi,
  Copy,
  Check,
  Download,
  Upload,
  Sparkles,
  FileCode,
  ShieldCheck,
  Send,
  Lock,
} from 'lucide-react';
import coolrayGlossaryRaw from '../data/coolrayGlossary.json';
import masterChineseDictRaw from '../data/masterChineseDict.json';
import { apiFetch, apiUrl } from '../utils/apiBridge';
import { LicenseSession } from '../types/automotive';
import {
  assertAppDownloadPermission,
  hasAppDownloadPermission,
} from '../utils/downloadPermission';

interface TermuxAdbTranslatorAgentProps {
  targetLang: string;
  licenseSession?: LicenseSession;
  downloadsRequirePermission?: boolean;
  onOpenLicenseModal?: () => void;
}

interface ParsedXmlString {
  name: string;
  original: string;
  translated: string;
  matchedBy: 'coolray' | 'master' | 'ai' | 'unchanged';
}

const TERMUX_AGENT_SCRIPT_URL = 'https://autopro-suitebacken.onrender.com/api/translate/termux-agent.sh';

export const TermuxAdbTranslatorAgent: React.FC<TermuxAdbTranslatorAgentProps> = ({
  targetLang,
  licenseSession,
  downloadsRequirePermission = true,
  onOpenLicenseModal,
}) => {
  const canDownload = hasAppDownloadPermission(licenseSession, downloadsRequirePermission);
  const [tabletIp, setTabletIp] = useState('192.168.43.100:5555');
  const [packageName, setPackageName] = useState('com.ecarx.launcher');
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [signedTermuxCmd, setSignedTermuxCmd] = useState<string | null>(null);
  const [isDownloadingAgent, setIsDownloadingAgent] = useState(false);

  const [xmlInput, setXmlInput] = useState('');
  const [parsedRows, setParsedRows] = useState<ParsedXmlString[]>([]);
  const [xmlStatus, setXmlStatus] = useState<string | null>(null);
  const [isAiRunning, setIsAiRunning] = useState(false);
  const [isSendingToTermux, setIsSendingToTermux] = useState(false);
  const [termuxHandoffCmd, setTermuxHandoffCmd] = useState<string | null>(null);

  const dictionaryMaps = useMemo(() => {
    const coolrayMap = new Map<string, string>();
    const masterMap = new Map<string, string>();

    const isAr = targetLang.toLowerCase().includes('arabe');
    const isEn = targetLang.toLowerCase().includes('anglais') || targetLang.toLowerCase().includes('english');

    for (const item of coolrayGlossaryRaw as Array<{
      chinois: string;
      francais: string;
      english: string;
      arabe: string;
    }>) {
      const zh = (item.chinois || '').trim();
      const val = isAr ? item.arabe : isEn ? item.english : item.francais;
      if (zh && val) coolrayMap.set(zh, val.trim());
    }

    if (!isAr && !isEn) {
      for (const item of masterChineseDictRaw as Array<{ zh: string; fr: string }>) {
        const zh = (item.zh || '').trim();
        const fr = (item.fr || '').trim();
        if (zh && fr) masterMap.set(zh, fr);
      }
    }

    return { coolrayMap, masterMap };
  }, [targetLang]);

  const cleanTargetIp = useMemo(() => {
    const trimmed = tabletIp.trim() || '192.168.43.100:5555';
    return trimmed.includes(':') ? trimmed : `${trimmed}:5555`;
  }, [tabletIp]);

  const termuxOneLiner =
    signedTermuxCmd ||
    `curl -fsSL "${TERMUX_AGENT_SCRIPT_URL}" -o agent.sh && bash agent.sh "${cleanTargetIp}"`;
  const adbReinjectCmd = `adb connect ${cleanTargetIp} && adb -s ${cleanTargetIp} install -r -d translated_signed.apk`;

  const copyText = (id: string, text: string) => {
    void navigator.clipboard.writeText(text).catch(() => {});
    setCopiedId(id);
    setTimeout(() => setCopiedId(null), 1800);
  };

  const handleDownloadTermuxAgent = async () => {
    if (!canDownload || !assertAppDownloadPermission('autopro-termux-translate-agent.sh')) {
      setXmlStatus(
        "Téléchargement de l'agent Termux (.sh) bloqué : autorisation Admin ou Clé Pass active requise."
      );
      onOpenLicenseModal?.();
      return;
    }

    setIsDownloadingAgent(true);
    try {
      const res = await apiFetch('/api/translate/termux-agent.sh');
      if (!res.ok) {
        setXmlStatus('Accès refusé pour télécharger autopro-termux-translate-agent.sh.');
        onOpenLicenseModal?.();
        return;
      }
      const scriptText = await res.text();
      const blob = new Blob([scriptText], { type: 'text/x-shellscript;charset=utf-8' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'autopro-termux-translate-agent.sh';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(url), 1500);
    } catch {
      setXmlStatus("Impossible de télécharger l'agent Termux pour le moment.");
    } finally {
      setIsDownloadingAgent(false);
    }
  };

  const handleCopyAuthorizedTermuxCommand = async () => {
    if (!canDownload || !assertAppDownloadPermission('Commande Agent Termux')) {
      setXmlStatus('Commande Termux bloquée : autorisation Admin ou Clé Pass active requise.');
      onOpenLicenseModal?.();
      return;
    }
    try {
      const res = await apiFetch('/api/translate/termux-agent-ticket', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({}),
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok && data?.downloadPath) {
        const fullUrl = apiUrl(data.downloadPath);
        const cmd = `curl -fsSL "${fullUrl}" -o agent.sh && bash agent.sh "${cleanTargetIp}"`;
        setSignedTermuxCmd(cmd);
        copyText('termux', cmd);
        return;
      }
    } catch {
      // fallback below
    }
    copyText('termux', termuxOneLiner);
  };

  const handleTranslateXml = (sourceText?: string) => {
    const xml = (sourceText ?? xmlInput).trim();
    if (!xml) {
      setXmlStatus('Collez ou importez un fichier strings.xml extrait depuis Termux.');
      return;
    }

    try {
      const doc = new DOMParser().parseFromString(xml, 'application/xml');
      const parserErr = doc.querySelector('parsererror');
      if (parserErr) {
        setXmlStatus('XML invalide : vérifiez que le fichier strings.xml est complet (<resources>...</resources>).');
        return;
      }

      const nodes = Array.from(doc.querySelectorAll('resources > string'));
      if (nodes.length === 0) {
        setXmlStatus('Aucune balise <string name="..."> trouvée dans ce XML.');
        return;
      }

      let autoMatched = 0;
      let cjkTotal = 0;
      const rows: ParsedXmlString[] = nodes.map((node) => {
        const name = node.getAttribute('name') || 'unknown';
        const original = (node.textContent || '').trim();
        if (/[\u4e00-\u9fff]/.test(original)) cjkTotal++;

        const cMatch = dictionaryMaps.coolrayMap.get(original);
        if (cMatch) {
          autoMatched++;
          return { name, original, translated: cMatch, matchedBy: 'coolray' };
        }
        const mMatch = dictionaryMaps.masterMap.get(original);
        if (mMatch) {
          autoMatched++;
          return { name, original, translated: mMatch, matchedBy: 'master' };
        }
        return { name, original, translated: original, matchedBy: 'unchanged' };
      });

      setParsedRows(rows);
      setXmlStatus(
        `${rows.length} clés analysées (${cjkTotal} en chinois) · ${autoMatched} traduites instantanément via Coolray + Master (1 487 entrées).`
      );
    } catch {
      setXmlStatus('Erreur lors de la lecture du fichier XML.');
    }
  };

  const handleCompleteRemainingWithAi = async () => {
    const pending = parsedRows
      .filter((r) => r.matchedBy === 'unchanged' && r.original.trim().length > 0)
      .slice(0, 40);

    if (pending.length === 0) {
      setXmlStatus('Toutes les chaînes de ce fichier sont déjà traduites !');
      return;
    }

    setIsAiRunning(true);
    try {
      const res = await apiFetch('/api/translate/ai', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          targetLanguage: targetLang,
          appName: packageName || 'HeadUnit APK',
          sourceStrings: pending.map((p) => ({ key: p.name, text: p.original })),
        }),
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data?.error || `Erreur serveur (${res.status})`);
      }

      const map: Record<string, string> = data?.translatedStrings || {};
      let aiUpdated = 0;
      setParsedRows((prev) =>
        prev.map((row) => {
          const next = map[row.name];
          if (next && next !== row.original && !next.startsWith(`[${targetLang}]`)) {
            aiUpdated++;
            return { ...row, translated: next, matchedBy: 'ai' };
          }
          return row;
        })
      );
      setXmlStatus(`IA complétée : +${aiUpdated} chaînes traduites vers ${targetLang} (${data?.notes || 'Vérifié'}).`);
    } catch (err: any) {
      setXmlStatus(err?.message || 'Traduction IA complémentaire indisponible.');
    } finally {
      setIsAiRunning(false);
    }
  };

  const buildTranslatedXmlString = () => {
    const escXml = (s: string) =>
      s
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '\\"')
        .replace(/'/g, "\\'");

    const body = parsedRows
      .map((r) => `    <string name="${r.name.replace(/"/g, '')}">${escXml(r.translated)}</string>`)
      .join('\n');
    return `<?xml version="1.0" encoding="utf-8"?>\n<!-- AutoPro DZ Termux + ADB Wi-Fi (${packageName}) -->\n<resources>\n${body}\n</resources>\n`;
  };

  const handleDownloadTranslatedXml = () => {
    if (parsedRows.length === 0) return;
    if (!canDownload || !assertAppDownloadPermission('strings_translated.xml')) {
      setXmlStatus('Téléchargement strings.xml bloqué : autorisation Admin ou Clé Pass active requise.');
      onOpenLicenseModal?.();
      return;
    }
    const out = buildTranslatedXmlString();
    const blob = new Blob([out], { type: 'application/xml' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `strings_translated_${targetLang.slice(0, 2).toLowerCase()}.xml`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleSendToTermux = async () => {
    if (parsedRows.length === 0) return;
    if (!canDownload || !assertAppDownloadPermission('Transfert strings.xml Termux')) {
      setXmlStatus('Envoi Termux bloqué : autorisation Admin ou Clé Pass active requise.');
      onOpenLicenseModal?.();
      return;
    }
    setIsSendingToTermux(true);
    setTermuxHandoffCmd(null);

    const xmlContent = buildTranslatedXmlString();
    const fileName = `strings_translated_${targetLang.slice(0, 2).toLowerCase()}.xml`;

    // 1. Tentative envoi direct instantané vers Termux local (bash agent.sh --listen sur port 8765)
    let localDelivered = false;
    try {
      const ctrl = new AbortController();
      const t = setTimeout(() => ctrl.abort(), 1600);
      const localRes = await fetch('http://127.0.0.1:8765/receive-strings', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ xmlContent, fileName, packageName }),
        signal: ctrl.signal,
      });
      clearTimeout(t);
      if (localRes.ok) {
        localDelivered = true;
      }
    } catch {
      // Le récepteur local --listen n'est pas encore démarré : on passe par le relais cloud 1-clic
    }

    // 2. Relais cloud AutoPro (valable 30 min) pour récupération directe en 1 ligne depuis Termux
    try {
      const res = await apiFetch('/api/translate/termux-handoff', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ xmlContent, fileName, packageName }),
      });
      const data = await res.json();
      if (res.ok && data?.code) {
        const cmd = `curl -fsSL "https://autopro-suitebacken.onrender.com/api/translate/termux-handoff/${data.code}" -o ~/autopro_translate_work/${fileName}`;
        setTermuxHandoffCmd(cmd);
        void navigator.clipboard.writeText(cmd).catch(() => {});
        setXmlStatus(
          localDelivered
            ? `Envoyé directement dans Termux (~/autopro_translate_work/received/${fileName}) ! Code relais ${data.code} également prêt.`
            : `Prêt pour Termux ! Commande copiée (Code ${data.code}) : collez dans Termux pour recevoir ${fileName} automatiquement.`
        );
      } else if (localDelivered) {
        setXmlStatus(`Envoyé directement dans Termux (~/autopro_translate_work/received/${fileName}) !`);
      } else {
        setXmlStatus(data?.error || 'Impossible de préparer le transfert Termux.');
      }
    } catch {
      if (localDelivered) {
        setXmlStatus(`Envoyé directement dans Termux (~/autopro_translate_work/received/${fileName}) !`);
      } else {
        setXmlStatus('Démarrez "bash agent.sh --listen" dans Termux ou utilisez Télécharger puis cp ~/storage/downloads/strings_translated_*.xml ~/autopro_translate_work/.');
      }
    } finally {
      setIsSendingToTermux(false);
    }
  };

  const handleXmlFileUpload = async (file: File | undefined) => {
    if (!file) return;
    const text = await file.text();
    setXmlInput(text);
    handleTranslateXml(text);
  };

  return (
    <div className="p-4 sm:p-5 rounded-2xl bg-slate-900/75 border border-cyan-500/35 space-y-4 shadow-lg">
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 pb-3 border-b border-slate-800">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <Terminal className="w-5 h-5 text-cyan-400 shrink-0" />
            <h2 className="text-base sm:text-lg font-extrabold text-white">
              Agent Termux + ADB Web Wi-Fi (Extraire → Traduire → Réinjecter)
            </h2>
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-cyan-500/15 border border-cyan-500/40 text-[10px] font-bold text-cyan-300">
              <ShieldCheck className="w-3 h-3" />
              Sauvegarde Anti-Brick
            </span>
          </div>
          <p className="text-xs text-slate-400">
            Exécutez l&apos;agent sur votre smartphone Termux pour extraire l&apos;APK du poste chinois en ADB Wi-Fi, traduire automatiquement <code className="text-cyan-300">strings.xml</code> avec les 1 487 entrées (Coolray + Master), recompiler et réinjecter sans câble.
          </p>
        </div>

        <button
          type="button"
          disabled={isDownloadingAgent}
          onClick={() => void handleDownloadTermuxAgent()}
          className={`px-3.5 py-2 rounded-xl font-extrabold text-xs flex items-center gap-1.5 shrink-0 transition-colors cursor-pointer ${
            canDownload
              ? 'bg-cyan-500 hover:bg-cyan-400 text-slate-950'
              : 'bg-slate-800 hover:bg-slate-700 border border-amber-500/40 text-amber-300'
          }`}
        >
          {canDownload ? <Download className="w-4 h-4" /> : <Lock className="w-4 h-4" />}
          <span>{canDownload ? 'Télécharger Agent Termux (.sh)' : 'Agent Termux (.sh) Verrouillé'}</span>
        </button>
      </div>

      {/* Config IP ADB Wi-Fi + Commande Termux */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
        <div>
          <label className="block text-slate-300 font-semibold mb-1 flex items-center gap-1.5">
            <Wifi className="w-3.5 h-3.5 text-emerald-400" />
            <span>IP:Port ADB Wi-Fi du Poste Chinois</span>
          </label>
          <input
            type="text"
            value={tabletIp}
            onChange={(e) => setTabletIp(e.target.value)}
            placeholder="192.168.43.100:5555"
            className="w-full bg-slate-950 border border-slate-700 rounded-xl px-3 py-2 font-mono text-cyan-300 focus:outline-none focus:border-cyan-400"
          />
        </div>
        <div>
          <label className="block text-slate-300 font-semibold mb-1">Package APK cible (référence)</label>
          <input
            type="text"
            value={packageName}
            onChange={(e) => setPackageName(e.target.value)}
            placeholder="com.ecarx.launcher"
            className="w-full bg-slate-950 border border-slate-700 rounded-xl px-3 py-2 font-mono text-slate-200 focus:outline-none focus:border-cyan-400"
          />
        </div>
      </div>

      <div className="space-y-2 text-xs font-mono">
        <div className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-slate-950 border border-slate-800">
          {canDownload ? (
            <code className="text-emerald-300 truncate">{termuxOneLiner}</code>
          ) : (
            <span className="text-amber-300 font-sans text-xs flex items-center gap-1.5">
              <Lock className="w-3.5 h-3.5 shrink-0" />
              <span>Téléchargement script Termux protégé — autorisation Admin / Clé Pass requise</span>
            </span>
          )}
          <button
            type="button"
            onClick={() => void handleCopyAuthorizedTermuxCommand()}
            className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 flex items-center gap-1 shrink-0 cursor-pointer font-sans font-bold"
          >
            {!canDownload ? (
              <Lock className="w-3.5 h-3.5 text-amber-400" />
            ) : copiedId === 'termux' ? (
              <Check className="w-3.5 h-3.5 text-emerald-400" />
            ) : (
              <Copy className="w-3.5 h-3.5" />
            )}
            <span>
              {!canDownload ? 'Débloquer' : copiedId === 'termux' ? 'Copié' : 'Copier Termux'}
            </span>
          </button>
        </div>

        <div className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-slate-950 border border-slate-800">
          <code className="text-amber-300 truncate">{adbReinjectCmd}</code>
          <button
            type="button"
            onClick={() => copyText('adb', adbReinjectCmd)}
            className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 flex items-center gap-1 shrink-0 cursor-pointer font-sans font-bold"
          >
            {copiedId === 'adb' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
            <span>{copiedId === 'adb' ? 'Copié' : 'Copier ADB Wi-Fi'}</span>
          </button>
        </div>
      </div>

      {/* Traduction directe strings.xml extrait */}
      <div className="p-3.5 rounded-xl bg-slate-950/75 border border-slate-800 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs font-bold text-slate-200 flex items-center gap-1.5">
            <FileCode className="w-4 h-4 text-amber-400" />
            <span>Traduire un fichier strings.xml extrait (Coolray + Master + IA)</span>
          </span>

          <label className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-xs font-bold text-cyan-300 flex items-center gap-1.5 cursor-pointer">
            <Upload className="w-3.5 h-3.5" />
            <span>Importer strings.xml</span>
            <input
              type="file"
              accept=".xml,text/xml,application/xml"
              className="hidden"
              onChange={(e) => {
                const file = e.target.files?.[0];
                e.target.value = '';
                void handleXmlFileUpload(file);
              }}
            />
          </label>
        </div>

        <textarea
          rows={4}
          value={xmlInput}
          onChange={(e) => setXmlInput(e.target.value)}
          placeholder={'<resources>\n  <string name="ac_title">空调</string>\n  <string name="cam_360">全景影像 / 360度</string>\n</resources>'}
          className="w-full bg-slate-900 border border-slate-800 rounded-xl p-2.5 text-xs font-mono text-slate-200 focus:outline-none focus:border-cyan-500"
        />

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => handleTranslateXml()}
            className="px-3.5 py-2 rounded-xl bg-amber-500 hover:bg-amber-400 text-slate-950 text-xs font-extrabold cursor-pointer"
          >
            Traduire strings.xml (Dictionnaires Offline)
          </button>

          {parsedRows.some((r) => r.matchedBy === 'unchanged' && r.original.trim().length > 0) && (
            <button
              type="button"
              disabled={isAiRunning}
              onClick={() => void handleCompleteRemainingWithAi()}
              className="px-3.5 py-2 rounded-xl bg-cyan-500/20 hover:bg-cyan-500/30 border border-cyan-500/50 text-cyan-200 text-xs font-bold flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
            >
              <Sparkles className={`w-3.5 h-3.5 ${isAiRunning ? 'animate-spin' : ''}`} />
              <span>
                {isAiRunning
                  ? 'Traduction IA...'
                  : `Traduire avec IA (${parsedRows.filter((r) => r.matchedBy === 'unchanged').length} restants)`}
              </span>
            </button>
          )}

          {parsedRows.length > 0 && (
            <>
              <button
                type="button"
                disabled={isSendingToTermux}
                onClick={() => void handleSendToTermux()}
                className={`px-3.5 py-2 rounded-xl text-xs font-extrabold flex items-center gap-1.5 cursor-pointer disabled:opacity-50 ${
                  canDownload
                    ? 'bg-cyan-500 hover:bg-cyan-400 text-slate-950'
                    : 'bg-slate-800 hover:bg-slate-700 border border-amber-500/40 text-amber-300'
                }`}
              >
                {canDownload ? <Send className="w-3.5 h-3.5" /> : <Lock className="w-3.5 h-3.5" />}
                <span>{isSendingToTermux ? 'Envoi Termux...' : 'Envoyer vers Termux (1 clic)'}</span>
              </button>

              <button
                type="button"
                onClick={handleDownloadTranslatedXml}
                className={`px-3.5 py-2 rounded-xl text-xs font-extrabold flex items-center gap-1.5 cursor-pointer ${
                  canDownload
                    ? 'bg-emerald-500 hover:bg-emerald-400 text-slate-950'
                    : 'bg-slate-800 hover:bg-slate-700 border border-amber-500/40 text-amber-300'
                }`}
              >
                {canDownload ? <Download className="w-3.5 h-3.5" /> : <Lock className="w-3.5 h-3.5" />}
                <span>Télécharger strings.xml traduit</span>
              </button>
            </>
          )}
        </div>

        {xmlStatus && <div className="text-xs text-cyan-300 font-semibold">{xmlStatus}</div>}

        {termuxHandoffCmd && (
          <div className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-slate-900 border border-cyan-500/40 text-xs font-mono">
            <code className="text-emerald-300 truncate">{termuxHandoffCmd}</code>
            <button
              type="button"
              onClick={() => copyText('handoff', termuxHandoffCmd)}
              className="px-2.5 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 flex items-center gap-1 shrink-0 cursor-pointer font-sans font-bold"
            >
              {copiedId === 'handoff' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copiedId === 'handoff' ? 'Copié' : 'Copier'}</span>
            </button>
          </div>
        )}

        {parsedRows.length > 0 && (
          <div className="max-h-48 overflow-y-auto divide-y divide-slate-800/80 border border-slate-800 rounded-xl bg-slate-900/70">
            {parsedRows.slice(0, 50).map((row, i) => (
              <div key={`${row.name}-${i}`} className="px-3 py-2 text-xs flex flex-col sm:flex-row sm:items-center justify-between gap-1">
                <span className="font-mono text-cyan-400 text-[11px]">{row.name}</span>
                <span className="text-slate-400 truncate max-w-[220px]">{row.original}</span>
                <span className="font-semibold text-amber-300 truncate max-w-[260px]">{row.translated}</span>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
};
