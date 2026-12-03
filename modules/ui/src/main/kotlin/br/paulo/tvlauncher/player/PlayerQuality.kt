package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R
import androidx.media3.common.Player
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.QualidadeAuto
import br.paulo.tvlauncher.player.QualidadeTv
import br.paulo.tvlauncher.player.VariantesCanal
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.player.opcoes
import br.paulo.tvlauncher.Estilo

/** Qualidade automática do player (18/11/2026): a variante do canal (HD/SD/Alt) que toca agora, a descida quando trava e a escolha manual. Saiu do PlayerActivity (G, 03/12/2026). */

/**
 * A variante de [c] para tocar agora ([QualidadeAuto]): escolha manual do canal, tela, teto das travadas e banda.
 * Canal sem variantes = ele mesmo. Devolve [c] com o endereço da variante (o id e o nome continuam os do canal).
 */
internal fun PlayerActivity.variante(c: Canal, pular: Set<String> = emptySet()): Canal {
    val fam = familias.variantes[c.id]
    if (fam == null) { tocando = c; nivelTocando = null; return c }
    val opcoes = fam.filter { it.url !in pular }.ifEmpty { fam }
    val niveis = opcoes.map { QualidadeTv.real(this, it.url) ?: VariantesCanal.nivel(it.nome) }
    val i = QualidadeAuto.escolher(niveis, QualidadeTv.manual(this, c.id), nivelDaTela, QualidadeTv.teto(this), QualidadeTv.banda(this))
    val v = opcoes[i]
    nivelTocando = niveis[i]
    return c.copy(url = v.url, agenteUsuario = v.agenteUsuario.ifEmpty { c.agenteUsuario }).also { tocando = it }
}

/** O que está tocando do canal [c] (a variante), ou ele mesmo. */
internal fun PlayerActivity.emCurso(c: Canal): Canal = tocando?.takeIf { it.id == c.id } ?: c

/**
 * Uma travada de [ms]. Se já for séria ([QualidadeAuto.Travadas]), baixa o teto um nível abaixo do que toca e
 * troca para a variante menor na hora (a imagem já estava parada: a troca passa despercebida). True = trocou.
 */
internal fun PlayerActivity.travou(ms: Long): Boolean {
    val c = atual ?: return false
    val n = nivelTocando ?: return false
    val fam = familias.variantes[c.id] ?: return false
    if (QualidadeTv.manual(this, c.id) != null) return false   // escolha do usuário: não mexe
    if (!travadas.registrar(android.os.SystemClock.elapsedRealtime(), ms)) return false
    if (fam.none { (QualidadeTv.real(this, it.url) ?: VariantesCanal.nivel(it.nome)) < n }) return false   // já está na menor
    QualidadeTv.definirTeto(this, QualidadeAuto.abaixo(n))
    val antes = tocando?.url
    val nova = variante(c)
    if (nova.url == antes) return false
    android.util.Log.i("TvLauncher.Player", "qualidade: travou, desceu para ${nivelTocando?.name}")
    tocar(nova)
    return true
}

/** Opções > Qualidade: Automática ou uma das variantes do canal (fica guardada para este canal). */
internal fun PlayerActivity.escolherQualidade(c: Canal) {
    val fam = familias.variantes[c.id] ?: return
    val niveis = fam.map { QualidadeTv.real(this, it.url) ?: VariantesCanal.nivel(it.nome) }.distinct()
    val manual = QualidadeTv.manual(this, c.id)
    val nomes = listOf(getString(R.string.qual_auto)) + niveis.map { rotuloNivel(it) }
    val marcada = if (manual == null) 0 else niveis.indexOf(manual) + 1
    Estilo.lista(this, getString(R.string.qual_titulo), nomes, listOf(marcada).filter { it >= 0 }, focoNaMarcada = true) { i ->
        QualidadeTv.definirManual(this, c.id, if (i == 0) null else niveis[i - 1])
        val antes = tocando?.url
        val nova = variante(c)
        if (nova.url != antes && visivel && arquivo == null && Gravacoes.atual == null) tocar(nova)
        mostrarAvisoBreve(getString(R.string.qual_menu, nomes[i]))
    }
}

internal fun PlayerActivity.rotuloNivel(n: VariantesCanal.Nivel) = n.rotulo.ifEmpty { getString(R.string.qual_padrao) }
