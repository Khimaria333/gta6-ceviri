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


OVERRIDES_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gta6_overrides.tsv")
NAMES_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gta6_names.txt")
# Yalnız gerçek Türkçe ek (kesme işaretinden sonra küçük harfle, sözcük sonunda, ardından ikinci tırnak yok):
# "Kyle 'ı" → "Kyle'ı"; "'sanat eseri'", "Pay 'n' Spray", "'64 Mamba" dokunulmaz.
SUFFIXES = ("ı i u ü a e ya ye yı yi yu yü da de ta te dan den tan ten ın in un ün nın nin nun nün la le yla yle "
            "na ne nı ni nu nü ndan nden nda nde dır dir dur dür tır tir tur tür ki lar ler lara lere ları leri "
            "ya ye yken yken yı yi ydı ydi mı mi").split()
SUFFIX_GAP = re.compile(r"(\w) +(['’])(" + "|".join(sorted(set(SUFFIXES), key=len, reverse=True)) + r")(?![\w'’])")
QUESTION_TAIL = re.compile(r"\s+(mı|mi|mu|mü)\s*\?$|\?$")
FIXES = collections.Counter()


def load_names():
    if not os.path.exists(NAMES_FILE):
        return set()
    with open(NAMES_FILE, encoding="utf-8") as stream:
        return {line.strip() for line in stream if line.strip() and not line.startswith("#")}


def fix(en, tr, names):
    """Paketteki bilinen bozuklukları düzeltir (isim sözlüğü ve kalite kuralları)."""
    original = tr
    # 1) Kesme işaretinden önce boşluk: "Lucia 'yı" → "Lucia'yı".
    tr = SUFFIX_GAP.sub(r"\1\2\3", tr)
    # 2) İngilizcede soru yokken Türkçeye eklenmiş soru ve baştaki üç nokta: "Ocean Beach mi?", "...Rusty Anchor mı?".
    if "?" not in en:
        stripped = QUESTION_TAIL.sub("", tr).strip()
        if not en.startswith(".") and not en.startswith("…"):
            stripped = stripped.lstrip(".… ").strip()
        if c.canon(stripped) == c.canon(en) or en in names:
            tr = stripped if c.canon(stripped) == c.canon(en) else tr
    # 3) İngilizcede olmayan boş parantez ve baştaki nokta: "Bahşiş ( )" → "Bahşiş", ". Delik" → "Delik".
    if "( )" in tr and "( )" not in en:
        tr = re.sub(r"\s*\(\s*\)", "", tr).strip()
    if tr.startswith(". ") and not en.startswith("."):
        tr = tr[2:].strip()
    # 4) Satırın tamamı bir ad: çevrilmez.
    if en in names and c.canon(tr) != c.canon(en) and len(en.split()) <= 4:
        tr = en
    if tr != original:
        FIXES["isim/soru/boşluk"] += 1
    return tr


def ender(s):
    s = s.rstrip(CLOSE)
    return s[-1:] if s[-1:] in "?!" else ""


def main():
    en_path, tr_dir, out = sys.argv[1:4]
    csv.field_size_limit(10 ** 9)
    names = load_names()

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
    plain_english = {}
    seg_votes = collections.defaultdict(collections.Counter)
    stats = collections.Counter()
    with open(en_path, encoding="utf-8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            tr_raw = turkish.get(row["hash"].lower())
            if tr_raw is None:
                stats["no_turkish"] += 1
                continue
            en, tr = clean(row["text"]), clean(tr_raw)
            tr = fix(en, tr, names)
            k = c.key(en)
            if not k or not tr or not c.key(tr):
                stats["empty"] += 1
                continue
            stats["joined"] += 1
            english.setdefault(k, en)
            if "?" not in en:
                plain_english.setdefault(k, en)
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
        # Aynı anahtarda soru işaretsiz İngilizce de var ("Kingfishers" yer adı / "Kingfishers?" seçenek): ekranda yer adı
        # gibi kısa yazı soru ekiyle çıkmasın.
        plain = plain_english.get(k)
        if plain and entries[k].rstrip().endswith("?"):
            stripped = QUESTION_TAIL.sub("", entries[k]).strip().lstrip(".… ").strip()
            if c.canon(stripped) == c.canon(plain):
                entries[k] = plain if plain in names else stripped
                FIXES["soru eki (yer adı)"] += 1
        if len(counter) > 1:
            stats["conflicts"] += 1
    for k, counter in seg_votes.items():
        if k not in entries:
            segments[k] = counter.most_common(1)[0][0]
    english = {k: v for k, v in english.items() if k in entries or k in segments}
    # Elle düzeltmeler (gta6_overrides.tsv) ve tek harfli girdilerin atılması (ekranda tek başına okunan "K", "I" çevrilmesin).
    if os.path.exists(OVERRIDES_FILE):
        with open(OVERRIDES_FILE, encoding="utf-8") as stream:
            for line in stream:
                if line.startswith("#") or "\t" not in line:
                    continue
                en_text, tr_text = line.rstrip("\n").split("\t", 1)
                k = c.key(en_text)
                if k:
                    entries[k] = tr_text
                    segments.pop(k, None)
                    english[k] = en_text
                    FIXES["elle düzeltme"] += 1
    for table in (entries, segments):
        for k in [k for k in table if len(c.canon(english.get(k, "xx"))) < 2]:
            del table[k]
            FIXES["tek harf atıldı"] += 1
    c.write_pack(out, PACK_ID, TITLE, SOURCE, entries, segments, english)
    print("düzeltmeler:", dict(FIXES))
    print(dict(stats), "entries", len(entries), "segments", len(segments), "bytes", os.path.getsize(out))


if __name__ == "__main__":
    main()
