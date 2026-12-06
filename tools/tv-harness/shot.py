import sys, asyncio, subprocess, time
from playwright.async_api import async_playwright
async def main(out):
    async with async_playwright() as p:
        b=await p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--no-sandbox'])
        pg=await b.new_page(viewport={'width':1920,'height':1080})
        logs=[]; pg.on('console',lambda m: logs.append(m.text)); pg.on('pageerror',lambda e: logs.append('ERR '+str(e)))
        await pg.goto('http://127.0.0.1:8765/index.html')
        await pg.wait_for_timeout(3000)
        await pg.screenshot(path=out)
        info=await pg.evaluate("""()=>Array.from(document.querySelectorAll('#screen .item')).map(e=>({t:e.textContent,fs:e.style.fontSize,w:e.style.width,l:e.style.left}))""")
        print(info); print('\n'.join(l for l in logs if 'ERR' in l or 'LBL' in l)[:3000])
        await b.close()
asyncio.run(main(sys.argv[1]))
