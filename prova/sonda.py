"""Prova no emulador: permissão concedida, negada e bloqueada no painel dentro do app, contra uma TV de mentira."""
import hashlib, json, os, re, ssl, subprocess, time, urllib.request
import xml.etree.ElementTree as ET
import websocket

PKG = 'tv.sofaly.phone'
CAM, MIC = 'android.permission.CAMERA', 'android.permission.RECORD_AUDIO'
OUT = 'prova/saida'; os.makedirs(OUT, exist_ok=True)
falhas = []

def sh(*a, check=False):
    return subprocess.run(['adb'] + list(a), capture_output=True, text=True, timeout=120, check=check).stdout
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
def tocar(n):
    if n is None:
        foto('erro'); print('TOPO:', topo()); print('TELA:', textos())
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

def pergunta_do_android():
    # Na 2ª pergunta o Android troca o botão por "Não permitir e não perguntar de novo" (outro id).
    return next((n for n in nos() if n.get('resource-id', '').endswith((':id/permission_deny_button', ':id/permission_deny_and_dont_ask_again_button'))), None)
def concedida(p):
    return bool(re.search(re.escape(p) + r': granted=true', sh('shell', 'dumpsys', 'package', PKG)))
def topo():
    return next((l for l in sh('shell', 'dumpsys', 'activity', 'activities').splitlines() if 'topResumedActivity' in l), '')

# ---------------- página (DevTools do WebView)
_ws = None; _id = 0
def pagina():
    global _ws
    pid = sh('shell', 'pidof', PKG).strip()
    sh('forward', 'tcp:9222', f'localabstract:webview_devtools_remote_{pid}')
    alvos = json.load(urllib.request.urlopen('http://127.0.0.1:9222/json', timeout=10))
    alvo = next(a for a in alvos if a.get('type') == 'page')
    _ws = websocket.create_connection(alvo['webSocketDebuggerUrl'], timeout=30, suppress_origin=True)
def js(expr):
    global _id
    _id += 1; meu = _id
    _ws.send(json.dumps({'id': meu, 'method': 'Runtime.evaluate', 'params': {'expression': expr, 'userGesture': True, 'awaitPromise': True, 'returnByValue': True}}))
    while True:
        r = json.loads(_ws.recv())
        if r.get('id') == meu: return r.get('result', {}).get('result', {}).get('value')

def abrir_painel():
    """Do ícone ao painel: com uma TV pareada o ícone abre o controle."""
    sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1')
    time.sleep(3)
    n = (achar('Agora não') if achar('Agora não') is not None else achar('Not now'))
    if n is not None: tocar(n); time.sleep(1)
    n = esperar(lambda: next((n for n in nos() if n.get('text') in ('Painel completo', 'Full panel')), None))
    if n is None: foto('sem-painel'); raise SystemExit('não achei "Painel completo": %s' % textos())
    tocar(n); time.sleep(6)
    pagina()
    ok(esperar(lambda: js("typeof mudarAba==='function' && !document.getElementById('telaPainel').hidden") or None, 30) is True, 'painel carregado no https fixado da TV')

BOTOES = {  # nome: (aba, botão, permissão)
    'Câmera na TV': ('celular', 'btnCamTv', CAM),
    'Ler QR (TV nova)': ('sistema', 'btnLerMudarTv', CAM),
    'Falar na TV': ('celular', 'btnMicTv', MIC),
    'Medir o som': ('celular', 'btnMedirSom', MIC),
}
ESTADO = {
    'Câmera na TV': "document.getElementById('statusCelularCam').innerText",
    'Ler QR (TV nova)': "(document.getElementById('videoQrMudarTv').srcObject?'câmera aberta ':'')+document.getElementById('statusMudarTv').innerText",
    'Falar na TV': "document.getElementById('statusCelularMic').innerText",
    'Medir o som': "document.getElementById('statusCelularSom').innerText",
}
def apertar(nome):
    aba, botao, _ = BOTOES[nome]
    velho = achar(rid='android:id/button2')
    if velho is not None: print('DIAG aviso ainda na tela antes de', nome); tocar(velho); time.sleep(1)
    js("location.reload()"); time.sleep(4)
    esperar(lambda: js("typeof mudarAba==='function' && !document.getElementById('telaPainel').hidden") or None, 30)
    js(f"mudarAba('{aba}')"); time.sleep(1.5)
    open('prova/log.txt', 'a').write(f'--- {nome}\n')
    js(f"document.getElementById('{botao}').click()")
    time.sleep(4)
def estado(nome): return js(ESTADO[nome]) or ''
def log_desde(nome): return open('prova/log.txt').read().split(f'--- {nome}\n')[-1]
def funcionou(nome):
    e = estado(nome)
    if 'Não consegui abrir' in e: return False
    if nome == 'Câmera na TV': return 'WS /api/companion/stream?k=cam' in log_desde(nome)
    if nome == 'Falar na TV': return 'WS /api/companion/stream?k=mic' in log_desde(nome)
    if nome == 'Medir o som': return 'POST /api/companion/audio/start' in log_desde(nome)
    return e.startswith('câmera aberta')

