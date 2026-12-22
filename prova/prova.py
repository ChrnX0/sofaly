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
    n = achar('Agora não')
    if n is not None: tocar(n); time.sleep(1)
    n = esperar(lambda: achar('Painel completo'))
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
apk = 'sofaly-phone.apk'   # o do release, sem tocar em nada
print(sh('install', apk))
sh('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', 'pt-BR')
link = f"http://10.0.2.2:8080/#qr={'a1'*24}&fp={fp}"
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
print(sh('shell', f"am start -W -a android.intent.action.VIEW -d '{link}' -n {PKG}/br.paulo.onetv.celular.TvsActivity"))
n = esperar(lambda: achar(rid='android:id/button1'), 40); ok(n is not None, 'o link do QR pergunta antes de conectar'); tocar(n)
time.sleep(8); foto('01-pareado')
ok(not concedida(CAM) and not concedida(MIC), 'depois de parear: nenhuma permissão concedida')

print([l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if 'versionCode' in l or 'versionName' in l])

# ---------------- 0: câmera bloqueada no leitor de QR do próprio app (antes de qualquer marca do painel)
AVISO = 'A câmera está bloqueada para este app.'
sh('shell', 'am', 'force-stop', PKG); time.sleep(1)
sh('shell', 'am', 'start', '-W', '-n', f'{PKG}/br.paulo.onetv.celular.TvsActivity'); time.sleep(3)
tocar(esperar(lambda: achar('Ler o QR da TV'))); time.sleep(3)
q = pergunta_do_android(); ok(q is not None, 'leitor de QR (1ª vez): o Android pergunta'); tocar(q); time.sleep(3)
tocar(esperar(lambda: achar(rid='android:id/button1'))); time.sleep(3)   # "tentar de novo"
q = pergunta_do_android(); ok(q is not None, 'leitor de QR (2ª vez): o Android pergunta'); tocar(q); time.sleep(3)
ok(any(x.startswith(AVISO) for x in textos()), 'leitor de QR: aviso de câmera bloqueada'); foto('00-leitor-bloqueado')
tocar(achar(rid='android:id/button2')); time.sleep(1)
abrir_painel(); apertar('Câmera na TV')
ok(pergunta_do_android() is None and any(x.startswith(AVISO) for x in textos()), 'painel depois do bloqueio no leitor: o app avisa')
foto('00-painel-apos-leitor')
n = esperar(lambda: achar(rid='android:id/button1'), 5)
ok(n is not None and n.get('text', '').lower() == 'abrir ajustes', 'painel depois do leitor: botão "Abrir ajustes"')
tocar(n); time.sleep(4)
ok('com.android.settings' in topo(), 'painel depois do leitor: caiu nos ajustes do Android')
foto('00-ajustes-apos-leitor')
sh('shell', 'input', 'keyevent', 'KEYCODE_BACK')
for p in (CAM, MIC):
    sh('shell', 'pm', 'revoke', PKG, p)
    sh('shell', 'pm', 'clear-permission-flags', PKG, p, 'user-set', 'user-fixed')
sh('shell', 'am', 'force-stop', PKG); time.sleep(1)

# ---------------- 1: concedida pela própria pergunta
abrir_painel()
ok(pergunta_do_android() is None, 'abrir o app e o painel não pergunta nada de câmera ou microfone')
foto('02-painel')
for nome in BOTOES:
    perm = BOTOES[nome][2]; antes = concedida(perm)
    apertar(nome)
    q = pergunta_do_android()
    if not antes:
        ok(q is not None, f'{nome}: o toque faz o Android perguntar')
        foto(f'03-pergunta-{BOTOES[nome][1]}')
        permitir = achar(rid=':id/permission_allow_foreground_only_button')
        if permitir is not None: tocar(permitir)
        time.sleep(5)
    else:
        ok(q is None, f'{nome}: já permitido, não pergunta de novo')
    ok(concedida(perm) and funcionou(nome), f'{nome} CONCEDIDA: funciona (estado: {estado(nome)!r})')
    foto(f'04-concedida-{BOTOES[nome][1]}')

