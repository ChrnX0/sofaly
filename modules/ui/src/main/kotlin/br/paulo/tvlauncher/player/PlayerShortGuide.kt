package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R
import androidx.media3.common.Player
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.CanalReserva
import br.paulo.tvlauncher.player.GuiaConsulta
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.SharedGuideId
import br.paulo.tvlauncher.player.Xtream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.player.atualizarInfo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvDeVolta

/** Quando o canal não ajuda: o guia curto do servidor (reserva do XMLTV), o motivo de verdade do "sem sinal" e a troca para o canal reserva. Saiu do PlayerActivity (G, 03/12/2026). */

/**
 * O canal não voltou: a conta explica? (vencida, recusada, todas as telas em uso). Pergunta ao servidor fora da
 * thread da tela e troca o aviso pelo motivo de verdade. Lista M3U comum: nada a perguntar.
 */
internal fun PlayerActivity.explicarSemSinal(c: Canal) {
    val origem = TvDeVolta.origem(emCurso(c).url) ?: return
    Fundo.rodar {
        val s = PlayerCarga.situacaoDaConta(origem.conta)
        val m = Xtream.motivoSemSinal(s, System.currentTimeMillis() / 1000) ?: return@rodar
        tela.post {
            if (isDestroyed || atual?.id != c.id || player?.playbackState == Player.STATE_READY) return@post
            mostrarAviso(when (m) {
                Xtream.Motivo.VENCIDA -> getString(R.string.player_conta_vencida, SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date((s?.expiraEm ?: 0) * 1000)))
                Xtream.Motivo.INATIVA -> getString(R.string.player_conta_recusada)
                Xtream.Motivo.TELAS_CHEIAS -> getString(R.string.player_telas_cheias, s?.telasEmUso ?: 0, s?.telasMax ?: 0)
            })
        }
    }
}

/** Programas de agora em diante pelo guia; sem guia para o canal, pelo guia curto do servidor (Xtream). */
internal fun PlayerActivity.programasDe(c: Canal, agora: Long, quantos: Int): List<Programa> {
    val doGuia = c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.proximos(it, agora, quantos) }.orEmpty()
    if (doGuia.isNotEmpty() || recarregandoGuia) return doGuia
    // Canal que perdeu um guiaId repetido (SharedGuideId): o servidor resolve o guia curto pelo mesmo id ruim e
    // mostraria de novo o programa de outro canal. Sem guia é melhor que o guia errado.
    if (!SharedGuideId.allowsShortGuide(c)) return doGuia
    val cache = guiaCurto[c.id]
    if (cache == null || ClockAge.of(cache.first, agora) > 30 * 60_000L) pedirGuiaCurto(c, agora)
    return GuiaConsulta.proximos(cache?.second.orEmpty(), agora, quantos)
}

internal fun PlayerActivity.pedirGuiaCurto(c: Canal, agora: Long) {
    val origem = TvDeVolta.origem(emCurso(c).url) ?: return
    if (guiaCurto.size > 200) guiaCurto.clear()
    guiaCurto[c.id] = agora to (guiaCurto[c.id]?.second.orEmpty())   // marca já: não pede duas vezes
    Fundo.rodar {
        val lidos = PlayerCarga.guiaCurto(origem) ?: return@rodar
        val programas = lidos.map { Programa("", it.inicio, it.fim, it.titulo, it.descricao) }
        tela.post {
            if (isDestroyed) return@post
            guiaCurto[c.id] = agora to programas
            if (programas.isNotEmpty() && atual?.id == c.id) atualizarInfo()
        }
    }
}

/**
 * Elevação 5.2: caiu 3 vezes, toca a próxima variante do mesmo canal (HD/SD/Alt, ou o de outra conta) que ainda
 * não falhou e avisa em uma linha. Nunca no passado (TV de volta) nem gravando (a conexão é da gravação).
 */
internal fun PlayerActivity.trocarPorReserva(c: Canal): Boolean {
    if (arquivo != null || Gravacoes.atual != null) return false
    reservaTentados += c.id; reservaTentados += c.url
    val alt = CanalReserva.proxima(visiveis, c, reservaTentados) { !ControleParental.bloqueado(it, parental) } ?: return false
    trocandoPorReserva = true
    try { sintonizar(alt, guardarAnterior = false) } finally { trocandoPorReserva = false }
    avisoReservaAte = android.os.SystemClock.elapsedRealtime() + 5_000
    mostrarAvisoBreve(getString(R.string.elv_reserva, c.nome, alt.nome), 5_000)
    return true
}

/**
 * O canal esgotou as tentativas e a reserva: depois de um tempo para ler o aviso, a tela não fica parada. Vai ao último
 * canal que tocou nesta tela (mesmo texto da reserva) ou, sem nenhum, fecha o player e volta de onde veio (SemSinalFim).
 */
internal fun PlayerActivity.depoisDoSemSinal(c: Canal) {
    tela.postDelayed({
        if (isDestroyed || !visivel) return@postDelayed
        val ok = ultimoQueToca
        val ainda = atual?.id == c.id && arquivo == null && Gravacoes.atual == null && !lista.aberta && !grade.aberta &&
            player?.playbackState != Player.STATE_READY
        val liberado = ok != null && !ControleParental.bloqueado(ok, parental)
        val d = SemSinalFim.decidir(c.id, ok?.id, liberado, ainda)
        if (d != SemSinalFim.Destino.Ficar) { runCatching { caixaFalha?.dismiss() }; caixaFalha = null }   // a caixa de falha não fica por cima do canal novo
        when (d) {
            is SemSinalFim.Destino.Trocar -> {
                sintonizar(ok ?: return@postDelayed, guardarAnterior = false)
                avisoReservaAte = android.os.SystemClock.elapsedRealtime() + 5_000   // sem isto o STATE_READY do canal novo apaga o aviso na hora
                mostrarAvisoBreve(getString(R.string.elv_reserva, c.nome, ok.nome), 5_000)
            }
            SemSinalFim.Destino.Sair -> finish()
            SemSinalFim.Destino.Ficar -> Unit
        }
    }, SemSinalFim.ESPERA_MS)
}
