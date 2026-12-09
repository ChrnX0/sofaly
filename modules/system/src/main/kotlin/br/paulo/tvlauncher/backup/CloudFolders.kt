package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.panel.PastaArquivos
import br.paulo.tvlauncher.player.ContaMidia
import java.io.IOException
import java.io.InputStream
import org.json.JSONObject

// As pastas de nuvem (OneDrive, Dropbox, Box, Google Drive) que a tela "Na rede" e o player usam; a parte de
// endereços, JSON, login e rede fica em Nuvem.kt (Refatoração G, fase 5).

/** OneDrive como pasta (Microsoft Graph). */
class PastaOneDrive(private val c: ContaMidia) : PastaArquivos {
    private var ultimo: Triple<String, Long, String>? = null   // caminho, tamanho, link de download
    private var quando = 0L   // o link do Graph vale ~1 h: depois de pausa longa, pega outro

    override fun listar(caminho: String): List<PastaArquivos.Item> {
        val itens = ArrayList<PastaArquivos.Item>()
        var url: String? = Nuvem.graphFilhos(caminho)
        var paginas = 0
        while (url != null && paginas++ < 40) {
            val (lote, prox) = Nuvem.lerFilhosGraph(Nuvem.conferir(Nuvem.get(url, Nuvem.acesso(c))))
            itens += lote; url = prox
        }
        return itens
    }

    private fun item(caminho: String, novo: Boolean = false): Triple<String, Long, String> {
        if (!novo) ultimo?.let { if (it.first == caminho && Nuvem.linkVale(quando, Nuvem.LINK_GRAPH_MS)) return it }
        val (tamanho, link) = Nuvem.lerArquivoGraph(Nuvem.conferir(Nuvem.get(Nuvem.graphItem(caminho), Nuvem.acesso(c))))
        quando = System.currentTimeMillis()
        return Triple(caminho, tamanho, link).also { ultimo = it }
    }

    override fun tamanho(caminho: String) = item(caminho).second
    override fun ler(caminho: String, posicao: Long): InputStream =
        Nuvem.comLinkNovo({ Nuvem.abrirLink(item(caminho).third, posicao) }) { Nuvem.abrirLink(item(caminho, novo = true).third, posicao) }
    override fun close() {}
}

/** Dropbox como pasta (API v2). */
class PastaDropbox(private val c: ContaMidia) : PastaArquivos {
    private var ultimo: Triple<String, Long, String>? = null
    private var quando = 0L   // o link temporário vale 4 h

    override fun listar(caminho: String): List<PastaArquivos.Item> {
        val itens = ArrayList<PastaArquivos.Item>()
        var r = Nuvem.lerListaDropbox(Nuvem.conferir(Nuvem.postarJson("${Nuvem.DBX_API}/2/files/list_folder", Nuvem.acesso(c),
            JSONObject().put("path", Nuvem.caminhoDropbox(caminho)).put("limit", 2000).toString())))
        itens += r.first
        var paginas = 0
        while (r.third && r.second != null && paginas++ < 40) {
            r = Nuvem.lerListaDropbox(Nuvem.conferir(Nuvem.postarJson("${Nuvem.DBX_API}/2/files/list_folder/continue", Nuvem.acesso(c),
                JSONObject().put("cursor", r.second).toString())))
            itens += r.first
        }
        return itens
    }

    /** Um pedido só dá o tamanho e um link de 4 horas que aceita Range (o player pula no vídeo sem baixar tudo). */
    private fun item(caminho: String, novo: Boolean = false): Triple<String, Long, String> {
        if (!novo) ultimo?.let { if (it.first == caminho && Nuvem.linkVale(quando, Nuvem.LINK_DROPBOX_MS)) return it }
        val (tamanho, link) = Nuvem.lerArquivoDropbox(Nuvem.conferir(Nuvem.postarJson("${Nuvem.DBX_API}/2/files/get_temporary_link", Nuvem.acesso(c),
            JSONObject().put("path", Nuvem.caminhoDropbox(caminho)).toString())))
        quando = System.currentTimeMillis()
        return Triple(caminho, tamanho, link).also { ultimo = it }
    }

