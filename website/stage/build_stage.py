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
PRELOAD_FONTS = (('nunito', 400), ('nunito', 500), ('nunito', 700), ('nunito', 900), ('manrope', 700))
# Alfabeto que o texto da Home usa em cada língua (as que não estão aqui usam latin).
# Sem o preload do alfabeto certo a fonte chega depois do 1º quadro e o texto muda de largura (CLS).
SCRIPT_OF = {"ru": "cyrillic", "uk": "cyrillic"}


def preload_fonts(code):
    sub = SCRIPT_OF.get(code, "latin")
    ws = PRELOAD_FONTS
    fdir = HERE.parent / "assets" / "stage" / "fonts"
    return [(sub, f, w) for f, w in ws if (fdir / f"{f}-{sub}-{w}-normal.woff2").exists()]


# Subconjuntos de cada fonte (mesmos recortes do Google Fonts): o navegador só baixa o arquivo
# do alfabeto que a página usa. Sem eles, grego/cirílico/latim estendido/vietnamita caíam numa fonte serifada.
RANGES = {
    "latin": "U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+0304,U+0308,U+0329,U+2000-206F,U+20AC,U+2122,U+2191,U+2193,U+2212,U+2215,U+FEFF,U+FFFD",
    "latin-ext": "U+0100-02BA,U+02BD-02C5,U+02C7-02CC,U+02CE-02D7,U+02DD-02FF,U+0304,U+0308,U+0329,U+1D00-1DBF,U+1E00-1E9F,U+1EF2-1EFF,U+2020,U+20A0-20AB,U+20AD-20C0,U+2113,U+2C60-2C7F,U+A720-A7FF",
    "cyrillic": "U+0301,U+0400-045F,U+0490-0491,U+04B0-04B1,U+2116",
    "cyrillic-ext": "U+0460-052F,U+1C80-1C8A,U+20B4,U+2DE0-2DFF,U+A640-A69F,U+FE2E-FE2F",
    "vietnamese": "U+0102-0103,U+0110-0111,U+0128-0129,U+0168-0169,U+01A0-01A1,U+01AF-01B0,U+0300-0301,U+0303-0304,U+0308-0309,U+0323,U+0329,U+1EA0-1EF9,U+20AB",
    "greek": "U+0370-0377,U+037A-037F,U+0384-038A,U+038C,U+038E-03A1,U+03A3-03FF",
}
# Nunito não tem grego: o grego do corpo usa Manrope no peso mais próximo (900 -> 800).
GREEK_FOR_NUNITO = {300: 300, 400: 400, 500: 500, 700: 700, 900: 800}


def _face(prefix, fam, w, sub, file_fam, file_w):
    return (f"@font-face{{font-family:{fam};font-weight:{w};font-display:swap;"
            f"src:url({prefix}assets/stage/fonts/{file_fam}-{sub}-{file_w}-normal.woff2) format('woff2');"
            f"unicode-range:{RANGES[sub]}}}\n")


def fonts(prefix):
    css = ""
    for fam, ws in (("Nunito", NUNITO), ("Manrope", MANROPE)):
        for w in ws:
            for sub in ("latin-ext", "vietnamese", "cyrillic-ext", "cyrillic", "latin"):
                css += _face(prefix, fam, w, sub, fam.lower(), w)
            if fam == "Manrope":
                css += _face(prefix, fam, w, "greek", "manrope", w)
            else:
                css += _face(prefix, fam, w, "greek", "manrope", GREEK_FOR_NUNITO[w])
    return css + FALLBACK_FACES


# Fontes do sistema com a medida da Nunito/Manrope (size-adjust e ascent/descent medidos no Chromium, 16/12):
# enquanto a fonte da web não chega, o texto já ocupa o mesmo espaço e o centro não pula na troca (CLS).
# A = Arial/Liberation Sans (Windows, Mac, Linux); R = Roboto (Android).
def _fallback(fam, wr, locs, size, asc, desc):
    src = ",".join(f'local("{n}")' for n in locs)
    return (f"@font-face{{font-family:{fam};font-weight:{wr};src:{src};size-adjust:{size}%;"
            f"ascent-override:{asc}%;descent-override:{desc}%;line-gap-override:0%}}\n")


_ARIAL = ("Arial", "ArialMT", "Liberation Sans")
_ARIAL_B = ("Arial Bold", "Arial-BoldMT", "Liberation Sans Bold")
_ROBOTO = ("Roboto", "Roboto-Regular", "Roboto Regular")
_ROBOTO_B = ("Roboto Bold", "Roboto-Bold")
FALLBACK_FACES = (
    _fallback("NunitoA", "100 599", _ARIAL, 100.89, 100.21, 34.99)
    + _fallback("NunitoA", "600 1000", _ARIAL_B, 96.94, 104.29, 36.41)
    + _fallback("NunitoR", "100 599", _ROBOTO, 101.65, 99.46, 34.73)
    + _fallback("NunitoR", "600 1000", _ROBOTO_B, 102.90, 98.25, 34.31)
    + _fallback("ManropeA", "100 1000", _ARIAL_B, 99.55, 107.08, 30.14)
    + _fallback("ManropeR", "100 1000", _ROBOTO_B, 105.67, 100.88, 28.39)
)


