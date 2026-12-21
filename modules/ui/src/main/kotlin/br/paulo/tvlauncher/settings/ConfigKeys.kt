package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.ConfigLauncherActivity.Companion.BUSCA
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.LinhaCfg
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import br.paulo.tvlauncher.home.WrapRow
import br.paulo.tvlauncher.settings.voltarAoMenu
import br.paulo.tvlauncher.settings.mostrarPortas


private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** O controle remoto nas Configurações: foco entre o menu e o conteúdo, a dica de teclas e as setas dentro de uma linha (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da ConfigLauncherActivity. */

internal fun ConfigLauncherActivity.focaveis(v: View, r: MutableList<View> = mutableListOf()): List<View> {
    if (v.visibility != View.VISIBLE) return r
    if (v.isFocusable) { r += v; return r }
    if (v is ViewGroup) for (k in 0 until v.childCount) focaveis(v.getChildAt(k), r)
    return r
}

internal fun ConfigLauncherActivity.ehAncestral(pai: View, filho: View): Boolean {
    var p = filho.parent
    while (p != null) { if (p === pai) return true; p = p.parent }
    return false
}

internal fun ConfigLauncherActivity.entrarNoConteudo() {
    ui.removeCallbacks(trocarAba)
    if (modoGrupos) { ui.removeCallbacks(trocarGrupo); if (grupoMontado != grupoAtual || abaMontada == BUSCA) mostrarGrupo(grupoAtual); esquecerGrupos() }
    else if (abaMontada != abaAtual) mostrarAba(abaAtual)
    primeiroFocavel(conteudo)?.requestFocus()
}

internal fun ConfigLauncherActivity.primeiroFocavel(v: View): View? {
    if (v.visibility != View.VISIBLE) return null
    if (v.isFocusable) return v
    if (v is ViewGroup) for (k in 0 until v.childCount) primeiroFocavel(v.getChildAt(k))?.let { return it }
    return null
}

internal fun ConfigLauncherActivity.mostrarDica(noMenu: Boolean) {
    // Cada foco chamava isto e refazia a barra de dicas (views novas + layout) mesmo sem mudar nada (Depuração, 16/12/2026).
    // A barra montada leva a sua chave na tag; a das portas (mostrarDicaDasPortas) não leva, então sempre é trocada.
    val chave = "dica|$painel|$noMenu"
    if (dica.childCount == 1 && dica.getChildAt(0).tag == chave) return
    dica.removeAllViews()
    val barra = if (painel) {   // painel: abas em cima (◀▶), opções embaixo; ◀▶ também mudam o valor da linha
        if (noMenu) Estilo.barraDicas(this, "◀▶" to getString(R.string.cl_dica_aba), "▼ OK" to getString(R.string.cl_dica_entrar), getString(R.string.cl_tecla_voltar) to getString(R.string.cl_dica_voltar))
        else Estilo.barraDicas(this, "▲▼" to getString(R.string.cl_dica_escolher), "◀▶ OK" to getString(R.string.cl_dica_mudar), getString(R.string.cl_tecla_voltar) to getString(R.string.cl_dica_voltar))
    } else {
        if (noMenu) Estilo.barraDicas(this, "▲▼" to getString(R.string.cl_dica_aba), "▶ OK" to getString(R.string.cl_dica_entrar), getString(R.string.cl_tecla_voltar) to getString(R.string.cl_dica_sair))
        else Estilo.barraDicas(this, "▲▼" to getString(R.string.cl_dica_escolher), "OK" to getString(R.string.cl_dica_mudar), "◀ " + getString(R.string.cl_tecla_voltar) to getString(R.string.cl_dica_voltar))
    }
    barra.tag = chave
    dica.addView(barra)
}

/**
 * A próxima opção para [dir] DENTRO de [raiz]. O focusSearch do Android olha a janela inteira: com a opção de cima já
 * rolada para fora da tela (um cartão alto no meio, como o de "Sobre" antes de "Sobre a Sofaly"), a fileira de abas no
 * alto ficava mais perto e o ▲ escapava para ela, pulando todas as opções de cima (item 592 do checklist, 03/12/2026).
 * Primeiro o caminho normal; se ele sai de [raiz], a mesma busca limitada a [raiz]. Null = não há opção daquele lado.
 */
internal fun ConfigLauncherActivity.proximaDentro(raiz: ViewGroup, foco: View, dir: Int): View? {
    foco.focusSearch(dir)?.let { if (it.dentroDe(raiz)) return it }
    return android.view.FocusFinder.getInstance().findNextFocus(raiz, foco, dir)
}

/** ◀ numa pílula do índice/"Conversa com" que tem outra pílula daquele lado: anda entre elas (não volta ao menu). */
internal fun ConfigLauncherActivity.irmaNaLinha(foco: View, tecla: Int): Boolean {
    val linha = foco.parent as? WrapRow ?: return false
    val prox = foco.focusSearch(if (tecla == KeyEvent.KEYCODE_DPAD_LEFT) View.FOCUS_LEFT else View.FOCUS_RIGHT)
    return prox != null && prox.parent === linha
}

/**
 * Teclas no painel ao lado: as abas ficam numa fileira em cima, então ▼ entra nas opções e ▲ na 1ª opção volta às
 * abas; VOLTAR volta às portas. Numa linha de valor, ▶ passa para o próximo (como o OK) e ◀ volta um, quando a linha
 * sabe voltar; numa chave, ◀ desliga e ▶ liga. null = a tecla segue o caminho normal.
 */
internal fun ConfigLauncherActivity.teclaNoPainel(e: KeyEvent): Boolean? {
    val foco = currentFocus ?: return null
    val noConteudo = foco.dentroDe(conteudo)
    val noMenu = foco.dentroDe(menu)
    val comAbas = caixaMenu.visibility == View.VISIBLE
    when (Rtl.tecla(e.keyCode, window.decorView)) {
        KeyEvent.KEYCODE_BACK -> if (noConteudo || noMenu) { engoliuVoltar = true; mostrarPortas(); return true }
        KeyEvent.KEYCODE_DPAD_DOWN -> {
            if (noMenu) { if (foco === itemBusca) campoBusca?.requestFocus() else entrarNoConteudo(); return true }
            if (noConteudo) {
                if (foco is android.widget.EditText) focaveis(conteudo).firstOrNull { it !is android.widget.EditText }?.let { it.requestFocus(); return true }
                val prox = proximaDentro(conteudo, foco, View.FOCUS_DOWN)
                if (prox == null) { rolagem.smoothScrollBy(0, dp(240)); return true }
                if (prox !== foco.focusSearch(View.FOCUS_DOWN)) { prox.requestFocus(View.FOCUS_DOWN); return true }
            }
        }
        KeyEvent.KEYCODE_DPAD_UP -> if (noConteudo) {
            val prox = proximaDentro(conteudo, foco, View.FOCUS_UP)
            if (prox == null) {
                if (comAbas) voltarAoMenu() else rolagem.smoothScrollBy(0, -dp(240))
                return true
            }
            if (prox !== foco.focusSearch(View.FOCUS_UP)) { prox.requestFocus(View.FOCUS_UP); return true }
        } else if (noMenu) return true   // acima das abas só tem o título
        KeyEvent.KEYCODE_DPAD_RIGHT -> if (noConteudo && foco is LinhaCfg && foco.mudaComSeta(direita = true)) return true
        KeyEvent.KEYCODE_DPAD_LEFT -> if (noConteudo && foco is LinhaCfg) { foco.mudaComSeta(direita = false); return true }
    }
    return null
}
