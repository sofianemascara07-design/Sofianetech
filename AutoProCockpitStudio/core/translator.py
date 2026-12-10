"""XML Cockpit Translator & Strict Placeholder/Tag Parity Validator (§3 & §10).

Enforces exact parity on:
  - PH: %s, %d, %1$s, %.2f, %%, {0}, {name}
  - ESC: \\n, \\t, \\', \\", \\@, \\?, \\\\, \\uXXXX
  - TAG: <...>, </...>
Skips translatable="false" entries unconditionally.
"""

from __future__ import annotations

import csv
import json
import os
import re
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Dict, Iterable, List, Optional, Tuple

try:
    from lxml import etree as ET  # type: ignore

    HAS_LXML = True
except Exception:
    import xml.etree.ElementTree as ET  # type: ignore

    HAS_LXML = False

# §10 Exact regex verification patterns from labo-google-studio.md
PH = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]|\{\w*\}")
ESC = re.compile(r"\\[nt'\"@?\\]|\\u[0-9a-fA-F]{4}")
TAG = re.compile(r"</?[a-zA-Z][^>]*>")
CJK_RE = re.compile(r"[\u4e00-\u9fff\u3400-\u4dbf]")
UNESCAPED_APOSTROPHE_RE = re.compile(r"(?<!\\)'")


def sig(s: str) -> Tuple[List[str], List[str], List[str]]:
    return (sorted(PH.findall(s)), sorted(ESC.findall(s)), sorted(TAG.findall(s)))


def same_structure(src: str, dst: str) -> bool:
    return sig(src) == sig(dst)


def contains_cjk(text: str) -> bool:
    return bool(CJK_RE.search(text or ""))


def sanitize_android_text(dst: str, src: str) -> str:
    """Keep Android XML safe for aapt2 without altering PH/ESC/TAG signature.

    When source text does NOT contain escaped \\', replace raw ASCII apostrophes (')
    in target translations (e.g., "Pression d'huile") with typographic U+2019 (’)
    so aapt2 never fails on unescaped apostrophes and ESC count stays unchanged.
    """
    if not dst:
        return dst
    if "\\'" not in src:
        return UNESCAPED_APOSTROPHE_RE.sub("’", dst)
    return dst


def resolve_dicts_dir() -> Path:
    candidates = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.append(Path(meipass) / "dicts")
    here = Path(__file__).resolve().parent.parent
    candidates.append(here / "dicts")
    candidates.append(here.parent / "public" / "cockpit-coolray")
    for c in candidates:
        if (c / "dictionnaire_menus.json").exists():
            return c
    return here / "dicts"


def load_bundled_dictionaries(
    target_lang: str = "fr", dict_dir: Optional[Path] = None
) -> Dict[str, str]:
    """Load Coolray Glossary + Master 1,427-entry dictionary into normalized lookup map."""
    lang = (target_lang or "fr").lower()
    ddir = dict_dir or resolve_dicts_dir()
    lookup: Dict[str, str] = {}

    master_path = ddir / "dictionnaire_menus.json"
    if master_path.exists() and lang.startswith("fr"):
        try:
            data = json.loads(master_path.read_text(encoding="utf-8"))
            for item in data.get("entrees", []):
                zh = (item.get("zh") or "").strip()
                fr = (item.get("fr") or "").strip()
                if zh and fr:
                    lookup[zh] = fr
        except Exception:
            pass

    coolray_path = ddir / "coolrayGlossary.json"
    if coolray_path.exists():
        try:
            items = json.loads(coolray_path.read_text(encoding="utf-8"))
            for item in items:
                zh = (item.get("chinois") or "").strip()
                if lang.startswith("en"):
                    val = (item.get("english") or "").strip()
                elif lang.startswith("ar"):
                    val = (item.get("arabe") or "").strip()
                else:
                    val = (item.get("francais") or "").strip()
                if zh and val:
                    lookup[zh] = val
        except Exception:
            pass

    for extra_name in ("mycar_cockpit_extra.json", "adb_settings_dict.json"):
        extra_path = ddir / extra_name
        if extra_path.exists():
            try:
                items = json.loads(extra_path.read_text(encoding="utf-8"))
                for item in items:
                    zh = (item.get("zh") or "").strip()
                    if lang.startswith("en"):
                        val = (item.get("en") or "").strip()
                    elif lang.startswith("ar"):
                        val = (item.get("ar") or "").strip()
                    else:
                        val = (item.get("fr") or "").strip()
                    if zh and val:
                        lookup[zh] = val
            except Exception:
                pass

    return lookup


