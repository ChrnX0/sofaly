"""Prova do APK de release do celular contra duas TVs de mentira: A (10.0.2.2) e B (IP do próprio corredor)."""
import hashlib, json, os, re, ssl, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET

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
        try: n = list(ET.fromstring(x).iter('node'))
        except ET.ParseError: time.sleep(1); continue
        espera = next((i for i in n if i.get('text') == 'Wait'), None)
        if espera is not None and any("isn't responding" in i.get('text', '') and 'Sofaly' not in i.get('text', '') for i in n):
            print('    (emulador: diálogo do launcher, "Wait")'); tocar(espera); time.sleep(3); continue
        return n
    return []
def achar(texto=None, rid=None):
    todos = nos()
    for n in todos:
        if texto and (n.get('text') == texto or n.get('content-desc') == texto): return n
        if rid and n.get('resource-id', '').endswith(rid): return n
    for n in todos:   # o Android 11 entrega o botão da notificação em MAIÚSCULAS
        if texto and n.get('text', '').casefold() == texto.casefold(): return n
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

PARTE = os.environ['PARTE']
ACT = PKG + '/br.paulo.onetv.celular.'
HOSTIP = subprocess.check_output(['hostname', '-I']).decode().split()[0]
TVS = {'A': dict(nome='TV de teste', ip='10.0.2.2', bind='127.0.0.1'), 'B': dict(nome='TV do quarto', ip=HOSTIP, bind=HOSTIP)}
def pasta(t): return 'prova/tv' + t
def certificado(t='A'):
    os.makedirs(pasta(t) + '/cmd', exist_ok=True)
    subprocess.run('openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=tv -keyout key.pem -out cert.pem', shell=True, cwd=pasta(t), check=True, capture_output=True)
    TVS[t]['fp'] = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open(pasta(t) + '/cert.pem').read())).hexdigest()
    return TVS[t]['fp']
def ligar_tv(t='A'):
    TVS[t]['srv'] = subprocess.Popen([sys.executable, os.path.abspath('prova/tvfalsa2.py'), os.path.abspath('app/src/main/assets/painel'), TVS[t]['bind'], TVS[t]['nome']], cwd=pasta(t), stdout=open(f'{OUT}/srv{t}.txt', 'a'), stderr=subprocess.STDOUT)
    time.sleep(2)
def desligar_tv(t='A'): TVS[t]['srv'].kill(); TVS[t]['srv'].wait(); time.sleep(1)
def mandar_tv(c, t='A'): open(pasta(t) + '/cmd/' + c, 'w').close()
def log(t='A'): return open(pasta(t) + '/log.txt').read().splitlines() if os.path.exists(pasta(t) + '/log.txt') else []
def envios(desde): return [l[7:] for l in log()[desde:] if l.startswith('ENVIAR')]
def chegou_log(prefixo, t='A', desde=0, s=15): return esperar(lambda: True if any(l.startswith(prefixo) for l in log(t)[desde:]) else None, s) is True
def ver(texto, s=30): return esperar(lambda: achar(texto), s)
def comeca(texto): return next((t for t in textos() if t.startswith(texto)), None)
def voltar(): sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(3)
def tela(nome): return nome in topo()
def sair_do_painel(onde):
    for k in (1, 2, 3, 4):
        voltar()
        if tela('ControleActivity'): print('    VOLTAR', onde, k); return True
        foto('voltar-%s-%d' % (onde, k))
    return False
def icone(): sh('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1'); time.sleep(4)
def parear(fp, t='A'):
    link = f"http://{TVS[t]['ip']}:8080/#qr={'a1'*24}" + (f'&fp={fp}' if fp else '')
    sh('shell', f"am start -W -a android.intent.action.VIEW -d '{link}' -n {ACT}TvsActivity")
    n = esperar(lambda: achar(rid='android:id/button1'), 40); ok(n is not None, 'o link do QR pergunta antes de conectar'); tocar(n); time.sleep(6)
def compartilhar(nomes, tarefa='false'):
    sh('shell', 'am', 'start', '-W', '-n', 'prova.galeria/.Galeria', '--es', 'nomes', nomes, '--ez', 'tarefa', tarefa); time.sleep(3)
