"""Prova no emulador: permissão concedida, negada e bloqueada no painel dentro do app, contra uma TV de mentira."""
import hashlib, json, os, re, ssl, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET
import websocket

PKG = 'tv.sofaly.phone'
CAM, MIC = 'android.permission.CAMERA', 'android.permission.RECORD_AUDIO'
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

def pergunta_do_android():
    # Na 2ª pergunta o Android troca o botão por "Não permitir e não perguntar de novo" (outro id).
    return next((n for n in nos() if n.get('resource-id', '').endswith((':id/permission_deny_button', ':id/permission_deny_and_dont_ask_again_button'))), None)
def concedida(p):
    return bool(re.search(re.escape(p) + r': granted=true', sh('shell', 'dumpsys', 'package', PKG)))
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

def abrir_painel():
    """Do ícone ao painel: com uma TV pareada o ícone abre o controle."""
    sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1')
    time.sleep(3)
    n = achar('Agora não')
    if n is not None: tocar(n); time.sleep(1)
    n = esperar(lambda: achar('Painel completo'))
    if n is None: foto('sem-painel'); raise SystemExit('não achei "Painel completo": %s' % textos())
    tocar(n); time.sleep(6)
    ok(achar_web('Tudo', nav=True) is not None, 'painel carregado no https fixado da TV')

def achar_web(rotulo, classe=None, nav=False):
    """Item da página pelo texto. Fora da barra de baixo, rola até ele ficar acima dela."""
    for volta in range(10):
        for n in nos():
            t = n.get('text') or n.get('content-desc') or ''
            if not (t == rotulo if nav else t.startswith(rotulo)): continue   # o botão se chama 'Mostrar na TV – Câmera na TV'
            if classe and not n.get('class', '').endswith(classe): continue
            a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
            if d - b > 20 and c - a > 20 and (nav or (b + d) // 2 < 1900): return n   # abaixo disso a barra de baixo cobre o botão
        if not nav: sh('shell', 'input', 'swipe', '540', '1700', '540', '1000', '400')
        time.sleep(1.5)
    return None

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
    velho = achar(rid='android:id/button2')
    if velho is not None: print('DIAG aviso ainda na tela antes de', nome); tocar(velho); time.sleep(1)
    tocar(achar_web('Tudo', nav=True)); time.sleep(2)
    tocar(achar_web('Celular e TV')); time.sleep(2)
    tocar(achar_web({'Câmera na TV': 'Mostrar na TV', 'Falar na TV': 'Falar na TV'}[nome], classe='Button'))
    time.sleep(4)

# ---------------- preparo
subprocess.run('openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=tv -keyout key.pem -out cert.pem', shell=True, cwd='prova', check=True, capture_output=True)
fp = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open('prova/cert.pem').read())).hexdigest()
srv = subprocess.Popen([sys.executable, 'tvfalsa.py', os.path.abspath('app/src/main/assets/painel'), 'log.txt'], cwd='prova', stdout=open(f'{OUT}/srv.txt', 'w'), stderr=subprocess.STDOUT)
time.sleep(2)
apk = os.environ.get('APK') or 'sofaly-phone.apk'   # o arquivo do release, sha256 conferido no workflow
print(sh('install', apk))
# Android 11 não tem idioma por app (só a partir do 13): muda o idioma do emulador inteiro
if int(sh('shell', 'getprop', 'ro.build.version.sdk')) < 33:
    sh('root'); sh('wait-for-device'); sh('shell', 'setprop', 'persist.sys.locale', 'pt-BR')
    sh('shell', 'stop'); sh('shell', 'setprop', 'sys.boot_completed', '0'); sh('shell', 'start')
    ok(esperar(lambda: True if sh('shell', 'getprop', 'sys.boot_completed').strip() == '1' else None, 180) is True, 'emulador de volta em pt-BR')
    time.sleep(30); sh('shell', 'wm', 'dismiss-keyguard')
sh('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', 'pt-BR'); time.sleep(8)
link = f"http://10.0.2.2:8080/#qr={'a1'*24}&fp={fp}"
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
print(sh('shell', f"am start -W -a android.intent.action.VIEW -d '{link}' -n {PKG}/br.paulo.onetv.celular.TvsActivity"))
n = esperar(lambda: achar(rid='android:id/button1'), 40); ok(n is not None, 'o link do QR pergunta antes de conectar'); tocar(n)
time.sleep(8); foto('01-pareado')
ok(not concedida(CAM) and not concedida(MIC), 'depois de parear: nenhuma permissão concedida')
n = esperar(lambda: achar('Agora não'), 40); ok(n is not None, 'depois de parear o app oferece usar fora de casa'); tocar(n); time.sleep(2)

