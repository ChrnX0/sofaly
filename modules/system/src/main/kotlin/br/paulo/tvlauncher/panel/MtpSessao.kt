package br.paulo.tvlauncher.panel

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

/** A conversa com UM computador, depois do aperto de mão: lê operações e responde, até a conexão fechar. */
class MtpSessao(private val loja: MtpLoja, private val ap: Mtp.Aparelho, private val e: InputStream, private val s: OutputStream) {
    /** Número da transação que o computador mandou cancelar (chega pela conexão de eventos, noutra thread). */
    @Volatile var cancelada = 0

    companion object {
        /** Só para a bancada de testes: recebe cada pedido e cada resposta (código e parâmetros). Na TV fica nulo. */
        @Volatile var rastro: ((String) -> Unit)? = null
        /**
         * Operação demorada (17/11/2026): recebe uma linha por operação que passou de [LENTA_MS], com o código, os
         * parâmetros, quanto levou e quanto o computador ficou parado antes de pedir. Na TV vai para o logcat: é
         * assim que se descobre se a demora de uma cópia é nossa (disco, pasta) ou do computador.
         */
        @Volatile var lenta: ((String) -> Unit)? = null
        const val LENTA_MS = 300L
    }

    private var aberta = false
    private var pendente: MtpLoja.Pendente? = null
    private var ultimaResposta = 0L   // relógio da última resposta, para medir o tempo parado do computador
    private val bloco = ByteArray(256 * 1024)

    fun rodar() {
        while (true) {
            val (tipo, corpo) = try { PtpIp.ler(e) } catch (_: EOFException) { return }
            when (tipo) {
                PtpIp.OPERACAO -> operacao(Mtp.Leitor(corpo))
                PtpIp.SONDA -> { PtpIp.escrever(s, PtpIp.SONDA_OK, ByteArray(0)); s.flush() }
                PtpIp.CANCELAR -> {}   // cancelamento de algo que já acabou
                else -> throw IOException("pacote $tipo fora de hora")
            }
        }
    }

    private fun responder(codigo: Int, tid: Int, vararg params: Int) {
        val w = Mtp.Escritor().u16(codigo).u32(tid)
        params.forEach { w.u32(it) }
        rastro?.invoke("  <- %04X %s".format(codigo, params.joinToString(" ") { "%X".format(it) }))
        PtpIp.escrever(s, PtpIp.RESPOSTA, w.bytes())
        s.flush()
    }

    /** Fase de dados para o computador: um bloco pequeno, inteiro. */
    private fun mandar(tid: Int, dados: ByteArray) {
        rastro?.invoke("  dados ${dados.size} B: " + dados.take(96).joinToString("") { "%02x".format(it) })
        PtpIp.escrever(s, PtpIp.DADOS_COMECO, Mtp.Escritor().u32(tid).u64(dados.size.toLong()).bytes())
        PtpIp.escrever(s, PtpIp.DADOS_FIM, Mtp.Escritor().u32(tid).cru(dados).bytes())
    }

    /** Fase de dados para o computador: [n] bytes do arquivo a partir de [de], aos pedaços. false = cancelada. */
    private fun mandarArquivo(tid: Int, f: File, de: Long, n: Long): Boolean {
        PtpIp.escrever(s, PtpIp.DADOS_COMECO, Mtp.Escritor().u32(tid).u64(n).bytes())
        val id = Mtp.Escritor().u32(tid).bytes()
        RandomAccessFile(f, "r").use { r ->
            r.seek(de)
            var falta = n
            while (true) {
                if (cancelada == tid) return false
                val lido = if (falta == 0L) 0 else r.read(bloco, 0, minOf(bloco.size.toLong(), falta).toInt())
                if (lido < 0) throw IOException("o arquivo encolheu durante a leitura")
                falta -= lido
                // O último pedaço vai no pacote "fim dos dados"; os outros, em pacotes "dados".
                val c = Mtp.Escritor().u32(lido + 12).u32(if (falta == 0L) PtpIp.DADOS_FIM else PtpIp.DADOS).bytes()
                s.write(c); s.write(id); s.write(bloco, 0, lido)
                if (falta == 0L) return true
            }
        }
    }

    private class Cancelou : Exception()

