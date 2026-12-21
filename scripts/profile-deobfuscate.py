# Traduz um perfil do ART tirado da TV (nomes do R8) para os nomes do código, usando o mapping.txt do MESMO build
# (conferir: as classes e os métodos do dex do build local batem com os do APK da TV). Ver docs/real-use-profile.md.
# Uso: python3 -I scripts/profile-deobfuscate.py mapping.txt perfil-da-tv.txt app/src/main/baseline-prof.txt
import re, sys

PRIM = {"void": "V", "boolean": "Z", "byte": "B", "char": "C", "short": "S", "int": "I", "long": "J", "float": "F", "double": "D"}

def desc(tipo, cls_map):
    # "java.lang.String[]" -> "[Ljava/lang/String;" já com o nome ofuscado (cls_map: original -> ofuscado)
    dims = tipo.count("[]"); base = tipo.replace("[]", "")
    d = PRIM.get(base) or "L" + cls_map.get(base, base).replace(".", "/") + ";"
    return "[" * dims + d

linha_classe = re.compile(r"^(\S+) -> (\S+):$")
linha_metodo = re.compile(r"^\s+(?:\d+:\d+:)?(\S+) ([^\s(]+)\(([^)]*)\)(?::\d+(?::\d+)?)? -> (\S+)$")

orig2obf, obf2orig, metodos = {}, {}, []
atual = None
with open(sys.argv[1], encoding="utf-8") as f:
    for l in f:
        if l.startswith("#"): continue
        if "residualsignature" in l and metodos and atual:
            sig = re.search(r'"signature":"([^"]+)"', l).group(1)
            if sig.startswith("("): metodos[-1] = metodos[-1][:5] + (sig,)
            continue
        m = linha_classe.match(l.rstrip("\n"))
        if m:
            atual = m.group(1); orig2obf[atual] = m.group(2); obf2orig[m.group(2)] = atual; continue
        m = linha_metodo.match(l.rstrip("\n"))
        if m and atual:
            ret, nome, args, obf = m.groups()
            if "." in nome: continue          # método inlinado de outra classe
            metodos.append((atual, ret, nome, args, obf, None))

# (classe ofuscada, nome ofuscado, descritor ofuscado) -> (nome original, descritor original)
mmap = {}
def para_obf(d):
    return re.sub(r"L([^;]+);", lambda m: "L" + orig2obf.get(m.group(1).replace("/", "."), m.group(1).replace("/", ".")).replace(".", "/") + ";", d)

for cls, ret, nome, args, obf, resid in metodos:
    tipos = [a for a in args.split(",") if a]
    d_obf = para_obf(resid) if resid else "(" + "".join(desc(t, orig2obf) for t in tipos) + ")" + desc(ret, orig2obf)
    d_org = "(" + "".join(desc(t, {}) for t in tipos) + ")" + desc(ret, {})
    mmap[(orig2obf[cls], obf, d_obf)] = (nome, d_org)

def tipo_org(d):
    # troca cada Lx/y; ofuscado pelo original
    return re.sub(r"L([^;]+);", lambda m: "L" + obf2orig.get(m.group(1).replace("/", "."), m.group(1).replace("/", ".")).replace(".", "/") + ";", d)

saida, falhas = [], 0
for l in open(sys.argv[2], encoding="utf-8"):
    l = l.strip()
    if not l: continue
    m = re.match(r"^([HSP]*)L([^;]+);(?:->([^(]+)(\(.*))?$", l)
    if not m: falhas += 1; continue
    flags, c, nome, d = m.groups()
    c_obf = c.replace("/", ".")
    c_org = obf2orig.get(c_obf, c_obf)
    if nome is None:
        saida.append(f"{flags}L{c_org.replace('.', '/')};"); continue
    k = mmap.get((c_obf, nome, d))
    if k: saida.append(f"{flags}L{c_org.replace('.', '/')};->{k[0]}{k[1]}")
    elif nome in ("<init>", "<clinit>") or c_obf not in obf2orig or obf2orig[c_obf] == c_obf:
        # construtor, ou classe que o R8 não renomeou: o nome do método é o mesmo
        saida.append(f"{flags}L{c_org.replace('.', '/')};->{nome}{tipo_org(d)}")
    else:
        # método que o R8 mudou de um jeito que o mapa não descreve: vale a classe toda
        falhas += 1; saida.append(f"HSPL{c_org.replace('.', '/')};->**(**)**")
# Descanso e player não entram no uso gravado (o descanso só vem com a TV parada; o player precisa de vídeo):
# vão inteiros, como na opção 1 do plano de 04/12/2026.
INTEIROS = ["br/paulo/tvlauncher/screensaver", "br/paulo/tvlauncher/player"]
extras = [r for p in INTEIROS for r in (f"L{p}/**;", f"HSPL{p}/**;->**(**)**")]
open(sys.argv[3], "w").write("\n".join(sorted(set(saida)) + extras) + "\n")
print(f"traduzidas={len(set(saida))} sem_mapa={falhas}")