@dataclass
class RejectedEntry:
    file_path: str
    key: str
    source: str
    candidate: str
    reason: str


@dataclass
class TranslationStats:
    files_scanned: int = 0
    files_modified: int = 0
    total_entries: int = 0
    cjk_entries: int = 0
    skipped_non_translatable: int = 0
    skipped_child_markup: int = 0
    translated_dict: int = 0
    translated_qwen: int = 0
    translated_cloud: int = 0
    rejected_regex: int = 0
    unchanged_cjk: int = 0
    rejected_entries: List[RejectedEntry] = field(default_factory=list)


def translate_batch_qwen_ollama(
    items: List[Tuple[str, str]],
    target_lang: str = "fr",
    ollama_url: str = "http://127.0.0.1:11434/api/generate",
    model: str = "qwen2.5:3b",
) -> Dict[str, str]:
    """Optional offline Qwen/Ollama batch translator (strict JSON key->value response)."""
    if not items:
        return {}
    lang_label = "français" if target_lang.startswith("fr") else (
        "anglais" if target_lang.startswith("en") else "arabe"
    )
    payload_items = [{"key": k, "zh": v} for k, v in items]
    prompt = (
        f"Tu es traducteur automobile Android OEM. Traduis chaque valeur 'zh' en {lang_label} "
        "court et naturel pour un écran voiture. NE MODIFIE JAMAIS les variables (%s, %d, %1$s, {0}), "
        "les échappements (\\n, \\t) ni les balises HTML/XML. Réponds UNIQUEMENT par un objet JSON "
        'clé->traduction sans markdown.\nEntrée:\n'
        + json.dumps(payload_items, ensure_ascii=False)
    )
    req = urllib.request.Request(
        ollama_url,
        data=json.dumps(
            {
                "model": model,
                "prompt": prompt,
                "stream": False,
                "format": "json",
                "options": {"temperature": 0.1},
            }
        ).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=45) as resp:
        data = json.loads(resp.read().decode("utf-8", errors="replace"))
    raw = (data.get("response") or "").strip()
    parsed = json.loads(raw) if raw else {}
    return {str(k): str(v) for k, v in parsed.items() if isinstance(v, str)}


