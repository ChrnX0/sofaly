"""Builds the home page of the site: the "stage" (a playable copy of the TV HOME: island, wallpaper, worlds, apps row).

Source: website/stage/ (template stage.html, cards.json = the cards of every world, i18n.json = every text in the
28 languages, icons.js, sofy.html = the mascot). Static files (wallpaper, fonts) live in website/assets/stage/.
build.py calls page_stage(L, B) for each language and write_assets(out) once. The long page (every feature,
plans, developers) is features.html (build_home.py). Text of the page comes from i18n.json + content/<l>.json.
"""
import html
import hashlib
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent

NUNITO = (300, 400, 500, 700, 900)
MANROPE = (500, 700, 800)
# Fontes do primeiro quadro (texto do centro, ilha, botões): vêm junto com a página, sem trocar de fonte depois (CLS).
PRELOAD_FONTS = (('nunito', 400), ('nunito', 700), ('nunito', 900), ('manrope', 700))


def fonts(prefix):
    css = ""
    for fam, ws in (("Nunito", NUNITO), ("Manrope", MANROPE)):
        for w in ws:
            css += (f"@font-face{{font-family:{fam};font-weight:{w};font-display:swap;"
                    f"src:url({prefix}assets/stage/fonts/{fam.lower()}-latin-{w}-normal.woff2) format('woff2')}}\n")
    return css


ASSET_NAMES = {}  # preenchido por write_assets: nomes com hash dos arquivos de idioma


def write_assets(out):
    """The 28 languages of the page in one cached file (about 600 KB) instead of inside every HTML."""
    data = json.loads((HERE / "i18n.json").read_text())
    dest = Path(out) / "assets" / "stage"
    dest.mkdir(parents=True, exist_ok=True)
    # Texts of the glass sheets (Features, Plans, Developers) come from content/<l>.json, so they are never typed twice.
    # Plans: only the neutral sentence ("everything is free for now"); plans_page (Basic/Pro/Ultra) is NOT used.
    for code, row in data.items():
        c = json.loads((HERE.parent / "content" / (code + ".json")).read_text())
        dv, h = c["dev_page"], c["home"]
        row["sh"] = {
            "fp": c["features_page"]["title"],
            "chd": {k: v[1] for k, v in c["chapters"].items()},
            "pl": [FREE_TEST[code], h["plans_text"]],
            "dv": {k: dv[k] for k in ("h1", "lead", "cta_spec", "why_title", "why", "can_title", "can")},
        }
    fj = json.loads((HERE.parent / "features.json").read_text())["chapters"]
    feats = [{"id": c["id"], "c": c["color"], "f": [f[0] for f in c["features"]]} for c in fj]
    # i18n.<hash>.js: inglês completo + só rótulo/direção dos outros (para o seletor) + o mapa idioma -> arquivo.
    # Cada idioma tem seu arquivo i18n-<l>.<hash>.js. O hash do conteúdo vai no nome: o arquivo pode ter cache de 1 ano
    # (immutable) e, quando o texto muda, o nome muda e o HTML novo aponta para ele.
    j = lambda o: json.dumps(o, ensure_ascii=False, separators=(",", ":"))
    for old_f in list(dest.glob("i18n.js")) + list(dest.glob("i18n.*.js")) + list(dest.glob("i18n-*.js")):
        old_f.unlink()
    files = {}
    for c, row in data.items():
        if c != "en":
            body = "Object.assign(window.SOFALY_I18N[%s],%s);" % (j(c), j(row))
            h = hashlib.sha1(body.encode()).hexdigest()[:10]
            (dest / f"i18n-{c}.{h}.js").write_text(body)
            files[c] = f"i18n-{c}.{h}.js"
    first = {c: (row if c == "en" else {"label": row["label"], "dir": row["dir"]}) for c, row in data.items()}
    body = "window.SOFALY_I18N=" + j(first) + ";window.SOFALY_FEATS=" + j(feats) + ";window.SOFALY_I18N_FILES=" + j(files) + ";"
    main = f"i18n.{hashlib.sha1(body.encode()).hexdigest()[:10]}.js"
    (dest / main).write_text(body)
    ASSET_NAMES.update(main=main, langs=files)


