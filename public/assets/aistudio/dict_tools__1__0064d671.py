#!/usr/bin/env python3
"""dict_tools.py : dictionnaire et tri des APK pour AutoPro (Termux, Linux, Windows).
Lecture seule sur les APK. Aucune dépendance externe (keytool est facultatif).

  merge   SOURCES... --out DOSSIER [--trust N]   fusionne et nettoie les dictionnaires
  check   DICTIONNAIRE                           contrôle un dictionnaire (code retour 1 si erreur)
  missing --dict DICT APK... [--out FICHIER]     liste les chaînes chinoises NON couvertes
  rank    DOSSIER_EXTRACTION [--framework APK]   classe les APK extraits par intérêt de traduction

Sources acceptées : .json (listes zh/fr/en/ar, ou chinois/francais, ou {"entrees": [...]}),
.py (dictionnaire Python, lu sans l'exécuter), .tsv (chinois<TAB>français[<TAB>anglais<TAB>arabe]).
"""
import argparse, ast, csv, glob, json, os, re, struct, subprocess, sys, zipfile
from collections import Counter, defaultdict

PH = re.compile(r'%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]|\{\w*\}')
TAG = re.compile(r'</?[a-zA-Z][^>]*>')
ESC = re.compile(r'\\[nt]')
HAN = re.compile(r'[\u3400-\u9fff]')
KANA = re.compile(r'[\u3040-\u30ff]')


def sig(s):
    return (sorted(PH.findall(s)), sorted(TAG.findall(s)), sorted(ESC.findall(s)))


# --------------------------------------------------------------------------- lecture
def load_any(path):
    ext = os.path.splitext(path)[1].lower()
    rows = []
    if ext == '.py':
        tree = ast.parse(open(path, encoding='utf-8').read())
        for node in tree.body:
            if isinstance(node, ast.Assign) and isinstance(node.value, ast.Dict):
                for k, v in zip(node.value.keys, node.value.values):
                    try:
                        rows.append({'zh': ast.literal_eval(k), 'fr': ast.literal_eval(v)})
                    except Exception:
                        pass
                break
    elif ext == '.json':
        raw = json.load(open(path, encoding='utf-8'))
        if isinstance(raw, dict) and 'entrees' in raw:
            raw = raw['entrees']
        if isinstance(raw, dict):
            rows = [{'zh': k, 'fr': v} for k, v in raw.items() if isinstance(v, str)]
        else:
            for r in raw:
                if not isinstance(r, dict):
                    continue
                zh = r.get('zh') or r.get('chinois')
                if zh:
                    rows.append({'zh': zh, 'fr': r.get('fr') or r.get('francais') or '',
                                 'en': r.get('en') or r.get('english') or '',
                                 'ar': r.get('ar') or r.get('arabe') or '',
                                 'exact': r.get('exact')})
    else:
        for line in open(path, encoding='utf-8'):
            p = line.rstrip('\n').split('\t')
            if len(p) >= 2 and HAN.search(p[0]):
                rows.append({'zh': p[0], 'fr': p[1], 'en': p[2] if len(p) > 2 else '',
                             'ar': p[3] if len(p) > 3 else ''})
    for r in rows:
        r.setdefault('en', ''); r.setdefault('ar', '')
        r['src'] = os.path.basename(path)
    return rows


# --------------------------------------------------------------------------- nettoyage
def norm_val(zh, v):
    v = (v or '').strip()
    v = v.replace('&apos;', "'").replace('&quot;', '"').replace('&amp;', '&')
    if "\\'" in v and "\\'" not in zh:
        v = v.replace("\\'", "'")
    return v


