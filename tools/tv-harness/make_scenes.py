# SPDX-License-Identifier: AGPL-3.0-only
# Kullanıcının TV fotoğraflarındaki ekranların telefonun gönderdiğine benzer öğeleri (birebir çizim: cover/bg/fg).
import json, pathlib

def tr_upper(text):
    return text.replace('i', 'İ').replace('ı', 'I').upper()
OUT = pathlib.Path(__file__).parent / 'scenes'

def item(text, l, t, r, b, align='left', group=None, bg='#303040', fg='#ffffff', upper=False, bold=True,
         grow=None, rows=1, pitch=None, bg2=None, bgdir=None):
    box = {'left': l, 'top': t, 'right': r, 'bottom': b}
    line = round((b - t) / rows, 4)
    it = {'box': box, 'line': line, 'text': text, 'bg': bg, 'fg': fg, 'weight': 700 if bold else 400, 'upper': upper,
          'align': align, 'lineH': round(pitch or line, 4), 'cover': box,
          'grow': grow or {'left': max(0, l - 0.06), 'top': t, 'right': min(1, r + 0.06), 'bottom': b},
          'surface': {'background': bg, 'flat': True, 'foreground': fg},
          'style': {'align': align, 'bold': bold, 'condensed': True, 'upper': upper}}
    if rows > 1: it['rows'] = rows
    if group is not None: it['group'] = group
    if bg2: it['bg2'] = bg2; it['bgDir'] = bgdir or 'h'
    return it

scenes = {}
# Haritanın sağ altındaki komutlar: sağa yaslı, sağlarında tuş simgesi (simge alanı örtülmemeli).
legend = [('Ortala', 0.80), ('3B Görünüm', 0.785), ('İşaret Ekle', 0.775), ('Hedef Belirle', 0.765), ('Menüyü Kapat', 0.775)]
scenes['harita_komutlari'] = {'backdrop': '#7fd6e8', 'icons': [[0.855, 0.66 + i * 0.05, 0.875, 0.695 + i * 0.05] for i in range(5)],
    'items': [item(tr_upper(t), l, 0.665 + i * 0.05, 0.845, 0.69 + i * 0.05, align='right', group=1, bg='#5f9fb5', upper=True,
                   grow={'left': l - 0.12, 'top': 0.665 + i * 0.05, 'right': 0.85, 'bottom': 0.69 + i * 0.05})
              for i, (t, l) in enumerate(legend)]}
# Harita görev kartı: başlık + üç satırlık açıklama (koyu panel).
scenes['gorev_karti'] = {'backdrop': '#9ad7c2', 'items': [
    item('KYLE İÇİN KİMYASALLARI TOPLA', 0.37, 0.215, 0.62, 0.245, bg='#2c2c30', upper=True),
    item('Kyle ekinlerine daha fazla ilaç hazırlamak için biraz kimyasala ihtiyacı olduğunu söyledi. Bahsettiği depoya git.',
         0.33, 0.265, 0.64, 0.345, bg='#3a3a3e', bold=False, rows=2, pitch=0.04,
         grow={'left': 0.33, 'top': 0.265, 'right': 0.665, 'bottom': 0.36})]}
# Duraklatma menüsü: soldaki liste (simgeler solda).
menu = ['Harita', 'Oyun', 'Dükkân', 'Yardım', 'Fotoğraf Stüdyosu', 'Ayarlar']
scenes['duraklatma_menusu'] = {'backdrop': 'linear-gradient(90deg,#2a3352 0,#2a3352 30%,#6a5aa0 31%)',
    'icons': [[0.045, 0.27 + i * 0.075, 0.065, 0.305 + i * 0.075] for i in range(6)],
    'items': [item(t, 0.075, 0.275 + i * 0.075, 0.075 + 0.006 * len(t) + 0.01, 0.3 + i * 0.075, group=2, bg='#2a3352', bold=False,
                   grow={'left': 0.075, 'top': 0.275 + i * 0.075, 'right': 0.28, 'bottom': 0.3 + i * 0.075}) for i, t in enumerate(menu)]}
