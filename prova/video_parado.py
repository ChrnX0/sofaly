"""Grava a tela parada com o MESMO comando do VideoAoVivo.kt e anota quando cada pedaço chega e que NAL ele traz."""
import json, os, re, subprocess, threading, time
os.makedirs("prova/saida-video", exist_ok=True)
CMD = "screenrecord --output-format=h264 --size 1280x720 --bit-rate 2000000 --time-limit 14 -"
def sh(c): return subprocess.run(["adb", "shell", c], capture_output=True, text=True, timeout=60).stdout.strip()
def grava(nome, acao=None):
    p = subprocess.Popen(["adb", "exec-out", CMD], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    t0 = time.time(); linhas = []; tudo = b""
    if acao: threading.Timer(6, lambda: (print("  acao em %.2f" % (time.time() - t0)), acao(), print("  acao feita em %.2f" % (time.time() - t0)))).start()
    while True:
        b = os.read(p.stdout.fileno(), 65536)
        if not b: break
        nals = [(m.start(), b[m.end()] & 31 if m.end() < len(b) else -1) for m in re.finditer(b"\0\0\1", b)]
        linhas.append({"t": round(time.time() - t0, 3), "n": len(b), "nals": nals}); tudo += b
    p.wait()
    print("==", nome, "fim em %.2f" % (time.time() - t0), len(tudo), "bytes;", p.stderr.read()[:300])
    for l in linhas[:60]: print("  ", l)
    open(f"prova/saida-video/{nome}.h264", "wb").write(tudo)
    json.dump(linhas, open(f"prova/saida-video/{nome}.json", "w"))
for a in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): sh(f"settings put global {a} 0")
print(sh("getprop ro.build.version.release; wm size"))
sh("am start -a android.settings.SETTINGS"); time.sleep(20)
grava("parada")
grava("uma-tecla", lambda: sh("input keyevent 20"))
grava("outra-tela", lambda: sh("am start -a android.settings.DATE_SETTINGS"))
