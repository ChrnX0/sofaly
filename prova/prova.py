"""Prova no emulador do lote 2 do celular (envio, painel, TV fora do ar) contra uma TV de mentira."""
import hashlib, json, os, re, ssl, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET
import websocket

PKG = 'tv.sofaly.phone'
OUT = 'prova/saida'; os.makedirs(OUT, exist_ok=True)
falhas = []

def sh(*a, check=False):
    return subprocess.run(['adb'] + list(a), capture_output=True, text=True, errors='replace', timeout=120, check=check).stdout
def ok(c, m):
    print(('ok: ' if c else 'FALHOU: ') + m, flush=True)
    if not c: falhas.append(m)
def foto(nome):
    with open(f'{OUT}/{nome}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)

def nos():
    for _ in range(4):
        sh('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
        x = sh('shell', 'cat', '/sdcard/u.xml')
        try: return list(ET.fromstring(x).iter('node'))
        except ET.ParseError: time.sleep(1)
    return []
def achar(texto=None, rid=None):
    for n in nos():
        if texto and (n.get('text') == texto or n.get('content-desc') == texto): return n
        if rid and n.get('resource-id', '').endswith(rid): return n
def daLista():
    # Elemento sem filhos vale False no ElementTree: 'a or b' pulava o que achou.
    for t in ('TV de teste', '10.0.2.2', 'TV'):
        n = achar(t)
        if n is not None: return n
def tocar(n):
    if n is None:
        foto('erro'); print('TOPO:', topo()); print('TELA:', textos())
        print('CRASH:', sh('logcat', '-b', 'crash', '-d', '-t', '80'))
        print('APP:', '\n'.join(l for l in sh('logcat', '-d').splitlines() if re.search(r'PainelActivity|Process tv\.sofaly|Force finishing|am_crash|AndroidRuntime|chromium.*(ERR|SSL)', l))[-6000:])
        print(sh('logcat', '-d', '-t', '200', '*:E'))
        raise SystemExit('não achei o que tocar')
    a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
    sh('shell', 'input', 'tap', str((a + c) // 2), str((b + d) // 2))
def esperar(f, s=20):
    fim = time.time() + s
    while time.time() < fim:
        r = f()
        if r is not None and r is not False: return r
        time.sleep(1)
    return None
def textos(): return [n.get('text') for n in nos() if n.get('text')]

def topo():
    # Android 11 chama a linha de mResumedActivity; do 12 em diante, topResumedActivity
    l = next((l for l in sh('shell', 'dumpsys', 'activity', 'activities').splitlines() if 'topResumedActivity' in l or 'mResumedActivity' in l), '')
    foto('topo-%d' % int(time.time())); print('    TOPO', l.strip()[-100:])
    return l

# ---------------- página (DevTools do WebView)
_ws = None; _id = 0
def pagina():
    global _ws
    for i in range(30):
        try:
            pid = sh('shell', 'pidof', PKG).split()[0]
            sh('forward', 'tcp:9222', f'localabstract:webview_devtools_remote_{pid}')
            alvos = json.load(urllib.request.urlopen('http://127.0.0.1:9222/json', timeout=10))
            alvo = next(a for a in alvos if a.get('type') == 'page')
            _ws = websocket.create_connection(alvo['webSocketDebuggerUrl'], timeout=30, suppress_origin=True)
            return
        except Exception as e:
            erro = e; time.sleep(1)
    foto('sem-devtools-%d' % int(time.time())); raise SystemExit('DevTools não respondeu em 30 tentativas: %r' % erro)
def js(expr):
    global _id
    _id += 1; meu = _id
    _ws.send(json.dumps({'id': meu, 'method': 'Runtime.evaluate', 'params': {'expression': expr, 'userGesture': True, 'awaitPromise': True, 'returnByValue': True}}))
    while True:
        r = json.loads(_ws.recv())
        if r.get('id') == meu: return r.get('result', {}).get('result', {}).get('value')


PARTE = os.environ['PARTE']
ACT = PKG + '/br.paulo.onetv.celular.'
srv = None
def certificado():
    subprocess.run('openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=tv -keyout key.pem -out cert.pem', shell=True, cwd='prova', check=True, capture_output=True)
    return hashlib.sha256(ssl.PEM_cert_to_DER_cert(open('prova/cert.pem').read())).hexdigest()
def ligar_tv():
    global srv
    srv = subprocess.Popen([sys.executable, 'tvfalsa.py', os.path.abspath('app/src/main/assets/painel')], cwd='prova', stdout=open(f'{OUT}/srv.txt', 'a'), stderr=subprocess.STDOUT)
    time.sleep(2)
def desligar_tv(): srv.kill(); srv.wait(); time.sleep(1)
def mandar_tv(c): open('prova/cmd/' + c, 'w').close()
def log(): return open('prova/log.txt').read().splitlines() if os.path.exists('prova/log.txt') else []
def envios(desde): return [l[7:] for l in log()[desde:] if l.startswith('ENVIAR')]
def ver(texto, s=30): return esperar(lambda: achar(texto), s)
def comeca(texto): return next((t for t in textos() if t.startswith(texto)), None)
def voltar(): sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(3)
def tela(nome): return nome in topo()
def icone(): sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1'); time.sleep(4)
def parear(fp):
    link = f"http://10.0.2.2:8080/#qr={'a1'*24}" + (f'&fp={fp}' if fp else '')
    sh('shell', f"am start -W -a android.intent.action.VIEW -d '{link}' -n {ACT}TvsActivity")
    n = esperar(lambda: achar(rid='android:id/button1'), 40); ok(n is not None, 'o link do QR pergunta antes de conectar'); tocar(n); time.sleep(6)
def compartilhar(nomes, tarefa='false'):
    sh('shell', 'am', 'start', '-W', '-n', 'prova.galeria/.Galeria', '--es', 'nomes', nomes, '--ez', 'tarefa', tarefa); time.sleep(3)
def original(n): return open('prova/galeria/m/assets/' + n, 'rb').read()
def chegou(n):
    p = [os.path.join(d, n) for d, _, fs in os.walk('prova/recebido') if n in fs]
    return len(p) == 1 and open(p[0], 'rb').read() == original(n)

fp = certificado(); ligar_tv()
print(sh('install', os.environ['APK'])); print(sh('install', 'prova/galeria.apk'))
if int(sh('shell', 'getprop', 'ro.build.version.sdk')) < 33:   # idioma por app só existe do 13 em diante
    sh('root'); sh('wait-for-device'); sh('shell', 'setprop', 'persist.sys.locale', 'pt-BR')
    sh('shell', 'stop'); sh('shell', 'setprop', 'sys.boot_completed', '0'); sh('shell', 'start')
    ok(esperar(lambda: True if sh('shell', 'getprop', 'sys.boot_completed').strip() == '1' else None, 180) is True, 'emulador de volta em pt-BR')
    time.sleep(30); sh('shell', 'wm', 'dismiss-keyguard')
sh('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', 'pt-BR')
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); time.sleep(8)

if PARTE != 'semqr':
    parear(fp)
    n = ver('Agora não', 40); ok(n is not None, 'depois do QR abre o controle e oferece usar fora de casa'); tocar(n); time.sleep(2)
    ok(tela('ControleActivity'), 'o controle abriu'); foto('controle')

if PARTE == 'envio':
    compartilhar('emPe.jpg'); foto('foto-1')
    ok(comeca('Mandar para ') is not None, 'compartilhar uma foto abre o envio: %s' % textos())
    tocar(ver('Mostrar na TV')); ok(ver('Pronto. Está na TV.') is not None, 'foto mostrada na TV'); foto('foto-2')
    from PIL import Image
    im = Image.open('prova/recebido/recado.jpg').convert('RGB'); print(im.size, im.getpixel((im.width // 2, 40)), im.getpixel((im.width // 2, im.height - 40)))
    r, g, b = im.getpixel((im.width // 2, 40))
    ok(im.height > im.width and r > 150 and g < 90 and b < 90, 'a foto tirada em pé chega em pé na TV')
    tocar(ver('Fechar')); time.sleep(2)

    d = len(log()); compartilhar('nuvem.jpg'); tocar(ver('Guardar na TV'))
    ok(ver('Pronto. Está na TV.') is not None, 'arquivo de nuvem, sem tamanho, é enviado'); foto('nuvem')
    ok(chegou('nuvem.jpg'), 'os bytes do arquivo de nuvem chegaram iguais: %s' % envios(d)); tocar(ver('Fechar')); time.sleep(2)

    for caso, nomes, comando in (('queda no meio', 'a.jpg,b.jpg,c.jpg', 'cortar'), ('guardou e não respondeu', 'd.jpg,e.jpg,f.jpg', 'calar')):
        d = len(log()); compartilhar(nomes); n = nomes.split(',')
        ok(ver('3 arquivos') is not None, caso + ': três arquivos na tela'); b = ver('Guardar na TV')
        mandar_tv(comando)      # vale para o 1º envio: ele falha, os outros nem começam
        tocar(b); ok(ver('Tentar de novo', 150) is not None, caso + ': avisa e oferece tentar de novo: %s' % textos()); foto(caso.replace(' ', '-'))
        tocar(ver('Tentar de novo')); tocar(ver('Guardar na TV')); ok(ver('Pronto. Está na TV.', 60) is not None, caso + ': a segunda tentativa termina')
        e = envios(d); print('   ', e)
        ok(all(chegou(x) for x in n), caso + ': cada arquivo chegou uma vez, com os bytes certos')
        ok(not any('(2)' in x for x in e), caso + ': nenhum "(2)"')
        if comando == 'calar': ok(sum(x.startswith(n[0] + ' ok') for x in e) == 1, caso + ': o que a TV já tinha não foi mandado outra vez')
        tocar(ver('Fechar')); time.sleep(2)

if PARTE == 'painel':
    def marca(): return js("window.__marca || 0")
    n = ver('Painel completo'); tocar(n); time.sleep(6); pagina()
    ok(ver('Tudo') is not None, 'painel aberto dentro do app'); js("window.__marca = 7")
    sh('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0'); sh('shell', 'settings', 'put', 'system', 'user_rotation', '1'); time.sleep(4); foto('deitado')
    ok(marca() == 7 and js('innerWidth > innerHeight') is True, 'girar não recarrega o painel')
    sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); time.sleep(3)
    sh('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(3); ok(marca() == 7, 'tema escuro do celular não recarrega o painel')
    sh('shell', 'cmd', 'uimode', 'night', 'no'); time.sleep(3)
    sh('shell', 'wm', 'size', '1080x1500'); time.sleep(4); ok(marca() == 7, 'mudar o tamanho da janela não recarrega o painel'); sh('shell', 'wm', 'size', 'reset'); time.sleep(3)
    js("document.getElementById('btnBaixar').click()")
    b = esperar(lambda: sh('shell', 'ls', '/sdcard/Download').strip() or None, 20); print('   Download:', b)
    ok(bool(b) and 'prova-backup' in sh('shell', 'cat /sdcard/Download/*'), 'o backup baixado está em Downloads, inteiro')
    voltar(); ok(tela('ControleActivity'), 'Voltar sai do painel para o controle')

    # sessão perdida: o painel do PIN abre uma vez só
    mandar_tv('caiu'); ok(esperar(lambda: tela('PainelActivity') or None, 40) is not None, 'sessão caída abre o painel para o PIN'); time.sleep(4); foto('pin')
    voltar(); time.sleep(12); ok(tela('ControleActivity'), 'depois do Voltar o PIN não abre de novo sozinho')
    os.remove('prova/cmd/caiu'); time.sleep(5)

    # TV fora do ar
    desligar_tv(); tocar(ver('Painel completo')); n = ver('Tentar de novo', 60); foto('sem-tv')
    ok(n is not None and comeca('A TV não respondeu') is not None, 'TV desligada: aviso do app, não a página de erro')
    ligar_tv(); tocar(n); ok(ver('Tudo', 30) is not None, 'TV de volta: "Tentar de novo" abre o painel'); foto('voltou')
    voltar(); ok(tela('ControleActivity'), 'Voltar depois da falha sai do painel, não volta para o endereço que falhou')

    # a TV trocou o certificado: nada de aceitar calado
    desligar_tv(); certificado(); ligar_tv(); d = len(log()); tocar(ver('Painel completo')); n = esperar(lambda: comeca('A TV trocou a chave'), 40); foto('certificado')
    ok(n is not None, 'certificado trocado: pede para ler o QR de novo'); ok(not log()[d:], 'certificado trocado: nenhum pedido chegou ao servidor desconhecido')

if PARTE == 'semqr':
    parear(None); foto('sem-fp'); print(topo(), textos()[:12])
    sh('shell', 'am', 'force-stop', PKG); d = len(log())
    compartilhar('a.jpg', 'true'); foto('lista-1'); ok(tela('TvsActivity') and ver('Mandar para qual TV?') is not None, 'sem QR a lista fica aberta com o arquivo: %s' % textos())
    n = daLista(); tocar(n); time.sleep(1); foto('lista-aviso'); ok(tela('TvsActivity'), 'tocar na TV sem QR mantém a lista')
    ok(not envios(d), 'nada foi mandado sem o certificado'); print('LISTA', textos())
    parear(fp); time.sleep(3); foto('depois-qr'); print(topo(), textos())
    if tela('PainelActivity'): voltar()
    ok(ver('Mandar para qual TV?') is not None, 'depois de ler o QR o arquivo continua à mão: %s' % textos())
    n = daLista(); tocar(n); tocar(ver('Guardar na TV'))
    ok(ver('Pronto. Está na TV.') is not None and chegou('a.jpg'), 'e vai para a TV pareada'); foto('depois-qr-2')

queda = [l for l in sh('logcat', '-b', 'crash', '-d').splitlines() if PKG in l or 'br.paulo.onetv' in l]
ok(not queda, 'nenhuma queda do app: %s' % queda[:8])
anr = [l for l in sh('logcat', '-d').splitlines() if 'ANR in ' + PKG in l]; ok(not anr, 'nenhum travamento')
print('\nRESULTADO', PARTE, 'falhas:', falhas); srv.kill(); sys.exit(1 if falhas else 0)