print([l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if 'versionCode' in l or 'versionName' in l])

# ---------------- 5 rodadas: nunca "bloqueada" para quem o Android ainda pergunta; sempre para quem ele não pergunta
AVISOS = {CAM: 'Sem acesso à câmera.', MIC: 'Sem acesso ao microfone.'}
def botao(*fins):
    return next((n for n in nos() if n.get('resource-id', '').endswith(fins)), None)
def marcas(p):
    return next((l.strip() for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if p + ': granted' in l), '-')
def reset():
    # Permissão limpa de verdade. Se sobrar marca, o Android está bloqueado mesmo e o caso seguinte mediria outra coisa.
    for p in (CAM, MIC):
        sh('shell', 'pm', 'revoke', PKG, p)
        for f in ('user-set', 'user-fixed'):
            r = subprocess.run(['adb', 'shell', 'pm', 'clear-permission-flags', PKG, p, f], capture_output=True, text=True, timeout=60)
            if r.stdout.strip() or r.stderr.strip(): print('  RESET', f, r.stdout.strip()[:200], r.stderr.strip()[:200])
    if any('USER_FIXED' in marcas(p) or 'USER_SET' in marcas(p) for p in (CAM, MIC)):
        print('  RESET: clear-permission-flags deixou marca, usando pm reset-permissions', flush=True)
        sh('shell', 'pm', 'reset-permissions'); time.sleep(3)
    for p in (CAM, MIC):
        ok('USER_FIXED' not in marcas(p) and 'USER_SET' not in marcas(p) and not concedida(p), 'reset limpou ' + p.rsplit('.', 1)[1] + ': ' + marcas(p))
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1)
def voltar(): sh('shell', 'input', 'keyevent', 'KEYCODE_BACK')
def fora():
    sh('shell', 'input', 'tap', '540', '150'); time.sleep(2)
    if pergunta_do_android() is not None: voltar()   # o diálogo não fecha com toque fora neste Android
def inicio():
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(3)
    sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1'); time.sleep(3)
    if pergunta_do_android() is not None: voltar()
def nega(): tocar(pergunta_do_android())
def aviso_na_tela(p): return any(x.startswith(AVISOS[p]) for x in textos())
def aviso_do_app():
    return [n.get('text') or '' for n in nos() if n.get('resource-id', '').endswith(('android:id/message', ':id/alertTitle'))]
def ler_log():
    for l in sh('logcat', '-d', '-s', 'SONDA').splitlines():
        if 'SONDA' in l: print('    SONDA', l.split('SONDA', 1)[1].strip(' :'))

def painel(rotulo, nome, pergunta, acao=None, aviso=None):
    """Tela nova, um toque no botão. aviso=True: a frase neutra com "Abrir ajustes"; False: nenhum aviso."""
    aviso = (not pergunta) if aviso is None else aviso
    p = BOTOES[nome][2]; print('  CASO', rotulo, nome, '| antes:', marcas(p), flush=True)
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1); abrir_painel()
    sh('logcat', '-c'); apertar(nome)
    visivel = pergunta_do_android() is not None
    ok(visivel == pergunta, f'{rotulo} / {nome}: o Android ' + ('pergunta' if pergunta else 'não pergunta'))
    if visivel and acao: acao()
    time.sleep(3)
    avisou = aviso_na_tela(p)
    ok(avisou == aviso, f'{rotulo} / {nome}: ' + ('aviso "sem acesso"' if aviso else 'sem aviso'))
    ok(not any('bloquead' in x for x in aviso_do_app()), f'{rotulo} / {nome}: nada afirma "bloqueada"')
    if avisou != aviso or visivel != pergunta: foto(f'falha-{rotulo}-{int(time.time())}'); print('    marcas:', marcas(p)); ler_log()
    if avisou and not pergunta:
        n = esperar(lambda: achar(rid='android:id/button1'), 5)
        ok(n is not None and n.get('text', '').lower() == 'abrir ajustes', f'{rotulo} / {nome}: botão "Abrir ajustes"')
        if n is not None:
            tocar(n); time.sleep(3)
            ok('com.android.settings' in topo(), f'{rotulo} / {nome}: caiu nos ajustes do Android'); voltar(); time.sleep(2)
    else:
        n = botao('android:id/button2')
        if n is not None: tocar(n); time.sleep(1)
        tocar(achar_web('Tudo', nav=True)); time.sleep(2)   # a página responde a um toque: volta à lista
        vivo = achar_web('Celular e TV') is not None
        ok(vivo, f'{rotulo} / {nome}: a página continua respondendo ({vivo})')

