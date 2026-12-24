package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.Placar
import br.paulo.tvlauncher.resources.R
import android.view.View
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

// O ouvinte do ExoPlayer da TV ao vivo (estado, primeiro quadro, tamanho do vídeo e erros), tirado do PlayerActivity.kt
// sem mudar nada do que faz: é criado uma vez, no mesmo campo `ouvinte` da tela de antes.

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal fun PlayerActivity.ouvinteDoPlayer(): Player.Listener = object : Player.Listener {
    /**
     * O ExoPlayer parou sozinho: fone caiu (HeadphonesRules) ou outro app tomou o som de vez. Entra na pausa do ao
     * vivo, como a tecla: o selo aparece, play/pause continua de onde parou e a memória solta no teto (revisão do #770).
     */
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Programa de volta (arquivo): a pausa comum do ExoPlayer basta, e a retomada dele não passa pela pausa ao
        // vivo (o pausaEstourou pararia o programa em até 2 min; revisão do #773). Mesmo filtro da tecla (teclaPausa).
        if (playWhenReady || pausa.pausado || arquivo != null) return
        if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY &&
            reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) return
        val p = player ?: return
        tela.removeCallbacks(pausaEstourou)
        tela.postDelayed(pausaEstourou, pausa.pausar(p))
        mostrarInfo()
    }
    override fun onPlaybackStateChanged(estado: Int) {
        player?.let { tunel.onState(it, estado) }
        when (estado) {
            Player.STATE_READY -> {
                tentativas = 0; recusaTentada.clear(); if (android.os.SystemClock.elapsedRealtime() >= avisoReservaAte) { LiveAnnounce.ready(aviso, getString(R.string.anuncio_pronto)); esconderAviso() }
                tela.removeCallbacks(travadaLonga)
                jaTocou = true
                if (arquivo == null && !deGravacao) ultimoQueToca = atual
                // Por último: se a travada fizer descer de qualidade, o tocar() novo zera o jaTocou de novo.
                if (travouEm > 0) { val dur = android.os.SystemClock.elapsedRealtime() - travouEm; travouEm = 0L; travou(dur) }
            }
            Player.STATE_BUFFERING -> {
                if (aviso.visibility != View.VISIBLE) tela.postDelayed(avisoCarregando, 1_500)
                // Já estava tocando e parou para carregar: é uma travada (conta para baixar a qualidade).
                if (jaTocou && travouEm == 0L && !pausa.ativa && arquivo == null && !deGravacao) {
                    travouEm = android.os.SystemClock.elapsedRealtime()
                    tela.postDelayed(travadaLonga, QualidadeAuto.TRAVADA_LONGA_MS)
                }
            }
            Player.STATE_ENDED -> if (arquivo != null) fimDoArquivo()
            else -> {}
        }
    }

    override fun onRenderedFirstFrame() {
        // Placar (elevação 5.1 e 20.4): só o ao vivo conta (o passado do TV de volta é outra conversa com o servidor).
        if (arquivo != null) { cronCanal.cancelar(); return }
        val ms = cronCanal.primeiroQuadro(atual?.id, android.os.SystemClock.elapsedRealtime()) ?: return
        MedidasTv.anotar(this@ouvinteDoPlayer, Placar.Chave.CANAL, ms)
        if (!PlayerActivity.instalacaoConferida) { PlayerActivity.instalacaoConferida = true; MedidasTv.primeiroCanalTocou(this@ouvinteDoPlayer) }
    }

    override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
        tamanhoVideo = v
        // A resolução que chegou de verdade: o "4K" do nome pode ser 1080 (ou o "SD", 720). Fica lembrada.
        val t = tocando
        if (t != null && arquivo == null && !deGravacao && familias.variantes.containsKey(t.id)) QualidadeAuto.nivelPelaAltura(v.height)?.let { n ->
            nivelTocando = n
            val app = applicationContext; val url = t.url
            gravar { QualidadeTv.definirReal(app, url, n) }
        }
        PlayerImagem.aplicar(video, modoImagem, v.width, v.height, v.pixelWidthHeightRatio)
    }

    override fun onPlayerError(erro: PlaybackException) {
        val p = player ?: return
        if (tunel.onError(p, erro.errorCode, erro.errorCodeName)) return   // era o túnel: já seguiu no modo comum
        // Ficou para trás na janela ao vivo (rede engasgou): pula para o "agora" sem incomodar ninguém.
        if (erro.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            if (!pausa.ativa && arquivo == null && travou(QualidadeAuto.TRAVADA_LONGA_MS)) return   // a rede não acompanha: desceu
            if (pausa.ativa) { pausa.descartar(); p.playWhenReady = true; mostrarAvisoBreve(getString(R.string.pausa_voltou)) }   // perdeu o atraso
            p.seekToDefaultPosition(); p.prepare(); return
        }
        val c = atual ?: return
        // O .m3u8 chegou mas não é playlist (o proxy manda MPEG-TS direto): lembra o servidor e toca de novo como TS.
        val aberto = FormatoAoVivo.aplicar(this@ouvinteDoPlayer, tocando?.url ?: c.url)
        if (arquivo == null && !deGravacao && PlayerEngine.isHls(aberto) &&
            FormatoAoVivo.cabecalhoNaoEHls(erro) && !FormatoAoVivo.tsDireto(this@ouvinteDoPlayer, aberto) && tsTentado.add(c.id + "|ts")) {
            FormatoAoVivo.lembrarTsDireto(this@ouvinteDoPlayer, aberto)
            tocar(c, aberto)
            return
        }
        // Aberto como TS e nenhum extrator leu: o servidor entrega playlist (ou lixo), não TS. Desfaz a anotação e volta
        // ao .m3u8, uma vez por canal (Sala, 08/12/2026: a anotação errada deixava o servidor inteiro sem sinal).
        if (arquivo == null && !deGravacao && PlayerEngine.isHls(aberto) && FormatoAoVivo.extratorNaoLe(erro) &&
            FormatoAoVivo.tsDireto(this@ouvinteDoPlayer, aberto) && tsTentado.add(c.id + "|hls")) {
            FormatoAoVivo.esquecerTsDireto(this@ouvinteDoPlayer, aberto)
            tocar(c, aberto)
            return
        }
        // TV de volta: o servidor recusou o programa, ou mandou outra coisa, neste formato. Pede no outro (.ts <-> .m3u8), na
        // hora só uma vez por programa; se o outro também falhar, as novas tentativas de sempre vão alternando.
        val passado = arquivo
        if (passado != null && !deGravacao && (LiveRecusa.recusaFormato(VodLoadPolicy.httpStatus(erro)) ||
                FormatoAoVivo.cabecalhoNaoEHls(erro) || FormatoAoVivo.extratorNaoLe(erro))) {
            arquivoHls = arquivoHls != true
            if (hlsTentado.add(c.id + "|" + passado.inicio)) { tocarArquivo(passado, p.currentPosition); return }
        }
        // Provedor que recusa o .ts (403, ou 405) mas atende o .m3u8 (Sala, 07/12): troca de formato, uma vez por canal, e
        // anota o servidor para os outros canais já abrirem em HLS. É outro endereço, não um pedido repetido.
        if (arquivo == null && !deGravacao && LiveRecusa.recusaFormato(VodLoadPolicy.httpStatus(erro))) {
            val hls = FormatoAoVivo.paraHls(aberto)
            if (hls != null && hlsTentado.add(c.id)) {
                FormatoAoVivo.lembrarHls(this@ouvinteDoPlayer, c.url)
                tocar(c, hls)
                return
            }
        }
        // O provedor recusou (401/403/512): pedir de novo logo agrava o bloqueio. Para, libera a conexão e tenta UMA vez
        // depois de 60 s; a segunda recusa encerra com o aviso. Sem variantes nem reserva (é a mesma conta).
        if (arquivo == null && !deGravacao && LiveRecusa.recusa(VodLoadPolicy.httpStatus(erro))) {
            p.stop()
            recarregarGuiaSeVelho()   // endereço com token que venceu: se a lista está vencida, busca a nova
            if (LiveRecusa.tentarDeNovo(c.id, recusaTentada)) {
                mostrarAviso(getString(R.string.player_tentando, c.numero))
                agendarNovaTentativa(LiveRecusa.ESPERA_MS) { if (atual?.id == c.id && arquivo == null) { tentadas.clear(); tocar(variante(comoNaLista(c))) } }
            } else {
                cronCanal.cancelar()
                mostrarAviso(getString(R.string.player_sem_sinal, c.numero))
                avisarFalha(c, erro)
                explicarSemSinal(c)
                depoisDoSemSinal(c)
            }
            return
        }
        // Mesmo canal em outra variante: tenta a próxima antes de esperar (o "4K" fora do ar não deixa sem canal).
        if (arquivo == null && !deGravacao) {
            tocando?.let { tentadas += it.url }
            val outra = variante(c, tentadas)
            if (outra.url !in tentadas) { tocar(outra); return }
        }
        if (tentativas < 3) {
            tentativas++
            mostrarAviso(getString(R.string.player_tentando, c.numero))
            val prog = arquivo
            agendarNovaTentativa(2_000L shl (tentativas - 1)) {   // 2, 4, 8 s
                if (atual?.id != c.id || arquivo !== prog) return@agendarNovaTentativa
                if (prog != null) tocarArquivo(prog, p.currentPosition) else { tentadas.clear(); tocar(variante(comoNaLista(c))) }
            }
        } else if (trocarPorReserva(c)) {
            return
        } else {
            cronCanal.cancelar()
            mostrarAviso(getString(R.string.player_sem_sinal, c.numero))
            avisarFalha(c, erro)
            explicarSemSinal(c)
            depoisDoSemSinal(c)
        }
    }
}
