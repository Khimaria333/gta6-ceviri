#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
# Vays Siti: polis telsizi satırları (oyun altyazı göstermez). Kaynak: GTA 6 İngilizce dökümü + tr_yama Türkçesi
# (gta6_tr_yama.py ile aynı temizlik ve düzeltmeler). Çıktı: gzip JSON {format:1, lines:[[en, tr], ...]}; telefonda konuşma
# tanımanın (Whisper) duyduğu cümle bu listeyle eşleşirse Türkçesi TV'de sol üstte gösterilir.
# Kullanım: python3 tools/packs/gta6_telsiz.py <en-US.tsv> <tr_yama dizini> <cikti.json.gz>
import csv, glob, gzip, json, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gta6_tr_yama as y  # noqa: E402

RADIO = re.compile(
    r"^(this is )?\d{3}\b|\b(dispatch|all units|any units|available units|be advised|suspects?|subjects?|perps?|"
    r"visual on|no visual|backup|in pursuit|pursuing|10-\d+|code (one|two|three|four|1|2|3|4)|copy that|copy,|roger|"
    r"en route|responding|requesting|officer down|shots fired|last seen|bolo|apb|fleeing|on foot|"
    r"heading (north|south|east|west)|headed (north|south|east|west)|vehicle is|plate|male|female|armed and)\b",
    re.I,
)


def main():
    en_path, tr_dir, out = sys.argv[1:4]
    csv.field_size_limit(10 ** 9)
    names = y.load_names()
    turkish = {}
    for path in sorted(glob.glob(os.path.join(tr_dir, "*.tsv"))):
        base = os.path.basename(path)
        if base.startswith("dump") or base.startswith("ornek"):
            continue
        with open(path, encoding="utf-8") as stream:
            for line in stream:
                if line.startswith("#") or "\t" not in line:
                    continue
                parts = line.rstrip("\n").split("\t")
                if len(parts) >= 2 and parts[-1].strip():
                    turkish[parts[0].strip().lower()] = parts[-1]
    seen, lines = set(), []
    with open(en_path, encoding="utf-8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            if row.get("category") != "dialogue":
                continue
            en = y.clean(row["text"])
            if not (12 <= len(en) <= 180) or len(en.split()) < 3 or not RADIO.search(en):
                continue
            tr_raw = turkish.get(row["hash"].lower())
            if tr_raw is None:
                continue
            tr = y.fix(en, y.clean(tr_raw), names)
            norm = en.lower()
            if not tr or norm in seen:
                continue
            seen.add(norm)
            lines.append([en, tr])
    lines.sort()
    with gzip.open(out, "wt", encoding="utf-8") as stream:
        json.dump({"format": 1, "id": "gta-6-telsiz", "lines": lines}, stream, ensure_ascii=False, separators=(",", ":"))
    print("satır", len(lines), "bayt", os.path.getsize(out))


if __name__ == "__main__":
    main()
