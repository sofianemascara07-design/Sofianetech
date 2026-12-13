#!/usr/bin/env python3
"""vehicle_images.py : photos de véhicules pour AutoPro, avec licence vérifiée pour chacune.

  check   manifeste.json                      refuse toute image sans licence exploitable
  credits manifeste.json --out credits.md     écrit les mentions d'attribution obligatoires
  prepare DOSSIER_ENTREE DOSSIER_SORTIE       réduit en WebP et supprime les métadonnées (GPS, appareil)

Principe : une photo « trouvée sur Internet » n'est PAS utilisable. Chaque image doit avoir une licence
permettant l'usage commercial, ou un accord écrit, ou être votre propre photo.
Ce script contrôle les informations déclarées ; il ne peut pas vérifier qu'elles sont vraies : ouvrez
la page source de chaque image et contrôlez-la vous-même.
"""
import argparse, datetime, json, os, re, sys

ALLOWED = {
    'CC0': 'Domaine public (CC0)',
    'PD': 'Domaine public',
    'CC-BY-2.0': 'CC BY 2.0', 'CC-BY-3.0': 'CC BY 3.0', 'CC-BY-4.0': 'CC BY 4.0',
    'CC-BY-SA-2.0': 'CC BY-SA 2.0', 'CC-BY-SA-3.0': 'CC BY-SA 3.0', 'CC-BY-SA-4.0': 'CC BY-SA 4.0',
    'PROPRE': 'Photo de l\'éditeur',
    'PERMISSION': 'Autorisation écrite',
}
FORBIDDEN_HINTS = ('NC', 'ND')           # CC BY-NC (pas d'usage commercial), CC BY-ND (pas de modification)
REQUIRED = ['id', 'marque', 'modele', 'fichier', 'licence', 'auteur', 'source_url', 'date_verification']


def load(path):
    d = json.load(open(path, encoding='utf-8'))
    return d['images'] if isinstance(d, dict) else d


def problems(e):
    out = []
    for k in REQUIRED:
        if not str(e.get(k, '')).strip():
            out.append(f"champ manquant : {k}")
    lic = str(e.get('licence', '')).upper().replace(' ', '-')
    if lic and any(part in lic.split('-') for part in FORBIDDEN_HINTS):
        out.append(f"licence {e['licence']} interdite : pas d'usage commercial ou pas de modification")
    elif lic and lic not in ALLOWED:
        out.append(f"licence inconnue ou non autorisée : {e.get('licence')}")
    if lic == 'PERMISSION' and not str(e.get('reference_autorisation', '')).strip():
        out.append("autorisation écrite : indiquez la référence (courriel, date, signataire)")
    if lic.startswith('CC-BY') and not str(e.get('licence_url', '')).strip():
        out.append("licence Creative Commons : indiquez l'adresse de la licence")
    if e.get('personnes_visibles') or e.get('plaque_lisible'):
        out.append("personnes ou plaque d'immatriculation lisibles : floutez ou choisissez une autre image")
    if e.get('logo_constructeur_visible') is True and lic != 'PERMISSION':
        out.append("logo de constructeur visible : marque protégée, indiquez l'autorisation ou choisissez une vue sans logo")
    try:
        datetime.date.fromisoformat(str(e.get('date_verification', '')))
    except ValueError:
        out.append("date_verification doit être au format AAAA-MM-JJ")
    return out


def cmd_check(a):
    imgs, bad = load(a.manifeste), 0
    base = os.path.dirname(os.path.abspath(a.manifeste))
    for e in imgs:
        pb = problems(e)
        if not os.path.exists(os.path.join(base, str(e.get('fichier', '')))) and not a.sans_fichiers:
            pb.append(f"fichier introuvable : {e.get('fichier')}")
        if pb:
            bad += 1
            print(f"REFUSÉE  {e.get('id', '?')} :")
            for p in pb:
                print("    -", p)
    ok = len(imgs) - bad
    print(f"\n{ok} image(s) utilisable(s), {bad} refusée(s) sur {len(imgs)}")
    sys.exit(1 if bad else 0)


def cmd_credits(a):
    lines = ["# Crédits photographiques", ""]
    sa = False
    for e in sorted(load(a.manifeste), key=lambda x: (x['marque'], x['modele'])):
        if problems(e):
            continue
        lic = str(e['licence']).upper().replace(' ', '-')
        label = ALLOWED[lic]
        if lic in ('PROPRE', 'PERMISSION'):
            line = f"- {e['marque']} {e['modele']} : {e['auteur']} ({label})."
        else:
            link = f" ({e['licence_url']})" if e.get('licence_url') else ''
            line = f"- {e['marque']} {e['modele']} : « {e.get('titre', e['id'])} » par {e['auteur']}, {label}{link}. Source : {e['source_url']}. Image redimensionnée."
        sa |= lic.startswith('CC-BY-SA')
        lines.append(line)
    if sa:
        lines += ["", "Les images sous licence CC BY-SA, une fois recadrées ou redimensionnées, restent soumises à cette même licence."]
    lines += ["", "Les marques citées appartiennent à leurs propriétaires respectifs. Ce logiciel n'est ni affilié ni approuvé par ces constructeurs."]
    open(a.out, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
    print("Crédits écrits :", a.out)


def cmd_prepare(a):
    from PIL import Image, ImageOps
    os.makedirs(a.sortie, exist_ok=True)
    n = 0
    for name in sorted(os.listdir(a.entree)):
        if not name.lower().endswith(('.jpg', '.jpeg', '.png', '.webp')):
            continue
        im = ImageOps.exif_transpose(Image.open(os.path.join(a.entree, name)))
        w, h = im.size
        if w < 800:
            print(f"  attention : {name} est petite ({w}x{h}), rendu flou probable sur un grand écran")
        if w > a.largeur:
            im = im.resize((a.largeur, round(h * a.largeur / w)), Image.LANCZOS)
        clean = Image.new(im.mode if im.mode in ('RGB', 'RGBA') else 'RGB', im.size)
        clean.paste(im.convert(clean.mode))                    # nouvelle image : aucune métadonnée (EXIF, GPS) conservée
        out = re.sub(r'[^a-z0-9]+', '-', os.path.splitext(name)[0].lower()).strip('-') + '.webp'
        clean.save(os.path.join(a.sortie, out), 'WEBP', quality=82, method=6)
        n += 1
        print(f"  {name} -> {out} ({os.path.getsize(os.path.join(a.sortie, out)) // 1024} Ko)")
    print(f"{n} image(s) préparée(s) dans {a.sortie}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = p.add_subparsers(dest='c', required=True)
    c = s.add_parser('check'); c.add_argument('manifeste'); c.add_argument('--sans-fichiers', action='store_true'); c.set_defaults(f=cmd_check)
    r = s.add_parser('credits'); r.add_argument('manifeste'); r.add_argument('--out', default='credits.md'); r.set_defaults(f=cmd_credits)
    q = s.add_parser('prepare'); q.add_argument('entree'); q.add_argument('sortie'); q.add_argument('--largeur', type=int, default=1280); q.set_defaults(f=cmd_prepare)
    a = p.parse_args(); a.f(a)


if __name__ == '__main__':
    main()
