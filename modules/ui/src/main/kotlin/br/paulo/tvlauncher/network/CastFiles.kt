package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.cast.CastFileServer
import br.paulo.tvlauncher.cast.CastRelay
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.cast.CastSubtitle
import br.paulo.tvlauncher.player.LegendaAoLado
import java.io.File
import java.io.InputStream

/**
 * Deixa o Chromecast buscar um arquivo que mora nesta TV (foto, vídeo, áudio de pendrive ou pasta da rede).
 * Porquê: o aparelho baixa a mídia sozinho por um endereço; arquivo local não tem. [CastCompat] recusa localhost com razão.
 * Para quê: a mesma "Transmitir" valer para o que não está na internet, sem abrir mais nada da TV.
 * Como: um [CastFileServer] único; só aceita conexão da mesma sub-rede de casa ([HomeLan.fromHome]); [paraJob] publica UM arquivo
 * e devolve o [CastSession.Job] com o endereço; [fechar] derruba a porta e as fichas (ao parar ou terminar a transmissão).
 * Liga com: [CastFlow.transmitirArquivo], [CastToTv.parar], [CastPlan] (tipo pelo nome do arquivo).
 */
object CastFiles {
    /** O repasse busca pelo cliente único ([Http.call]); salto de redirecionamento só para alvo permitido (nunca loopback). */
    private val server = CastFileServer({ HomeLan.fromHome(it) }, hostFor = { HomeLan.ips().minOrNull() }, fetch = { url, headers, use ->
        Http.call(Http.Request(url, headers = headers, userAgent = null, connectMs = 8_000, readMs = 20_000, useCaches = false,
            redirects = Http.Redirects.Checked(4) { CastRelay.allowedHop(url, it) })) { r ->
            use(object : CastRelay.Upstream {
                override val code = r.code
                override val url = r.url
                override fun header(name: String) = r.header(name)
                override fun stream() = r.stream()
            })
        }
    })

    /** [open] abre o arquivo a partir de um byte (a faixa que o Chromecast pede). Null se não há rede ou o tipo não vale. */
    fun paraJob(nome: String, tamanho: Long, titulo: String? = null, open: (Long) -> InputStream): CastSession.Job? {
        // Formato que o Chromecast não toca (mkv, avi...): recusa ANTES de publicar, senão a porta e a ficha ficavam abertas sem transmissão.
        if (!CastPlan.localFileOk(nome)) return null
        val tipo = CastPlan.contentTypeFor(CastPlan.extensionOf("x:/$nome"), live = false)
        val url = server.publish(nome, tipo, tamanho, open) ?: return null
        return (CastPlan.of(url, live = false, title = titulo ?: nome) as? CastPlan.Result.Ok)?.job
    }

    /**
     * Atalho para arquivo comum (pendrive, pasta local). Vídeo com legenda ao lado ("Filme.mp4" + "Filme.pt-BR.srt") leva a
     * legenda junto, convertida para WebVTT e servida como a própria mídia ([CastSubtitle]).
     */
    fun paraJob(f: File, titulo: String? = null): CastSession.Job? {
        val job = paraJob(f.name, f.length(), titulo) { s -> java.io.RandomAccessFile(f, "r").let { r -> r.seek(s); java.nio.channels.Channels.newInputStream(r.channel) } }
            ?: return null
        return job.copy(subtitle = legendaAoLado(f))
    }

    /** A legenda ao lado de [f] já publicada, ou null (não é vídeo, não há, é grande demais, ilegível, ASS/SSA ou sem rede). */
    private fun legendaAoLado(f: File): CastSession.Subtitle? = runCatching {
        if (!CastPlan.contentTypeFor(CastPlan.extensionOf("x:/${f.name}"), live = false).startsWith("video/")) return@runCatching null
        val achada = CastSubtitle.escolher(LegendaAoLado.achar(f.name, f.parentFile?.list()?.toList().orEmpty()), java.util.Locale.getDefault().language)
            ?: return@runCatching null
        val arq = File(f.parentFile, achada.nome)
        if (!arq.isFile || arq.length() > CastSubtitle.MAX_BYTES) return@runCatching null
        val bytes = CastSubtitle.toVtt(CastSubtitle.decode(arq.readBytes())).toByteArray(Charsets.UTF_8)
        val url = server.publish(achada.nome.substringBeforeLast('.') + ".vtt", "text/vtt", bytes.size.toLong()) { s ->
            java.io.ByteArrayInputStream(bytes).also { it.skip(s) }
        } ?: return@runCatching null
        CastSession.Subtitle(url, achada.idioma, achada.idioma ?: arq.name)
    }.getOrNull()

    /**
     * O mesmo [job] sem credencial no endereço: se o endereço leva usuário e senha de lista ([CastRelay.needsRelay]), o Chromecast
     * busca nesta TV um endereço curto e temporário e a TV repassa. Sem credencial devolve o próprio [job] (vai direto, sem dobrar o
     * Wi-Fi). Null = precisava repassar e não deu (sem rede da casa): quem chama NÃO deve mandar o endereço original.
     */
    fun semCredencial(job: CastSession.Job, userAgent: String? = null): CastSession.Job? {
        if (!CastRelay.needsRelay(job.url)) return job
        val url = server.publishRelay(job.url, userAgent) ?: return null
        return job.copy(url = url)
    }

    fun fechar() = server.stop()
}
