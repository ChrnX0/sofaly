#!/usr/bin/env python3
"""Ajuda por QR (degrau 2, 16/11/2026): copia o manual da TV (res/values*/strings_ajuda.xml e assets/help/) para o site, em
site/ajuda/<idioma>.json, que a página site/help.html mostra no celular. Rode depois de mudar o texto do manual:
    python3 scripts/gerar-ajuda-site.py
O AjudaSiteTest falha se o site ficou para trás do app."""
import json, os, re, sys, xml.etree.ElementTree as ET

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(RAIZ, "app/src/main/res")
ASSETS = os.path.join(RAIZ, "app/src/main/assets/help")
SAIDA = os.path.join(RAIZ, "site/ajuda")
# pasta values -> código do idioma no site (o mesmo que o launcher põe no link do QR: Locale.toLanguageTag curto)
IDIOMAS = {"values": "en", "values-pt": "pt", "values-pt-rPT": "pt-PT", "values-es": "es", "values-de": "de",
           "values-fr": "fr", "values-it": "it", "values-ru": "ru", "values-pl": "pl", "values-tr": "tr", "values-ja": "ja",
           "values-zh-rCN": "zh", "values-ko": "ko", "values-hi": "hi", "values-in": "id", "values-ar": "ar",
           "values-cs": "cs", "values-da": "da", "values-el": "el", "values-fi": "fi", "values-hu": "hu", "values-nb": "nb",
           "values-nl": "nl", "values-ro": "ro", "values-sv": "sv", "values-th": "th", "values-uk": "uk", "values-vi": "vi"}

REFERENCIA = re.compile(r"\{@(\w+)\}")

def limpar(t):
    """O texto como a TV mostra, com as mesmas regras do HelpText.desfazer (o AjudaSiteTest compara os dois): \\n, \\t,
    \\uXXXX e a barra antes de qualquer outro caractere (inclusive outra barra); aspas retas somem; espaços seguidos viram um."""
    def troca(m):
        if m.group(1): return chr(int(m.group(1), 16))
        if m.group(2): return {"n": "\n", "t": "\t"}.get(m.group(2), m.group(2))
        return "" if m.group(0) == '"' else " "
    # Espaço solto das pontas sai antes de desfazer os escapes: um \\n escrito no fim do texto fica.
    return re.sub(r'\\u([0-9a-fA-F]{4})|\\(.)|"|[ \t\r\n]+', troca, (t or "").strip(" \t\r\n"), flags=re.S)

def textos(pasta):
    """Todos os textos do app na pasta (o nome dos menus que o manual cita como {@cfgg_g1} mora em vários arquivos)."""
    s = {}
    for arq in sorted(os.listdir(os.path.join(RES, pasta))):
        if arq.endswith(".xml"):
            for e in ET.parse(os.path.join(RES, pasta, arq)).getroot().iter("string"): s[e.get("name")] = limpar("".join(e.itertext()))
    return s

def main():
    os.makedirs(SAIDA, exist_ok=True)
    ingles = textos("values")
    for pasta, codigo in IDIOMAS.items():
        # títulos e resumos nos recursos; o corpo de cada assunto em assets/help/<pasta>.xml (HelpText.kt, 04/12/2026)
        if not os.path.exists(os.path.join(RES, pasta, "strings_ajuda.xml")): sys.exit(f"falta strings_ajuda.xml em {pasta}")
        corpo = os.path.join(ASSETS, pasta + ".xml")
        if not os.path.exists(corpo): sys.exit(f"falta {corpo}")
        app = textos(pasta)
        def nome(m):
            """{@cfgg_g1} -> o nome do menu nesta língua; sem tradução, o inglês, como o Android faz."""
            v = app.get(m.group(1)) or ingles.get(m.group(1))
            if not v: sys.exit(f"{pasta}: o manual cita {m.group(0)}, que não existe")
            return v
        s = dict(app)
        for e in ET.parse(corpo).getroot().iter("string"): s[e.get("name")] = REFERENCIA.sub(nome, limpar("".join(e.itertext())))
        topicos = {}
        for nome_, v in s.items():
            m = re.fullmatch(r"aj_(\w+?)_(titulo|resumo|texto)", nome_)
            if m: topicos.setdefault(m.group(1), {})[m.group(2)] = v
        json.dump({"aba": s.get("aj_aba", "Help"), "topicos": topicos}, open(os.path.join(SAIDA, codigo + ".json"), "w"),
                  ensure_ascii=False, indent=1, sort_keys=True)
    print("ok:", len(IDIOMAS), "idiomas em", SAIDA)

main()