def original(n): return open('prova/galeria/m/assets/' + n, 'rb').read()
def chegou(n):
    p = [os.path.join(d, n) for d, _, fs in os.walk('prova/tvA/recebido') if n in fs]
    return len(p) == 1 and open(p[0], 'rb').read() == original(n)

fp = certificado(); ligar_tv()
NOVO = os.environ['APK']; ANTIGO = os.environ['APK_ANTIGO']
def versao(): return next((l.strip().split()[0] for l in sh('shell', 'dumpsys', 'package', PKG).splitlines() if 'versionCode=' in l), '-')
print(sh('install', ANTIGO if PARTE == 'cima' else NOVO)); print(sh('install', 'prova/galeria.apk')); print('INSTALADO', versao())
if int(sh('shell', 'getprop', 'ro.build.version.sdk')) < 33:   # idioma por app só existe do 13 em diante
    sh('root'); sh('wait-for-device'); sh('shell', 'setprop', 'persist.sys.locale', 'pt-BR')
    sh('shell', 'stop'); sh('shell', 'setprop', 'sys.boot_completed', '0'); sh('shell', 'start')
    ok(esperar(lambda: True if sh('shell', 'getprop', 'sys.boot_completed').strip() == '1' else None, 180) is True, 'emulador de volta em pt-BR')
    time.sleep(30); sh('shell', 'wm', 'dismiss-keyguard')
sh('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', 'pt-BR')
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); time.sleep(8)

def abrir_controle():
    icone(); n = achar('Agora não')
    if n is not None: tocar(n); time.sleep(1)
def tecla_na_tv(rotulo, t='A', m=None):
    d = len(log(t)); tocar(ver('Início', 15)); ok(chegou_log('TECLA inicio', t, d), m or rotulo)
    if PARTE != 'controle': permitir()
def permitir():   # Android 13+: a permissão de notificação é pedida depois da 1ª tecla aceita
    if int(sh('shell', 'getprop', 'ro.build.version.sdk')) < 33: return
    n = esperar(lambda: achar(rid=':id/permission_allow_button'), 4)
    if n is not None: tocar(n); time.sleep(2)
def apps_do_painel():
    tocar(ver('Painel completo')); ok(ver('Tudo', 40) is not None, 'painel abre dentro do app'); foto('painel')
    n = ver('Apps – 1'); tocar(n); time.sleep(5); t = textos(); foto('painel-apps')
    ok(sum('Cinema' in x for x in t) >= 3, 'painel: lista de Apps desenhada'); ok(not any('um jeito que esta tela' in x for x in t), 'painel: sem a faixa de aviso')

if PARTE != 'semqr':
    parear(fp)
    n = ver('Agora não', 40); ok(n is not None, 'depois do QR abre o controle e oferece usar fora de casa'); tocar(n); time.sleep(2)
    ok(tela('ControleActivity'), 'o controle abriu')
    if PARTE != 'cima': ok(ver('TV de teste', 10) is not None, 'depois do 1º QR o topo mostra o nome da TV, sem sair da tela: %s' % textos()[:4])
    foto('controle')

if PARTE == 'cima':
    tecla_na_tv('versão anterior: a tecla chega na TV')
    antes = versao(); apps_do_painel(); ok(sair_do_painel('antes'), 'Voltar sai do painel (versão anterior)')
    r = sh('install', '-r', NOVO); print(r, antes, '->', versao()); ok('Success' in r and versao() != antes, 'instala por cima: %s -> %s' % (antes, versao()))
    d = len(log()); abrir_controle(); ok(tela('ControleActivity') and ver('TV de teste') is not None, 'por cima: o ícone abre o controle da mesma TV, sem parear'); foto('cima-controle')
    ok(not any(l.startswith('POST /api/entrar-qr') for l in log()[d:]), 'por cima: nenhum QR novo foi pedido')
    tecla_na_tv('por cima: a tecla chega na TV'); apps_do_painel(); ok(sair_do_painel('cima'), 'Voltar sai do painel para o controle')

