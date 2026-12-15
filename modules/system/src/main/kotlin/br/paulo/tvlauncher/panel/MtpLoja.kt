package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.takeSafe
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Parte do respondedor MTP/IP; a explicação geral está no MtpIp.kt (refatoração G, 03/12/2026: o arquivo foi dividido).

/**
 * Os arquivos vistos pelo MTP: cada arquivo ou pasta ganha um número (o "handle") na primeira vez que aparece, e o
 * computador só fala por esses números. O caminho de verdade nunca vem do computador: ele manda só um handle que nós
 * demos e, ao criar, um nome solto (conferido por nomeArquivoValido). Não há como pedir "../../algo".
 */
/**
 * [atalho]: o arquivo "Abrir o painel da TV.url" (PanelShortcut), mostrado na raiz da memória interna sem estar nela.
 * Só leitura: apagar ou mover dá "negado"; um arquivo de verdade com o mesmo nome tem a preferência.
 */
class MtpLoja(private val fonte: () -> List<MtpArmazem> = { listOf(MtpArmazem.interno()) },
              private val atalho: () -> File? = { null }, private val avisar: (File) -> Unit) {
    companion object {
        /** Teto de objetos numa resposta só (pasta gigante ou "liste tudo"): protege a memória da TV. */
        const val MAX_OBJETOS = 20_000
        /**
         * Teto de handles guardados (02/12/2026). Cada caminho já listado ficava nas tabelas enquanto a unidade de rede
         * estava ligada: um pendrive com centenas de milhares de arquivos varrido pelo Windows ("Pesquisar", "Copiar
         * pasta") passava de 100 MB e derrubava o launcher por falta de memória. Passando do teto sai o usado há mais
         * tempo; se o computador pedir aquele handle, recebe HANDLE_INVALIDO e lista a pasta de novo.
         */
        const val MAX_HANDLES = 200_000
    }

    // A "chave" de um objeto é "<número do armazenamento em hexa>|<caminho relativo dentro dele>" ("10001|Download/a.txt").
    private val porHandle = HashMap<Int, String>()
    // Ordem de uso (accessOrder): o mais antigo é o que ninguém pediu há mais tempo.
    private val porCaminho = object : LinkedHashMap<String, Int>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean {
            if (size <= MAX_HANDLES || eldest == null) return false
            porHandle.remove(eldest.value)
            return true
        }
    }
    // Nunca volta para 1 (nem em [recomecar]): um handle velho guardado pelo computador dá HANDLE_INVALIDO, não outro arquivo.
    private var proximo = 1

    class Pendente(val handle: Int, val pasta: File, val nome: String, val tamanho: Long, val modificado: Long?, val armazem: MtpArmazem)

    /** Os armazenamentos de agora (a memória interna e os pendrives espetados). */
    fun armazens(): List<MtpArmazem> = fonte()
    fun armazem(id: Int): MtpArmazem? = armazens().firstOrNull { it.id == id }

    private fun qualquer(arm: Int) = arm == 0 || arm == Mtp.TODOS
    private fun chave(a: MtpArmazem, rel: String) = "%x|%s".format(a.id, rel)
    private fun relDa(chave: String) = chave.substring(chave.indexOf('|') + 1)
    private fun filho(chave: String, nome: String) = if (relDa(chave).isEmpty()) chave + nome else "$chave/$nome"
    /** O armazenamento de uma chave, ou null se ele já saiu (pendrive tirado). */
    private fun armazemDa(chave: String): MtpArmazem? = armazem(chave.substring(0, chave.indexOf('|')).toInt(16))

    @Synchronized private fun handleDe(chave: String): Int = porCaminho.getOrPut(chave) { val h = proximo++; porHandle[h] = chave; h }
    // Consultar pelo handle também conta como uso (porCaminho[...] renova a posição na ordem de uso).
    @Synchronized private fun chaveDe(h: Int): String? = porHandle[h]?.also { porCaminho[it] }
    /** Quantos handles estão guardados agora (para os testes). */
    @Synchronized fun handlesGuardados(): Int = porCaminho.size
    /**
     * A última sessão fechou: esquece todos os handles (no MTP eles só precisam valer dentro de uma sessão). Sem isto as
     * tabelas só cresciam com cada caminho listado enquanto a unidade de rede ficava ligada.
     */
    @Synchronized fun recomecar() { porCaminho.clear(); porHandle.clear() }
    @Synchronized private fun esquecer(chave: String) {
        val alvo = porCaminho.keys.filter { it == chave || it.startsWith("$chave/") }
        for (r in alvo) porCaminho.remove(r)?.let { porHandle.remove(it) }
    }
    /** O pendrive saiu: os números dos arquivos dele deixam de valer. */
    @Synchronized fun esquecerArmazem(id: Int) {
        val alvo = porCaminho.keys.filter { it.startsWith("%x|".format(id)) }
        for (r in alvo) porCaminho.remove(r)?.let { porHandle.remove(it) }
    }
    /** Depois de mover/renomear: os handles continuam valendo, com o caminho novo. */
    @Synchronized private fun trocar(velho: String, novo: String) {
        val alvo = porCaminho.keys.filter { it == velho || it.startsWith("$velho/") }
        for (r in alvo) {
            val h = porCaminho.remove(r) ?: continue
            val n = novo + r.substring(velho.length)
            porCaminho.remove(n)?.let { porHandle.remove(it) }
            porCaminho[n] = h; porHandle[h] = n
        }
    }

    private fun arquivoDe(chave: String): File? {
        val a = armazemDa(chave) ?: run { esquecer(chave); return null }
        atalhoDa(chave, a)?.let { return it }
        return try { PainelArquivos.resolver(relDa(chave), base = a.raiz()) } catch (_: PainelArquivos.Erro) { esquecer(chave); null }
    }

    /** O atalho do painel, se [chave] é ele (raiz da memória interna, nome exato, sem arquivo de verdade com o nome). */
    private fun atalhoDa(chave: String, a: MtpArmazem): File? {
        if (a.id != Mtp.ARMAZEM) return null
        val rel = relDa(chave)
        // Só um nome com a extensão do atalho monta o atalho (que lê as redes e o arquivo): antes TODA consulta a um item
        // da raiz montava (debug 20/11/2026).
        if ('/' in rel || rel.isEmpty() || !rel.endsWith(PanelShortcut.EXTENSION)) return null
        val f = try { atalho() } catch (_: Exception) { null } ?: return null
        if (!PanelShortcut.isShortcut(rel, f.name) || File(a.raiz(), rel).exists()) return null
        return f
    }

    private fun paiDe(chave: String): Int = if ('/' in relDa(chave)) handleDe(chave.substringBeforeLast('/')) else 0

    /** O identificador que não muda entre conexões. Na memória interna segue o de sempre (só o caminho). */
    private fun idFixo(a: MtpArmazem, rel: String): ByteArray =
        MessageDigest.getInstance("MD5").digest((if (a.id == Mtp.ARMAZEM) rel else "${a.volume}|$rel").toByteArray())

    private fun objeto(chave: String, f: File, a: MtpArmazem): Mtp.Objeto =
        Mtp.Objeto(handleDe(chave), paiDe(chave), f.name, f.isDirectory, if (f.isFile) f.length() else 0, f.lastModified(), idFixo(a, relDa(chave)), a.id)

    /** A chave da pasta [pai] (0 ou TODOS = a raiz do armazenamento [arm]), ou null se não é uma pasta nossa. */
    private fun pasta(arm: Int, pai: Int): String? {
        if (pai == 0 || pai == Mtp.TODOS) return (if (qualquer(arm)) armazens().firstOrNull() else armazem(arm))?.let { chave(it, "") }
        val c = chaveDe(pai) ?: return null
        return if (arquivoDe(c)?.isDirectory == true) c else null
    }

    private fun listar(chave: String): List<Pair<String, File>> {
        val pasta = arquivoDe(chave) ?: return emptyList()
        val naRaiz = relDa(chave).isEmpty()
        val lista = (pasta.listFiles() ?: emptyArray()).filter {
            !java.nio.file.Files.isSymbolicLink(it.toPath()) &&
                !(naRaiz && it.name.lowercase() in ChecagensPainel.PASTAS_FECHADAS) &&
                // regra de quem já existe: o MTP fala UTF-16 e pede pelo número, então até nome com U+FFFF aparece e se apaga
                ChecagensPainel.nomeExistenteValido(it.name) && !DavLogica.escondido(it.name)
        }.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .map { filho(chave, it.name) to it }
        // o atalho do painel, no fim da raiz da memória interna (os arquivos de verdade vêm antes)
        if (!naRaiz) return lista
        val a = armazemDa(chave) ?: return lista
        val nome = (try { atalho() } catch (_: Exception) { null })?.name ?: return lista
        val c = filho(chave, nome)
        val f = atalhoDa(c, a) ?: return lista
        return lista + (c to f)
    }

    private fun objetos(chave: String): List<Mtp.Objeto> {
        val a = armazemDa(chave) ?: return emptyList()
        return listar(chave).take(MAX_OBJETOS).map { (c, f) -> objeto(c, f, a) }
    }

    fun objeto(h: Int): Mtp.Objeto? {
        val c = chaveDe(h) ?: return null; val f = arquivoDe(c) ?: return null
        return objeto(c, f, armazemDa(c) ?: return null)
    }
    fun arquivo(h: Int): File? = chaveDe(h)?.let { arquivoDe(it) }

    /** As raízes pedidas: a de [arm], ou as de todos os armazenamentos. */
    private fun raizes(arm: Int): List<String> = (if (qualquer(arm)) armazens() else listOfNotNull(armazem(arm))).map { chave(it, "") }

    /** Os objetos dentro de [pai] (0 ou TODOS = a raiz de [arm], ou de todos), ou null se [pai] não é pasta. */
    fun filhos(arm: Int, pai: Int): List<Mtp.Objeto>? {
        if (pai == 0 || pai == Mtp.TODOS) return raizes(arm).flatMap { objetos(it) }.take(MAX_OBJETOS)
        return objetos(pasta(arm, pai) ?: return null)
    }

    /** Tudo, pasta por pasta (alguns programas pedem a árvore inteira de uma vez), até [MAX_OBJETOS]. */
    fun todos(arm: Int): List<Mtp.Objeto> {
        val saida = ArrayList<Mtp.Objeto>()
        val fila = ArrayDeque(raizes(arm))
        while (fila.isNotEmpty() && saida.size < MAX_OBJETOS) {
            val c0 = fila.removeFirst()
            val a = armazemDa(c0) ?: continue
            for ((c, f) in listar(c0)) {
                if (saida.size >= MAX_OBJETOS) break
                saida.add(objeto(c, f, a))
                // link simbólico de pasta: não entra (o resolver já barra o que aponta para fora; isto evita laço)
                if (f.isDirectory && !java.nio.file.Files.isSymbolicLink(f.toPath())) fila.add(c)
            }
        }
        return saida
    }

    fun total(a: MtpArmazem): Long = a.raiz().totalSpace
    /** Na memória interna sobra sempre a folga do sistema (PainelArquivos.livre); no pendrive vale o espaço todo. */
    fun livre(a: MtpArmazem): Long = if (a.id == Mtp.ARMAZEM) PainelArquivos.livre() else a.raiz().usableSpace

    /** Código MTP para um erro do PainelArquivos. */
    private fun codigo(e: PainelArquivos.Erro): Int = when (e.codigo) {
        404 -> Mtp.HANDLE_INVALIDO; 507 -> Mtp.CHEIO; else -> Mtp.NEGADO
    }

    fun apagar(h: Int): Int {
        val c = chaveDe(h) ?: return Mtp.HANDLE_INVALIDO
        val a = armazemDa(c) ?: return Mtp.HANDLE_INVALIDO
        if (atalhoDa(c, a) != null) return Mtp.NEGADO   // o atalho do painel não sai (volta na próxima listagem)
        return try { PainelArquivos.apagar(relDa(c), avisar, a.raiz()); esquecer(c); Mtp.OK } catch (e: PainelArquivos.Erro) { codigo(e) }
    }

    /**
     * Move para a pasta [novoPai] de [novoArm] e/ou troca o nome ([novoNome] null = mantém; [novoPai] null = mesma
     * pasta). Só dentro do mesmo armazenamento: entre a memória e o pendrive o computador copia e apaga.
     */
    fun mover(h: Int, novoArm: Int, novoPai: Int?, novoNome: String?): Int {
        val c = chaveDe(h) ?: return Mtp.HANDLE_INVALIDO
        val a = armazemDa(c) ?: return Mtp.HANDLE_INVALIDO
        if (atalhoDa(c, a) != null) return Mtp.NEGADO
        val rel = relDa(c)
        val destino = if (novoPai == null) chave(a, rel.substringBeforeLast('/', "")) else pasta(novoArm, novoPai) ?: return Mtp.PAI_INVALIDO
        if (armazemDa(destino)?.id != a.id) return Mtp.PARAMETRO_NAO_SUPORTADO
        return try {
            val novo = PainelArquivos.mover(rel, relDa(destino), novoNome ?: rel.substringAfterLast('/'), avisar, a.raiz())
            trocar(c, chave(a, novo)); Mtp.OK
        } catch (e: PainelArquivos.Erro) { codigo(e) }
    }

    /** Pasta nova: criada na hora. Devolve (código, handle, armazenamento). */
    fun criarPasta(arm: Int, pai: Int, nome: String): Triple<Int, Int, Int> {
        val c = pasta(arm, pai) ?: return Triple(Mtp.PAI_INVALIDO, 0, 0)
        val a = armazemDa(c) ?: return Triple(Mtp.PAI_INVALIDO, 0, 0)
        if (relDa(c).isEmpty() && nome.lowercase() in ChecagensPainel.PASTAS_FECHADAS) return Triple(Mtp.NEGADO, 0, 0)
        return try {
            PainelArquivos.criarPasta(relDa(c), nome, a.raiz())
            Triple(Mtp.OK, handleDe(filho(c, nome)), a.id)
        } catch (e: PainelArquivos.Erro) { Triple(codigo(e), 0, 0) }
    }

    /** Arquivo novo: só reserva o handle; os bytes chegam na operação seguinte ([receber]). */
    fun prepararArquivo(arm: Int, pai: Int, novo: Mtp.Novo): Pair<Int, Pendente?> {
        val c = pasta(arm, pai) ?: return Mtp.PAI_INVALIDO to null
        val a = armazemDa(c) ?: return Mtp.PAI_INVALIDO to null
        if (!ChecagensPainel.nomeArquivoValido(novo.nome) || DavLogica.escondido(novo.nome)) return Mtp.NEGADO to null
        if (relDa(c).isEmpty() && novo.nome.lowercase() in ChecagensPainel.PASTAS_FECHADAS) return Mtp.NEGADO to null
        val pasta = arquivoDe(c) ?: return Mtp.PAI_INVALIDO to null
        limparParciais(pasta)
        if (File(pasta, novo.nome).exists()) return Mtp.NEGADO to null   // nunca sobrescreve: o Windows apaga antes, se a pessoa mandar
        if (novo.tamanho > livre(a)) return Mtp.CHEIO to null
        return Mtp.OK to Pendente(handleDe(filho(c, novo.nome)), pasta, novo.nome, novo.tamanho, novo.modificado, a)
    }

    /**
     * Grava o arquivo pendente. [encher] escreve os bytes na saída e devolve quantos foram (ou lança). Grava num
     * ".parcial" escondido e só dá o nome certo no fim: conexão caída no meio não deixa arquivo pela metade.
     */
    fun receber(p: Pendente, encher: (OutputStream) -> Long): Int {
        val final = File(p.pasta, p.nome)
        val parcial = try { File.createTempFile(".${p.nome.takeSafe(40)}.", ".parcial", p.pasta) } catch (_: IOException) { return Mtp.NEGADO }
        try {
            val t0 = System.nanoTime()
            var disco = 0L; var chegou = 0L; var tSync = 0L
            FileOutputStream(parcial).use { s ->
                // Arquivo grande: a rede enche e o disco grava ao mesmo tempo (ver EscritaAdiantada). Pequeno: direto.
                // Erro do disco (cheio, pendrive FAT32 com 4 GB+) não interrompe a leitura da rede ([SoAnota]): o
                // computador termina de mandar, a conversa continua alinhada e ele recebe CHEIO/ERRO em vez de cair.
                val n: Long
                if (p.tamanho in 0 until EscritaAdiantada.MINIMO) {
                    val g = SoAnota(s); n = encher(g); g.erro?.let { throw ErroDisco(it) }
                } else {
                    val e = EscritaAdiantada(s); val g = SoAnota(e)
                    n = try { encher(g) } finally { try { e.close() } catch (x: IOException) { if (g.erro == null) g.erro = x } }
                    disco = e.tempoDisco
                    g.erro?.let { throw ErroDisco(it) }
                }
                if (p.tamanho >= 0 && n != p.tamanho) throw ErroDisco(IOException("chegaram $n de ${p.tamanho} bytes"))
                chegou = n
                val t = System.nanoTime()
                try { s.fd.sync() } catch (x: IOException) { throw ErroDisco(x) }
                tSync = System.nanoTime() - t
            }
            val t1 = System.nanoTime()
            // Conferir e renomear juntos: rename() substitui sem avisar, e dois envios do mesmo nome passavam no exists().
            val renomeou = synchronized(MtpLoja::class.java) { !final.exists() && parcial.renameTo(final) }
            if (!renomeou) { parcial.delete(); return Mtp.NEGADO }
            val t2 = System.nanoTime()
            // Onde foi o tempo de uma gravação demorada (17/11/2026: o pendrive levava 14,8 s para 16 MB, a memória interna 2,4 s).
            if (t2 - t0 >= MtpSessao.LENTA_MS * 1_000_000) MtpSessao.lenta?.invoke(
                "gravar %d bytes em %s: receber+gravar %d ms (disco %d ms), sync %d ms, renomear %d ms".format(chegou,
                    if (p.armazem.removivel) "pendrive" else "interno", (t1 - t0 - tSync) / 1_000_000, disco / 1_000_000, tSync / 1_000_000, (t2 - t1) / 1_000_000))
        } catch (e: Exception) {
            parcial.delete()
            throw e
        }
        // Data antes de 1970 (ou lixo convertido) lançava IllegalArgumentException com o arquivo já gravado.
        p.modificado?.takeIf { it >= 0 }?.let { try { final.setLastModified(it) } catch (_: Exception) {} } // data de modificação é detalhe; o arquivo já foi gravado
        avisar(final)
        return Mtp.OK
    }

    /** Disco recusou a gravação depois de toda a fase de dados lida: dá para responder sem derrubar a conexão. */
    class ErroDisco(causa: IOException) : IOException(causa.message, causa) {
        val semEspaco = generateSequence<Throwable>(causa) { it.cause }.any { (it.message ?: "").let { m -> "ENOSPC" in m || "No space" in m } }
    }

    /** Repassa ao destino; no 1º erro guarda e descarta o resto, para a rede continuar sendo lida até o fim. */
    private class SoAnota(private val alvo: OutputStream) : OutputStream() {
        var erro: IOException? = null
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, o: Int, n: Int) {
            if (erro == null) try { alvo.write(b, o, n) } catch (e: IOException) { erro = e }
        }
    }

    /**
     * Apaga ".nome.123.parcial" esquecidos (processo morto no meio: atualização, queda de energia). Ficam escondidos no
     * MTP e no DAV, então ninguém via nem apagava. Só os parados há mais de 1 h: um envio em curso grava sem parar.
     */
    private fun limparParciais(pasta: File) {
        val limite = System.currentTimeMillis() - 60 * 60_000L
        pasta.listFiles { f -> f.isFile && f.name.startsWith(".") && f.name.endsWith(".parcial") && f.lastModified() < limite }
            ?.forEach { it.delete() }
    }

    /** O envio não aconteceu: o handle reservado deixa de existir. */
    fun desistir(p: Pendente) { chaveDe(p.handle)?.let { if (!File(p.pasta, p.nome).exists()) esquecer(it) } }
}

