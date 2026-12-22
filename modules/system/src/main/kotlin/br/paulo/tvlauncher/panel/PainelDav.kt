package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.redactSecrets
import br.paulo.tvlauncher.HttpDate
import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

/**
 * A TV como UNIDADE DE REDE (14/11/2026, pedido do dono: "aparecer no explorador de arquivos do Windows como uma
 * unidade"). Um servidor WebDAV dentro do painel web, na porta https de casa (8444) e com o mesmo certificado:
 *   Windows: Este Computador › Mapear unidade de rede › https://<tv>:8444/dav/
 *   Mac: Finder › Ir › Conectar ao Servidor › https://<tv>:8444/dav/
 *   Linux: davs://<tv>:8444/dav/ no gerenciador de arquivos
 *   Android: apps de arquivos com WebDAV (ex.: Solid Explorer, CX, Material Files)
 * Usuário: qualquer um ("tv"). Senha: o PIN do painel, com o MESMO bloqueio crescente (PainelWeb.conferirSenhaDav).
 *
 * Quais pastas: as mesmas da aba Arquivos do painel (a memória interna, sem a pasta Android), pelas mesmas barreiras
 * de caminho (PainelArquivos.resolver: sem "..", links não saem da raiz). A lógica pura (caminhos, XML, chunked) está
 * em DavLogica.kt, com testes; o servidor inteiro roda também no teste JVM (DavServidorTest), numa pasta temporária.
 *
 * Só em https (a senha vai no cabeçalho, em Base64, que não é cifra) e só com a chave "Unidade de rede" ligada
 * (desligada por padrão; Configurações › Acesso remoto, ou a aba Configurações do painel).
 */
object PainelDav {
    private const val LIMITE_XML = 64 * 1024   // PROPFIND, PROPPATCH e LOCK mandam XML pequeno
    /** PROPPATCH e LOCK: as regex do DavLogica são quadráticas no pior caso (64 KB de "<a><a>..." = 6 s no PC). */
    internal const val LIMITE_XML_REGEX = 8 * 1024
    /** Prazo total do corpo XML chunked (o Content-Length já tem o dele no PainelHttp). */
    private const val PRAZO_XML_MS = 30_000L
    internal const val LOCK_SEGUNDOS = 3600

    /**
     * A resposta nunca roda nada no endereço do painel: "sandbox" põe o que for aberto no navegador numa origem à parte,
     * sem cookie nem script (um .html enviado para a TV não consegue mexer no painel).
     */
    private const val CSP = "sandbox; default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'"
    internal val CABECALHOS = mapOf("Content-Security-Policy" to CSP, "DAV" to "1, 2", "MS-Author-Via" to "DAV")

    /** A chave está ligada (e o painel no ar, que é de onde vem a porta e o PIN)? */
    fun ligado(ctx: Context): Boolean = PainelArmazem.unidadeRede(ctx) && PainelArmazem.podeLigar(ctx)

    /** Este pedido é nosso? O caminho /dav, ou OPTIONS/PROPFIND na raiz (o Windows sonda a raiz do servidor antes). */
    fun meu(req: Requisicao): Boolean = DavLogica.ehDav(req.caminho) ||
        (req.caminho == "/" && (req.metodo == "OPTIONS" || req.metodo == "PROPFIND"))

    /**
     * O que o servidor precisa do Android, separado para o teste JVM (DavServidorTest) rodar o servidor de verdade
     * numa pasta temporária: acesso à memória, o diário da TV e o aviso à galeria.
     */
    interface Ambiente {
        fun acesso(): Boolean
        fun registrar(ip: String, acao: String)
        fun avisar(f: File)
        /** O atalho "Abrir o painel da TV.url" (PanelShortcut), só leitura, na raiz; null = sem atalho. */
        fun atalho(): File? = null
    }

    /** O ambiente de verdade, na TV. */
    fun ambiente(app: Context): Ambiente = object : Ambiente {
        override fun acesso() = PainelArquivos.garantirAcesso(app)
        override fun registrar(ip: String, acao: String) = PainelArmazem.registrar(app, ip, acao, "ok")
        override fun avisar(f: File) = PainelArquivos.avisarGaleria(app, f)
        override fun atalho(): File? = PanelShortcut.file(app)
    }

    /** Recusa da senha: código HTTP e texto. */
    class Recusa(val codigo: Int, val texto: String, val extras: Map<String, String> = emptyMap())

