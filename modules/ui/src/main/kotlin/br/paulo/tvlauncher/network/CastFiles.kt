package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.cast.CastFileServer
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.cast.CastSession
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
    private val server = CastFileServer({ HomeLan.fromHome(it) }, hostFor = { HomeLan.ips().minOrNull() })

    /** [open] abre o arquivo a partir de um byte (a faixa que o Chromecast pede). Null se não há rede ou o tipo não vale. */
    fun paraJob(nome: String, tamanho: Long, titulo: String? = null, open: (Long) -> InputStream): CastSession.Job? {
        val tipo = CastPlan.contentTypeFor(CastPlan.extensionOf("x:/$nome"), live = false)
        val url = server.publish(nome, tipo, tamanho, open) ?: return null
        return (CastPlan.of(url, live = false, title = titulo ?: nome) as? CastPlan.Result.Ok)?.job
    }

    /** Atalho para arquivo comum (pendrive, pasta local). */
    fun paraJob(f: File, titulo: String? = null): CastSession.Job? =
        paraJob(f.name, f.length(), titulo) { s -> java.io.RandomAccessFile(f, "r").let { r -> r.seek(s); java.nio.channels.Channels.newInputStream(r.channel) } }

    fun fechar() = server.stop()
}
