package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_TITULO
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_URL
import br.paulo.tvlauncher.network.CastFiles
import br.paulo.tvlauncher.network.CastFlow
import br.paulo.tvlauncher.network.CastToTv
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.resources.R

/**
 * "Transmitir para a TV" no VOD, para o arquivo que mora numa pasta da rede, nuvem ou pendrive.
 * Porquê: só o ao vivo e as fotos/vídeos do descanso iam para outra TV; o filme da pasta de rede da casa não tinha caminho.
 * Para quê: o filme que toca aqui segue no Chromecast do quarto, no mesmo ponto, com a legenda que está ao lado dele.
 * Como: [CastFiles.paraJobEndereco] publica o arquivo pelo servidor da TV; [CastFlow] procura os aparelhos, envia e devolve o som aqui
 * se falhar ou parar. Filme dos serviços (Plex, Xtream...) fica de fora: o Chromecast não alcançaria o endereço com credencial.
 * Liga com: [menuMais] (a linha do menu), [CastFiles], [CastFlow], [CastToTv].
 */
internal fun VodActivity.podeTransmitir(): Boolean {
    val u = intent.getStringExtra(EXTRA_URL) ?: return false
    return Pastas.lerUri(u) != null || Pastas.arquivoLocalPermitido(u)
}

internal fun VodActivity.transmitirParaTv() {
    val u = intent.getStringExtra(EXTRA_URL) ?: return
    val titulo = intent.getStringExtra(EXTRA_TITULO)?.substringBefore(" · ")
    val voltar = { player?.playWhenReady = true; Unit }
    // Some sozinho, como na TV ao vivo: o aviso comum só sai quando o vídeo volta a ficar pronto, e aqui ele já está
    // (tocando ou pausado). "Procurando…" ou "Não achei TV" ficava em cima do filme até o fim (24/12/2026).
    val aviso = { t: String -> avisoBreve(t, 6_000) }
    if (CastToTv.transmitindo) { CastFlow.parar(this, aviso, voltar); return }
    val posicao = player?.currentPosition ?: 0L
    aviso(getString(R.string.cast_buscando))
    Fundo.rodar("cast-vod") {
        val job = runCatching { CastFiles.paraJobEndereco(this, u, titulo) }.getOrNull()?.let { j ->
            if (posicao > 5_000) j.copy(startSeconds = posicao / 1000.0) else j
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (job == null) aviso(getString(R.string.cast_nao_da))
            else CastFlow.transmitir(this, job, aviso, { player?.playWhenReady = false }, voltar)
        }
    }
}
