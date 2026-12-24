package br.paulo.tvlauncher

import br.paulo.tvlauncher.MidiaRedeActivity.Origem
import br.paulo.tvlauncher.MidiaRedeActivity.Companion.CODIGO_TOCAR
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.aparelho
import br.paulo.tvlauncher.resources.R

// Tocar da [MidiaRedeActivity]: escolher a versão do arquivo, abrir no player e a contagem do próximo da pasta.
// Saiu de MidiaRedeActivity.kt (fase 5 da refatoração G) sem mudar comportamento.


/**
 * Antes de tocar: se o servidor tem mais de uma versão do arquivo (4K e 1080p), pergunta qual. Plex já traz a lista;
 * Jellyfin/Emby é pedida aqui (um pedido pequeno, só do item), e qualquer falha toca a versão de sempre.
 */
internal fun MidiaRedeActivity.tocarComVersao(pos: Int, e: Upnp.Entrada, url: String) {
    val v = e.versoes
    if (v.size >= 2) { perguntarVersao(pos, e, v); return }
    val c = (pilha.lastOrNull()?.origem as? Origem.Jelly)?.c
    if (c != null && e.tipo == Upnp.Tipo.VIDEO && url.startsWith("jellyfin://") && !url.contains("?s=")) {
        if (ocupado) return
        val meu = ++pedido
        Fundo.rodar("versoes-jelly") {
            val l = runCatching { Jellyfin.versoes(c, e.id, aparelho()) }.getOrDefault(emptyList())
            runOnUiThread {
                if (isDestroyed || !visivel || meu != pedido) return@runOnUiThread   // saiu da pasta ou da tela: não toca por cima
                if (l.size >= 2) perguntarVersao(pos, e, l) else tocar(pos, e, url)
            }
        }
        return
    }
    tocar(pos, e, url)
}

internal fun MidiaRedeActivity.perguntarVersao(pos: Int, e: Upnp.Entrada, l: List<br.paulo.tvlauncher.player.VersoesArquivo.Versao>) {
    Estilo.lista(this, getString(R.string.ver_titulo), l.map { it.rotulo }) { i -> tocar(pos, e, l[i].url) }
}

/** Toca o arquivo da posição [pos] pedindo o resultado: no fim, a pasta emenda o próximo do mesmo tipo. */
internal fun MidiaRedeActivity.tocar(pos: Int, e: Upnp.Entrada, url: String) {
    pararContagem()
    val nivel = pilha.lastOrNull() ?: return
    nivel.foco = pos
    tocandoPos = pos; tocandoTipo = e.tipo; tocandoNivel = nivel
    VodActivity.abrirUrlComResultado(this, CODIGO_TOCAR, url, e.titulo)
}

/** "Próximo em N s" (N = Conforto.contagem): o foco já fica no próximo (OK começa agora); qualquer outra tecla cancela. */
internal fun MidiaRedeActivity.contar(pos: Int, e: Upnp.Entrada, url: String, resta: Int) {
    lista.setSelection(pos); lista.requestFocus()
    aviso.text = getString(R.string.rede_proximo_em, e.titulo, resta)
    val r = Runnable { if (resta <= 1) tocar(pos, e, url) else contar(pos, e, url, resta - 1) }
    contando = r
    tela.postDelayed(r, 1000)
}

internal fun MidiaRedeActivity.pararContagem() {
    contando?.let { tela.removeCallbacks(it) }
    if (contando != null) aviso.text = (pilha.lastOrNull()?.itens?.size ?: 0).let { resources.getQuantityString(R.plurals.rede_itens, it, it) }
    contando = null
}
