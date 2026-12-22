package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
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

/**
 * A TV em "Este Computador" do Windows, igual a um celular ligado no cabo, só que pelo Wi-Fi (14/11/2026, pedido do
 * dono: tem que aparecer sozinha, sem certificado, sem serviço para ligar, porque quem usa é leigo).
 *
 * O celular no cabo fala MTP (Media Transfer Protocol) por USB. O Windows também fala MTP pela rede ("MTP/IP", driver
 * wpdmtpip.dll, que já vem instalado): é o mesmo protocolo dentro de pacotes PTP/IP (norma CIPA DC-005) na porta TCP
 * 15740. Quem conversa é o "iniciador" (o computador) com o "respondedor" (nós).
 *
 * Aqui está o respondedor inteiro, sem Android, para os testes JVM (MtpIpTest sobe o servidor de verdade e conversa
 * com ele; o gphoto2 serve de cliente real). A parte Android (permissão na tela, anúncio na rede) fica no MtpNaRede.kt.
 *
 * As pastas são as mesmas da aba Arquivos do painel e passam pelas mesmas barreiras (PainelArquivos.resolver): nada
 * fora da memória interna, nada de Android/, links simbólicos não saem da raiz.
 *
 * O MTP/IP NÃO tem senha nem criptografia (decisão do dono em 14/11/2026: em vez do PIN, a TV pergunta na tela uma
 * vez por computador). Por isso: só rede de casa e só computador aceito na TV.
 */
// Dividido em 03/12/2026 (refatoração G): PtpIp e Mtp no Mtp.kt, MtpLoja/EscritaAdiantada/MtpArmazem no MtpLoja.kt,
// MtpSessao no MtpSessao.kt. Aqui fica o servidor (MtpServico).

/**
 * O servidor: aceita conexões na porta 15740 e faz o aperto de mão do PTP/IP. Cada computador abre DUAS conexões:
 * a de comandos (pedidos e arquivos) e a de eventos (por onde ele manda "cancela").
 *
 * [aceitaRede]: a conexão veio da rede de casa? [permitir]: este computador (identificador, nome, IP) pode entrar?
 * Pode demorar (a TV pergunta na tela); devolver false recusa.
 */