    override fun tamanho(caminho: String) = item(caminho).second
    override fun ler(caminho: String, posicao: Long): InputStream =
        Nuvem.comLinkNovo({ Nuvem.abrirLink(item(caminho).third, posicao) }) { Nuvem.abrirLink(item(caminho, novo = true).third, posicao) }
    override fun close() {}
}

/**
 * Pasta de quem anda por id, não por caminho (Box e Google Drive): os caminhos viram ids pelo que já foi listado (ou
 * andando da raiz). [raiz] é o id da raiz ("0" no Box, "root" no Drive).
 */
abstract class PastaPorId(raiz: String) : PastaArquivos {
    private val ids = HashMap<String, Pair<String, Long>>().apply { put("", raiz to 0L) }   // caminho -> (id, tamanho)

    protected abstract fun filhos(idPasta: String): List<Nuvem.ItemComId>
    protected abstract fun abrir(idArquivo: String, posicao: Long): InputStream

    private fun normal(caminho: String) = caminho.split('/').filter { it.isNotEmpty() }.joinToString("/")

    private fun guardar(pai: String, lista: List<Nuvem.ItemComId>) =
        lista.forEach { f -> ids[if (pai.isEmpty()) f.item.nome else "$pai/${f.item.nome}"] = f.id to f.item.tamanho }

    protected fun id(caminho: String): Pair<String, Long> = synchronized(ids) {
        val n = normal(caminho)
        ids[n]?.let { return it }
        val pai = n.substringBeforeLast('/', "")
        guardar(pai, filhos(id(pai).first))
        ids[n] ?: throw IOException("BAD_NETWORK_NAME")
    }

    override fun listar(caminho: String): List<PastaArquivos.Item> {
        val n = normal(caminho)
        val lista = filhos(id(n).first)
        synchronized(ids) { guardar(n, lista) }
        return lista.map { it.item }
    }

    override fun tamanho(caminho: String) = id(caminho).second
    override fun ler(caminho: String, posicao: Long): InputStream = abrir(id(caminho).first, posicao)
    override fun close() {}
}

/** Box como pasta (API 2.0). */
class PastaBox(private val c: ContaMidia) : PastaPorId("0") {
    private var ultimo: Triple<String, String, Long>? = null   // id, link, quando pegou (o link vale ~15 min)

    override fun filhos(idPasta: String): List<Nuvem.ItemComId> {
        val itens = ArrayList<Nuvem.ItemComId>()
        var paginas = 0
        while (paginas++ < 40) {
            val (lote, total) = Nuvem.lerListaBox(Nuvem.conferir(Nuvem.get(Nuvem.boxItens(idPasta, itens.size), Nuvem.acesso(c))))
            itens += lote
            if (lote.isEmpty() || itens.size >= total) break
        }
        return itens
    }

    override fun abrir(idArquivo: String, posicao: Long): InputStream {
        val agora = System.currentTimeMillis()
        fun novo() = Nuvem.linkBox(idArquivo, Nuvem.acesso(c)).also { ultimo = Triple(idArquivo, it, System.currentTimeMillis()) }
        val link = ultimo?.takeIf { it.first == idArquivo && ClockAge.of(it.third, agora) < 10 * 60_000 }?.second ?: novo()
        return Nuvem.comLinkNovo({ Nuvem.abrirLink(link, posicao) }) { Nuvem.abrirLink(novo(), posicao) }
    }
}

/** Google Drive como pasta (API v3, drive.readonly). O arquivo vem do próprio Drive, com o token e Range. */
class PastaDrive(private val c: ContaMidia) : PastaPorId("root") {
    override fun filhos(idPasta: String): List<Nuvem.ItemComId> {
        val itens = ArrayList<Nuvem.ItemComId>()
        var pagina: String? = null
        var n = 0
        do {
            val (lote, prox) = Nuvem.lerListaDrive(Nuvem.conferir(Nuvem.get(Nuvem.driveFilhos(idPasta, pagina), Nuvem.acesso(c))))
            itens += lote; pagina = prox
        } while (pagina != null && n++ < 40)
        return itens
    }

    override fun abrir(idArquivo: String, posicao: Long): InputStream =
        Nuvem.abrirLink(Nuvem.driveConteudo(idArquivo), posicao, Nuvem.acesso(c))
}
