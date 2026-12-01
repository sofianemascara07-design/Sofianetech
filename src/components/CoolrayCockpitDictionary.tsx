import React, { useMemo, useState } from 'react';
import {
  Search,
  AlertTriangle,
  ExternalLink,
  Download,
  ShieldCheck,
  Car,
  FileSpreadsheet,
} from 'lucide-react';
import coolrayGlossaryRaw from '../data/coolrayGlossary.json';

type CockpitEntryType = 'voyant' | 'message' | 'menu' | 'clim';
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

const COOLRAY_COCKPIT_DATA = coolrayGlossaryRaw as CoolrayEntry[];

const TYPE_FILTERS: Array<{ key: 'all' | CockpitEntryType; label: string }> = [
  { key: 'all', label: 'Tout' },
  { key: 'voyant', label: 'Voyants' },
  { key: 'message', label: 'Messages' },
  { key: 'menu', label: 'Écran central' },
  { key: 'clim', label: 'Climatisation' },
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

export const CoolrayCockpitDictionary: React.FC = () => {
  const [query, setQuery] = useState('');
  const [typeFilter, setTypeFilter] = useState<'all' | CockpitEntryType>('all');
  const [primaryLang, setPrimaryLang] = useState<CockpitLangKey>('francais');

  const filteredEntries = useMemo(() => {
    const q = normalizeText(query.trim());
    return COOLRAY_COCKPIT_DATA.filter((entry) => {
      if (typeFilter !== 'all' && entry.type !== typeFilter) return false;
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

  const getBorderClass = (entry: CoolrayEntry) => {
    if (entry.type === 'voyant') {
      if (entry.categorie === 'Rouge') return 'border-l-rose-500';
      if (entry.categorie === 'Orange') return 'border-l-amber-400';
      if (entry.categorie === 'Vert') return 'border-l-emerald-400';
    }
    if (entry.type === 'menu') return 'border-l-cyan-500';
    if (entry.type === 'clim') return 'border-l-sky-400';
    return 'border-l-slate-600';
  };

  return (
    <div className="p-4 sm:p-5 rounded-2xl bg-slate-900/75 border border-amber-500/35 space-y-4 shadow-lg">
      {/* En-tête + Badges de vérification & liens PWA / Excel / CSV */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 pb-3 border-b border-slate-800">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <Car className="w-5 h-5 text-amber-400 shrink-0" />
            <h2 className="text-base sm:text-lg font-extrabold text-white">
              Cockpit Coolray : Traducteur Chinois (Voyants, Écran Central &amp; Clim)
            </h2>
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-emerald-500/15 border border-emerald-500/40 text-[10px] font-bold text-emerald-300">
              <ShieldCheck className="w-3 h-3" />
              PWA v2 Vérifiée · {COOLRAY_COCKPIT_DATA.length} Entrées
            </span>
          </div>
          <p className="text-xs text-slate-400">
            Voyants (16), Messages (8), Écran central (22) &amp; Climatisation (12) — recherche en français, anglais, arabe RTL, pinyin ou chinois.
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
            <span>Ouvrir App PWA Hors-Ligne</span>
          </a>

          <a
            href="/cockpit-coolray/Glossaire_Coolray_cockpit.xlsx"
            download="Glossaire_Coolray_cockpit.xlsx"
            className="px-3 py-2 rounded-xl bg-emerald-950/60 hover:bg-emerald-900/60 border border-emerald-500/40 text-emerald-300 font-bold text-xs flex items-center gap-1.5 transition-colors"
          >
            <FileSpreadsheet className="w-3.5 h-3.5" />
            <span>Excel (.XLSX)</span>
          </a>

          <a
            href="/cockpit-coolray/Glossaire_Coolray_cockpit.csv"
            download="Glossaire_Coolray_cockpit.csv"
            className="px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-200 font-bold text-xs flex items-center gap-1.5 transition-colors"
          >
            <Download className="w-3.5 h-3.5 text-cyan-400" />
            <span>CSV</span>
          </a>

          <a
            href="/cockpit-coolray/Cockpit-Coolray-PWA.zip"
            download="Cockpit-Coolray-PWA.zip"
            className="px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-200 font-bold text-xs flex items-center gap-1.5 transition-colors"
          >
            <Download className="w-3.5 h-3.5 text-amber-400" />
            <span>.ZIP</span>
          </a>
        </div>
      </div>

      {/* Barre de recherche & filtres */}
      <div className="space-y-2.5">
        <div className="relative">
          <Search className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Ex : huile, airbag, 安全气囊, 360, ventilation, siège, lavage..."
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
                  onClick={() => setTypeFilter(f.key)}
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
        {filteredEntries.length} résultat{filteredEntries.length > 1 ? 's' : ''} sur {COOLRAY_COCKPIT_DATA.length}
      </div>

      {/* Grille des cartes */}
      {filteredEntries.length === 0 ? (
        <div className="p-6 text-center rounded-xl bg-slate-950/60 border border-slate-800 text-xs text-slate-400">
          Aucun résultat. Essayez un autre mot-clé, le pinyin ou collez le texte chinois.
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3 max-h-[540px] overflow-y-auto pr-1">
          {filteredEntries.map((entry, idx) => {
            const otherLangs = LANG_OPTIONS.filter((l) => l.key !== primaryLang);
            const mainText = entry[primaryLang];
            const isMainRtl = primaryLang === 'arabe';

            return (
              <article
                key={`${entry.type}-${entry.chinois}-${idx}`}
                className={`p-3.5 rounded-xl bg-slate-950/90 border border-slate-800 border-l-4 ${getBorderClass(
                  entry
                )} space-y-2`}
              >
                <div>
                  <div className="text-lg font-extrabold text-white" lang="zh">
                    {entry.chinois}
                  </div>
                  <div className="text-xs text-slate-400 font-mono">{entry.pinyin}</div>
                </div>

                <div
                  dir={isMainRtl ? 'rtl' : 'ltr'}
                  lang={isMainRtl ? 'ar' : undefined}
                  className={`text-sm font-bold text-amber-300 ${isMainRtl ? 'text-right text-base' : ''}`}
                >
                  {mainText}
                </div>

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
                  {entry.notes && (
                    <span className="text-slate-400">{entry.notes}</span>
                  )}
                </div>
              </article>
            );
          })}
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