    /**
     * Atende um pedido do WebDAV inteiro e escreve a resposta em [saida]. [entrada] é a conexão (o corpo ainda está nela).
     * [hostOk]: o Host é um nome nosso (mesma regra do painel, barra DNS rebinding). [conferir] confere o cabeçalho
     * Authorization e devolve null (ok) ou a recusa.
     */
    fun atender(amb: Ambiente, req: Requisicao, entrada: InputStream, saida: OutputStream, ip: String,
                hostOk: Boolean, conferir: (String?) -> Recusa?) {
        if (!hostOk) return texto(saida, req, 421, "nome desconhecido")
        // Um site de fora aberto no navegador não fala com a unidade: PUT/DELETE/PROPFIND de outra origem já exigem
        // CORS (que não damos); um Origin estranho aqui é recusado de qualquer jeito.
        val origem = req.cabecalho("origin")
        if (origem != null && !ChecagensPainel.origemPermitida(origem, req.cabecalho("host"))) return texto(saida, req, 403, "pedido de fora")
        // OPTIONS sem senha: o Windows e o Finder perguntam "você fala WebDAV?" antes de mandar a senha.
        if (req.metodo == "OPTIONS") return PainelHttp.escrever(saida, 200, null, ByteArray(0), CABECALHOS + ("Allow" to DavLogica.METODOS))
        conferir(req.cabecalho("authorization"))?.let { r ->
            if (!req.chunked) req.descartarCorpo(LIMITE_XML)   // corpo pequeno: jogado fora, para o cliente ler o 401
            val extras = if (r.codigo == 401) r.extras + ("WWW-Authenticate" to "Basic realm=\"Sofaly\", charset=\"UTF-8\"") else r.extras
            return texto(saida, req, r.codigo, r.texto, extras)
        }
        if (!amb.acesso()) return texto(saida, req, 503, "o Sofaly ainda não tem acesso à memória interna")
        if (req.caminho == "/") return raizDoServidor(req, saida)
        val rel = DavLogica.relativo(req.caminho) ?: return texto(saida, req, 400, "caminho inválido")
        try {
            when (req.metodo) {
                "PROPFIND" -> propfind(amb, req, entrada, saida, rel)
                "GET", "HEAD" -> baixar(amb, req, saida, rel)
                "PUT" -> enviar(amb, req, entrada, saida, rel, ip)
                "DELETE" -> apagar(amb, req, saida, rel, ip)
                "MKCOL" -> criarPasta(req, entrada, saida, rel)
                "MOVE" -> mover(amb, req, saida, rel, ip)
                "COPY" -> copiar(amb, req, saida, rel, ip)
                "LOCK" -> travar(req, entrada, saida, rel)
                "UNLOCK" -> PainelHttp.escrever(saida, 204, null, ByteArray(0), CABECALHOS)
                "PROPPATCH" -> proppatch(req, entrada, saida, rel)
                else -> texto(saida, req, 405, "método não suportado", mapOf("Allow" to DavLogica.METODOS))
            }
        } catch (e: PainelArquivos.Erro) {
            texto(saida, req, e.codigo, e.message?.redactSecrets() ?: "erro")
        }
    }

    // ---------------------------------------------------------------- respostas

    internal fun texto(saida: OutputStream, req: Requisicao, codigo: Int, msg: String, extras: Map<String, String> = emptyMap()) {
        val corpo = if (req.metodo == "HEAD") ByteArray(0) else (msg + "\n").toByteArray()
        PainelHttp.escrever(saida, codigo, "text/plain; charset=utf-8", corpo, CABECALHOS + extras)
    }

    internal fun xml(saida: OutputStream, codigo: Int, xml: String, extras: Map<String, String> = emptyMap()) =
        PainelHttp.escrever(saida, codigo, "application/xml; charset=utf-8", xml.toByteArray(Charsets.UTF_8), CABECALHOS + extras)

    /** O XML pequeno do pedido (PROPFIND, LOCK, PROPPATCH), com Content-Length ou chunked. */
    internal fun corpoXml(req: Requisicao, entrada: InputStream, limite: Int = LIMITE_XML): String {
        val b = if (req.chunked) {
            val r = DavLogica.LeitorChunked(entrada)
            val buf = java.io.ByteArrayOutputStream()
            val pedaco = ByteArray(8192)
            val ate = System.currentTimeMillis() + PRAZO_XML_MS
            while (true) {
                val n = r.read(pedaco)
                if (n < 0) break
                buf.write(pedaco, 0, n)
                if (buf.size() > limite) throw ErroHttp(413, "corpo grande demais")
                if (System.currentTimeMillis() > ate) throw ErroHttp(408, "corpo demorou demais")
            }
            buf.toByteArray()
        } else req.lerCorpo(limite)
        return String(b, Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- listar

    private fun item(f: File, rel: String) = DavLogica.Item(rel, f.isDirectory, if (f.isFile) f.length() else 0, f.lastModified())

    private fun filho(rel: String, nome: String) = if (rel.isEmpty()) nome else "$rel/$nome"

    /** O que aparece dentro de [pasta]: sem a pasta Android na raiz, sem nomes estranhos e sem envios pela metade. */
    private fun filhos(pasta: File, rel: String): List<File> =
        (pasta.listFiles() ?: emptyArray()).filter {
            // link simbólico fora: a listagem mostrava tamanho/data/tipo do alvo (que pode estar fora da raiz)
            !Files.isSymbolicLink(it.toPath()) &&
            !(rel.isEmpty() && it.name.lowercase() in ChecagensPainel.PASTAS_FECHADAS) &&
                // regra estrita (não a de quem já existe): o href leva o nome em UTF-8, e metade solta de par voltaria
                // como "?", apontando outro arquivo. Nome antigo estranho se apaga pelo painel ou pelo MTP.
                ChecagensPainel.nomeArquivoValido(it.name) && !DavLogica.escondido(it.name)
        }.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))