# Menünün alt satırı: [simge] FOTOĞRAF STÜDYOSU [⊗] SEÇ [○] GERİ.
scenes['alt_satir'] = {'backdrop': '#5a5a70', 'icons': [[0.78, 0.93, 0.795, 0.955], [0.84, 0.93, 0.855, 0.955]],
    'items': [item('FOTOĞRAF STÜDYOSU', 0.70, 0.93, 0.775, 0.955, group=3, bg='#4a4a5a', upper=True,
                   grow={'left': 0.65, 'top': 0.93, 'right': 0.86, 'bottom': 0.955}),
              item('SEÇ', 0.80, 0.93, 0.835, 0.955, group=3, bg='#4a4a5a', upper=True,
                   grow={'left': 0.78, 'top': 0.93, 'right': 0.9, 'bottom': 0.955}),
              item('GERİ', 0.86, 0.93, 0.89, 0.955, group=3, bg='#4a4a5a', upper=True,
                   grow={'left': 0.84, 'top': 0.93, 'right': 0.96, 'bottom': 0.955})]}
# Kayıt ekranı: mor degrade zemin, liste ve sağda başlık + açıklama.
saves = ['Yeniden kalibre edildi (%22)', 'Geçmişin peşinde (%20)', 'Bir hayat kurmak (%19)', 'GÜN IŞIĞI (%17)'] + ['Boş Yuva'] * 5
scenes['kayit_ekrani'] = {'backdrop': 'linear-gradient(90deg,#9a6ad0,#b47ad8)',
    'items': [item(t, 0.02, 0.18 + i * 0.058, 0.02 + 0.0075 * len(t), 0.205 + i * 0.058, group=4, bg='#9e6dd1', bg2='#a370d3', bold=False,
                   grow={'left': 0.02, 'top': 0.18 + i * 0.058, 'right': 0.45, 'bottom': 0.205 + i * 0.058}) for i, t in enumerate(saves)]
             + [item('YENİDEN KALİBRE EDİLDİ (%22)', 0.62, 0.18, 0.80, 0.205, bg='#b07ad8', upper=True),
                item('Cal, Donnie\'nin ölümünden sonra bunalıma girmiştir. Jason ve Lucia hem kafasını dağıtmak hem de kaybettikleri dostlarını anmak için onu balığa çıkarır.',
                     0.62, 0.6, 0.93, 0.68, bg='#5a4a6a', bold=False, rows=2, pitch=0.04,
                     grow={'left': 0.62, 'top': 0.6, 'right': 0.95, 'bottom': 0.7})]}
# Ayarlar: yan yana sekmeler (komşuya taşmamalı) ve sağ sütunda tuş etiketleri.
tabs = [('KONTROL ŞEMASI', 0.08, 0.17), ('OYNANIŞ', 0.19, 0.24), ('GÖRÜNTÜ', 0.255, 0.305), ('KAMERA', 0.32, 0.36), ('SES', 0.375, 0.395), ('ERİŞİLEBİLİRLİK', 0.41, 0.482)]
scenes['ayarlar'] = {'backdrop': 'linear-gradient(90deg,#8f5fc0,#c48ad8)',
    'items': [item(t, l, 0.15, r, 0.175, group=5, bg='#8a5cbc', upper=True,
                   grow={'left': l - 0.02, 'top': 0.15, 'right': r + 0.05, 'bottom': 0.175}) for t, l, r in tabs]
             + [item(t, 0.46, 0.30 + i * 0.065, 0.53, 0.325 + i * 0.065, align='right', group=6, bg='#b07ad0', upper=True,
                     grow={'left': 0.40, 'top': 0.30 + i * 0.065, 'right': 0.535, 'bottom': 0.325 + i * 0.065})
                for i, t in enumerate(['HARİTA', 'TEÇHİZAT', 'NİŞAN AL / ETKİLEŞİME GEÇ', 'SİLAH ÇARKI', 'RADYO MENÜSÜ', 'GÖREV HEDEFİ / MİNİ HARİTA', 'ORTAK MENÜSÜ'])]}
OUT.mkdir(exist_ok=True)
for name, scene in scenes.items():
    (OUT / (name + '.json')).write_text(json.dumps(scene, ensure_ascii=False, indent=1), encoding='utf-8')
print(len(scenes), 'sahne')