FIRST = {}  # texto do 1º cartão por idioma (para pré-renderizar o centro no HTML)
ASSET_NAMES = {}  # preenchido por write_assets: nomes com hash dos arquivos de idioma


def write_assets(out):
    """The 28 languages of the page in one cached file (about 600 KB) instead of inside every HTML."""
    data = json.loads((HERE / "i18n.json").read_text())
    dest = Path(out) / "assets" / "stage"
    dest.mkdir(parents=True, exist_ok=True)
    # Texts of the glass sheets (Features, Plans, Developers) come from content/<l>.json, so they are never typed twice.
    # Plans: only the neutral sentence ("everything is free for now"); plans_page (Basic/Pro/Ultra) is NOT used.
    fj = json.loads((HERE.parent / "features.json").read_text())["chapters"]
    all_ids = [f[0] for ch in fj for f in ch["features"]]
    for code, row in data.items():
        c = json.loads((HERE.parent / "content" / (code + ".json")).read_text())
        dv, h = c["dev_page"], c["home"]
        # Feature texts: content/<l>.json is the single source. i18n.json keeps only the extra home-card
        # ids that are not in features.json; every id of features.json must have text, or the build fails
        # (before, a hand-kept copy silently left 9 features out of the Features sheet in all languages).
        missing = [i for i in all_ids if i not in c["features"]]
        assert not missing, f"{code}: features without text in content/{code}.json: {missing}"
        extra = {i: v for i, v in row.get("f", {}).items() if i not in set(all_ids)}
        row["f"] = {**extra, **{i: list(c["features"][i][:3]) for i in all_ids}}
        FIRST[code] = {"f": row["f"], "ch": row.get("ch", {}), "dir": row.get("dir", "ltr")}
        row["sh"] = {
            "fp": c["features_page"]["title"],
            "chd": {k: v[1] for k, v in c["chapters"].items()},
            "pl": [FREE_TEST[code], h["plans_text"]],
            "dv": {k: dv[k] for k in ("h1", "lead", "cta_spec", "why_title", "why", "can_title", "can")},
        }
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


def prerender_center(code):
    """Centro da página (LCP): o texto do 1º cartão da Home já vem no HTML, igual ao que setLang+setCenter montam.
    Espelha o JS de stage.html (mesma regra de eyebrow, `f` do idioma, `rel` por T2I e rótulo "Works with"). O JS refaz
    o mesmo texto ao subir; se for idêntico, não anima de novo (sem piscar)."""
    import re
    cards = json.loads((HERE / "cards.json").read_text())
    c0 = cards["home"][0]
    st = (HERE / "stage.html").read_text()
    tr = json.loads(re.search(r"^const TR=(\{.*\});\s*$", st, re.M).group(1))
    t2i = {c["l"]: c["id"] for cs in cards.values() for c in cs if c.get("id")}
    en = code == "en"
    fi = FIRST[code]
    ch, wh, rel = c0["ch"], c0.get("wh", ""), c0.get("rel") or []
    l, d = c0["l"], c0["d"]
    if not en:
        n = fi["ch"].get("home") or "Home"
        ch = fi["ch"].get("home") or c0["ch"]
        f = fi["f"].get(c0.get("id"))
        assert f, f"{code}: first card without text"
        l, d, wh = f[0], f[1], (f[2] if len(f) > 2 else "")
        rel = [fi["f"][t2i[x]][0] if x in t2i and t2i[x] in fi["f"] else x for x in rel]
    else:
        n = "Home"
    cey = "" if ch == n else ch
    works = (tr.get(code) or tr.get(code.split("-")[0]) or tr["en"]).get("works") or tr["en"]["works"]
    e = html.escape
    cm = '<span class="rl">' + e(works + " · ".join(rel)) + "</span>" if rel else ""
    attr = (' dir="rtl"' if fi["dir"] == "rtl" else ' dir="ltr"') + ' style="--wc:#F2B84B"'
    inner = (f'<div class="ey" id="cey">{e(cey)}</div><h1 id="ct">{e(l)}</h1><p class="cd" id="cd">{e(d)}</p>'
             f'<p class="cw" id="cw">{e(wh)}</p><p class="cm" id="cm">{cm}</p>')
    return attr, inner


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
        "__PRELOAD__": "".join('<link rel="preload" as="font" type="font/woff2" crossorigin href="%sassets/stage/fonts/%s-%s-%s-normal.woff2">\n' % (L.prefix, f, sub, w)
                               for sub, f, w in preload_fonts(L.code)),
        "__CENTER_ATTR__": prerender_center(L.code)[0],
        "__CENTER_HTML__": prerender_center(L.code)[1],
        "__P__": L.prefix,
    }.items():
        assert k in t, k
        t = t.replace(k, v)
    assert "__I18N__" not in t and "__HEAD__" not in t
    return t