# ---------------- 2 e 3: negada, negada de vez, ajustes, liberada nos ajustes
for nome, outro, perm, aviso in (('Câmera na TV', 'Ler QR (TV nova)', CAM, 'A câmera está bloqueada para este app.'),
                                 ('Falar na TV', 'Medir o som', MIC, 'O microfone está bloqueado para este app.')):
    for p in (CAM, MIC):
        sh('shell', 'pm', 'revoke', PKG, p)
        sh('shell', 'pm', 'clear-permission-flags', PKG, p, 'user-set', 'user-fixed')
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1)
    def estado_da_permissao(rotulo):
        print('DIAG', rotulo, [l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if perm + ': granted' in l],
              sh('shell', 'cmd', 'appops', 'get', PKG, perm.rsplit('.', 1)[1]).strip())
    estado_da_permissao('depois de limpar')
    abrir_painel()
    ok(not any(x.startswith(aviso) for x in textos()), f'{nome}: painel recém-aberto sem aviso na tela')
    estado_da_permissao('painel aberto')
    sh('logcat', '-c')
    # negada a 1ª vez
    apertar(nome); q = pergunta_do_android(); ok(q is not None, f'{nome} (1ª vez): pergunta')
    if q is None:
        estado_da_permissao('sem pergunta')
        for l in sh('logcat', '-d').splitlines():
            if re.search(r'(?i)permission|GrantPerm|sofaly', l): print('DIAG', l[:260])
    if q is not None: tocar(q)
    time.sleep(3); t = ' | '.join(textos())
    ok('bloquead' not in t and 'Não consegui abrir' in estado(nome), f'{nome} NEGADA 1x: a página diz que não abriu, sem aviso de bloqueio (estado: {estado(nome)!r})')
    foto(f'05-negada-{BOTOES[nome][1]}')
    # negada a 2ª vez = bloqueada de vez
    apertar(nome); q = pergunta_do_android(); ok(q is not None, f'{nome} (2ª vez): pergunta')
    if q is not None: tocar(q)
    time.sleep(3)
    ok(any(x.startswith(aviso) for x in textos()), f'{nome} NEGADA 2x: aviso do app "{aviso}"')
    foto(f'06-bloqueada-{BOTOES[nome][1]}')
    n = achar(rid='android:id/button2')
    if n is not None: tocar(n); time.sleep(1)
    # toques seguintes, inclusive pelo outro botão da mesma permissão
    apertar(outro)
    ok(pergunta_do_android() is None and any(x.startswith(aviso) for x in textos()), f'{outro} BLOQUEADA: o Android não pergunta, o app avisa')
    foto(f'07-bloqueada-{BOTOES[outro][1]}')
    n = esperar(lambda: achar(rid='android:id/button1'), 5)
    ok(n is not None and n.get('text', '').lower() == 'abrir ajustes', f'botão "Abrir ajustes" (texto: {n.get("text") if n is not None else None})')
    if n is not None: tocar(n)
    time.sleep(4)
    ok('com.android.settings' in topo(), 'caiu nos ajustes do Android: ' + topo().strip())
    foto(f'08-ajustes-{BOTOES[nome][1]}')
    # liberada nos ajustes e de volta ao app
    sh('shell', 'pm', 'grant', PKG, perm)
    sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(3)
    pagina(); apertar(nome)
    ok(pergunta_do_android() is None and funcionou(nome), f'{nome} depois de liberar nos ajustes: funciona (estado: {estado(nome)!r})')
    foto(f'09-liberada-{BOTOES[nome][1]}')

open(f'{OUT}/pedidos-da-tv.txt', 'w').write(open('prova/log.txt').read())
srv.kill()
print('\n%d falha(s)' % len(falhas))
raise SystemExit(1 if falhas else 0)
