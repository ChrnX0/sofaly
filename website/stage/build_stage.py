"""Builds the home page of the site: the "stage" (a playable copy of the TV HOME: island, wallpaper, worlds, apps row).

Source: website/stage/ (template stage.html, cards.json = the cards of every world, i18n.json = every text in the
28 languages, icons.js, sofy.html = the mascot). Static files (wallpaper, fonts) live in website/assets/stage/.
build.py calls page_stage(L, B) for each language and write_assets(out) once. The long page (every feature,
plans, developers) is features.html (build_home.py). Text of the page comes from i18n.json + content/<l>.json.
"""
import html
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent

NUNITO = (300, 400, 500, 700, 900)
MANROPE = (500, 700, 800)


def fonts(prefix):
    css = ""
    for fam, ws in (("Nunito", NUNITO), ("Manrope", MANROPE)):
        for w in ws:
            css += (f"@font-face{{font-family:{fam};font-weight:{w};font-display:swap;"
                    f"src:url({prefix}assets/stage/fonts/{fam.lower()}-latin-{w}-normal.woff2) format('woff2')}}\n")
    return css


def write_assets(out):
    """The 28 languages of the page in one cached file (about 600 KB) instead of inside every HTML."""
    data = json.loads((HERE / "i18n.json").read_text())
    dest = Path(out) / "assets" / "stage"
    dest.mkdir(parents=True, exist_ok=True)
    (dest / "i18n.js").write_text("window.SOFALY_I18N=" + json.dumps(data, ensure_ascii=False, separators=(",", ":")) + ";")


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
        "__LINK_FEATURES__": L.url("features"),
        "__LINK_PLANS__": L.url("features") + "#planos",
        "__LINK_DEV__": L.url("features") + "#dev",
        "__LINK_HELP__": L.prefix + "help.html?l=" + L.code,
        "__P__": L.prefix,
    }.items():
        assert k in t, k
        t = t.replace(k, v)
    assert "__I18N__" not in t and "__HEAD__" not in t
    return t
