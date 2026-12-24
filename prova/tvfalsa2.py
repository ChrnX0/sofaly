"""TV de mentira: o painel de verdade em https (certificado próprio) e o mínimo das APIs. Comandos por arquivo em prova/cmd/:
cortar = o próximo envio cai no meio; calar = o próximo envio é guardado e a conexão cai sem resposta; caiu = sessão perdida."""
import json, os, ssl, sys, threading, base64, hashlib
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote
PAINEL, BIND, NOME = sys.argv[1:4]; ESTADO = {'cast': 'parada'}; LOG = open('log.txt', 'a', buffering=1)
os.makedirs('cmd', exist_ok=True); os.makedirs('recebido', exist_ok=True)
def cmd(n):
    try: os.remove('cmd/' + n); return True
    except FileNotFoundError: return False
class H(SimpleHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def __init__(s, *a, **k): super().__init__(*a, directory=PAINEL, **k)
    def log_message(s, *a): pass
    def _json(s, obj, cod=200, extra=()):
        b = json.dumps(obj).encode(); s.send_response(cod)
        s.send_header('Content-Type', 'application/json'); s.send_header('Content-Length', str(len(b)))
        for k, v in extra: s.send_header(k, v)
        s.end_headers(); s.wfile.write(b)
    def logado(s): return not os.path.exists('cmd/caiu')
    def do_GET(s):
        u = urlparse(s.path)
        if not u.path.startswith('/api/'):
            LOG.write('PAGINA %s\n' % s.path) if u.path == '/' else None
            return super().do_GET()
        LOG.write('GET %s\n' % s.path)
        if u.path == '/api/eventos': return s._json({'erro': 'sem'}, 404)
        if u.path == '/api/arquivos':
            p = 'recebido/' + os.path.basename(unquote(parse_qs(u.query)['caminho'][0])); os.makedirs(p, exist_ok=True)
            return s._json({'livre': 10**10, 'itens': [{'nome': n, 'tamanho': os.path.getsize(p + '/' + n), 'pasta': False} for n in sorted(os.listdir(p))]})
        if u.path == '/api/backup': return s._json({'tipo': 'prova-backup', 'dados': 'x' * 5000})
        if u.path == '/api/extras/tocando': return s._json({'ligado': True, 'nada': True})
        if u.path == '/api/apps': return s._json({'logado': True, 'apps': [dict(nome='Cinema %d' % i, pacote='tv.teste.app%d' % i, categoria='video', sistema=False, oculto=False, desativado=False, abrivel=True, versao='1.0', tamanho=1000000) for i in (1, 2, 3)]})
        if u.path == '/api/today': return s._json({'notes': [], 'resume': [], 'agenda': [], 'apps': []})
        if u.path == '/api/cast/aparelhos': return s._json({'aparelhos': [{'id': 'q1', 'nome': 'Quarto dos fundos'}]})
        if u.path == '/api/cast/estado': return s._json({'situacao': ESTADO['cast'], 'destino': 'Quarto dos fundos', 'transmitindo': ESTADO['cast'] == 'tocando'})
        return s._json({'logado': s.logado(), 'aparelho': NOME})
    def do_POST(s):
        u = urlparse(s.path); n = int(s.headers.get('Content-Length') or 0)
        if u.path == '/api/arquivos/enviar':
            q = parse_qs(u.query); nome = os.path.basename(q['nome'][0]); pasta = os.path.basename(q['pasta'][0])
            if cmd('cortar'):
                s.rfile.read(n // 2); LOG.write('ENVIAR %s cortado\n' % nome); s.close_connection = True
                import socket; s.connection.shutdown(socket.SHUT_RDWR); return
            d = s.rfile.read(n); os.makedirs('recebido/' + pasta, exist_ok=True)
            if len(d) != n: LOG.write('ENVIAR %s incompleto\n' % nome); return
            open('recebido/%s/%s' % (pasta, nome), 'wb').write(d); LOG.write('ENVIAR %s ok %d\n' % (nome, n))
            if cmd('calar'):
                LOG.write('ENVIAR %s sem resposta\n' % nome); s.close_connection = True
                import socket; s.connection.shutdown(socket.SHUT_RDWR); return
            return s._json({'ok': True})
        d = s.rfile.read(n); LOG.write('POST %s\n' % s.path)
        if u.path == '/api/tela/tecla': LOG.write('TECLA %s\n' % json.loads(d).get('tecla'))
        if u.path == '/api/tela/texto': LOG.write('TEXTO %s\n' % json.loads(d).get('texto'))
        if u.path == '/api/cast/enviar':
            if cmd('lento'):
                import time; time.sleep(4)
            ESTADO['cast'] = 'tocando'; LOG.write('CAST enviar\n')
        if u.path == '/api/cast/parar': ESTADO['cast'] = 'parada'; LOG.write('CAST parar\n')
        if u.path == '/api/extras/recado-foto':
            open('recebido/recado.jpg', 'wb').write(base64.b64decode(json.loads(d)['imagem'])); return s._json({'ok': True})
        if u.path.startswith('/api/aparelho/entrar') and not s.logado(): return s._json({'erro': 'entre'}, 401)
        s._json({'ok': True, 'logado': True}, extra=[('Set-Cookie', 'painel_sessao=prova; Path=/; HttpOnly; SameSite=Strict')])
class S(ThreadingHTTPServer): daemon_threads = True
http = S((BIND, 8080), H); threading.Thread(target=http.serve_forever, daemon=True).start()
srv = S((BIND, 8444), H)
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain('cert.pem', 'key.pem')
srv.socket = ctx.wrap_socket(srv.socket, server_side=True); srv.serve_forever()
