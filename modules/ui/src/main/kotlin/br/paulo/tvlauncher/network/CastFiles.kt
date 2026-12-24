package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.cast.CastFileServer
import br.paulo.tvlauncher.cast.CastRelay
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.cast.CastSubtitle
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.player.IdiomaPlayer
import br.paulo.tvlauncher.player.LegendaAoLado
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.MidiaContas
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
    private val server = CastFileServer({ HomeLan.fromHome(it) }, hostFor = { HomeLan.ips().minOrNull() }, fetch = { url, headers, parent, use ->
        Http.call(Http.Request(url, headers = headers, userAgent = null, connectMs = 8_000, readMs = 20_000, useCaches = false,
            redirects = Http.Redirects.Checked(4) { CastRelay.allowedHop(url, it) }.comEndereco { de, ip -> CastRelay.allowedAddress(de, ip) }.comOrigem(parent))) { r ->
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

    /** A legenda ao lado de [f] já publicada, ou null (não é vídeo, não há, é grande demais, ilegível ou sem rede). */
    private fun legendaAoLado(f: File): CastSession.Subtitle? = runCatching {
        if (!ehVideo(f.name)) return@runCatching null
        val achada = CastSubtitle.escolher(LegendaAoLado.achar(f.name, f.parentFile?.list()?.toList().orEmpty()), IdiomaPlayer.idiomaDaTv())
            ?: return@runCatching null
        val arq = File(f.parentFile, achada.nome)
        if (!arq.isFile || arq.length() > CastSubtitle.MAX_BYTES) return@runCatching null
        publicarLegenda(achada, arq.readBytes())
    }.getOrNull()

    private fun ehVideo(nome: String) = CastPlan.contentTypeFor(CastPlan.extensionOf("x:/$nome"), live = false).startsWith("video/")

    /** Converte para WebVTT e publica como uma ficha (mesmo servidor, com CORS). Null sem rede. */
    private fun publicarLegenda(achada: LegendaAoLado.Achada, bytes: ByteArray): CastSession.Subtitle? {
        val vtt = CastSubtitle.toVtt(CastSubtitle.decode(bytes)).toByteArray(Charsets.UTF_8)
        val url = server.publish(achada.nome.substringBeforeLast('.') + ".vtt", "text/vtt", vtt.size.toLong()) { s ->
            java.io.ByteArrayInputStream(vtt).also { it.skip(s) }
        } ?: return null
        return CastSession.Subtitle(url, achada.idioma, achada.idioma ?: achada.nome)
    }

    /**
     * Arquivo de uma conta de pasta (SMB, FTP, SFTP, NFS, nuvem) ou do aparelho, pelo mesmo endereço que o VOD toca (`arq://`, `smb://`,
     * `file://`). Bloqueia (lista a pasta, lê a legenda): chamar fora da thread da tela. A pasta é aberta de novo a CADA pedido do
     * Chromecast (ele faz vários, com faixa de bytes, ao mesmo tempo) e fechada ao fim dele. Null = não dá (formato, sem rede, sem conta).
     */
    fun paraJobEndereco(ctx: android.content.Context, endereco: String, titulo: String?): CastSession.Job? {
        Pastas.lerUri(endereco)?.let { (id, caminho) ->
            val conta = MidiaArmazem.conta(ctx, id) ?: return null
            val nome = caminho.substringAfterLast('/'); val pasta = caminho.substringBeforeLast('/', "")
            if (!CastPlan.localFileOk(nome)) return null
            val tamanho = Pastas.abrir(conta).use { it.tamanho(caminho) }
            val job = paraJob(nome, tamanho, titulo) { s ->
                val p = Pastas.abrir(conta)
                val i = try { p.ler(caminho, s) } catch (e: Exception) { p.close(); throw e }
                object : java.io.FilterInputStream(i) { override fun close() { try { super.close() } finally { p.close() } } }
            } ?: return null
            val legenda = runCatching {
                if (!ehVideo(nome)) return@runCatching null
                Pastas.abrir(conta).use { p ->
                    val achada = CastSubtitle.escolher(LegendaAoLado.achar(nome, p.listar(pasta).filter { !it.pasta }.map { it.nome }), IdiomaPlayer.idiomaDaTv())
                        ?: return@use null
                    val cam = MidiaContas.juntar(pasta, achada.nome)
                    if (p.tamanho(cam) > CastSubtitle.MAX_BYTES) return@use null
                    publicarLegenda(achada, p.ler(cam, 0).use { it.readBytes() })
                }
            }.getOrNull()
            return job.copy(subtitle = legenda)
        }
        if (Pastas.arquivoLocalPermitido(endereco)) {
            val f = File(android.net.Uri.parse(endereco).path ?: return null)
            return paraJob(f, titulo)
        }
        return null
    }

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
