"""Só para a prova: liga a depuração do WebView e registra foco e resposta de cada pergunta (tag SONDA)."""
p = 'celular/src/main/kotlin/br/paulo/onetv/celular/PainelActivity.kt'
s = open(p).read()
def troca(velho, novo):
    global s
    assert s.count(velho) == 1, velho
    s = s.replace(velho, novo)
troca("setContentView(FrameLayout(this)", "android.webkit.WebView.setWebContentsDebuggingEnabled(true); setContentView(FrameLayout(this)")
troca("permissionAsk.focusChanged(hasFocus)\n", 'android.util.Log.i("SONDA", "foco=" + hasFocus)\n        permissionAsk.focusChanged(hasFocus)\n')
troca("super.onRequestPermissionsResult(codigo, permissoes, resultados)\n",
      "super.onRequestPermissionsResult(codigo, permissoes, resultados)\n"
      '        android.util.Log.i("SONDA", "resultado r=" + resultados.joinToString() + " racional=" + permissoes.map { shouldShowRequestPermissionRationale(it) })\n')
open(p, 'w').write(s)