    /**
     * Fase de dados vinda do computador: entrega os bytes a [para] e devolve o total. Lê pedaço a pedaço, sem
     * guardar o arquivo na memória. [max] = teto (para os blocos pequenos, que vão para a memória).
     */
    private fun receber(tid: Int, max: Long, para: OutputStream): Long {
        var total = 0L
        var anunciado = -1L
        while (true) {
            val c = PtpIp.lerCabecalho(e)
            when (c.tipo) {
                PtpIp.DADOS_COMECO -> {
                    val l = Mtp.Leitor(PtpIp.lerCorpo(e, c)); l.u32(); anunciado = l.u64()
                    if (anunciado in 0..Long.MAX_VALUE && anunciado > max) throw IOException("dados maiores que o permitido")
                }
                PtpIp.DADOS, PtpIp.DADOS_FIM -> {
                    if (c.tamanho < 4) throw IOException("pacote de dados sem transação")
                    PtpIp.lerExato(e, 4)
                    var falta = c.tamanho - 4
                    total += falta
                    if (total > max) throw IOException("dados maiores que o permitido")
                    while (falta > 0) {
                        val n = e.read(bloco, 0, minOf(bloco.size, falta))
                        if (n < 0) throw EOFException()
                        para.write(bloco, 0, n); falta -= n
                    }
                    if (c.tipo == PtpIp.DADOS_FIM) return total
                }
                PtpIp.CANCELAR -> { PtpIp.lerCorpo(e, c); throw Cancelou() }
                else -> throw IOException("pacote ${c.tipo} no meio dos dados")
            }
        }
    }

    private fun receberPequeno(tid: Int): ByteArray {
        val b = ByteArrayOutputStream()
        receber(tid, 64 * 1024L, b)
        return b.toByteArray()
    }