def abrir_leitor():
    sh('shell', 'am', 'force-stop', PKG); time.sleep(1)
    sh('shell', 'am', 'start', '-W', '-n', f'{PKG}/br.paulo.onetv.celular.TvsActivity'); time.sleep(3)
    tocar(esperar(lambda: achar('Ler o QR da TV'))); time.sleep(3)
def leitor(rotulo, pergunta, acao=None, aviso=None):
    aviso = (not pergunta) if aviso is None else aviso
    print('  CASO', rotulo, 'leitor de QR | antes:', marcas(CAM), flush=True)
    visivel = pergunta_do_android() is not None
    ok(visivel == pergunta, f'leitor, {rotulo}: o Android ' + ('pergunta' if pergunta else 'não pergunta'))
    if visivel and acao: acao()
    time.sleep(3)
    ok(aviso_na_tela(CAM) == aviso, f'leitor, {rotulo}: ' + ('aviso "sem acesso"' if aviso else 'sem aviso "sem acesso"'))
    ok(not any('bloquead' in x for x in aviso_do_app()), f'leitor, {rotulo}: nada afirma "bloqueada"')
    foto(f'leitor-{rotulo}')
def de_novo(): tocar(esperar(lambda: achar(rid='android:id/button1'), 5)); time.sleep(3)

def so_desta_vez():
    reset(); abrir_painel(); apertar('Câmera na TV')
    n = botao(':id/permission_allow_one_time_button'); ok(n is not None, 'existe "só desta vez"'); tocar(n); time.sleep(4)
    ok(concedida(CAM), '"só desta vez": concedida')
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)
    sh('shell', 'am', 'force-stop', PKG); time.sleep(75)
    ok(not concedida(CAM), '"só desta vez": expirou sozinha (' + marcas(CAM) + ')')

if os.environ.get('PARTE') == 'painel':   # passe curto: o app contra o painel da TV final (main 60e966b50e)
    sh('shell', 'pm', 'grant', PKG, CAM); sh('shell', 'pm', 'grant', PKG, MIC)
    sh('logcat', '-c'); abrir_painel(); foto('painel-1-inicio')
    tocar(achar_web('Tudo', nav=True)); time.sleep(2); tocar(achar_web('Celular e TV')); time.sleep(3); foto('painel-2-celular-e-tv')
    ok(achar_web('Mostrar na TV', classe='Button') is not None, 'painel: Celular e TV mostra o botão da câmera')
    time.sleep(8); foto('painel-2b-depois'); ok(not any('um jeito que esta tela' in t for t in textos()), 'sem a faixa de aviso')
    tocar(achar_web('Apps – 1', nav=True)); time.sleep(5); foto('lista-apps'); t = textos(); print('  TELA apps', t)
    ok(sum('Cinema' in x for x in t) >= 3, 'lista de Apps desenhada com os 3 apps')
    ok(not any('um jeito que esta tela' in x for x in t), 'Apps sem a faixa de aviso')
    ok('PainelActivity' in topo(), 'painel completo continua na frente')
    for _ in range(4):
        if 'ControleActivity' in topo(): break
        sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(2)
    n = esperar(lambda: achar('Transmitir para outra TV'))
    ok(n is not None, 'controle tem o botão Transmitir para outra TV')
    if n is not None:
        tocar(n); time.sleep(8); foto('painel-3-transmitir'); t = textos(); print('  TELA', t)
        ok('TransmitirActivity' in topo(), 'Transmitir para outra TV abriu')
        ok('Transmitir para outra TV' in t and len(t) > 1, 'Transmitir mostra título e situação')
    crash = sh('logcat', '-b', 'crash', '-d'); ok(PKG not in crash, 'nenhuma queda do app no logcat')
    log = sh('logcat', '-d')   # o painel escreve 'painel: <erro>' no console quando mostra o aviso de resposta inesperada
    print('  WEBVIEW', sh('shell', 'dumpsys', 'webviewupdate').split('Current WebView package', 1)[-1].splitlines()[0])
    print('\n'.join(l for l in log.splitlines() if 'CONSOLE' in l or 'painel:' in l)[-4000:])
    ruins = [l for l in log.splitlines() if 'painel:' in l or 'TypeError' in l or 'SyntaxError' in l]
    ok(not ruins, 'console do painel sem erro (%d)' % len(ruins))
    print(open('prova/log.txt').read()[-1500:]); srv.kill()
    print('\n%d falha(s)' % len(falhas)); raise SystemExit(1 if falhas else 0)

