package br.paulo.tvlauncher.listen

import android.view.View
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.home.MolaViews
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.resources.R

// O cartão "Tocando agora" da cruz de Ouvir (Rádio, Podcasts, Jogos) e a arte desfocada atrás dela. Saiu de
// CruzOuvir.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento: CruzOuvir.tocando()/tempo() chamam aqui.

/** O cartão "Tocando agora" (null = some, e a arte do fundo também). */
internal fun CruzOuvir.mostrarTocando(t: CruzOuvir.Tocando?) {
    val animar = isAttachedToWindow && !MolaViews.semAnimacao(this)
    tocandoAgora = t
    if (t == null) {
        mola.mover(cartao, dp(CruzOuvir.CARTAO_X + 24f), dp(CruzOuvir.CARTAO_Y), 0f, 1f, animar)
        arteAlvo = 0f
        arte.animate().alpha(0f).setDuration(if (animar) 400 else 0).withEndAction { veuNoFundo(true) }.start()
        return
    }
    cartaoRotulo.text = t.aoVivo ?: context.getString(if (t.pausado) R.string.ouv_pausado else R.string.ouv_tocando_agora)   // régua: sem maiúsculas
    cartaoRotulo.setTextColor(if (t.pausado) CrossMeasures.COR_SUB else Estilo.ACENTO)
    val titulo = caber(t.titulo, cartaoTitulo, dpi(CruzOuvir.CARTAO_TEXTO), 2)
    if (cartaoTitulo.text.toString() != titulo) cartaoTitulo.text = titulo
    val linhas = caber(t.linhas, cartaoLinhas, dpi(CruzOuvir.CARTAO_TEXTO), 2)
    if (cartaoLinhas.text.toString() != linhas) cartaoLinhas.text = linhas
    cartaoLinhas.visibility = if (t.linhas.isEmpty()) View.GONE else View.VISIBLE
    cartaoCapa.cor = t.cor; cartaoCapa.monograma = t.monograma; cartaoCapa.cobrir = t.cobrir
    cartaoCapa.carregar(t.capa, 300)
    // Cartão só de texto (o "Esta semana" da tela Jogos): sem capa, o quadro vazio some.
    cartaoCapa.visibility = if (t.capa.isEmpty() && t.monograma.isEmpty()) View.GONE else View.VISIBLE
    tempo(t.progresso, t.tempo)
    mostrarCartao(animar)
    if (arte.tag != t.capa) {
        if (t.capa.isEmpty()) { arte.setImageDrawable(null); arte.tag = "" } else PlayerLogos.carregar(context, t.capa, arte, CruzOuvir.ARTE_LADO)
    }
    val semArte = t.capa.isEmpty()
    arteAlvo = if (semArte) 0f else CruzOuvir.ARTE_ALFA
    if (!semArte) veuNoFundo(false)   // a arte entra entre o fundo e o véu: o véu volta a ser camada própria
    arte.animate().alpha(arteAlvo).setDuration(if (animar) 600 else 0)
        .withEndAction { if (semArte) veuNoFundo(true) }.start()
}

/**
 * O véu da coluna vai DENTRO do fundo de vidro enquanto não há arte entre os dois (30/11/2026, #714): na Sala, fundo
 * + véu em camadas próprias levavam a Rádio a 61 ms por quadro; sem os dois, 11 ms. Só quando o fundo é o vidro da
 * própria tela e cobre exatamente esta view (senão o véu fica como View, como antes).
 */
internal fun CruzOuvir.veuNoFundo(junto: Boolean) {
    val pai = parent as? View
    val vidro = pai?.background as? br.paulo.tvlauncher.home.GlassDrawable
    val cabe = pai != null && left == 0 && top == 0 && width == pai.width && height == pai.height
    val fundir = junto && arteAlvo == 0f && arte.alpha == 0f && vidro != null && cabe
    vidro?.sobre = if (fundir) pintarVeu else null
    // INVISIBLE e não GONE: não pede outro layout (isto roda dentro do layout, em onSizeChanged).
    veu.visibility = if (fundir) View.INVISIBLE else View.VISIBLE
}

/** Com o foco no item que está tocando, o cartão sai: a linha do item já diz o mesmo (pente fino 19/11/2026). */
private fun CruzOuvir.repete(): Boolean {
    val c = tocandoAgora?.chave ?: return false
    val id = itemAtual()?.id ?: return false
    return id == c || id.endsWith(":$c")
}

internal fun CruzOuvir.mostrarCartao(animar: Boolean) {
    if (tocandoAgora == null) return
    val some = repete()
    val alvo = if (some) 0f else 1f
    if (cartao.alpha != alvo || (!some && cartao.visibility != View.VISIBLE))
        mola.mover(cartao, dp(if (some) CruzOuvir.CARTAO_X + 24f else CruzOuvir.CARTAO_X), dp(CruzOuvir.CARTAO_Y), alvo, 1f, animar)
}

/** A cada segundo: só a barra e o texto do tempo (sem layout). */
internal fun CruzOuvir.tempoDoCartao(progresso: Float?, texto: String?) {
    cartaoBarra.visibility = if (progresso == null) View.GONE else View.VISIBLE
    if (progresso != null) cartaoBarra.valor = progresso
    val t = caber(texto.orEmpty(), cartaoTempo, dpi(CruzOuvir.CARTAO_TEXTO), 1)
    if (cartaoTempo.text.toString() != t) cartaoTempo.text = t
    cartaoTempo.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
}