def translate_batch_autopro_cloud(
    items: List[Tuple[str, str]],
    target_lang: str,
    api_base: str,
    bearer_token: str,
    app_name: str = "Cockpit APK",
) -> Dict[str, str]:
    """Optional remote translation using AutoPro /api/translate/ai with Bearer token."""
    if not items or not bearer_token:
        return {}
    lang_name = (
        "Français"
        if target_lang.startswith("fr")
        else ("English" if target_lang.startswith("en") else "Arabe")
    )
    url = f"{api_base.rstrip('/')}/api/translate/ai"
    body = {
        "targetLanguage": lang_name,
        "appName": app_name,
        "sourceStrings": [{"key": k, "text": v} for k, v in items],
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {bearer_token}",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=40) as resp:
        data = json.loads(resp.read().decode("utf-8", errors="replace"))
    raw_map = data.get("translatedStrings") or {}
    return {str(k): str(v) for k, v in raw_map.items() if isinstance(v, str)}


def _parse_xml_tree(xml_path: Path):
    if HAS_LXML:
        parser = ET.XMLParser(strip_cdata=False, remove_comments=False, resolve_entities=False)
        return ET.parse(str(xml_path), parser)
    return ET.parse(str(xml_path))


def _write_xml_tree(tree, xml_path: Path) -> None:
    if HAS_LXML:
        tree.write(
            str(xml_path),
            encoding="utf-8",
            xml_declaration=True,
            pretty_print=False,
        )
    else:
        tree.write(str(xml_path), encoding="utf-8", xml_declaration=True)


def translate_xml_directory(
    res_dir: Path,
    target_lang: str = "fr",
    dict_dir: Optional[Path] = None,
    use_qwen: bool = False,
    qwen_url: str = "http://127.0.0.1:11434/api/generate",
    qwen_model: str = "qwen2.5:3b",
    use_cloud_ai: bool = False,
    api_base: str = "",
    bearer_token: str = "",
    app_name: str = "Cockpit APK",
    report_dir: Optional[Path] = None,
    log_cb: Optional[Callable[[str], None]] = None,
) -> TranslationStats:
    """Translate res/values*/(strings|arrays|plurals).xml safely with §3 & §10 checks."""
    stats = TranslationStats()
    lookup = load_bundled_dictionaries(target_lang=target_lang, dict_dir=dict_dir)

    xml_files: List[Path] = []
    if res_dir.exists():
        for vdir in sorted(res_dir.glob("values*")):
            if not vdir.is_dir():
                continue
            # Do not overwrite localized non-source target language folders unintentionally
            # unless default values or zh* folders
            vname = vdir.name.lower()
            if vname != "values" and not vname.startswith("values-zh") and not vname.startswith("values-b+zh"):
                continue
            for fname in ("strings.xml", "arrays.xml", "plurals.xml"):
                fpath = vdir / fname
                if fpath.exists():
                    xml_files.append(fpath)

    # First pass: dictionary translation + collect remaining CJK items for optional Qwen/Cloud AI
    parsed_trees: List[Tuple[Path, object, List[Tuple[str, object, str]]]] = []
    pending_ai: List[Tuple[str, str]] = []
    seen_pending_keys: set = set()
    modified_paths: set = set()

    for xf in xml_files:
        stats.files_scanned += 1
        try:
            tree = _parse_xml_tree(xf)
            root = tree.getroot()
        except Exception as exc:
            stats.rejected_entries.append(
                RejectedEntry(str(xf), "<xml-parse>", "", "", f"XML illisible: {exc}")
            )
            continue

        file_changed = False
        pending_nodes: List[Tuple[str, object, str]] = []

        def collect_nodes() -> Iterable[Tuple[str, object]]:
            for node in root:
                tag = str(getattr(node, "tag", ""))
                if not isinstance(tag, str):
                    continue
                if tag == "string":
                    yield node.get("name") or "unnamed", node
                elif tag in ("string-array", "plurals"):
                    parent_name = node.get("name") or tag
                    if node.get("translatable", "").lower() == "false":
                        continue
                    for idx, child in enumerate(node):
                        if getattr(child, "tag", "") == "item":
                            yield f"{parent_name}[{idx}]", child

        for key_name, node in collect_nodes():
            stats.total_entries += 1
            if str(node.get("translatable", "")).lower() == "false":
                stats.skipped_non_translatable += 1
                continue

            # Preserve strings containing inline XML child markup (<xliff:g>, <b>, etc.) safely
            if len(list(node)) > 0:
                stats.skipped_child_markup += 1
                continue

            raw_text = (node.text or "").strip()
            if not raw_text:
                continue
            has_cjk = contains_cjk(raw_text)
            if has_cjk:
                stats.cjk_entries += 1

            # 1. Bundled dictionary match
            if raw_text in lookup:
                candidate = sanitize_android_text(lookup[raw_text], raw_text)
                if same_structure(raw_text, candidate):
                    if candidate != raw_text:
                        node.text = candidate
                        file_changed = True
                        stats.translated_dict += 1
                else:
                    stats.rejected_regex += 1
                    stats.rejected_entries.append(
                        RejectedEntry(
                            str(xf),
                            key_name,
                            raw_text,
                            candidate,
                            f"Regex sig mismatch: {sig(raw_text)} != {sig(candidate)}",
                        )
                    )
                continue

            if has_cjk:
                unique_key = f"{xf.parent.name}:{key_name}"
                pending_nodes.append((unique_key, node, raw_text))
                if unique_key not in seen_pending_keys:
                    seen_pending_keys.add(unique_key)
                    pending_ai.append((unique_key, raw_text))

        parsed_trees.append((xf, tree, pending_nodes))
        if file_changed:
            _write_xml_tree(tree, xf)
            modified_paths.add(xf)

    # Optional Pass 2: Local Qwen (Ollama) / Cloud AI for unmatched CJK strings
    ai_translations: Dict[str, str] = {}
    ai_sources: Dict[str, str] = {}

    remaining = list(pending_ai)
    if use_qwen and remaining:
        if log_cb:
            log_cb(f"Traduction locale Qwen ({len(remaining)} chaînes restantes)...")
        for i in range(0, len(remaining), 25):
            chunk = remaining[i : i + 25]
            try:
                res = translate_batch_qwen_ollama(
                    chunk, target_lang=target_lang, ollama_url=qwen_url, model=qwen_model
                )
                for k, v in res.items():
                    if k not in ai_translations:
                        ai_translations[k] = v
                        ai_sources[k] = "qwen"
            except Exception as exc:
                if log_cb:
                    log_cb(f"Avertissement Qwen lot {i}: {exc}")

    if use_cloud_ai and api_base and bearer_token:
        cloud_todo = [(k, v) for k, v in remaining if k not in ai_translations]
        if cloud_todo:
            if log_cb:
                log_cb(f"Complément AutoPro Cloud IA ({len(cloud_todo)} chaînes)...")
            for i in range(0, len(cloud_todo), 35):
                chunk = cloud_todo[i : i + 35]
                try:
                    res = translate_batch_autopro_cloud(
                        chunk,
                        target_lang=target_lang,
                        api_base=api_base,
                        bearer_token=bearer_token,
                        app_name=app_name,
                    )
                    for k, v in res.items():
                        if k not in ai_translations:
                            ai_translations[k] = v
                            ai_sources[k] = "cloud"
                except Exception as exc:
                    if log_cb:
                        log_cb(f"Avertissement Cloud IA lot {i}: {exc}")

    # Apply validated AI translations
    for xf, tree, pending_nodes in parsed_trees:
        ai_changed = False
        for unique_key, node, raw_text in pending_nodes:
            cand_raw = ai_translations.get(unique_key)
            if not cand_raw:
                stats.unchanged_cjk += 1
                continue
            candidate = sanitize_android_text(cand_raw.strip(), raw_text)
            if not same_structure(raw_text, candidate):
                stats.rejected_regex += 1
                stats.rejected_entries.append(
                    RejectedEntry(
                        str(xf),
                        unique_key,
                        raw_text,
                        candidate,
                        f"AI Regex sig mismatch: {sig(raw_text)} != {sig(candidate)}",
                    )
                )
                continue
            node.text = candidate
            ai_changed = True
            if ai_sources.get(unique_key) == "qwen":
                stats.translated_qwen += 1
            else:
                stats.translated_cloud += 1

        if ai_changed:
            _write_xml_tree(tree, xf)
            modified_paths.add(xf)

    stats.files_modified = len(modified_paths)

    # Write conformity & error report if requested
    if report_dir:
        report_dir.mkdir(parents=True, exist_ok=True)
        err_csv = report_dir / "error_report.csv"
        with err_csv.open("w", encoding="utf-8", newline="") as f:
            writer = csv.writer(f)
            writer.writerow(["file", "key", "source", "candidate", "reason"])
            for err in stats.rejected_entries:
                writer.writerow(
                    [err.file_path, err.key, err.source, err.candidate, err.reason]
                )

    return stats
