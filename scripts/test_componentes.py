"""Todo componente do launcher citado nos scripts existe no manifesto: python3 -m unittest scripts/test_componentes.py (da raiz)."""
import os
import re
import unittest

AQUI = os.path.dirname(os.path.abspath(__file__))
MANIFESTO = os.path.join(AQUI, "..", "app/src/main/AndroidManifest.xml")
# Como cada script escreve o pacote do launcher e o pacote das classes.
TROCAS = {"$LauncherPkg": "tv.sofaly.launcher", "${LauncherPkg}": "tv.sofaly.launcher", "{a.pacote}": "tv.sofaly.launcher",
          "{pacote}": "tv.sofaly.launcher", "$Classes": "br.paulo.tvlauncher"}
COMPONENTE = re.compile(r"tv\.sofaly\.launcher/(\.?[A-Za-z_][\w.]*)")


def citados():
    """(arquivo, classe completa) de cada componente do launcher escrito em scripts/."""
    for pasta, dirs, arquivos in os.walk(AQUI):
        dirs[:] = [d for d in dirs if d != "__pycache__"]
        for nome in arquivos:
            if not nome.endswith((".py", ".ps1", ".sh", ".mjs", ".js")) or nome.startswith("test_"):
                continue
            with open(os.path.join(pasta, nome), encoding="utf-8", errors="replace") as f:
                texto = f.read()
            for de, para in TROCAS.items():
                texto = texto.replace(de, para)
            for m in COMPONENTE.finditer(texto):
                classe = m.group(1)
                # ".Classe" é resolvida contra o PACOTE do app, não contra o das classes.
                yield nome, ("tv.sofaly.launcher" + classe) if classe.startswith(".") else classe


class TesteComponentes(unittest.TestCase):
    def test_existem_no_manifesto(self):
        with open(MANIFESTO, encoding="utf-8") as f:
            nomes = re.findall(r'android:name="([^"]+)"', f.read())
        existem = {("br.paulo.tvlauncher" + n) if n.startswith(".") else n for n in nomes}
        existem.add("androidx.profileinstaller.ProfileInstallReceiver")   # vem do manifesto da biblioteca
        achados = list(citados())
        self.assertGreaterEqual(len(achados), 5, "o teste parou de enxergar os componentes")
        errados = sorted({f"{a}: {c}" for a, c in achados if c not in existem})
        self.assertEqual(errados, [], "componente que não existe no app")


if __name__ == "__main__":
    unittest.main()