FREE_TEST = {'en': 'Free during the testing period', 'pt': 'Grátis durante o período de testes', 'pt-PT': 'Grátis durante o período de testes', 'es': 'Gratis durante el período de pruebas', 'fr': 'Gratuit pendant la période de test', 'de': 'Kostenlos während der Testphase', 'it': 'Gratis durante il periodo di prova', 'nl': 'Gratis tijdens de testperiode', 'sv': 'Gratis under testperioden', 'da': 'Gratis i testperioden', 'nb': 'Gratis i testperioden', 'fi': 'Ilmainen testijakson ajan', 'pl': 'Za darmo w okresie testowym', 'cs': 'Zdarma po dobu testovacího období', 'hu': 'Ingyenes a tesztidőszak alatt', 'ro': 'Gratuit în perioada de testare', 'el': 'Δωρεάν κατά την περίοδο δοκιμής', 'tr': 'Test döneminde ücretsiz', 'ru': 'Бесплатно на время тестирования', 'uk': 'Безкоштовно на час тестування', 'ar': 'مجاني خلال فترة الاختبار', 'hi': 'परीक्षण अवधि के दौरान निःशुल्क', 'id': 'Gratis selama masa uji coba', 'vi': 'Miễn phí trong thời gian thử nghiệm', 'th': 'ฟรีตลอดช่วงทดลองใช้', 'ja': 'テスト期間中は無料', 'ko': '테스트 기간 동안 무료', 'zh': '测试期间免费'}


def page_stage(L, B):
    d = L.d["home"]
    hd = B.head(L, "index", d["title"], d["description"])
    keep = []
    for line in hd.split("\n"):
        if line.startswith('<link rel="stylesheet" href="' + L.prefix + "assets/site.css"):
            break
        if "fonts.g" in line:
            continue
        keep.append(line)
    head = "\n".join(keep).replace("initial-scale=1\"", "initial-scale=1, viewport-fit=cover\"", 1)
    head = head.replace('data-default="en">', 'data-default="en" data-base="' + L.prefix + '" data-index="'
                        + ("index.html" if B.PREVIEW else "") + '">', 1)
    ui = L.ui
    links = [(L.url("index"), "Sofaly"), (L.url("features"), ui["nav_features"]),
             (L.url("features") + "#planos", ui["nav_plans"]), (L.url("features") + "#dev", ui["nav_developers"]),
             (L.prefix + "help.html?l=" + L.code, ui["nav_help"])]
    nos = ('<noscript><div style="position:fixed;inset:0;z-index:99;background:#121212;color:#FFF3E6;padding:32px;'
           'font:18px/1.5 system-ui,sans-serif"><h1>Sofaly</h1><p>' + html.escape(d["description"]) + "</p><p>"
           + " · ".join(f'<a style="color:#FF6A2B" href="{html.escape(u)}">{html.escape(t)}</a>' for u, t in links)
           + "</p></div></noscript>")
    t = (HERE / "stage.html").read_text()
    for k, v in {
        "__HEAD__": head,
        "__FONTS__": fonts(L.prefix),
        "__NOSCRIPT__": nos,
        "__SOFY__": (HERE / "sofy.html").read_text(),
        "__CARDS__": (HERE / "cards.json").read_text().strip(),
        "__ICONS__": (HERE / "icons.js").read_text(),
        "__SCREENS__": (HERE / "screens.json").read_text().strip(),
        "__LINK_HOME__": L.url("index"),
        "__LINK_FEATURES__": L.url("index") + "#features",
        "__LINK_FEATURES_FULL__": L.url("features"),
        "__LINK_PLANS__": L.url("index") + "#plans",
        "__LINK_DEV__": L.url("index") + "#developers",
        "__LINK_PLUGINS__": L.prefix + "plugins.html",
        "__LINK_HELP__": L.prefix + "help.html?l=" + L.code,
        "__LINK_HELP_HASH__": L.url("index") + "#help",
        "__I18NMAIN__": ASSET_NAMES["main"],
        "__LANGSCRIPT__": "" if L.code == "en" else '<script src="%sassets/stage/%s"></script>' % (L.prefix, ASSET_NAMES["langs"][L.code]),
        "__PRELOAD__": "".join('<link rel="preload" as="font" type="font/woff2" crossorigin href="%sassets/stage/fonts/%s-latin-%s-normal.woff2">\n' % (L.prefix, f, w)
                               for f, w in PRELOAD_FONTS),
        "__P__": L.prefix,
    }.items():
        assert k in t, k
        t = t.replace(k, v)
    assert "__I18N__" not in t and "__HEAD__" not in t
    return t
