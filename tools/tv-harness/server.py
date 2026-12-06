# SPDX-License-Identifier: AGPL-3.0-only
# Telefonu taklit eden sunucu: TV sayfasını sunar, /hello ve /events ile bir sahnenin stilini ve ekran yazılarını gönderir.
# Kullanım: server.py <sahne.json> [port] [stil-json]
import http.server, json, pathlib, sys, time
ROOT = str(pathlib.Path(__file__).resolve().parents[2] / 'tv-webos')
SCENE = json.load(open(sys.argv[1], encoding='utf-8'))
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8765
EXTRA = json.loads(sys.argv[3]) if len(sys.argv) > 3 else {}

class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=ROOT, **k)
    def log_message(self, *a): pass
    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin', '*'); super().end_headers()
    def send(self, body, kind):
        self.send_response(200); self.send_header('Content-Type', kind); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        if self.path.startswith('/config.js'):
            return self.send(("window.COUCHSUBS_CONFIG={server:'http://127.0.0.1:%d'};" % PORT).encode(), 'application/javascript')
        if self.path.startswith('/hello'):
            return self.send(json.dumps({'app': 'couchsubs', 'auth': 0}).encode(), 'application/json')
        if self.path.startswith('/events'):
            self.send_response(200); self.send_header('Content-Type', 'text/event-stream'); self.end_headers()
            def event(name, data):
                self.wfile.write(('event: %s\ndata: %s\n\n' % (name, json.dumps(data))).encode()); self.wfile.flush()
            style = {'fontSize': 46, 'placement': 'cover', 'backgroundColor': '#101014', 'displayMode': 'inApp',
                     'textColor': 'white', 'pictureScale': 1000, 'smart': True}
            style.update(SCENE.get('style', {})); style.update(EXTRA)
            event('style', style); time.sleep(0.3)
            event('screen', {'items': SCENE['items'], 'duration': 600000})
            if SCENE.get('radio'): time.sleep(0.2); event('radio', {'text': SCENE['radio'], 'duration': 600000})
            try:
                while True: time.sleep(1); self.wfile.write(b': ping\n\n'); self.wfile.flush()
            except Exception: return
        return super().do_GET()

http.server.ThreadingHTTPServer(('127.0.0.1', PORT), Handler).serve_forever()
