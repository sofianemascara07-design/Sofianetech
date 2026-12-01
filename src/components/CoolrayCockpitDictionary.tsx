import React, { useMemo, useState } from 'react';
import {
  Search,
  AlertTriangle,
  ExternalLink,
  Download,
  ShieldCheck,
  Car,
} from 'lucide-react';

type CockpitEntryType = 'voyant' | 'message';
type CockpitLangKey = 'francais' | 'english' | 'arabe';

interface CoolrayEntry {
  type: CockpitEntryType;
  categorie: string;
  chinois: string;
  pinyin: string;
  francais: string;
  english: string;
  arabe: string;
  statut: 'Base catalogue' | 'À vérifier';
  notes: string;
}

const COOLRAY_COCKPIT_DATA: CoolrayEntry[] = [
  { type: 'voyant', categorie: 'Rouge', chinois: '机油压力过低', pinyin: 'jīyóu yālì guò dī', francais: 'Pression d’huile basse', english: 'Low oil pressure', arabe: 'ضغط زيت المحرك منخفض', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Rouge', chinois: '冷却液温度过高', pinyin: 'lěngquèyè wēndù guò gāo', francais: 'Surchauffe moteur', english: 'Coolant temperature too high', arabe: 'درجة حرارة سائل التبريد مرتفعة', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Rouge', chinois: '制动系统故障', pinyin: 'zhìdòng xìtǒng gùzhàng', francais: 'Défaut du système de freinage', english: 'Brake system fault', arabe: 'عطل في نظام الفرامل', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Rouge', chinois: '蓄电池 / 充电系统故障', pinyin: 'xùdiànchí / chōngdiàn xìtǒng gùzhàng', francais: 'Défaut batterie / charge', english: 'Battery / charging fault', arabe: 'عطل في البطارية / نظام الشحن', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Rouge', chinois: '安全气囊故障', pinyin: 'ānquán qìnáng gùzhàng', francais: 'Défaut airbag (SRS)', english: 'Airbag (SRS) fault', arabe: 'عطل في الوسادة الهوائية', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Rouge', chinois: '变速箱过热 / 故障', pinyin: 'biànsùxiāng guòrè / gùzhàng', francais: 'Surchauffe / défaut de boîte', english: 'Transmission overheating / fault', arabe: 'ارتفاع حرارة / عطل علبة السرعات', statut: 'À vérifier', notes: 'Type de boîte (7DCT, CVT, 5MT) à confirmer selon la version' },
  { type: 'voyant', categorie: 'Orange', chinois: '发动机故障灯', pinyin: 'fādòngjī gùzhàng dēng', francais: 'Témoin moteur', english: 'Check engine', arabe: 'مصباح عطل المحرك', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Orange', chinois: 'EPC 故障灯', pinyin: 'EPC gùzhàng dēng', francais: 'Défaut gestion moteur', english: 'Engine power control fault', arabe: 'عطل في التحكم بقدرة المحرك', statut: 'À vérifier', notes: 'EPC est un terme Volkswagen ; confirmer le libellé exact chez Geely' },
  { type: 'voyant', categorie: 'Orange', chinois: '胎压异常', pinyin: 'tāiyā yìcháng', francais: 'Pression des pneus anormale', english: 'Abnormal tire pressure', arabe: 'ضغط الإطارات غير طبيعي', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Orange', chinois: '车身稳定系统', pinyin: 'chēshēn wěndìng xìtǒng', francais: 'Contrôle de stabilité (ESC)', english: 'Stability control (ESC)', arabe: 'نظام الثبات الإلكتروني', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Orange', chinois: '电子助力转向故障', pinyin: 'diànzǐ zhùlì zhuǎnxiàng gùzhàng', francais: 'Défaut direction assistée', english: 'Power steering fault', arabe: 'عطل في المقود المساعد الكهربائي', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Orange', chinois: '颗粒捕集器再生', pinyin: 'kēlì bǔjíqì zàishēng', francais: 'Régénération du filtre à particules', english: 'Particulate filter regeneration', arabe: 'تجديد فلتر الجسيمات', statut: 'À vérifier', notes: 'Présence et affichage de ce voyant à confirmer pour le modèle' },
  { type: 'voyant', categorie: 'Orange', chinois: '前碰撞预警受限', pinyin: 'qián pèngzhuàng yùjǐng shòuxiàn', francais: 'Alerte de collision limitée', english: 'Forward collision warning limited', arabe: 'إنذار التصادم الأمامي محدود', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Vert', chinois: '自动驻车', pinyin: 'zìdòng zhùchē', francais: 'Maintien automatique à l’arrêt', english: 'Auto Hold', arabe: 'الإيقاف التلقائي (Auto Hold)', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Vert', chinois: '车道保持辅助', pinyin: 'chēdào bǎochí fǔzhù', francais: 'Maintien dans la voie', english: 'Lane keeping assist', arabe: 'مساعد البقاء في المسار', statut: 'Base catalogue', notes: '' },
  { type: 'voyant', categorie: 'Vert', chinois: '换挡提示', pinyin: 'huàndǎng tíshì', francais: 'Indicateur de rapport', english: 'Gear shift indicator', arabe: 'مؤشر تغيير السرعة', statut: 'À vérifier', notes: 'Boîte manuelle seulement' },
  { type: 'message', categorie: 'Démarrage', chinois: '请踩下制动踏板按启动按钮', pinyin: 'qǐng cǎixià zhìdòng tàbǎn àn qǐdòng ànniǔ', francais: 'Appuyez sur le frein, puis sur Start', english: 'Press the brake pedal, then the start button', arabe: 'اضغط على دواسة الفرامل ثم زر التشغيل', statut: 'Base catalogue', notes: 'Boîtes automatiques' },
  { type: 'message', categorie: 'Démarrage', chinois: '请踩下离合器踏板启动', pinyin: 'qǐng cǎixià líhéqì tàbǎn qǐdòng', francais: 'Appuyez sur l’embrayage pour démarrer', english: 'Press the clutch pedal to start', arabe: 'اضغط على دواسة القابض للتشغيل', statut: 'Base catalogue', notes: 'Boîte manuelle' },
  { type: 'message', categorie: 'Clé', chinois: '未检测到智能钥匙', pinyin: 'wèi jiǎncè dào zhìnéng yàoshi', francais: 'Clé intelligente non détectée', english: 'Smart key not detected', arabe: 'لم يتم اكتشاف المفتاح الذكي', statut: 'Base catalogue', notes: '' },
  { type: 'message', categorie: 'Clé', chinois: '钥匙电量低，请更换电池', pinyin: 'yàoshi diànliàng dī, qǐng gēnghuàn diànchí', francais: 'Pile de la clé faible, remplacez-la', english: 'Key battery low, please replace', arabe: 'بطارية المفتاح منخفضة، يرجى استبدالها', statut: 'Base catalogue', notes: '' },
  { type: 'message', categorie: 'Sécurité', chinois: '请系好安全带', pinyin: 'qǐng jìhǎo ānquándài', francais: 'Attachez votre ceinture', english: 'Please fasten your seat belt', arabe: 'يرجى ربط حزام الأمان', statut: 'Base catalogue', notes: '' },
  { type: 'message', categorie: 'Sécurité', chinois: '车门未关好', pinyin: 'chēmén wèi guānhǎo', francais: 'Porte mal fermée', english: 'Door not properly closed', arabe: 'الباب غير مغلق جيدًا', statut: 'Base catalogue', notes: '' },
  { type: 'message', categorie: 'Conduite', chinois: '请将档位挂入P档', pinyin: 'qǐng jiāng dǎngwèi guàrù P dǎng', francais: 'Placez le levier sur P', english: 'Please shift to P', arabe: 'يرجى وضع ناقل الحركة على الوضع P', statut: 'Base catalogue', notes: '' },
  { type: 'message', categorie: 'Entretien', chinois: '保养提示', pinyin: 'bǎoyǎng tíshì', francais: 'Rappel d’entretien', english: 'Maintenance reminder', arabe: 'تذكير بالصيانة', statut: 'Base catalogue', notes: '' },
];

const TYPE_FILTERS: Array<{ key: 'all' | CockpitEntryType; label: string }> = [
  { key: 'all', label: 'Tout' },
  { key: 'voyant', label: 'Voyants' },
  { key: 'message', label: 'Messages' },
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
    if (entry.type !== 'voyant') return 'border-l-slate-600';
    if (entry.categorie === 'Rouge') return 'border-l-rose-500';
    if (entry.categorie === 'Orange') return 'border-l-amber-400';
    if (entry.categorie === 'Vert') return 'border-l-emerald-400';
    return 'border-l-slate-600';
  };

  return (
    <div className="p-4 sm:p-5 rounded-2xl bg-slate-900/75 border border-amber-500/35 space-y-4 shadow-lg">
      {/* En-tête + Badges de vérification & liens PWA */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 pb-3 border-b border-slate-800">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <Car className="w-5 h-5 text-amber-400 shrink-0" />
            <h2 className="text-base sm:text-lg font-extrabold text-white">
              Cockpit Coolray : Traducteur Chinois (Voyants &amp; Messages)
            </h2>
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-emerald-500/15 border border-emerald-500/40 text-[10px] font-bold text-emerald-300">
              <ShieldCheck className="w-3 h-3" />
              PWA Vérifiée &amp; Installée
            </span>
          </div>
          <p className="text-xs text-slate-400">
            Tapez en français, anglais, arabe, pinyin ou collez le texte chinois du compteur Coolray ({COOLRAY_COCKPIT_DATA.length} entrées hors-ligne).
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
            <span>Ouvrir App PWA Autonome</span>
          </a>

          <a
            href="/cockpit-coolray/Cockpit-Coolray-PWA.zip"
            download="Cockpit-Coolray-PWA.zip"
            className="px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 border border-slate-700 text-slate-200 font-bold text-xs flex items-center gap-1.5 transition-colors"
          >
            <Download className="w-3.5 h-3.5 text-amber-400" />
            <span>Télécharger .ZIP</span>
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
            placeholder="Ex : huile, airbag, 安全气囊, ceinture, 7DCT..."
            aria-label="Rechercher un voyant ou message chinois Coolray"
            className="w-full pl-10 pr-4 py-3 rounded-xl bg-slate-950 border border-slate-700 focus:border-amber-400 outline-none text-sm text-white placeholder:text-slate-500"
          />
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Filtrer par type">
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
        {filteredEntries.length} résultat{filteredEntries.length > 1 ? 's' : ''}
      </div>

      {/* Grille des cartes */}
      {filteredEntries.length === 0 ? (
        <div className="p-6 text-center rounded-xl bg-slate-950/60 border border-slate-800 text-xs text-slate-400">
          Aucun résultat. Essayez un autre mot-clé, le pinyin ou collez le texte chinois.
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3 max-h-[540px] overflow-y-auto pr-1">
          {filteredEntries.map((entry) => {
            const otherLangs = LANG_OPTIONS.filter((l) => l.key !== primaryLang);
            const mainText = entry[primaryLang];
            const isMainRtl = primaryLang === 'arabe';

            return (
              <article
                key={`${entry.type}-${entry.chinois}`}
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