class MtpServico(
    private val ss: ServerSocket,
    private val ap: Mtp.Aparelho,
    private val loja: MtpLoja,
    private val aceitaRede: (Socket) -> Boolean,
    private val permitir: (id: String, nome: String, ip: String) -> Boolean,
    private val registro: (String) -> Unit = {},
) {
    companion object {
        const val MAX_CONEXOES = 12
        /**
         * Teto por IP (18/11/2026). Um computador usa 2 conexões (comandos + eventos); 4 dá folga para ele reconectar.
         * Sem isto um único aparelho da rede abria as 12 conexões mudas e o computador de verdade não entrava.
         */
        const val MAX_POR_IP = 4
        const val VERSAO = 0x00010000
    }

    /** Uma sessão aberta pela conexão de comandos, com o IP de quem passou pelo "Permitir?" e a conexão de eventos dela. */
    private class Aberta(val sessao: MtpSessao, val ip: String, val pc: String, val comando: Socket) {
        val evento = java.util.concurrent.atomic.AtomicReference<Socket?>(null)
        /** Por onde a TV avisa o computador (pendrive entrou/saiu). Quem escreve trava nela: duas threads escrevem. */
        @Volatile var saida: OutputStream? = null
    }

    private val sessoes = ConcurrentHashMap<Int, Aberta>()
    private val sorteio = java.security.SecureRandom()

    /**
     * Número da sessão SORTEADO (15/11/2026). Era 1, 2, 3...: qualquer aparelho da rede adivinhava e, pela conexão de
     * eventos (que não passa pelo "Permitir?"), cancelava as cópias do computador permitido ou deixava conexões presas.
     */
    private fun novoNumero(): Int {
        while (true) { val n = sorteio.nextInt(Int.MAX_VALUE - 1) + 1; if (!sessoes.containsKey(n)) return n }
    }
    private val vivas = AtomicInteger(0)
    /** Quantas conexões vivas cada IP tem agora. merge() soma e, na saída, tira a chave quando chega a zero. */
    private val porIp = ConcurrentHashMap<String, Int>()
    private val abertas = ConcurrentHashMap.newKeySet<Socket>()

    /** Fica aceitando até o ServerSocket ser fechado. */
    fun rodar() {
        while (!ss.isClosed) {
            val c = try { ss.accept() } catch (_: IOException) { break }
            val ip = c.inetAddress?.hostAddress ?: ""
            // Só esta thread soma (as de conexão só subtraem), então conferir e somar em seguida não passa do teto.
            if (vivas.get() >= MAX_CONEXOES || (porIp[ip] ?: 0) >= MAX_POR_IP || !aceitaRede(c)) { try { c.close() } catch (_: IOException) {}; continue }   // limpeza: se já estava fechado/solto, não muda nada
            vivas.incrementAndGet()
            porIp.merge(ip, 1, Int::plus)
            abertas.add(c)
            Thread({
                try { atender(c) } catch (e: Exception) { if (e !is EOFException && e !is java.net.SocketException) registro("conexão caiu: ${e.safeSummary()}") }
                finally {
                    abertas.remove(c); vivas.decrementAndGet()
                    porIp.computeIfPresent(ip) { _, n -> if (n <= 1) null else n - 1 }   // null = apaga a chave
                    try { c.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
                }
            }, "Mtp-conexao").apply { isDaemon = true }.start()
        }
    }

    /** Derruba tudo (a chave foi desligada, ou um computador perdeu a permissão). */
    fun temConexao(): Boolean = abertas.isNotEmpty()

    /** Avisa todos os computadores conectados: o armazenamento [id] entrou ou saiu (pendrive espetado/tirado). */
    fun avisarArmazem(id: Int, entrou: Boolean) {
        if (!entrou) loja.esquecerArmazem(id)
        val corpo = Mtp.Escritor().u16(if (entrou) Mtp.EV_ARMAZEM_ENTROU else Mtp.EV_ARMAZEM_SAIU).u32(-1).u32(id).bytes()
        for (a in sessoes.values) {
            val s = a.saida ?: continue
            try { synchronized(s) { PtpIp.escrever(s, PtpIp.EVENTO, corpo); s.flush() } } catch (_: IOException) {} // o computador desconectou; evento perdido não tem a quem ser entregue
        }
        registro("armazenamento %X %s".format(id, if (entrou) "entrou" else "saiu"))
    }

    fun parar() {
        try { ss.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
        for (c in abertas) try { c.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
    }

    private fun atender(c: Socket) {
        c.tcpNoDelay = true
        c.keepAlive = true
        c.soTimeout = 30_000   // o aperto de mão tem meio minuto; depois dele a conexão pode ficar parada à vontade
        val e = c.getInputStream().buffered(64 * 1024)
        val s = c.getOutputStream().buffered(64 * 1024)
        val (tipo, corpo) = PtpIp.ler(e)
        val l = Mtp.Leitor(corpo)
        when (tipo) {
            PtpIp.INICIO_COMANDO -> {
                val id = l.cru(16).joinToString("") { "%02x".format(it) }
                val nome = l.textoAteZero().filter { it >= ' ' }.ifEmpty { "computador" }
                val ip = c.inetAddress.hostAddress ?: "?"
                c.soTimeout = 0
                if (!permitir(id, nome, ip)) {
                    PtpIp.escrever(s, PtpIp.INICIO_RECUSADO, Mtp.Escritor().u32(1).bytes()); s.flush()
                    registro("recusado: $nome ($ip)")
                    return
                }
                // O mesmo computador abrindo de novo: a conexão antiga morreu sem FIN (notebook dormiu, Wi-Fi caiu) e ficaria
                // presa em read() para sempre (keepalive do Android só testa depois de ~2 h), ocupando vaga até lotar.
                for (velha in sessoes.values) if (velha.pc == id) {
                    try { velha.comando.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
                    velha.evento.get()?.let { try { it.close() } catch (_: IOException) {} }   // limpeza: se já estava fechado/solto, não muda nada
                }
                val sessao = MtpSessao(loja, ap, e, s)
                val aberta = Aberta(sessao, ip, id, c)
                val n = synchronized(sessoes) { novoNumero().also { sessoes[it] = aberta } }
                try {
                    val w = Mtp.Escritor().u32(n).cru(ap.guid)
                    for (ch in ap.nome.takeSafe(40)) w.u16(ch.code)
                    PtpIp.escrever(s, PtpIp.INICIO_COMANDO_OK, w.u16(0).u32(VERSAO).bytes()); s.flush()
                    registro("entrou: $nome ($ip)")
                    sessao.rodar()
                } finally {
                    // Junto com a entrada de uma sessão nova (mesma trava): sem ninguém conectado, os handles recomeçam.
                    synchronized(sessoes) { sessoes.remove(n); if (sessoes.isEmpty()) loja.recomecar() }
                    // A conexão de eventos só vive junto com a de comandos: o computador saiu, ela fecha também.
                    aberta.evento.get()?.let { try { it.close() } catch (_: IOException) {} }   // limpeza: se já estava fechado/solto, não muda nada
                    registro("saiu: $nome ($ip)")
                }
            }
            PtpIp.INICIO_EVENTO -> {
                // Só o MESMO aparelho que abriu a sessão (mesmo IP), e uma conexão de eventos por sessão. Cada computador
                // da casa continua entrando com o próprio "Permitir?" e a própria sessão.
                val aberta = sessoes[l.u32()]?.takeIf { it.ip == c.inetAddress.hostAddress && it.evento.compareAndSet(null, c) }
                if (aberta == null) { PtpIp.escrever(s, PtpIp.INICIO_RECUSADO, Mtp.Escritor().u32(1).bytes()); s.flush(); return }
                val sessao = aberta.sessao
                // o "ok" sai antes de qualquer aviso: quem avisa (avisarArmazem) espera esta trava
                synchronized(s) { PtpIp.escrever(s, PtpIp.INICIO_EVENTO_OK, ByteArray(0)); s.flush(); aberta.saida = s }
                c.soTimeout = 0
                while (true) {
                    val (t, b) = try { PtpIp.ler(e) } catch (_: EOFException) { return }
                    when (t) {
                        PtpIp.CANCELAR -> if (b.size >= 4) sessao.cancelada = Mtp.Leitor(b).u32()
                        PtpIp.SONDA -> synchronized(s) { PtpIp.escrever(s, PtpIp.SONDA_OK, ByteArray(0)); s.flush() }
                    }
                }
            }
            else -> throw IOException("primeiro pacote inesperado: $tipo")
        }
    }
}
