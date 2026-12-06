import http.server, json, os, sys, threading, time
import pathlib
ROOT=str(pathlib.Path(__file__).resolve().parents[2]/'tv-webos')
STYLE=json.loads(sys.argv[2]) if len(sys.argv)>2 else {}
ITEMS=json.load(open(sys.argv[1]))
class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s,*a,**k): super().__init__(*a,directory=ROOT,**k)
    def log_message(s,*a): pass
    def end_headers(s):
        s.send_header('Access-Control-Allow-Origin','*'); super().end_headers()
    def do_GET(s):
        if s.path.startswith('/config.js'):
            b=b"window.COUCHSUBS_CONFIG={server:'http://127.0.0.1:8765'};"
            s.send_response(200); s.send_header('Content-Type','application/javascript'); s.end_headers(); s.wfile.write(b); return
        if s.path.startswith('/hello'):
            b=json.dumps({'app':'couchsubs','auth':0}).encode(); s.send_response(200); s.send_header('Content-Type','application/json'); s.end_headers(); s.wfile.write(b); return
        if s.path.startswith('/events'):
            s.send_response(200); s.send_header('Content-Type','text/event-stream'); s.send_header('Cache-Control','no-cache'); s.end_headers()
            def ev(n,d): s.wfile.write(('event: %s\ndata: %s\n\n'%(n,json.dumps(d))).encode()); s.wfile.flush()
            st={'fontSize':46,'placement':'cover','backgroundColor':'#101014','displayMode':'inApp','textColor':'white','pictureScale':1000}
            st.update(STYLE)
            ev('style',st); time.sleep(0.3); ev('screen',{'items':ITEMS,'duration':60000})
            try:
                while True: time.sleep(1); s.wfile.write(b': ping\n\n'); s.wfile.flush()
            except Exception: return
        if s.path.startswith('/app.js'):
            src=open(ROOT+'/app.js',encoding='utf-8').read()
            src=src.replace("    var coverWidth = item.right - item.left, coverHeight = item.bottom - item.top;\n    var font = base * scale, avail","    console.log('LBL '+item.text+' base='+base+' scale='+scale+' natural='+natural+' avail='+(item.growRight-item.growLeft)+' cw='+(item.right-item.left));\n    var coverWidth = item.right - item.left, coverHeight = item.bottom - item.top;\n    var font = base * scale, avail",1)
            b=src.encode(); s.send_response(200); s.send_header('Content-Type','application/javascript'); s.end_headers(); s.wfile.write(b); return
        return super().do_GET()
http.server.ThreadingHTTPServer(('127.0.0.1',8765),H).serve_forever()