for r in [int(os.environ['RODADA'])]:   # uma rodada por emulador, para caber no limite de tempo
    antes = len(falhas); print(f'======== RODADA {r}', flush=True)
    parte = os.environ.get('PARTE', '')   # o emulador do Android 14 não aguenta a rodada inteira
    for nome in (() if os.environ.get('SO_HISTORICO') or parte == 'resto' else ('Falar na TV',) if parte == 'falar' else ('Câmera na TV', 'Falar na TV')):
        reset()
        painel('fechada com voltar', nome, True, voltar, aviso=True)
        painel('fechada tocando fora', nome, True, fora, aviso=True)
        painel('tela inicial no meio', nome, True, inicio, aviso=True)
        painel('1a negativa', nome, True, nega, aviso=False)
        painel('fechada depois de 1 negativa', nome, True, voltar, aviso=False)
        painel('2a negativa', nome, True, nega, aviso=True)
        painel('bloqueada de vez', nome, False)
        painel('bloqueada de vez, de novo', nome, False)
        reset()
        painel('depois do reset por adb', nome, True, voltar, aviso=True)
    if parte == 'falar':
        print(f'======== RODADA {r}: {len(falhas) - antes} falha(s)', flush=True); continue
    if not os.environ.get('SO_HISTORICO'):
        so_desta_vez()
        painel('so desta vez expirada', 'Câmera na TV', True, voltar, aviso=True)
    reset(); sh('shell', 'pm', 'grant', PKG, CAM); sh('shell', 'pm', 'set-permission-flags', PKG, CAM, 'user-set'); sh('shell', 'pm', 'revoke', PKG, CAM)
    # Só há "escolha antiga" se o Android guardou a marca USER_SET (no Android 11 o set-permission-flags não pega).
    # Com a marca ele sugere explicação (sem aviso); sem ela o caso é igual ao de permissão limpa (aviso).
    historico = 'USER_SET' in marcas(CAM); print('  HISTORICO', historico, marcas(CAM), flush=True)
    painel('retirada por falta de uso', 'Câmera na TV', True, voltar, aviso=not historico)
    if os.environ.get('SO_HISTORICO'):
        print(f'======== RODADA {r}: {len(falhas) - antes} falha(s)', flush=True); continue
    def fechar_aviso():
        n = botao('android:id/button2')
        if n is not None: tocar(n); time.sleep(1)
    reset(); abrir_leitor()
    leitor('fechada com voltar', True, voltar, aviso=True)
    abrir_leitor(); leitor('1a negativa', True, nega, aviso=False); de_novo()
    leitor('2a negativa', True, nega, aviso=True)
    abrir_leitor(); leitor('bloqueada de vez', False)
    n = esperar(lambda: achar(rid='android:id/button1'), 5)
    ok(n is not None and n.get('text', '').lower() == 'abrir ajustes', 'leitor: botão "Abrir ajustes"')
    if n is not None:
        tocar(n); time.sleep(3); ok('com.android.settings' in topo(), 'leitor: caiu nos ajustes do Android'); voltar(); time.sleep(2)
    painel('bloqueada no leitor', 'Câmera na TV', False)
    reset(); abrir_leitor()
    leitor('depois do reset por adb', True, voltar, aviso=True)
    print(f'======== RODADA {r}: {len(falhas) - antes} falha(s)', flush=True)

open(f'{OUT}/pedidos-da-tv.txt', 'w').write(open('prova/log.txt').read())
srv.kill()
print('\n%d falha(s)' % len(falhas))
for f in falhas: print(' -', f)
raise SystemExit(1 if falhas else 0)