def clean(r, trusted):
    """Retourne (entrée, statut, raison) ; statut : ok | revoir | rejet."""
    zh = r['zh']
    if not HAN.search(zh):
        return None, 'rejet', 'clé sans chinois'
    out = dict(r)
    for lg in ('fr', 'en', 'ar'):
        out[lg] = norm_val(zh, r.get(lg, ''))
    if not out['fr']:
        return None, 'rejet', 'traduction française vide'
    for lg in ('fr', 'en', 'ar'):
        v = out[lg]
        if not v:
            continue
        if '<string' in v or '</string>' in v:
            return None, 'rejet', f'XML dans la valeur ({lg})'
        if '™' in v or '\ufffd' in v:
            return None, 'rejet', f'caractère douteux ({lg})'
        if sig(zh) != sig(v):
            return None, 'rejet', f'variables ou balises incohérentes ({lg})'
        if PH.sub('', v).count('%') != PH.sub('', zh).count('%'):
            return None, 'rejet', f'symbole % isolé ou format invalide ({lg})'
    out['exact'] = bool(r.get('exact')) or len(zh.strip()) <= 3
    if not trusted:
        if set(re.findall(r'\d+', out['fr'])) - set(re.findall(r'\d+', zh)):
            return out, 'revoir', 'chiffres absents du chinois (traduction douteuse)'
        if len(zh.strip()) <= 2:
            return out, 'revoir', 'clé très courte : à valider à la main'
    return out, 'ok', ''


