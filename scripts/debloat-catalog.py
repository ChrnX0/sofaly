#!/usr/bin/env python3
"""Builds app/src/main/assets/debloat/catalog.json from the community debloat lists (MIT).

Why (22/11/2026, Tellyscope study, proposal A): the Sofaly is sold worldwide, but its cleanup only knew the Sala's
Chromecast. The community keeps hand-checked debloat lists for ~500 TV models (cleanyourtv -> tellyscope-devices).
Only the DATA is used (MIT); no Tellyscope code (GPL) comes in.

How: those lists can't recognise a TV (only 1 of 492 has a match rule), so instead of guessing the model this script
turns them into a catalog BY PACKAGE: how many lists turn it off, which brands, what kind of app it is and the note.
The TV then suggests only packages it has installed, always through Debloat.NUNCA and its own runtime guards.

Usage: python3 scripts/debloat-catalog.py <path to a cleanyourtv checkout or a tellyscope-devices checkout>

Source (01/12/2026, cleanyourtv study, idea D): tellyscope-devices stopped at 508 lists while cleanyourtv itself had
522, so the script now reads cleanyourtv's examples/<model>/debloat.txt directly when given a cleanyourtv checkout
(it has an examples/ folder). Same catalog format either way; the old tellyscope path still works.
"""
import json
import re
import pathlib
import subprocess
import sys

OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/debloat/catalog.json"

# Packages that keep a TV usable. Never in the catalog, whatever a list says (the app checks Debloat.NUNCA too).
NEVER = {
    "android", "com.android.systemui", "com.android.tv.settings", "com.android.vending", "com.google.android.gms",
    "com.google.android.gsf", "com.google.android.katniss", "com.google.android.apps.tv.launcherx",
    "com.google.android.apps.mediashell", "com.google.android.tts", "com.google.android.tungsten.setupwraith",
    "com.google.android.apps.tv.setupwraith", "com.android.providers.tv", "com.google.android.inputmethod.latin",
    "com.google.android.tvkeyboard", "com.android.packageinstaller", "com.google.android.packageinstaller",
    "com.android.permissioncontroller", "com.google.android.permissioncontroller", "com.google.android.webview",
    "com.android.webview", "com.android.shell", "com.android.phone", "com.android.bluetooth",
    "com.tcl.hearaid",  # hearing/accessibility helper: tellyscope's protected.json warns about it
    "com.google.android.apps.tv.launcherx", "com.google.android.tv.bugreportsender",
}
# Words that mark a package as part of the system's plumbing (input, Wi-Fi, updates, sound, HDMI...). Also kept out.
NEVER_WORDS = ("launcher", "setup", "settings", "inputmethod", "keyboard", "webview", "wifi", "bluetooth", "update",
               "ota", "hdmi", "cec", "audio", "speaker", "systemui", "provider", "permission", "installer", "framework",
               "remote", "tvinput", "tv.input", "livetv", "mediashell", "cast", "voice", "katniss", "gms", "gsf",
               "dream", "backdrop")  # screensavers: the Sofaly already handles them (Config.APPS_OCULTAR)


def kind(title: str) -> str:
    t = title.lower()
    if any(w in t for w in ("telemetry", "feedback", "ads", "analytics", "tracking", "logging", "diagnostic")):
        return "telemetry"
    if any(w in t for w in ("screensaver", "ambient", "wallpaper")):
        return "screensaver"
    if any(w in t for w in ("preloaded", "bloat", "promo", "store", "partner", "game", "shopping", "bundled")):
        return "preloaded"
    return "other"


PKG = r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+"
# Same rule as tellyscope-devices' build.py: a commented-out package is load-bearing only under a "keep" heading;
# anywhere else it just means "untested / only if you know", so it is skipped but not banned.
KEEP_HEADING = re.compile(r"do not disable|don't disable|must stay|^keep\b|^kept on purpose", re.I)


