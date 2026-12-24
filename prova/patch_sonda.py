"""Só para a prova: liga a depuração do WebView, para conferir a página por dentro. Nada mais muda no app."""
p = 'celular/src/main/kotlin/br/paulo/onetv/celular/PainelActivity.kt'
s = open(p).read(); v = 'setContentView(FrameLayout(this)'
assert s.count(v) == 1
open(p, 'w').write(s.replace(v, 'android.webkit.WebView.setWebContentsDebuggingEnabled(true); ' + v))
