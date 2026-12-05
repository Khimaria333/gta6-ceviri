# GTA VI Türkçe paketini iki açık kaynaktan kurar (API ve ücret yok):
#   - İngilizce metin dökümü: github.com/psviethoa/gta6-text-en (en-US.tsv: id, group, table, hash, label, category, text, variants)
#   - Türkçe çeviri:          github.com/emretascii/gta6-tr-yama (MIT; tr_yama/*.tsv: HASH_HEX <TAB> TÜRKÇE)
# İki dosya oyunun metin hash'iyle birleştirilir. Oyunun biçim kodları (~n~, ~INPUT_...~, ~BLIP_...~, ~sl:..~ vb.) ekranda
# yazı olarak görünmez; anahtardan ve Türkçeden atılır. Çok cümleli satırların cümleleri, Türkçesi aynı sayıda cümleye
# bölünüyorsa parça (segment) olarak eklenir. Çıktı biçim 2 pakettir (common.write_pack: SHA-256 anahtarlar + bulanık imzalar).
#
# Kullanım: gta6_tr_yama.py <en-US.tsv> <tr_yama klasörü> <çıktı.json.gz>
import collections, csv, glob, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import common as c

PACK_ID, TITLE = "gta-6", "Grand Theft Auto VI"
SOURCE = "psviethoa/gta6-text-en (İngilizce döküm) + emretascii/gta6-tr-yama (MIT, Türkçe çeviri)"

TOKEN = re.compile(r"~[^~\s]{0,40}~")
CLOSE = "\"'”’)]"


def clean(text):
    """Oyunun biçim kodlarını atar; ~n~ (satır sonu) boşluk olur. Boşluklar teklenir."""
    text = text.replace("~n~", " ")
    text = TOKEN.sub(" ", text)
    return re.sub(r"\s+", " ", text).strip()


def ender(s):
    s = s.rstrip(CLOSE)
    return s[-1:] if s[-1:] in "?!" else ""


def main():
    en_path, tr_dir, out = sys.argv[1:4]
    csv.field_size_limit(10 ** 9)

    turkish = {}
    for path in sorted(glob.glob(os.path.join(tr_dir, "*.tsv"))):
        name = os.path.basename(path)
        if name.startswith("dump") or name.startswith("ornek"):
            continue
        with open(path, encoding="utf-8") as stream:
            for line in stream:
                if line.startswith("#") or "\t" not in line:
                    continue
                parts = line.rstrip("\n").split("\t")
                if len(parts) >= 2 and parts[-1].strip():
                    turkish[parts[0].strip().lower()] = parts[-1]

    entries, segments, english = {}, {}, {}
    votes = collections.defaultdict(collections.Counter)
    ui_votes = collections.defaultdict(collections.Counter)
    seg_votes = collections.defaultdict(collections.Counter)
    stats = collections.Counter()
    with open(en_path, encoding="utf-8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            tr_raw = turkish.get(row["hash"].lower())
            if tr_raw is None:
                stats["no_turkish"] += 1
                continue
            en, tr = clean(row["text"]), clean(tr_raw)
            k = c.key(en)
            if not k or not tr or not c.key(tr):
                stats["empty"] += 1
                continue
            stats["joined"] += 1
            english.setdefault(k, en)
            # Türkçesi İngilizcesiyle aynı (ad, ünlem, plaka): tam satır değil parça.
            target = seg_votes if c.canon(tr) == c.canon(en) else votes
            target[k][tr] += 1
            # Aynı İngilizce menüde ve konuşmada ayrı çevrilir ("Move": Hareket / Çekil!). Ekrandaki kısa yazı için
            # arayüz (ui) satırının çevirisi önceliklidir.
            if target is votes and row.get("category") == "ui":
                ui_votes[k][tr] += 1
            sents_en = c.sentences(en)
            if len(sents_en) > 1:
                sents_tr = c.sentences(tr)
                if len(sents_tr) == len(sents_en) and all(
                    ender(a) == ender(b) and 0.4 <= len(b) / max(len(a), 1) <= 2.5 for a, b in zip(sents_en, sents_tr)
                ):
                    for a, b in zip(sents_en, sents_tr):
                        ka = c.key(a)
                        # Kısa parça (tek-iki sözcük) yanlış hizalanınca anlamsız çeviri verir ("Pedestrian." gibi).
                        if ka and len(a.split()) >= 3:
                            english.setdefault(ka, a)
                            seg_votes[ka][b.strip()] += 1
                    stats["split"] += 1

    for k, counter in votes.items():
        chosen = ui_votes.get(k)
        entries[k] = (chosen or counter).most_common(1)[0][0]
        if len(counter) > 1:
            stats["conflicts"] += 1
    for k, counter in seg_votes.items():
        if k not in entries:
            segments[k] = counter.most_common(1)[0][0]
    english = {k: v for k, v in english.items() if k in entries or k in segments}
    c.write_pack(out, PACK_ID, TITLE, SOURCE, entries, segments, english)
    print(dict(stats), "entries", len(entries), "segments", len(segments), "bytes", os.path.getsize(out))


if __name__ == "__main__":
    main()
