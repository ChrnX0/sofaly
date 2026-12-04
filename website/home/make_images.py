"""Makes the home page images in website/assets/home/ (WebP).

  python3 website/home/make_images.py <screens folder> [<panel folder>]

<screens folder>: app/build/telas/ of the "telas" workflow artifact: <lang>-<screen>.png (1920x1080, app drawn without
data) and com-dados/<lang>/<n>-<screen>.png (the same app with fake data; only pt and en, so ar uses en).
<panel folder>: the PNGs of home/render_panel.js (optional). Needs Pillow (only here, not in build.py).

03/12/2026: the hero TV shows real captures of the current app (hero-<lang>-<key>.webp) instead of the HTML replica,
and the worlds use the screens with data where they exist. Screens that come out empty or in the no-network state in
CI (entrar-celular, mudar-tv) keep their earlier pictures: pass only what you want to refresh in SCREENS.
"""
import sys
from pathlib import Path
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "assets" / "home"
# picture name -> capture; "cd:" = com-dados (with data)
SCREENS = {"home": "home", "despertador": "despertador", "filmes": "cd:15-filmes", "radio": "cd:18-radio",
           "jogos": "cd:21-jogos", "clima": "cd:20-clima"}
# hero menu key -> capture (the keys of SHOWL in build_home.py)
HERO = {"forecast": "cd:20-clima", "player": "cd:15-filmes", "radio": "cd:18-radio", "alarm": "despertador",
        "games": "cd:21-jogos", "kids": "configuracoes-familia"}


def capture(folder, lang, name):
    if name.startswith("cd:"):
        cl = lang if lang in ("pt", "en") else "en"
        return Path(folder) / "com-dados" / cl / (name[3:] + ".png")
    return Path(folder) / f"{lang}-{name}.png"


def webp(src, dst, width, crop=None):
    im = Image.open(src).convert("RGB")
    if crop:
        im = im.crop(crop)
    im = im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)
    im.save(dst, "WEBP", quality=80, method=6)


def main(screens, panel=None):
    OUT.mkdir(parents=True, exist_ok=True)
    for lang in ("pt", "en", "ar"):
        for n, src in SCREENS.items():
            webp(capture(screens, lang, src), OUT / f"tela-{lang}-{n}.webp", 1600)
        for k, src in HERO.items():
            webp(capture(screens, lang, src), OUT / f"hero-{lang}-{k}.webp", 1280)
    if not panel:
        return
    for f in sorted(Path(panel).glob("painel-*-pc.png")):
        webp(f, OUT / (f.stem + ".webp"), 1500, (0, 0, 2880, 1660))   # without the empty numbers box at the end
    for f in sorted(Path(panel).glob("painel-*-cel.png")):
        webp(f, OUT / (f.stem + ".webp"), 560)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None)
