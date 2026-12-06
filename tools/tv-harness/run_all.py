# SPDX-License-Identifier: AGPL-3.0-only
# Bütün sahneleri TV sayfasında çizer, ekran görüntüsü alır ve denetler:
#  - yazı boyu: öğenin özgün satır boyunun en az %55'i (okunmayacak kadar küçülme yok)
#  - çakışma: iki öğe (zemin katmanı hariç) üst üste binmez
#  - simge: öğe, sahnedeki tuş simgesi alanlarının üstüne binmez
#  - taşma: yazı satırı kutusundan taşmaz; öğe ekran dışına çıkmaz
# Kullanım: run_all.py [çıktı klasörü] [--smart=false]
import asyncio, json, pathlib, subprocess, sys, time
from playwright.async_api import async_playwright
HERE = pathlib.Path(__file__).parent
OUT = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 and not sys.argv[1].startswith('--') else HERE / 'out'
SMART = not any(a == '--smart=false' for a in sys.argv)
CHROME = next((p for p in ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'] if pathlib.Path(p).exists()), None)
W, H = 1920, 1080

CHECK = """(scene) => {
  const items = Array.from(document.querySelectorAll('#screen .item'));
  const out = [], problems = [];
  const rects = items.map(e => e.getBoundingClientRect());
  items.forEach((e, i) => {
    const r = rects[i], fs = parseFloat(e.style.fontSize) || 0, src = scene.items[i] || {};
    const base = (src.line || 0) * innerHeight * 0.95;
    out.push({text: e.textContent, fs: Math.round(fs * 10) / 10, base: Math.round(base * 10) / 10});
    if (base > 0 && fs < base * 0.55) problems.push('küçük yazı: "' + e.textContent + '" ' + fs.toFixed(1) + 'px / ' + base.toFixed(1));
    if (r.left < -1 || r.top < -1 || r.right > innerWidth + 1 || r.bottom > innerHeight + 1) problems.push('ekran dışı: "' + e.textContent + '"');
    e.querySelectorAll('.exact-line').forEach(line => {
      if (line.scrollWidth > r.width + 2) problems.push('taşan satır: "' + line.textContent + '" ' + line.scrollWidth + ' > ' + Math.round(r.width));
    });
    for (let j = i + 1; j < items.length; j++) {
      const s = rects[j];
      const w = Math.min(r.right, s.right) - Math.max(r.left, s.left), h = Math.min(r.bottom, s.bottom) - Math.max(r.top, s.top);
      if (w > 2 && h > 2) problems.push('çakışma: "' + e.textContent + '" / "' + items[j].textContent + '"');
    }
    (scene.icons || []).forEach(ic => {
      const L = ic[0] * innerWidth, T = ic[1] * innerHeight, R = ic[2] * innerWidth, B = ic[3] * innerHeight;
      const w = Math.min(r.right, R) - Math.max(r.left, L), h = Math.min(r.bottom, B) - Math.max(r.top, T);
      if (w > 2 && h > 2) problems.push('simgeyi örtüyor: "' + e.textContent + '"');
    });
  });
  return {items: out, problems};
}"""

async def scene_run(browser, path, port):
    scene = json.loads(path.read_text(encoding='utf-8'))
    server = subprocess.Popen([sys.executable, str(HERE / 'server.py'), str(path), str(port), json.dumps({'smart': SMART})])
    try:
        time.sleep(0.8)
        page = await browser.new_page(viewport={'width': W, 'height': H})
        errors = []
        page.on('pageerror', lambda e: errors.append(str(e)))
        await page.goto('http://127.0.0.1:%d/index.html' % port)
        await page.wait_for_timeout(2500)
        # Durum paneli gibi TV arayüzü gizlenir; arka plan sahnenin zeminidir; simge alanları beyaz halkayla gösterilir.
        await page.add_style_tag(content='body > *:not(#screen):not(#regions):not(#radio){visibility:hidden !important} html,body{background:%s !important}' % scene.get('backdrop', '#222'))
        await page.evaluate("""(icons) => icons.forEach(ic => { const d = document.createElement('div');
            d.style.cssText = 'position:fixed;border:3px solid #fff;border-radius:50%;z-index:-2;left:' + ic[0]*innerWidth + 'px;top:' + ic[1]*innerHeight + 'px;width:' + (ic[2]-ic[0])*innerWidth + 'px;height:' + (ic[3]-ic[1])*innerHeight + 'px';
            document.body.appendChild(d); })""", scene.get('icons', []))
        result = await page.evaluate(CHECK, scene)
        if scene.get('radio'):
            r = await page.evaluate('''() => { const e = document.getElementById('radio'); const b = e.getBoundingClientRect();
                return {shown: !e.classList.contains('hidden'), text: document.getElementById('radio-text').textContent,
                    l: b.left / innerWidth, t: b.top / innerHeight, r: b.right / innerWidth, b: b.bottom / innerHeight}; }''')
            if not r['shown'] or r['text'] != scene['radio']: result['problems'].append('telsiz satırı görünmüyor')
            elif r['r'] > 0.45 or r['b'] > 0.3 or r['l'] < 0 or r['t'] < 0: result['problems'].append('telsiz satırı sol üst dışına taştı %s' % r)
        await page.screenshot(path=str(OUT / (path.stem + '.png')))
        await page.close()
        result['problems'] += ['sayfa hatası: ' + e for e in errors]
        return result
    finally:
        server.kill(); server.wait()

async def main():
    OUT.mkdir(parents=True, exist_ok=True)
    failed = 0
    async with async_playwright() as p:
        browser = await p.chromium.launch(executable_path=CHROME, args=['--no-sandbox'])
        for n, path in enumerate(sorted((HERE / 'scenes').glob('*.json'))):
            result = await scene_run(browser, path, 8800 + n)
            status = 'TAMAM' if not result['problems'] else 'SORUN'
            print('%-20s %s  %s' % (path.stem, status, ', '.join('%s %s' % (i['text'][:18], i['fs']) for i in result['items'])))
            for problem in result['problems']: print('    - ' + problem)
            failed += bool(result['problems'])
        await browser.close()
    print('\n%d sahne, %d sorunlu (akıllı yerleşim %s)' % (len(list((HERE / 'scenes').glob('*.json'))), failed, 'açık' if SMART else 'kapalı'))
    sys.exit(1 if failed and SMART else 0)

asyncio.run(main())
