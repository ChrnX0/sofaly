"""Só para a sonda: faz o app registrar o que o Android entrega em cada pergunta de permissão (tag SONDA)."""
p = 'celular/src/main/kotlin/br/paulo/onetv/celular/PainelActivity.kt'
s = open(p).read()
def troca(velho, novo):
    global s
    assert s.count(velho) == 1, velho
    s = s.replace(velho, novo)
troca("setContentView(FrameLayout(this)", "android.webkit.WebView.setWebContentsDebuggingEnabled(true); setContentView(FrameLayout(this)")
troca("requestPermissions(faltam.toTypedArray(), pedidoMidia)",
      'sondaT = android.os.SystemClock.elapsedRealtime(); sonda("pede racional=" + faltam.map { shouldShowRequestPermissionRationale(it) })\n'
      "            requestPermissions(faltam.toTypedArray(), pedidoMidia)")
troca("super.onRequestPermissionsResult(codigo, permissoes, resultados)\n",
      "super.onRequestPermissionsResult(codigo, permissoes, resultados)\n"
      '        sonda("resultado n=" + permissoes.size + " r=" + resultados.joinToString() + " racional=" + permissoes.map { shouldShowRequestPermissionRationale(it) })\n')
troca("    override fun onRequestPermissionsResult(",
      "    private var sondaT = 0L\n"
      '    private fun sonda(t: String) { android.util.Log.i("SONDA", t + " dt=" + (android.os.SystemClock.elapsedRealtime() - sondaT)) }\n'
      '    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); sonda("foco=" + f) }\n'
      '    override fun onPause() { super.onPause(); sonda("pause") }\n'
      '    override fun onResume() { super.onResume(); sonda("resume") }\n'
      '    override fun onStop() { super.onStop(); sonda("stop") }\n\n'
      "    override fun onRequestPermissionsResult(")
open(p, 'w').write(s)
