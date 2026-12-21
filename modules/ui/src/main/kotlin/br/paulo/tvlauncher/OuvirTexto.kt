package br.paulo.tvlauncher

import br.paulo.tvlauncher.OuvirServico.EpisodioTocando
import br.paulo.tvlauncher.listen.Capitulos
import br.paulo.tvlauncher.listen.EpisodeText
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.listen.Transcricao
import br.paulo.tvlauncher.listen.TranscricaoNuvem
import br.paulo.tvlauncher.resources.R

// Do OuvirServico, sem mudar nada (refatoração G, fase 5): capítulos, o texto da fala (do feed ou gerado na nuvem) e o
// resumo da Sofy do episódio tocando. O estado (texto, textoGerando, resumo, lacosTexto...) continua no serviço.

/** Capítulos: os do feed (Podlove) na hora; os do JSON (Podcasting 2.0) baixados fora da thread da tela. */
internal fun OuvirServico.carregarCapitulos(e: EpisodioTocando) {
    val campo = e.ep.capitulos
    capitulos = Capitulos.doCampo(campo)
    if (!Capitulos.precisaBaixar(campo)) return
    val guid = e.ep.guid
    Fundo.rodar("capitulos") {
        // O endereço vem do feed (de fora): apontando para a própria rede da casa, não baixa (EpisodeText).
        val c = EpisodeText.chapters(campo)
        ui.post { if (episodio?.ep?.guid == guid && c.isNotEmpty()) { capitulos = c; publicar() } }
    }
}

/** Baixa a transcrição que o próprio feed oferece (a melhor para sincronizar), fora da thread da tela. */
internal fun OuvirServico.carregarTexto(e: EpisodioTocando) {
    texto = emptyList(); textoGerado = false
    val tr = Transcricao.escolher(e.ep.transcricoes) ?: run {
        // Sem texto no feed: o que já foi gerado na nuvem antes (fica guardado; o mesmo episódio nunca vai de novo).
        val guid = e.ep.guid
        Fundo.rodar("transcricao-guardada") {
            val g = TranscricaoNuvem.carregar(this, e.feed, guid)
            if (g != null) ui.post { if (episodio?.ep?.guid == guid) { texto = g.trechos; textoGerado = true; publicar() } }
        }
        return
    }
    val guid = e.ep.guid
    textoCarregando = true
    Fundo.rodar("transcricao") {
        val l = EpisodeText.transcript(tr)
        ui.post { if (episodio?.ep?.guid == guid) { texto = l; textoCarregando = false; publicar() } }
    }
}

/** Dá para pedir o texto à nuvem neste episódio (MP3, sem texto no feed)? */
internal fun OuvirServico.podeGerarTexto(): Boolean {
    val e = episodio ?: return false
    return Transcricao.escolher(e.ep.transcricoes) == null && TranscricaoNuvem.podeGerar(e.ep)
}

/**
 * Gera o texto da fala na nuvem ([TranscricaoNuvem]), a partir de onde está tocando, pedaço por pedaço: cada pedaço
 * que volta já aparece na tela. Para sozinho ao trocar de episódio, ao acabar a cota do dia ou num erro.
 */
internal fun OuvirServico.gerarTexto() {
    val e = episodio ?: return
    if (textoGerando || !podeGerarTexto()) return
    textoGerando = true; textoErro = ""; publicar()
    val app = applicationContext
    val guid = e.ep.guid
    val chave = Podcasts.chave(e.feed, guid)
    // O laço deste episódio ainda roda (A → B → A no meio de um pedaço): ele segue e mostra o texto daqui.
    if (!lacosTexto.add(chave)) return
    val dur = duracaoMs.takeIf { it > 0 } ?: (e.ep.duracaoS * 1000L)
    val pos = posicaoMs
    val idioma = java.util.Locale.getDefault().language
    Fundo.rodar("transcricao-nuvem") {
        var erro = ""
        try {
            erro = EpisodeText.generate(app, e.feed, guid, e.ep.url, dur, pos, idioma, current = { episodio?.ep?.guid == guid }) { agora ->
                ui.post { if (episodio?.ep?.guid == guid) { texto = agora; textoGerado = true; publicar() } }
            }
        } finally {
            val fim = erro
            ui.post {
                lacosTexto.remove(chave)
                if (episodio?.ep?.guid == guid) {
                    textoGerando = false; textoErro = fim; publicar()
                    // A falha dizia nada: o palco fechava e o botão voltava a "gerar" (revisor 26/11).
                    if (fim == "falhou") TvNotice.quick(app, app.getString(R.string.tx_titulo), app.getString(R.string.tx_falhou_det), 6)
                }
            }
        }
    }
}

/** Pede o resumo e as propagandas do texto que já existe; [aoTerminar] na thread da tela ("cota" = acabou a de hoje). */
internal fun OuvirServico.pedirResumo(aoTerminar: (erro: String) -> Unit) {
    val e = episodio ?: return
    if (resumo.isNotEmpty()) { aoTerminar(""); return }
    if (resumindo || texto.isEmpty()) return
    resumindo = true
    val l = texto; val guid = e.ep.guid
    val idioma = java.util.Locale.getDefault().language
    Fundo.rodar("resumo-sofy") {
        var erro = ""
        val r = try { TranscricaoNuvem.resumir(e.ep.titulo, l, idioma) } catch (x: TranscricaoNuvem.SemCota) { erro = "cota"; null } catch (x: Exception) { null }
        ui.post {
            resumindo = false
            if (episodio?.ep?.guid != guid) return@post
            if (r != null && r.first.isNotEmpty()) { resumo = r.first; propagandas = r.second } else if (erro.isEmpty()) erro = "falhou"
            aoTerminar(erro)
        }
    }
}