    private object Nada : OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, o: Int, n: Int) {} }

    private fun operacao(l: Mtp.Leitor) {
        val fase = l.u32()   // 2 = o computador vai mandar dados depois deste pedido
        val op = l.u16()
        val tid = l.u32()
        val p = IntArray(5) { if (l.resto >= 4) l.u32() else 0 }
        rastro?.invoke("op %04X fase=%d %s".format(op, fase, p.joinToString(" ") { "%X".format(it) }))
        try {
            if (!aberta && op != Mtp.OP_INFO_APARELHO && op != Mtp.OP_ABRIR_SESSAO) {
                if (fase == 2) receber(tid, Long.MAX_VALUE, Nada)
                return responder(Mtp.SESSAO_FECHADA, tid)
            }
            val t0 = System.nanoTime()
            val parado = if (ultimaResposta == 0L) 0 else (t0 - ultimaResposta) / 1_000_000
            try { executar(op, tid, p, fase) } finally {
                ultimaResposta = System.nanoTime()
                val ms = (ultimaResposta - t0) / 1_000_000
                if (ms >= LENTA_MS || parado >= 5 * LENTA_MS) lenta?.invoke("op %04X [%s] levou %d ms; computador parado antes: %d ms"
                    .format(op, p.joinToString(" ") { "%X".format(it) }, ms, parado))
            }
        } catch (_: Cancelou) {
            pendente?.let { loja.desistir(it) }; pendente = null
            responder(Mtp.CANCELADA, tid)
        } catch (e: RuntimeException) {
            // Um erro inesperado numa operação (nome que o sistema de arquivos recusa, por exemplo) não derruba a conversa.
            responder(Mtp.ERRO, tid)
        }
    }

    private fun executar(op: Int, tid: Int, p: IntArray, fase: Int) {
        when (op) {
            Mtp.OP_INFO_APARELHO -> { mandar(tid, Mtp.infoAparelho(ap)); responder(Mtp.OK, tid) }
            Mtp.OP_ABRIR_SESSAO -> if (aberta) responder(Mtp.SESSAO_JA_ABERTA, tid) else { aberta = true; responder(Mtp.OK, tid) }
            Mtp.OP_FECHAR_SESSAO -> { aberta = false; responder(Mtp.OK, tid) }
            Mtp.OP_ARMAZENS -> { mandar(tid, Mtp.Escritor().lista32(loja.armazens().map { it.id }).bytes()); responder(Mtp.OK, tid) }
            Mtp.OP_INFO_ARMAZEM -> {
                val a = loja.armazem(p[0]) ?: return responder(Mtp.ARMAZEM_INVALIDO, tid)
                mandar(tid, Mtp.infoArmazem(loja.total(a), loja.livre(a), a.nome, a.volume, a.removivel)); responder(Mtp.OK, tid)
            }
            Mtp.OP_HANDLES, Mtp.OP_QUANTOS -> {
                if (p[0] != Mtp.TODOS && loja.armazem(p[0]) == null) return responder(Mtp.ARMAZEM_INVALIDO, tid)
                // pai 0 = "tudo, em todas as pastas"; pai FFFFFFFF = só a raiz; outro = só aquela pasta
                var lista = (if (p[2] == 0) loja.todos(p[0]) else loja.filhos(p[0], p[2])) ?: return responder(Mtp.PAI_INVALIDO, tid)
                if (p[1] != 0) lista = lista.filter { it.formato == p[1] }
                if (op == Mtp.OP_QUANTOS) return responder(Mtp.OK, tid, lista.size)
                mandar(tid, Mtp.Escritor().lista32(lista.map { it.handle }).bytes()); responder(Mtp.OK, tid)
            }
            Mtp.OP_INFO_OBJETO -> {
                val o = loja.objeto(p[0]) ?: return responder(Mtp.HANDLE_INVALIDO, tid)
                mandar(tid, Mtp.infoObjeto(o)); responder(Mtp.OK, tid)
            }
            Mtp.OP_OBJETO, Mtp.OP_PEDACO -> {
                val f = loja.arquivo(p[0])?.takeIf { it.isFile } ?: return responder(Mtp.HANDLE_INVALIDO, tid)
                if (!f.canRead()) return responder(Mtp.NEGADO, tid)
                val tam = f.length()
                val de = if (op == Mtp.OP_PEDACO) (p[1].toLong() and 0xFFFFFFFFL) else 0L
                if (de > tam) return responder(Mtp.PARAMETRO_INVALIDO, tid)
                val n = if (op == Mtp.OP_PEDACO) minOf(p[2].toLong() and 0xFFFFFFFFL, tam - de) else tam
                if (!mandarArquivo(tid, f, de, n)) return responder(Mtp.CANCELADA, tid)
                if (op == Mtp.OP_PEDACO) responder(Mtp.OK, tid, n.toInt()) else responder(Mtp.OK, tid)
            }
            Mtp.OP_MINIATURA -> responder(Mtp.SEM_MINIATURA, tid)
            Mtp.OP_APAGAR -> responder(loja.apagar(p[0]), tid)
            Mtp.OP_MOVER -> if (loja.armazem(p[1]) == null) responder(Mtp.ARMAZEM_INVALIDO, tid) else responder(loja.mover(p[0], p[1], p[2], null), tid)
            Mtp.OP_MANDAR_INFO, Mtp.OP_MANDAR_LISTA_PROPS -> {
                val dados = receberPequeno(tid)
                pendente?.let { loja.desistir(it) }; pendente = null
                if (p[0] != 0 && loja.armazem(p[0]) == null) return responder(Mtp.ARMAZEM_INVALIDO, tid)
                val novo = try {
                    if (op == Mtp.OP_MANDAR_INFO) Mtp.lerInfoObjeto(dados)
                    else Mtp.lerListaProps(dados, p[2], (p[3].toLong() shl 32) or (p[4].toLong() and 0xFFFFFFFFL))
                } catch (_: IOException) { return responder(Mtp.DADOS_INVALIDOS, tid) }
                val paiDito = if (p[1] == 0) Mtp.TODOS else p[1]
                if (novo.formato == Mtp.F_PASTA) {
                    val (cod, h, arm) = loja.criarPasta(p[0], p[1], novo.nome)
                    return if (cod == Mtp.OK) responder(cod, tid, arm, paiDito, h) else responder(cod, tid)
                }
                val (cod, pend) = loja.prepararArquivo(p[0], p[1], novo)
                if (pend == null) return responder(cod, tid)
                pendente = pend
                responder(Mtp.OK, tid, pend.armazem.id, paiDito, pend.handle)
            }
            Mtp.OP_MANDAR_OBJETO -> {
                val pend = pendente
                pendente = null
                if (pend == null) { receber(tid, Long.MAX_VALUE, Nada); return responder(Mtp.SEM_INFO_ANTES, tid) }
                var leu = false
                val cod = try {
                    // teto: o tamanho combinado ou, se o computador não disse, o espaço livre de agora
                    loja.receber(pend) { saida -> leu = true; receber(tid, if (pend.tamanho >= 0) pend.tamanho else loja.livre(pend.armazem), saida) }
                } catch (e: Cancelou) { loja.desistir(pend); throw e
                } catch (e: MtpLoja.ErroDisco) { if (e.semEspaco) Mtp.CHEIO else Mtp.ERRO   // dados já lidos: só responder
                } catch (e: IOException) { loja.desistir(pend); throw e }
                // Recusou antes de ler (pasta sumiu, pendrive tirado): os dados já vêm vindo e precisam ser lidos, senão
                // caíam no laço de comandos como "pacote fora de hora" e a conexão inteira caía.
                if (!leu) receber(tid, Long.MAX_VALUE, Nada)
                if (cod != Mtp.OK) loja.desistir(pend)
                responder(cod, tid)
            }
            Mtp.OP_DESC_PROP_APARELHO ->
                if (p[0] == Mtp.PA_ICONE && ap.icone != null) {
                    // código, tipo, só leitura, valor de fábrica (vazio), valor de agora, sem lista de valores permitidos
                    mandar(tid, Mtp.Escritor().u16(Mtp.PA_ICONE).u16(Mtp.T_BYTES).u8(0).u32(0).cru(Mtp.listaBytes(ap.icone)).u8(0).bytes())
                    responder(Mtp.OK, tid)
                } else if (p[0] != Mtp.PA_NOME) responder(Mtp.PROP_APARELHO_INVALIDA, tid)
                else {
                    mandar(tid, Mtp.Escritor().u16(Mtp.PA_NOME).u16(Mtp.T_TEXTO).u8(0).texto(ap.nome).texto(ap.nome).u8(0).bytes())
                    responder(Mtp.OK, tid)
                }
            Mtp.OP_VALOR_PROP_APARELHO ->
                if (p[0] == Mtp.PA_ICONE && ap.icone != null) { mandar(tid, Mtp.listaBytes(ap.icone)); responder(Mtp.OK, tid) }
                else if (p[0] != Mtp.PA_NOME) responder(Mtp.PROP_APARELHO_INVALIDA, tid)
                else { mandar(tid, Mtp.Escritor().texto(ap.nome).bytes()); responder(Mtp.OK, tid) }
            Mtp.OP_PROPS_DO_FORMATO -> { mandar(tid, Mtp.Escritor().lista16(Mtp.PROPS.keys.toIntArray()).bytes()); responder(Mtp.OK, tid) }
            Mtp.OP_DESC_PROP -> {
                val d = Mtp.descProp(p[0]) ?: return responder(Mtp.PROP_INVALIDA, tid)
                mandar(tid, d); responder(Mtp.OK, tid)
            }
            Mtp.OP_VALOR_PROP -> {
                val o = loja.objeto(p[0]) ?: return responder(Mtp.HANDLE_INVALIDO, tid)
                val w = Mtp.Escritor()
                if (!Mtp.valorProp(w, o, p[1])) return responder(Mtp.PROP_INVALIDA, tid)
                mandar(tid, w.bytes()); responder(Mtp.OK, tid)
            }
            Mtp.OP_MUDAR_PROP -> {
                val dados = receberPequeno(tid)
                if (p[1] != Mtp.P_ARQUIVO) return responder(if (p[1] in Mtp.PROPS) Mtp.NEGADO else Mtp.PROP_INVALIDA, tid)
                val nome = try { Mtp.Leitor(dados).texto() } catch (_: IOException) { return responder(Mtp.DADOS_INVALIDOS, tid) }
                responder(loja.mover(p[0], 0, null, nome), tid)
            }
            Mtp.OP_LISTA_PROPS -> {
                // p: handle, formato, propriedade (FFFFFFFF = todas), grupo, profundidade
                if (p[3] != 0 && p[2] == 0) return responder(Mtp.PARAMETRO_NAO_SUPORTADO, tid)   // por grupo: não temos
                val props = if (p[2] == Mtp.TODOS) Mtp.PROPS.keys.toList()
                    else if (p[2] in Mtp.PROPS) listOf(p[2]) else return responder(Mtp.PROP_INVALIDA, tid)
                var objs: List<Mtp.Objeto> = when {
                    p[4] == 0 && p[0] != 0 && p[0] != Mtp.TODOS -> listOf(loja.objeto(p[0]) ?: return responder(Mtp.HANDLE_INVALIDO, tid))
                    p[4] == 1 -> loja.filhos(Mtp.TODOS, p[0]) ?: return responder(Mtp.HANDLE_INVALIDO, tid)
                    (p[4] == 0 || p[4] == Mtp.TODOS) && (p[0] == 0 || p[0] == Mtp.TODOS) -> loja.todos(Mtp.TODOS)
                    else -> return responder(Mtp.PROFUNDIDADE_NAO_SUPORTADA, tid)
                }
                if (p[1] != 0) objs = objs.filter { it.formato == p[1] }
                mandar(tid, Mtp.listaProps(objs, props)); responder(Mtp.OK, tid)
            }
            else -> {
                if (fase == 2) receber(tid, Long.MAX_VALUE, Nada)
                responder(Mtp.NAO_SUPORTADA, tid)
            }
        }
    }
}
