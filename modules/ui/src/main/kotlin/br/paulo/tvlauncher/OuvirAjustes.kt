package br.paulo.tvlauncher

import android.content.Context.MODE_PRIVATE
import br.paulo.tvlauncher.OuvirServico.Companion.CHAVE_SILENCIO
import br.paulo.tvlauncher.OuvirServico.Companion.CHAVE_VELOCIDADE
import br.paulo.tvlauncher.OuvirServico.Companion.CHAVE_VOZ
import br.paulo.tvlauncher.OuvirServico.Companion.PREFS
import br.paulo.tvlauncher.OuvirServico.Companion.VELOCIDADES
import br.paulo.tvlauncher.OuvirServico.Companion.ajuste
import br.paulo.tvlauncher.OuvirServico.Companion.efetivo
import br.paulo.tvlauncher.OuvirServico.Companion.gravarAjuste
import br.paulo.tvlauncher.OuvirServico.Companion.pularSilencio
import br.paulo.tvlauncher.OuvirServico.Companion.velocidade
import br.paulo.tvlauncher.OuvirServico.Companion.vozClara
import br.paulo.tvlauncher.listen.AjustesPodcast

// Ajustes de som do Ouvir (velocidade, pular silêncio, voz clara, ajuste próprio do podcast, abertura e fim).
// Saiu de OuvirServico.kt (fase 5 da Refatoração G), sem mudar o que faz.

/**
 * Velocidade, pular silêncios e voz clara mudados no player: com o podcast tocando que tem ajuste próprio, muda o
 * ajuste dele; senão, o geral do Ouvir (vale para todos os outros).
 */
fun OuvirServico.definirVelocidade(v: Float) {
    if (v !in VELOCIDADES) return
    if (!mudarProprio { it.copy(velocidade = v) }) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat(CHAVE_VELOCIDADE, v).apply()
    if (episodio != null) player?.setPlaybackSpeed(v)
    publicar()
}

fun OuvirServico.definirPularSilencio(sim: Boolean) {
    if (!mudarProprio { it.copy(pularSilencio = sim) }) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(CHAVE_SILENCIO, sim).apply()
    if (episodio != null) player?.skipSilenceEnabled = sim
    publicar()
}

fun OuvirServico.definirVozClara(sim: Boolean) {
    if (!mudarProprio { it.copy(vozClara = sim) }) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(CHAVE_VOZ, sim).apply()
    aplicarEfeito()
    publicar()
}

/** O podcast tocando tem ajuste próprio: aplica [f] nele e devolve true. Sem ajuste próprio (ou rádio): false. */
private fun OuvirServico.mudarProprio(f: (AjustesPodcast.Ajuste) -> AjustesPodcast.Ajuste): Boolean {
    val feed = episodio?.feed ?: return false
    val a = ajuste(this, feed) ?: return false
    gravarAjuste(this, feed, f(a)); return true
}

/**
 * Liga ou desliga o ajuste próprio do podcast tocando. Ligar copia o que vale agora (o geral), para nada mudar de
 * repente; desligar volta ao geral na hora.
 */
fun OuvirServico.definirProprio(sim: Boolean) {
    val e = episodio ?: return
    if (sim) {
        if (ajuste(this, e.feed) != null) return
        gravarAjuste(this, e.feed, AjustesPodcast.Ajuste(velocidade(this), vozClara(this), pularSilencio(this)))
    } else gravarAjuste(this, e.feed, null)
    reaplicar()
}

/** Muda abertura/fim do podcast tocando (cria o ajuste próprio se não houver). */
fun OuvirServico.definirAberturaFim(aberturaS: Int? = null, fimS: Int? = null) {
    val e = episodio ?: return
    val a = ajuste(this, e.feed) ?: AjustesPodcast.Ajuste(velocidade(this), vozClara(this), pularSilencio(this))
    gravarAjuste(this, e.feed, a.copy(aberturaS = aberturaS ?: a.aberturaS, fimS = fimS ?: a.fimS))
    reaplicar()
}

/** Aplica de novo no player tudo o que vale para o podcast tocando. */
internal fun OuvirServico.reaplicar() {
    val e = episodio ?: return
    val ef = efetivo(this, e.feed)
    player?.setPlaybackSpeed(ef.velocidade); player?.skipSilenceEnabled = ef.pularSilencio
    aplicarEfeito()
    ui.removeCallbacks(vigiaFim); ui.postDelayed(vigiaFim, 1_000)
    publicar()
}
