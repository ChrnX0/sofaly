"""TV de mentira: serve o painel de verdade em https (certificado próprio) e responde o mínimo das APIs."""
import base64, hashlib, json, os, ssl, sys, threading
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

PAINEL = sys.argv[1]
LOG = open(sys.argv[2], 'a', buffering=1)

class H(SimpleHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def __init__(s, *a, **k): super().__init__(*a, directory=PAINEL, **k)
    def log_message(s, f, *a): LOG.write('%s %s\n' % (s.command, s.path))
    def _json(s, obj, extra=()):
        b = json.dumps(obj).encode()
        s.send_response(200)
        s.send_header('Content-Type', 'application/json'); s.send_header('Content-Length', str(len(b)))
        for k, v in extra: s.send_header(k, v)
        s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        if s.headers.get('Upgrade', '').lower() == 'websocket':
            # Abrir o WebSocket só acontece DEPOIS de o getUserMedia entregar a câmera ou o microfone.
            LOG.write('WS %s\n' % s.path)
            k = s.headers['Sec-WebSocket-Key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11'
            s.send_response(101); s.send_header('Upgrade', 'websocket'); s.send_header('Connection', 'Upgrade')
            s.send_header('Sec-WebSocket-Accept', base64.b64encode(hashlib.sha1(k.encode()).digest()).decode()); s.end_headers()
            n = 0
            while True:
                d = s.connection.recv(65536)
                if not d: break
                n += len(d)
                if n > 2000: LOG.write('WSDADOS %s\n' % s.path); n = -10**9
            s.close_connection = True; return
        if s.path.startswith('/api/'):
            LOG.write('GET %s\n' % s.path)
            if s.path.startswith('/api/eventos'): s.send_error(404); return
            if s.path == '/api/apps':
                return s._json({'logado': True, 'apps': [dict(nome='Cinema %d' % i, pacote='tv.teste.app%d' % i, categoria='video',
                    sistema=False, oculto=False, desativado=False, abrivel=True, versao='1.0', tamanho=1000000) for i in (1, 2, 3)]})
            return s._json({'logado': True, 'aparelho': 'TV de teste'})
        return super().do_GET()
    def do_POST(s):
        s.rfile.read(int(s.headers.get('Content-Length') or 0))
        LOG.write('POST %s\n' % s.path)
        s._json({'ok': True, 'logado': True}, [('Set-Cookie', 'painel_sessao=prova; Path=/; HttpOnly; SameSite=Strict')])

srv = ThreadingHTTPServer(('0.0.0.0', 8444), H)
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain('cert.pem', 'key.pem')
srv.socket = ctx.wrap_socket(srv.socket, server_side=True)
srv.serve_forever()
