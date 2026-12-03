#!/usr/bin/env python3
"""Posta no grupo de testadores do Telegram o que mudou na versão de teste (bot em server/api/src/telegram.js).

Uso: python3 scripts/tester-news.py <versão> [--dry-run] [--max 10]
Lê a lista "novidades" de app/src/main/res/values-pt/strings_versoes.xml (a mesma de "O que mudou" na TV) e manda ao
api.sofaly.tv, que posta no grupo com o token do bot (o token do bot só existe no Worker). Precisa da variável
TELEGRAM_ANNOUNCE_TOKEN. --dry-run só mostra o texto que sairia, sem postar.
Quem chama: o workflow "Avisar testadores" (tester-news.yml) e o "Build e Release" com canal=teste (se TESTER_NEWS=1).
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

API = "https://api.sofaly.tv/v1/telegram/announce"
ARQUIVO = Path(__file__).resolve().parent.parent / "app/src/main/res/values-pt/strings_versoes.xml"


def desescapar(t: str) -> str:
    """Texto de recurso do Android -> texto comum (\\' \\" \\n e espaços repetidos)."""
    t = t.replace("\\'", "'").replace('\\"', '"').replace("\\n", " ").replace("\\@", "@").replace("\\?", "?")
    return " ".join(t.split())


def novidades(arquivo: Path = ARQUIVO) -> list[str]:
    raiz = ET.parse(arquivo).getroot()
    lista = raiz.find("string-array[@name='novidades']")
    if lista is None:
        return []
    return [desescapar("".join(i.itertext())) for i in lista.findall("item") if "".join(i.itertext()).strip()]


def main(argv: list[str]) -> int:
    p = argparse.ArgumentParser(description="Posta no grupo de testadores o que mudou na versão de teste.")
    p.add_argument("versao", nargs="?", default="", help="número da versão (versionCode), opcional")
    p.add_argument("--dry-run", action="store_true", help="só mostra o texto, sem postar")
    p.add_argument("--max", type=int, default=10, help="quantas novidades no máximo (padrão 10)")
    a = p.parse_args(argv)
    seco, maximo, versao = a.dry_run, a.max, a.versao
    itens = novidades()[:maximo]
    if not itens:
        print("Nenhuma novidade em strings_versoes.xml; nada a postar.")
        return 1
    token = os.environ.get("TELEGRAM_ANNOUNCE_TOKEN", "")
    if not token:
        print("Falta TELEGRAM_ANNOUNCE_TOKEN (secret do repositório).")
        return 1
    corpo = json.dumps({"version": versao, "items": itens, "dry_run": seco}).encode()
    pedido = urllib.request.Request(API, data=corpo, method="POST", headers={
        "authorization": f"Bearer {token}", "content-type": "application/json", "user-agent": "sofaly-tester-news"})
    try:
        with urllib.request.urlopen(pedido, timeout=30) as r:
            resposta = json.load(r)
    except urllib.error.HTTPError as e:
        print(f"api.sofaly.tv respondeu {e.code}: {e.read().decode(errors='replace')[:300]}")
        return 1
    print(resposta.get("text") if seco else f"Postado no grupo: {len(itens)} novidades da versão {versao or '(sem número)'}.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