if PARTE == 'controle':
    tecla_na_tv('a tecla chega na TV')
    if int(sh('shell', 'getprop', 'ro.build.version.sdk')) >= 33:
        n = esperar(lambda: achar(rid=':id/permission_allow_button'), 8); ok(n is not None, 'depois da 1ª tecla o Android pergunta a notificação')
        if n is not None: tocar(n); time.sleep(2)
    # volume do lado do celular com as folhas abertas (#2413)
    for folha in ('Mais', 'Hoje na TV'):
        tocar(ver(folha)); time.sleep(3); foto('folha-' + folha[:4]); d = len(log())
        sh('shell', 'input', 'keyevent', 'KEYCODE_VOLUME_UP'); ok(chegou_log('TECLA volume+', 'A', d), 'com "%s" aberta, o volume do celular muda o da TV' % folha)
        sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(2)
    # notificação: a tecla vai para a TV do título (#2386)
    def sombra(): sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(3)
    def recolher(): sh('shell', 'cmd', 'statusbar', 'collapse'); time.sleep(2)
    sombra(); foto('notificacao'); ok(ver('TV de teste') is not None, 'notificação com o nome da TV: %s' % textos()[:30])
    d = len(log()); tocar(ver('Vol +')); ok(chegou_log('TECLA volume+', 'A', d), 'notificação: Vol + chega na TV do título'); recolher()
    # TV fora do ar: a notificação diz por quê (o aviso é um toast; conferido pela foto)
    desligar_tv(); sombra(); tocar(ver('Vol +')); viu = None
    for k in range(40):   # o envio só desiste depois do prazo de conexão; o aviso é um toast (janela própria)
        if 'Toast' in sh('shell', 'dumpsys', 'window', 'windows'):
            viu = k; time.sleep(0.5); foto('notificacao-sem-tv'); break
        time.sleep(0.5)
    ok(viu is not None, 'notificação com a TV fora do ar: aparece um aviso na tela'); recolher(); time.sleep(5)
    ligar_tv()
    # duas TVs
    certificado('B'); ligar_tv('B'); parear(TVS['B']['fp'], 'B')
    n = ver('Casa', 3)
    if n is not None: foto('qual-casa'); print('PERGUNTA CASA', textos()); tocar(n); time.sleep(3)
    n = ver('Agora não', 30)
    if n is not None: tocar(n); time.sleep(2)
    ok(tela('ControleActivity') and ver('TV do quarto') is not None, 'segunda TV pareada abre o próprio controle: %s' % textos()[:8]); foto('controle-B')
    tecla_na_tv('na TV B a tecla chega na B', 'B')
    def abrir_tv(nome):
        tocar(ver('Outra TV ou QR')); time.sleep(3); foto('lista'); t = textos(); print('  LISTA', t)
        n = next((x for x in nos() if x.get('text', '').startswith(nome)), None); tocar(n); time.sleep(4)
        n = achar('Agora não')
        if n is not None: tocar(n); time.sleep(1)
    # texto começado numa TV não aparece no controle da outra (#2409)
    tocar(ver('Digite aqui e mande para a TV')); time.sleep(2); sh('shell', 'input', 'text', 'segredoB'); time.sleep(2)
    ok(ver('segredoB', 5) is not None, 'texto digitado na TV B'); sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(2)
    abrir_tv('TV de teste'); ok(ver('TV de teste') is not None, 'controle da TV A aberto')
    ok(not any('segredoB' in x for x in textos()), 'o texto da TV B não aparece na TV A'); foto('controle-A-sem-texto')
    ok(not any(l.startswith('TEXTO') for l in log('A') + log('B')), 'nada foi enviado sem a pessoa mandar')
    tocar(ver('Outra TV ou QR')); time.sleep(3); t = textos()
    ok(any(x.startswith('TV de teste') for x in t) and any(x.startswith('TV do quarto') for x in t), 'cada TV mantém o próprio nome na lista: %s' % t); sh('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(3)
    sombra(); foto('notificacao-A'); d = len(log('A')); tocar(ver('Vol −')); ok(chegou_log('TECLA volume-', 'A', d), 'depois de trocar, a notificação manda para a TV A'); recolher()
    # Transmitir (#2413, #2416)
    if not tela('ControleActivity'): abrir_controle()
    tocar(ver('Transmitir para outra TV')); ok(ver('Quarto dos fundos') is not None, 'Transmitir lista o aparelho achado'); foto('transmitir')
    tocar(ver('Quarto dos fundos')); ok(ver('Tocando em Quarto dos fundos', 30) is not None, 'transmitindo'); foto('transmitindo')
    tocar(ver('Procurar de novo')); n = esperar(lambda: achar('Parar a transmissão'), 1) ; time.sleep(4)
    ok(achar('Parar a transmissão') is not None and achar('Procurar de novo') is not None, '"Procurar de novo" com algo transmitindo: os dois botões ficam na tela'); foto('procurar-de-novo')
    mandar_tv('lento'); d = len(log()); b = ver('Quarto dos fundos'); p = achar('Parar a transmissão'); tocar(b); tocar(p)
    time.sleep(12); c = [l for l in log()[d:] if l.startswith('CAST')]; print('  CAST', c); foto('parar-logo')
    ok(c[-1:] == ['CAST parar'] and 'CAST enviar' in c, '"Parar" logo depois de escolher: o envio chega antes e a TV fica parada: %s' % c)
    ok(ver('Transmissão parada.', 5) is not None, 'a tela diz que parou')

if PARTE == 'envio':
    compartilhar('emPe.jpg'); foto('foto-1')
    ok(comeca('Mandar para ') is not None, 'compartilhar uma foto abre o envio: %s' % textos())
    tocar(ver('Mostrar na TV')); ok(ver('Pronto. Está na TV.') is not None, 'foto mostrada na TV'); foto('foto-2')
    from PIL import Image
    im = Image.open('prova/tvA/recebido/recado.jpg').convert('RGB'); print(im.size, im.getpixel((im.width // 2, 40)), im.getpixel((im.width // 2, im.height - 40)))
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
    def cargas(): return sum(l.startswith('PAGINA') for l in log())
    apps_do_painel(); antes = cargas()
    sh('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0'); sh('shell', 'settings', 'put', 'system', 'user_rotation', '1'); time.sleep(5); foto('deitado')
    sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); time.sleep(3)
    sh('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(3); sh('shell', 'cmd', 'uimode', 'night', 'no'); time.sleep(3)
    sh('shell', 'wm', 'size', '1080x1500'); time.sleep(4); sh('shell', 'wm', 'size', 'reset'); time.sleep(4)
    ok(cargas() == antes and ver('Cinema 1', 5) is not None, 'girar, tema e tamanho não recarregam o painel (%d -> %d)' % (antes, cargas()))
    ok(sair_do_painel('apps'), 'Voltar sai do painel para o controle')
    mandar_tv('caiu'); ok(esperar(lambda: tela('PainelActivity') or None, 40) is not None, 'sessão caída abre o painel para o PIN'); time.sleep(4); foto('pin')
    ok(sair_do_painel('pin'), 'do PIN, o Voltar chega ao controle'); time.sleep(12); ok(tela('ControleActivity'), 'depois do Voltar o PIN não abre de novo sozinho')
    os.remove('prova/tvA/cmd/caiu'); time.sleep(5)
    desligar_tv(); tocar(ver('Painel completo')); n = ver('Tentar de novo', 60); foto('sem-tv')
    ok(n is not None and comeca('A TV não respondeu') is not None, 'TV desligada: aviso do app, não a página de erro')
    ligar_tv(); tocar(n); ok(ver('Tudo', 30) is not None, 'TV de volta: "Tentar de novo" abre o painel'); foto('voltou')
    ok(sair_do_painel('falha'), 'Voltar depois da falha sai do painel')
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
ruins = [l for l in sh('logcat', '-d').splitlines() if 'painel:' in l or (':CONSOLE' in l and 'Uncaught' in l)]; ok(not ruins, 'console do painel sem erro: %s' % ruins[:5])
for t in TVS.values(): t.get('srv') and t['srv'].kill()
print(versao()); print('\nRESULTADO', PARTE, 'falhas:', falhas); sys.exit(1 if falhas else 0)
