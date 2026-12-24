package br.paulo.tvlauncher.player

import android.os.SystemClock
import androidx.media3.common.Player
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R

/**
 * A lista de canais que envelhece com a TV ao vivo aberta (rodada final, 24/12/2026).
 * Porquê: há listas M3U em que o endereço de cada canal leva um token que muda. O id do canal é o mesmo com o token novo
 * (IdCanal), a troca só olhava os ids, e a tela é singleTask: ficava dias pedindo endereços vencidos, com 403 em tudo.
 * Para quê: o canal volta sozinho, sem fechar e abrir a TV ao vivo.
 * Como: [atualizarLista] roda fora da tela, junto da conferência do guia (abrir, voltar, trocar de canal, recusa do
 * servidor); [trocarLista] põe a lista nova no lugar e só mexe no vídeo se ele não estava tocando.
 */

/** Servidor fora do ar deixa a lista vencida: uma tentativa por hora, e não uma a cada troca de canal. */
private const val LISTA_DE_NOVO_MS = 60 * 60_000L

/** A lista que vale agora: [lidos], ou a nova se venceu ou se outro processo a baixou. Bloqueia: fora da thread da tela. */
internal fun PlayerActivity.atualizarLista(lidos: List<Canal>): List<Canal> {
    val agora = SystemClock.elapsedRealtime()
    val baixar = PlayerCarga.listaVencida(this) && (listaPedidaEm == 0L || ClockAge.of(listaPedidaEm, agora) >= LISTA_DE_NOVO_MS)
    if (!baixar && PlayerCarga.marcaDaLista(this) == marcaLista) return lidos
    if (baixar) listaPedidaEm = agora
    val novos = PlayerCarga.canais(this, aceitarVencida = !baixar)
    marcaLista = PlayerCarga.marcaDaLista(this)
    // Vazia por falha (servidor fora, contas ilegíveis agora) não troca nada. Vazia porque a pessoa apagou todas as contas
    // com a TV ao vivo atrás, sim: os canais da conta apagada não ficam na memória nem na tela.
    val semContas = novos.isEmpty() && PlayerArmazem.fontesParaBackup(this)?.isEmpty() == true
    if (novos == lidos || (novos.isEmpty() && !semContas)) return lidos
    tela.post { if (!isDestroyed) trocarLista(novos) }
    return novos
}

/** O canal [c] como está na lista de agora (o endereço pode ter mudado); fora dela, ele mesmo. */
internal fun PlayerActivity.comoNaLista(c: Canal): Canal =
    visiveis.firstOrNull { it.id == c.id } ?: canais.firstOrNull { it.id == c.id } ?: c

/** Nenhuma conta mais: para o vídeo, fecha a lista e a grade e diz que não há canais. */
private fun PlayerActivity.ficarSemCanais() {
    canais = emptyList()
    refiltrar()
    grade.fechar(); lista.fechar()
    cronCanal.cancelar()
    player?.stop()
    atual = null; tocando = null; anterior = null; ultimoQueToca = null
    mostrarAviso(getString(R.string.player_sem_canais))
}

private fun PlayerActivity.trocarLista(novos: List<Canal>) {
    // Qual canal da lista está no vídeo: o próprio, ou a variante de qualidade dele.
    if (novos.isEmpty()) { ficarSemCanais(); return }
    val a = atual
    val velho = tocando?.takeIf { it.id == a?.id }
    val idNoVideo = velho?.let { t -> familias.variantes[t.id]?.firstOrNull { it.url == t.url }?.id ?: t.id }
    canais = novos
    refiltrar()
    anterior = anterior?.let { comoNaLista(it) }
    ultimoQueToca = ultimoQueToca?.let { comoNaLista(it) }
    if (a == null) {   // a lista de antes não tinha o que tocar (vazia, ou tudo filtrado)
        if (visivel) visiveis.firstOrNull()?.let { esconderAviso(); sintonizar(it, guardarAnterior = false) }
        return
    }
    val c = comoNaLista(atual ?: a)
    atual = c
    val url = novos.firstOrNull { it.id == idNoVideo }?.url ?: return
    if (velho == null || url == velho.url) return
    tocando = velho.copy(url = url)   // gravar, transmitir e retomar usam o endereço novo; o vídeo que toca não para
    val p = player ?: return
    val parado = !jaTocou || p.playbackState == Player.STATE_IDLE
    if (!visivel || !parado || arquivo != null || pausa.ativa || Gravacoes.atual != null) return
    android.util.Log.i("TvLauncher.Player", "lista nova: o endereço do canal mudou, tentando de novo")
    runCatching { caixaFalha?.dismiss() }; caixaFalha = null; falhaAvisadaEm = null
    // Endereço novo: o que o velho gastou de tentativas não conta.
    tentativas = 0; tentadas.clear(); recusaTentada.clear(); hlsTentado.clear(); tsTentado.clear()
    tocar(variante(c))
}