def from_cleanyourtv(src: pathlib.Path):
    """Reads examples/<model>/debloat.txt. Blocks are separated by blank lines or a bare '#'; a block's first comment
    line is its title ('# Telemetry, feedback and ads'); an active line is 'pkg  # note'. A commented-out package
    under a keep heading ('# Kept on purpose: ...') is kept by that list, and, as in the tellyscope path, a package
    any list keeps stays out of the whole catalog (the safe side). Returns (packages, kept, number of lists)."""
    pkgs: dict = {}
    kept: set = set()
    files = sorted((src / "examples").glob("*/debloat.txt"))
    for f in files:
        brand = f.parent.name.split("-")[0]
        blocks, block = [], []
        for line in f.read_text(encoding="utf-8", errors="ignore").splitlines() + [""]:
            line = line.strip()
            if line and line != "#":
                block.append(line)
            elif block:
                blocks.append(block)
                block = []
        for block in blocks:
            title = next((l.lstrip("#").strip() for l in block if l.startswith("#")
                          and not re.fullmatch(r"#\s*" + PKG + r"(\s.*)?", l)), "")
            keep_block = bool(KEEP_HEADING.search(title)) and "uncomment" not in " ".join(block).lower()
            for line in block:
                m = re.fullmatch(r"#\s*(" + PKG + r")(\s.*)?", line)
                if m:
                    if keep_block:
                        kept.add(m.group(1))
                    continue
                m = re.fullmatch(r"(" + PKG + r")\s*(?:#\s*(.*))?", line)
                if not m:
                    continue
                k = kind(title)
                e = pkgs.setdefault(m.group(1), {"lists": 0, "brands": set(), "kinds": {}, "note": ""})
                e["lists"] += 1
                e["brands"].add(brand)
                e["kinds"][k] = e["kinds"].get(k, 0) + 1
                note = (m.group(2) or "").strip()
                if note and len(note) > len(e["note"]):
                    e["note"] = note[:140]
    return pkgs, kept, len(files)


def main(src: pathlib.Path) -> None:
    keep = set(NEVER)
    if (src / "examples").is_dir():
        pkgs, kept, devices = from_cleanyourtv(src)
        write(src, pkgs, keep | kept, devices, "https://github.com/Gathin23/cleanyourtv")
        return
    index = json.loads((src / "index.json").read_text())
    protected = json.loads((src / "lists/protected.json").read_text())
    for g in protected.get("groups", []):
        keep |= set(g.get("packages", {}))
    warn = {p for g in protected.get("warn", []) for p in g.get("packages", {})}
    keep |= warn

    pkgs: dict = {}
    for dev in index["devices"]:
        d = json.loads((src / dev["file"]).read_text())
        brand = d["id"].split("-")[0]
        keep |= {k["pkg"] if isinstance(k, dict) else k for k in d.get("keep", [])}
        for g in d.get("groups", []):
            k = kind(g.get("title", ""))
            for p in g.get("packages", []):
                if p.get("optional"):
                    continue  # the lists themselves mark these as "only if you know"
                e = pkgs.setdefault(p["pkg"], {"lists": 0, "brands": set(), "kinds": {}, "note": ""})
                e["lists"] += 1
                e["brands"].add(brand)
                e["kinds"][k] = e["kinds"].get(k, 0) + 1
                if p.get("note") and len(p["note"]) > len(e["note"]):
                    e["note"] = p["note"][:140]
    write(src, pkgs, keep, len(index["devices"]), "https://github.com/man15h/tellyscope-devices")


def write(src: pathlib.Path, pkgs: dict, keep: set, devices: int, source: str) -> None:
    out = {}
    for pkg, e in sorted(pkgs.items()):
        low = pkg.lower()
        if pkg in keep or any(w in low for w in NEVER_WORDS):
            continue
        out[pkg] = {
            "lists": e["lists"],
            "brands": sorted(e["brands"]),
            "kind": max(e["kinds"], key=e["kinds"].get),
            **({"note": e["note"]} if e["note"] else {}),
        }
    try:
        commit = subprocess.run(["git", "-C", str(src), "rev-parse", "HEAD"], capture_output=True, text=True,
                                check=True).stdout.strip()
    except Exception:
        commit = "unknown"
    doc = {
        "schema": 1,
        "source": source,
        "upstream": "https://github.com/Gathin23/cleanyourtv",
        "license": "MIT",
        "commit": commit,
        "devices": devices,
        "packages": out,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":"), sort_keys=True) + "\n")
    print(f"{OUT}: {len(out)} packages from {devices} lists ({OUT.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(pathlib.Path(sys.argv[1]))