/**
 * Grava em [destino] numa thread à parte enquanto quem chama continua lendo a rede (17/11/2026).
 *
 * Medido na TV da sala: a rede pura entregava 7,7 MB/s e a cópia para a TV fazia 5,8, porque cada pedaço esperava o
 * disco terminar antes de ler o próximo da rede. Aqui os pedaços ficam numa fila curta (até [blocos] de [tamanho]
 * bytes, 2 MB ao todo): a rede só para quando a fila enche. Um erro do disco aparece no write seguinte ou no close.
 * close() espera o disco gravar tudo; quem chama ainda faz o sync do arquivo depois.
 */
class EscritaAdiantada(private val destino: OutputStream, private val blocos: Int = 8, private val tamanho: Int = 256 * 1024) : OutputStream() {
    companion object { const val MINIMO = 1L shl 20 }   // abaixo de 1 MB não compensa abrir uma thread

    private class Bloco(val b: ByteArray, var n: Int = 0)
    private val fila = java.util.concurrent.ArrayBlockingQueue<Bloco>(blocos)        // cheios, esperando o disco
    private val livres = java.util.concurrent.ArrayBlockingQueue<Bloco>(blocos)      // vazios, para reusar (sem lixo)
    private var criados = 0
    private val fim = Bloco(ByteArray(0))
    @Volatile private var erro: IOException? = null
    private var fechado = false
    private val gravador = Thread({
        try {
            while (true) {
                val x = fila.take()
                if (x === fim) break
                // depois de um erro só esvazia a fila: quem enche não pode ficar preso esperando lugar
                if (erro == null) try {
                    val t = System.nanoTime(); destino.write(x.b, 0, x.n); tempoDisco += System.nanoTime() - t
                } catch (e: Throwable) { erro = e as? IOException ?: IOException(e) }   // não só IOException: a thread não pode morrer calada
                livres.put(x)
            }
        } catch (_: InterruptedException) {} // a espera foi interrompida porque a sessão acabou; sair é o esperado
    }, "Mtp-gravador").apply { isDaemon = true; start() }

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    /** O bloco que está enchendo. A rede entrega pedaços pequenos (alguns KB): só vai para o disco quando enche. */
    private var atual: Bloco? = null
    /** Quanto tempo o disco levou nas gravações, em nanossegundos (para o registro de operações demoradas). */
    @Volatile var tempoDisco = 0L; private set