    /**
     * O atalho do painel se [rel] é ele (raiz, nome exato) e não há arquivo de verdade com o mesmo nome. Só GET, HEAD e
     * PROPFIND o enxergam: apagar, mover ou gravar por cima caem no arquivo de verdade (que não existe: 404).
     */
    private fun atalhoEm(amb: Ambiente, rel: String): File? {
        if (rel.isEmpty() || '/' in rel) return null
        val f = try { amb.atalho() } catch (_: Exception) { null } ?: return null
        if (!PanelShortcut.isShortcut(rel, f.name) || File(PainelArquivos.raiz(), rel).exists()) return null
        return f
    }

    private fun propfind(amb: Ambiente, req: Requisicao, entrada: InputStream, saida: OutputStream, rel: String) {
        corpoXml(req, entrada)   // a pergunta (quais propriedades) é ignorada: respondemos sempre o mesmo conjunto
        val f = atalhoEm(amb, rel) ?: PainelArquivos.resolver(rel)
        val itens = ArrayList<DavLogica.Item>()
        itens.add(item(f, rel))
        if (f.isDirectory && DavLogica.profundidade(req.cabecalho("depth")) == 1) {
            val lista = filhos(f, rel).take(DavLogica.MAX_ITENS)
            for (x in lista) itens.add(item(x, filho(rel, x.name)))
            // o atalho do painel, no fim da raiz (PanelShortcut)
            if (rel.isEmpty()) (try { amb.atalho() } catch (_: Exception) { null })?.let { a -> if (atalhoEm(amb, a.name) != null) itens.add(item(a, a.name)) }
        }
        val raiz = PainelArquivos.raiz()
        xml(saida, 207, DavLogica.multistatus(itens, PainelArquivos.livre(), raiz.totalSpace - raiz.usableSpace))
    }

    /** PROPFIND na raiz do servidor ("/"): uma pasta com a "dav" dentro (o Windows confere a raiz ao mapear). */
    private fun raizDoServidor(req: Requisicao, saida: OutputStream) {
        if (req.metodo != "PROPFIND") return texto(saida, req, 405, "método não suportado")
        if (!req.chunked) req.descartarCorpo(LIMITE_XML)
        xml(saida, 207, DavLogica.multistatusRaiz(DavLogica.profundidade(req.cabecalho("depth")), System.currentTimeMillis()))
    }

    // ---------------------------------------------------------------- baixar

    private fun baixar(amb: Ambiente, req: Requisicao, saida: OutputStream, rel: String) {
        val f = atalhoEm(amb, rel) ?: PainelArquivos.resolver(rel)
        if (f.isDirectory) {
            val html = DavLogica.paginaPasta(rel, filhos(f, rel).take(DavLogica.MAX_ITENS).map { item(it, filho(rel, it.name)) })
            val b = html.toByteArray(Charsets.UTF_8)
            PainelHttp.escreverCabecalho(saida, 200, "text/html; charset=utf-8", b.size.toLong(), CABECALHOS)
            if (req.metodo != "HEAD") saida.write(b)
            saida.flush(); return
        }
        if (!f.canRead()) return texto(saida, req, 403, "o Android não deixou ler este arquivo")
        // Só tipos da lista fechada viram "abrir no navegador"; o resto (inclusive .html e .svg) é sempre download.
        val tipo = PainelHttp.tipoPrevia(f.name) ?: "application/octet-stream"
        FileInputStream(f).use { fluxo ->
            val total = f.length()
            val faixa = PainelHttp.faixa(req.cabecalho("range"), total)
            if (faixa != null && faixa.first < 0)
                return texto(saida, req, 416, "intervalo fora do arquivo", mapOf("Content-Range" to "bytes */$total"))
            val tamanho = if (faixa == null) total else faixa.second - faixa.first + 1
            val extras = HashMap(CABECALHOS).apply {
                put("Accept-Ranges", "bytes")
                put("Last-Modified", HttpDate.format(f.lastModified()))
                put("ETag", DavLogica.etag(item(f, rel)))
                if (tipo == "application/octet-stream") put("Content-Disposition", PainelHttp.nomeParaBaixar(f.name))
                if (faixa != null) put("Content-Range", "bytes ${faixa.first}-${faixa.second}/$total")
            }
            PainelHttp.escreverCabecalho(saida, if (faixa == null) 200 else 206, tipo, tamanho, extras)
            if (req.metodo == "HEAD") { saida.flush(); return }
            if (faixa != null) { var pular = faixa.first; while (pular > 0) { val n = fluxo.skip(pular); if (n <= 0) break; pular -= n } }
            val buf = ByteArray(64 * 1024)
            var faltam = tamanho
            while (faltam > 0) {
                val n = fluxo.read(buf, 0, minOf(buf.size.toLong(), faltam).toInt())
                if (n < 0) break
                saida.write(buf, 0, n)
                faltam -= n
            }
            saida.flush()
        }
    }

    // Gravar (PUT, DELETE, MKCOL, MOVE, COPY) e travas/propriedades (LOCK, PROPPATCH): PanelDavWrite.kt.
}