def cmd_merge(a):
    merged, conflicts, review, rejects = {}, [], [], []
    for i, path in enumerate(a.sources):
        trusted = i < a.trust
        for r in load_any(path):
            out, st, why = clean(r, trusted)
            if st == 'rejet':
                rejects.append((r['src'], r['zh'], r.get('fr', ''), why)); continue
            if st == 'revoir':
                review.append((r['src'], r['zh'], out['fr'], why)); continue
            k = out['zh']
            if k in merged:
                old = merged[k]
                if old['fr'].strip().lower() != out['fr'].strip().lower():
                    conflicts.append((k, old['src'], old['fr'], out['src'], out['fr']))
                else:
                    for lg in ('en', 'ar'):
                        old[lg] = old[lg] or out[lg]
            else:
                merged[k] = out
    os.makedirs(a.out, exist_ok=True)
    entries = [{'zh': e['zh'], 'fr': e['fr'], 'en': e['en'], 'ar': e['ar'], 'exact': e['exact'], 'src': e['src']}
               for e in merged.values()]
    json.dump({'nom': 'Dictionnaire AutoPro fusionné', 'nombre': len(entries), 'entrees': entries},
              open(os.path.join(a.out, 'dict_fusionne.json'), 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)

    def tsv(name, head, rows):
        with open(os.path.join(a.out, name), 'w', encoding='utf-8', newline='') as f:
            w = csv.writer(f, delimiter='\t', lineterminator='\n'); w.writerow(head); w.writerows(rows)
    tsv('a_revoir.tsv', ['source', 'chinois', 'francais', 'raison'], review)
    tsv('rejets.tsv', ['source', 'chinois', 'francais', 'raison'], rejects)
    tsv('conflits.tsv', ['chinois', 'source_gardee', 'valeur_gardee', 'autre_source', 'autre_valeur'], conflicts)
    why = Counter(r[3] for r in rejects)
    print(f"Fusionné : {len(entries)} entrées ({sum(e['exact'] for e in entries)} en correspondance EXACTE obligatoire)")
    print(f"À revoir à la main : {len(review)} | rejetées : {len(rejects)} | conflits : {len(conflicts)}")
    for k, n in why.most_common(6):
        print(f"   rejet ({n}) : {k}")
    print("Fichiers dans", a.out)


def cmd_check(a):
    rows = load_any(a.dict)
    st = Counter(); bad = 0
    for r in rows:
        out, s, why = clean(r, False)
        st[s] += 1
        if s == 'rejet':
            bad += 1; print(f"  ERREUR  {r['zh'][:30]!r} : {why}")
    print(f"{len(rows)} entrées | ok {st['ok']} | à revoir {st['revoir']} | rejet {st['rejet']}")
    sys.exit(1 if bad else 0)


# --------------------------------------------------------------------------- lecture des APK
def dex_strings(d):
    n, off = struct.unpack('<II', d[0x38:0x40])
    out = []
    for i in range(n):
        p = struct.unpack('<I', d[off + 4 * i:off + 4 * i + 4])[0]
        while d[p] & 0x80:
            p += 1
        p += 1
        q = d.index(b'\x00', p)
        out.append(d[p:q].decode('utf-8', 'ignore'))
    return out


def pool(d, off):
    ty, hs, sz, cnt, sc, fl, ss, st = struct.unpack('<HHIIIIII', d[off:off + 28])
    offs = struct.unpack('<%dI' % cnt, d[off + hs:off + hs + 4 * cnt])
    base, out = off + ss, []
    for o in offs:
        q = base + o
        try:
            if fl & 0x100:
                l = d[q]; q += 1
                if l & 0x80: q += 1
                l2 = d[q]; q += 1
                if l2 & 0x80: l2 = ((l2 & 0x7f) << 8) | d[q]; q += 1
                out.append(d[q:q + l2].decode('utf8', 'ignore'))
            else:
                l = struct.unpack('<H', d[q:q + 2])[0]; q += 2
                if l & 0x8000: l = ((l & 0x7fff) << 16) | struct.unpack('<H', d[q:q + 2])[0]; q += 2
                out.append(d[q:q + 2 * l].decode('utf16', 'ignore'))
        except Exception:
            out.append('')
    return out


def manifest_info(d):
    ty, hs, sz = struct.unpack('<HHI', d[8:16])
    S = pool(d, 8)
    nm = lambda i: S[i] if 0 <= i < len(S) else str(i)
    p, info = 8 + struct.unpack('<I', d[12:16])[0], {}
    while p < len(d):
        t, h, s = struct.unpack('<HHI', d[p:p + 8])
        if t == 0x0102:
            ns, name, ao, asz, ac, _, _, _ = struct.unpack('<IIHHHHHH', d[p + 16:p + 36])
            if nm(name) in ('manifest', 'uses-sdk'):
                for i in range(ac):
                    a_ = p + 16 + ao + i * 20
                    ans, an, rv, vs, r0, vt, vd = struct.unpack('<IIIHBBI', d[a_:a_ + 20])
                    info[nm(an)] = nm(rv) if rv != 0xFFFFFFFF else vd
        p += s
    return info


def collect(apk):
    """Chaînes chinoises d'une APK : {chaîne: {'dex','arsc','assets'}}."""
    z = zipfile.ZipFile(apk)
    found = defaultdict(set)
    for n in z.namelist():
        if re.match(r'classes\d*\.dex$', n):
            for s in dex_strings(z.read(n)):
                if HAN.search(s) and not KANA.search(s):
                    found[s].add('dex')
        elif n.startswith('assets/') and re.search(r'\.(json|html?|js|txt|xml|csv)$', n):
            t = z.read(n).decode('utf-8', 'ignore')
            for s in re.findall(r'[\u3400-\u9fff][^\n"<>\\]{0,80}', t):
                found[s.strip()].add('assets')
    if 'resources.arsc' in z.namelist():
        for s in pool(z.read('resources.arsc'), 12):
            if HAN.search(s) and not KANA.search(s):
                found[s].add('arsc')
    return found


def cmd_missing(a):
    keys = {r['zh'] for r in load_any(a.dict)}
    long_keys = [k for k in keys if len(k) >= 3]
    per_apk, kinds = Counter(), defaultdict(set)
    total = 0
    for apk in a.apks:
        f = collect(apk)
        total += len(f)
        for s, k in f.items():
            per_apk[s] += 1; kinds[s] |= k
    exact = [s for s in per_apk if s in keys or s.strip() in keys]
    rest = [s for s in per_apk if s not in exact]
    rows = []
    for s in rest:
        cov = 'partielle' if any(k in s for k in long_keys) else 'aucune'
        rows.append((s, per_apk[s], '+'.join(sorted(kinds[s])), len(s), cov))
    rows.sort(key=lambda r: (r[3] <= 3, -r[1], r[3]))   # phrases utiles d'abord, mots très courts à la fin
    with open(a.out, 'w', encoding='utf-8', newline='') as f:
        w = csv.writer(f, delimiter='\t', lineterminator='\n')
        w.writerow(['chinois', 'nb_apk', 'source', 'longueur', 'couverture', 'francais', 'remarque'])
        for r in rows:
            w.writerow(list(r) + ['', 'mot court : correspondance exacte seulement' if r[3] <= 3 else ''])
    n = len(per_apk)
    print(f"{n} chaînes chinoises distinctes dans {len(a.apks)} APK")
    print(f"  couvertes exactement par le dictionnaire : {len(exact)} ({100 * len(exact) // max(n, 1)} %)")
    print(f"  à traduire : {len(rows)} (dont {sum(1 for r in rows if r[4] == 'partielle')} partiellement couvertes)")
    print(f"  courtes (<= 3 caractères, risque) : {sum(1 for r in rows if r[3] <= 3)}")
    print("Liste à traduire :", a.out, "  (remplir la colonne « francais » puis : merge ... a_traduire.tsv)")


# --------------------------------------------------------------------------- classement des APK extraits
def signer_sha(apk):
    try:
        r = subprocess.run(['keytool', '-printcert', '-jarfile', apk], capture_output=True, text=True, timeout=60)
        m = re.search(r'SHA256:\s*([0-9A-F:]{95})', r.stdout)
        return m.group(1) if m else None
    except Exception:
        return None


SYS_UID = ('android.uid.system', 'android.uid.phone', 'android.uid.bluetooth', 'android.uid.nfc',
           'android.uid.radio', 'android.uid.shell', 'android.uid.networkstack', 'android.uid.log')


def cmd_rank(a):
    fw = signer_sha(a.framework) if a.framework else None
    rows = []
    for apk in sorted(glob.glob(os.path.join(a.dossier, 'apks', '*', '*.apk'))):
        if re.match(r'(split_|\d+_)', os.path.basename(apk)):
            continue
        try:
            z = zipfile.ZipFile(apk)
            info = manifest_info(z.read('AndroidManifest.xml'))
            cjk = len(collect(apk))
        except Exception as e:
            print('  illisible :', apk, e); continue
        uid = str(info.get('sharedUserId', ''))
        sh = signer_sha(apk)
        platform = (fw and sh == fw) or uid.startswith(SYS_UID)
        cls = 'SYSTÈME : ne pas re-signer' if platform else 'remplaçable'
        rows.append([info.get('package', os.path.basename(os.path.dirname(apk))), cjk, os.path.getsize(apk),
                     info.get('versionName', ''), info.get('minSdkVersion', ''), info.get('targetSdkVersion', ''),
                     uid, sh or 'v2 seul ou inconnu', cls])
    rows.sort(key=lambda r: (r[8] != 'remplaçable', -r[1]))
    out = os.path.join(a.dossier, 'priorites.csv')
    with open(out, 'w', encoding='utf-8', newline='') as f:
        w = csv.writer(f, lineterminator='\n')
        w.writerow(['package', 'chaines_chinoises', 'octets', 'version', 'minSdk', 'targetSdk',
                    'sharedUserId', 'signataire_sha256', 'classe'])
        w.writerows(rows)
    print(f"{len(rows)} APK classées -> {out}")
    print(f"{'paquet':42} {'chinois':>7}  classe")
    for r in rows[:15]:
        print(f"{r[0][:42]:42} {r[1]:7}  {r[8]}")
    if not fw:
        print("\nAstuce : ajoutez --framework <dossier>/framework/framework-res.apk pour repérer aussi les APK signées avec la clé plateforme.")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = p.add_subparsers(dest='cmd', required=True)
    m = s.add_parser('merge'); m.add_argument('sources', nargs='+'); m.add_argument('--out', default='dict_sortie')
    m.add_argument('--trust', type=int, default=0, help='les N premières sources sont de confiance')
    m.set_defaults(f=cmd_merge)
    c = s.add_parser('check'); c.add_argument('dict'); c.set_defaults(f=cmd_check)
    x = s.add_parser('missing'); x.add_argument('--dict', required=True); x.add_argument('apks', nargs='+')
    x.add_argument('--out', default='a_traduire.tsv'); x.set_defaults(f=cmd_missing)
    r = s.add_parser('rank'); r.add_argument('dossier'); r.add_argument('--framework'); r.set_defaults(f=cmd_rank)
    a = p.parse_args(); a.f(a)


if __name__ == '__main__':
    main()