    override fun write(b: ByteArray, off: Int, len: Int) {
        var o = off; var falta = len
        while (falta > 0) {
            erro?.let { throw it }
            val x = atual ?: (livres.poll() ?: if (criados < blocos) { criados++; Bloco(ByteArray(tamanho)) } else livres.take()).also { it.n = 0; atual = it }
            val cabe = minOf(falta, tamanho - x.n)
            System.arraycopy(b, o, x.b, x.n, cabe)
            x.n += cabe; o += cabe; falta -= cabe
            if (x.n == tamanho) { fila.put(x); atual = null }
        }
    }

    /** Espera o disco gravar o que está na fila. Não fecha o [destino]: quem abriu é que fecha. */
    override fun close() {
        if (fechado) return
        fechado = true
        atual?.let { if (it.n > 0) fila.put(it) }; atual = null   // o último bloco, que não chegou a encher
        fila.put(fim)
        gravador.join()
        erro?.let { throw it }
    }
}

/**
 * Um armazenamento que o computador vê como unidade separada: a memória interna ou um pendrive espetado na TV.
 * [id] é o número do MTP (unidade física nos 16 bits de cima, partição 1 embaixo); [volume] é o texto com que o
 * computador reconhece o mesmo armazenamento depois; [raiz] devolve a pasta de verdade.
 */
class MtpArmazem(val id: Int, val nome: String, val volume: String, val removivel: Boolean, val raiz: () -> File) {
    companion object {
        fun interno(nome: String = "Armazenamento interno") = MtpArmazem(Mtp.ARMAZEM, nome, Mtp.VOLUME_INTERNO, false) { PainelArquivos.raiz() }
        /** O número do enésimo pendrive (1, 2, 3...): 0x00020001, 0x00030001... */
        fun idDoPendrive(n: Int) = ((n + 1) shl 16) or 1
    }
}
