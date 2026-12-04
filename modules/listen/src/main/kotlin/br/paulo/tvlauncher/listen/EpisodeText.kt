package br.paulo.tvlauncher.listen

import android.content.Context
import br.paulo.tvlauncher.Http

/**
 * O que um episódio de podcast traz da rede além do som: capítulos em JSON, a transcrição do feed e o texto gerado na
 * nuvem pedaço por pedaço (refatoração G, 04/12/2026: saiu do OuvirServico sem mudar nada). Aqui só rede e regra; quem
 * escolhe a thread e mostra o resultado continua sendo o serviço.
 */
object EpisodeText {
    /** Endereço vindo do feed (de fora) que não resolve ou aponta para a rede da casa: não baixa. */
    fun blockedTarget(url: String): Boolean {
        val ips = runCatching { java.net.InetAddress.getAllByName(java.net.URL(url).host).toList() }.getOrNull()
        return ips.isNullOrEmpty() || ips.any { Radios.destinoDeFeedProibido(it) }
    }

    /** Capítulos do JSON do Podcasting 2.0 em [url]; vazio se não deu ou se o endereço é proibido. Bloqueia: fora da tela. */
    fun chapters(url: String): List<Capitulos.Capitulo> {
        if (blockedTarget(url)) return emptyList()
        return Capitulos.doJson(runCatching { Http.getText(url, maxBytes = 512 * 1024, followRedirects = false) }.getOrNull())
    }

    /** A transcrição que o próprio feed oferece ([tr]); vazio se não deu ou se o endereço é proibido. Bloqueia. */
    fun transcript(tr: PodcastFeed.Transcricao): List<Transcricao.Trecho> {
        if (blockedTarget(tr.url)) return emptyList()
        return Transcricao.ler(runCatching { Http.getText(tr.url, readMs = 15_000, maxBytes = 3 * 1024 * 1024, followRedirects = false) }.getOrNull(), tr.tipo)
    }

    /**
     * Gera o texto da fala na nuvem ([TranscricaoNuvem]) a partir de [posMs], pedaço por pedaço, guardando cada um.
     * [current] diz se o episódio ainda é o que toca (trocou: para); [onPiece] recebe o texto inteiro até aqui a cada
     * pedaço (na thread de fundo). Devolve o erro ("" = sem erro; "cota", "falhou"). Bloqueia: fora da tela.
     */
    fun generate(ctx: Context, feed: String, guid: String, audioUrl: String, durMs: Long, posMs: Long, language: String,
                 current: () -> Boolean, onPiece: (List<Transcricao.Trecho>) -> Unit): String {
        var erro = ""
        var g = TranscricaoNuvem.carregar(ctx, feed, guid)
        // Servidor do podcast que não responde lançava aqui e "gerando" ficava para sempre (revisor 26/11).
        val total = g?.total?.takeIf { it > 0 } ?: runCatching { TranscricaoNuvem.tamanho(audioUrl) }.getOrDefault(-1L)
        if (total <= 0 || durMs <= 0) return "falhou"
        var feitos = g?.feitos.orEmpty()
        var trechos = g?.trechos.orEmpty()
        for (i in TranscricaoNuvem.ordem(total, TranscricaoNuvem.byteDe(posMs, total, durMs))) {
            if (!current()) break
            if (i in feitos) continue
            val de = i * TranscricaoNuvem.PEDACO
            val ate = minOf(total - 1, de + TranscricaoNuvem.PEDACO - 1)
            val bytes = runCatching { TranscricaoNuvem.baixar(audioUrl, de, ate) }.getOrNull()
            if (bytes == null) { erro = "falhou"; break }
            val ini = TranscricaoNuvem.msDe(de, total, durMs)
            val seg = (TranscricaoNuvem.msDe(ate + 1, total, durMs) - ini) / 1000f
            val resp = try { TranscricaoNuvem.transcrever(ctx, bytes, seg, language) }
                catch (x: TranscricaoNuvem.SemCota) { erro = "cota"; break }
                catch (x: Exception) { null }
            if (resp == null) { erro = "falhou"; break }
            trechos = Transcricao.unir(trechos, TranscricaoNuvem.ler(resp, ini))
            feitos = feitos + i
            g = TranscricaoNuvem.Guardado(trechos, feitos, total)
            TranscricaoNuvem.gravar(ctx, feed, guid, g)
            onPiece(trechos)
        }
        return erro
    }
}
