package br.paulo.tvlauncher

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import br.paulo.tvlauncher.listen.AtrasoRadio
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.player.PlayerEngine

// Do OuvirServico, sem mudar nada (refatoração G, fase 5): "voltar 30 s na rádio" (21/11/2026). A gravação da rádio
// numa fita ([AtrasoRadio]) e o player lendo dela; o estado (gravador, leitor, atrasado) continua no serviço.

internal fun OuvirServico.taxaRadio(): Long = AtrasoRadio.taxa(radio?.bitrate ?: 0, gravador?.medidoBps ?: 0)

/** O byte da fita que está SAINDO no som agora (o player lê adiantado; a posição dele diz o que já tocou). */
internal fun OuvirServico.tocandoNaFita(): Long {
    val p = player ?: return 0
    val tocados = p.currentPosition.coerceAtLeast(0) * taxaRadio() / 1000
    // Com os saltos da leitura (pausa maior que a fita retoma do mais velho): o leitor sabe onde cada um caiu.
    return leitor?.naFita(tocados) ?: (inicioLeitor + tocados)
}

internal fun OuvirServico.direto(r: Radios.Radio) =
    DefaultMediaSourceFactory(PlayerEngine.data(this, userAgent = Http.USER_AGENT)).createMediaSource(PlayerEngine.item(r.url).build())

/** Começa a gravação da rádio [r] e põe o player para ler a fita desde o começo (= o ao vivo). */
internal fun OuvirServico.ligarFita(p: ExoPlayer, r: Radios.Radio) {
    pararGravador()
    val g = AtrasoRadio.Gravador(r.url, AtrasoRadio.armazem(this, AtrasoRadio.taxa(r.bitrate, 0))) { ui.post { publicar() } }
    gravador = g; g.comecar()
    lerDaFita(p, g, 0); atrasado = false
    ui.removeCallbacks(vigiaTitulo); ui.postDelayed(vigiaTitulo, 2_000)
}

/** Reconecta a rádio que caiu: fita nova (a velha parou de crescer) ou o endereço direto. */
internal fun OuvirServico.reconectar(p: ExoPlayer) {
    val r = radio ?: return
    p.stop()
    if (usarFita) ligarFita(p, r)
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal fun OuvirServico.lerDaFita(p: ExoPlayer, g: AtrasoRadio.Gravador, de: Long) {
    val l = AtrasoRadio.Leitor(g.anel, de)
    leitor = l; inicioLeitor = de
    p.setMediaSource(androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory { l }
        .createMediaSource(androidx.media3.common.MediaItem.fromUri("sofaly://radio-atraso")))
}

/** Volta [AtrasoRadio.PASSO_S] segundos na fita. */
fun OuvirServico.voltarRadio() {
    val g = gravador ?: return; val p = player ?: return
    if (!podeVoltar) return
    val de = AtrasoRadio.destino(tocandoNaFita(), AtrasoRadio.PASSO_S, taxaRadio(), g.anel.maisVelho)
    lerDaFita(p, g, de); atrasado = true
    p.prepare(); p.playWhenReady = true
    publicar()
}

/** De volta ao ao vivo: lê da ponta da fita (3 s antes, para o player ter de onde começar). */
fun OuvirServico.aoVivo() {
    val g = gravador ?: return; val p = player ?: return
    if (!atrasado) return
    lerDaFita(p, g, maxOf(g.anel.maisVelho, g.anel.escrito - 3 * taxaRadio())); atrasado = false
    p.prepare(); p.playWhenReady = true
    publicar()
}

internal fun OuvirServico.pararGravador() { ui.removeCallbacks(vigiaTitulo); gravador?.parar(); gravador = null; leitor = null; atrasado = false }