# ---------------- preparo
subprocess.run('openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=tv -keyout key.pem -out cert.pem', shell=True, cwd='prova', check=True, capture_output=True)
fp = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open('prova/cert.pem').read())).hexdigest()
srv = subprocess.Popen(['python3', 'tvfalsa.py', os.path.abspath('app/src/main/assets/painel'), 'log.txt'], cwd='prova', stdout=open(f'{OUT}/srv.txt', 'w'), stderr=subprocess.STDOUT)
time.sleep(2)
apk = 'celular/build/outputs/apk/debug/celular-debug.apk'
print(sh('install', apk))
sh('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', 'pt-BR')
link = f"http://10.0.2.2:8080/#qr={'a1'*24}&fp={fp}"
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
print(sh('shell', f"am start -W -a android.intent.action.VIEW -d '{link}' -n {PKG}/br.paulo.onetv.celular.TvsActivity"))
n = esperar(lambda: achar(rid='android:id/button1'), 40); ok(n is not None, 'o link do QR pergunta antes de conectar'); tocar(n)
time.sleep(8); foto('01-pareado')
ok(not concedida(CAM) and not concedida(MIC), 'depois de parear: nenhuma permissão concedida')

print([l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if 'versionCode' in l or 'versionName' in l])


def reset():
    sh('shell', 'pm', 'revoke', PKG, CAM)
    for f in ('user-set', 'user-fixed'): sh('shell', 'pm', 'clear-permission-flags', PKG, CAM, f)
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1)
def flags():
    return next((l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if CAM + ': granted' in l), '-')
def botao(*fins):
    return next((n for n in nos() if n.get('resource-id', '').endswith(fins)), None)
NAO = (':id/permission_deny_button', ':id/permission_deny_and_dont_ask_again_button')
def caso(rotulo, acao=None, espera=4):
    print('CASO', rotulo, '| antes:', flags(), flush=True)
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1); abrir_painel()   # tela nova a cada caso
    sh('logcat', '-c')
    apertar('Câmera na TV')
    visivel = botao(*NAO) is not None
    time.sleep(2)
    if visivel and acao: acao()
    time.sleep(espera)
    if botao(*NAO) is not None: print('CASO', rotulo, '| a pergunta CONTINUA aberta, fechando com voltar'); voltar(); time.sleep(3)
    print('CASO', rotulo, '| pergunta visível:', visivel, '| aviso do app:', botao('android:id/button2') is not None, '| depois:', flags())
    for l in sh('logcat', '-d', '-s', 'SONDA').splitlines():
        if 'SONDA' in l: print('  SONDA', l.split('SONDA', 1)[1][1:].strip(' :'))
    n = botao('android:id/button2')
    if n is not None: tocar(n); time.sleep(1)
    # a página continua respondendo depois da pergunta?
    try:
        _ws.settimeout(8); vivo = js('1+1') == 2
    except Exception as e: vivo = type(e).__name__
    print('CASO', rotulo, '| página responde:', vivo, '| topo:', topo().strip()[-90:])
    if vivo is not True:
        foto('morta-' + str(int(time.time())))
        for l in sh('logcat', '-d').splitlines():
            if re.search(r'ANR in|not responding|FATAL|Renderer|chromium.*(crash|hang)', l): print('  DIAG', l[:220])
def nega(): tocar(botao(*NAO))
def voltar(): sh('shell', 'input', 'keyevent', 'KEYCODE_BACK')
def fora(): sh('shell', 'input', 'tap', '540', '150')
def inicio():
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(3)
    sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1'); time.sleep(3)
def so_desta_vez(): tocar(botao(':id/permission_allow_one_time_button'))

reset(); abrir_painel()
caso('fechada com voltar, nunca perguntado', voltar)
caso('fechada tocando fora', fora)
caso('tela inicial no meio da pergunta', inicio)
caso('1a negativa', nega)
caso('fechada com voltar depois de 1 negativa', voltar)
caso('2a negativa', nega)
caso('bloqueada de vez')
caso('bloqueada de vez, de novo')
reset(); abrir_painel()
caso('depois do reset por adb (há marca de negativa)')
reset(); abrir_painel()
caso('reset e fechada com voltar (há marca de negativa)', voltar)
reset(); abrir_painel()
caso('so desta vez', so_desta_vez)
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)
sh('shell', 'am', 'force-stop', PKG); time.sleep(75)
print('CASO depois de expirar | ', flags())
abrir_painel()
caso('so desta vez expirada, fechada com voltar', voltar)
caso('so desta vez expirada, de novo')
srv.kill()
