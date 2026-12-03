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

object PtpIp {
    const val PORTA = 15740
    const val INICIO_COMANDO = 1
    const val INICIO_COMANDO_OK = 2
    const val INICIO_EVENTO = 3
    const val INICIO_EVENTO_OK = 4
    const val INICIO_RECUSADO = 5
    const val OPERACAO = 6
    const val RESPOSTA = 7
    const val EVENTO = 8
    const val DADOS_COMECO = 9
    const val DADOS = 10
    const val CANCELAR = 11
    const val DADOS_FIM = 12
    const val SONDA = 13
    const val SONDA_OK = 14

    /** Pacote de controle maior que isto é lixo ou ataque (os de dados de arquivo são lidos aos pedaços, sem este teto). */
    const val MAX_CONTROLE = 1 shl 20

    class Cabecalho(val tamanho: Int, val tipo: Int)   // tamanho = só o corpo, sem os 8 bytes do cabeçalho

    fun lerCabecalho(e: InputStream): Cabecalho {
        val b = lerExato(e, 8)
        val total = Mtp.Leitor(b).u32()
        val tipo = Mtp.Leitor(b, 4).u32()
        if (total < 8) throw IOException("pacote PTP/IP com tamanho $total")
        return Cabecalho(total - 8, tipo)
    }

    fun lerExato(e: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var lido = 0
        while (lido < n) {
            val r = e.read(b, lido, n - lido)
            if (r < 0) throw EOFException()
            lido += r
        }
        return b
    }

    /** Um pacote de controle inteiro: (tipo, corpo). */
    fun ler(e: InputStream): Pair<Int, ByteArray> {
        val c = lerCabecalho(e)
        return c.tipo to lerCorpo(e, c)
    }

    /**
     * O corpo de um pacote que vai inteiro para a memória, com o teto [MAX_CONTROLE]. Sem ele, um cabeçalho dizendo
     * ~2 GB faria a TV tentar alocar isso (OutOfMemoryError derruba o processo inteiro, que é a HOME).
     */
    fun lerCorpo(e: InputStream, c: Cabecalho): ByteArray {
        if (c.tamanho > MAX_CONTROLE) throw IOException("pacote de controle grande demais: ${c.tamanho}")
        return lerExato(e, c.tamanho)
    }

    fun escrever(s: OutputStream, tipo: Int, corpo: ByteArray, de: Int = 0, n: Int = corpo.size) {
        val c = Mtp.Escritor().u32(n + 8).u32(tipo).bytes()
        s.write(c)
        s.write(corpo, de, n)
    }
}

/** Os números e os "datasets" (blocos de dados) do MTP 1.1. Tudo little-endian (byte menos significativo primeiro). */
object Mtp {
    // Operações
    const val OP_INFO_APARELHO = 0x1001
    const val OP_ABRIR_SESSAO = 0x1002
    const val OP_FECHAR_SESSAO = 0x1003
    const val OP_ARMAZENS = 0x1004
    const val OP_INFO_ARMAZEM = 0x1005
    const val OP_QUANTOS = 0x1006
    const val OP_HANDLES = 0x1007
    const val OP_INFO_OBJETO = 0x1008
    const val OP_OBJETO = 0x1009
    const val OP_MINIATURA = 0x100A
    const val OP_APAGAR = 0x100B
    const val OP_MANDAR_INFO = 0x100C
    const val OP_MANDAR_OBJETO = 0x100D
    const val OP_DESC_PROP_APARELHO = 0x1014
    const val OP_VALOR_PROP_APARELHO = 0x1015
    const val OP_MOVER = 0x1019
    const val OP_PEDACO = 0x101B
    const val OP_PROPS_DO_FORMATO = 0x9801
    const val OP_DESC_PROP = 0x9802
    const val OP_VALOR_PROP = 0x9803
    const val OP_MUDAR_PROP = 0x9804
    const val OP_LISTA_PROPS = 0x9805
    const val OP_MANDAR_LISTA_PROPS = 0x9808

    val OPERACOES = intArrayOf(OP_INFO_APARELHO, OP_ABRIR_SESSAO, OP_FECHAR_SESSAO, OP_ARMAZENS, OP_INFO_ARMAZEM, OP_QUANTOS,
        OP_HANDLES, OP_INFO_OBJETO, OP_OBJETO, OP_APAGAR, OP_MANDAR_INFO, OP_MANDAR_OBJETO, OP_DESC_PROP_APARELHO,
        OP_VALOR_PROP_APARELHO, OP_MOVER, OP_PEDACO, OP_PROPS_DO_FORMATO, OP_DESC_PROP, OP_VALOR_PROP, OP_MUDAR_PROP,
        OP_LISTA_PROPS, OP_MANDAR_LISTA_PROPS)

    // Respostas
    const val OK = 0x2001
    const val ERRO = 0x2002
    const val SESSAO_FECHADA = 0x2003
    const val NAO_SUPORTADA = 0x2005
    const val PARAMETRO_NAO_SUPORTADO = 0x2006
    const val ARMAZEM_INVALIDO = 0x2008
    const val HANDLE_INVALIDO = 0x2009
    const val PROP_APARELHO_INVALIDA = 0x200A
    const val CHEIO = 0x200C
    const val NEGADO = 0x200F
    const val SEM_MINIATURA = 0x2010
    const val SEM_INFO_ANTES = 0x2015
    const val PAI_INVALIDO = 0x201A
    const val PARAMETRO_INVALIDO = 0x201D
    const val SESSAO_JA_ABERTA = 0x201E
    const val CANCELADA = 0x201F
    const val PROP_INVALIDA = 0xA801
    const val FORMATO_PROP_INVALIDO = 0xA802
    const val DADOS_INVALIDOS = 0xA806
    const val PROFUNDIDADE_NAO_SUPORTADA = 0xA808

    // Formatos de objeto
    const val F_INDEFINIDO = 0x3000
    const val F_PASTA = 0x3001
    private val FORMATOS = mapOf("txt" to 0x3004, "htm" to 0x3005, "html" to 0x3005, "wav" to 0x3008, "mp3" to 0x3009,
        "avi" to 0x300A, "mpg" to 0x300B, "mpeg" to 0x300B, "jpg" to 0x3801, "jpeg" to 0x3801, "bmp" to 0x3804,
        "gif" to 0x3807, "png" to 0x380B, "wma" to 0xB901, "ogg" to 0xB902, "aac" to 0xB903, "flac" to 0xB906,
        "wmv" to 0xB981, "mp4" to 0xB982, "m4v" to 0xB982, "3gp" to 0xB984)
    fun formato(nome: String, pasta: Boolean): Int =
        if (pasta) F_PASTA else FORMATOS[nome.substringAfterLast('.', "").lowercase()] ?: F_INDEFINIDO

    // Tipos de dado
    const val T_U16 = 0x0004
    const val T_U32 = 0x0006
    const val T_U64 = 0x0008
    const val T_U128 = 0x000A
    const val T_TEXTO = 0xFFFF

    // Propriedades de objeto (o Windows lista as pastas por elas, não pelo ObjectInfo)
    const val P_ARMAZEM = 0xDC01
    const val P_FORMATO = 0xDC02
    const val P_PROTECAO = 0xDC03
    const val P_TAMANHO = 0xDC04
    const val P_ARQUIVO = 0xDC07
    const val P_MODIFICADO = 0xDC09
    const val P_PAI = 0xDC0B
    const val P_ID_FIXO = 0xDC41
    const val P_NOME = 0xDC44
    val PROPS = linkedMapOf(P_ARMAZEM to T_U32, P_FORMATO to T_U16, P_PROTECAO to T_U16, P_TAMANHO to T_U64,
        P_ARQUIVO to T_TEXTO, P_MODIFICADO to T_TEXTO, P_PAI to T_U32, P_ID_FIXO to T_U128, P_NOME to T_TEXTO)

    /** Propriedade do aparelho: o nome amigável (o que aparece em Este Computador). */
    const val PA_NOME = 0xD402
    /** Propriedade do aparelho: o ícone (um arquivo .ico inteiro). O Windows 11 não a pede (medido 16/11/2026); outros leem. */
    const val PA_ICONE = 0xD405
    const val T_BYTES = 0x4002   // lista de bytes

    /** Um armazém só: a memória interna. O número é (unidade física 1, partição 1). */
    const val ARMAZEM = 0x00010001
    const val TODOS = -1   // 0xFFFFFFFF
    const val VOLUME_INTERNO = "onetv"

    // Avisos que a TV manda ao computador pela conexão de eventos
    const val EV_ARMAZEM_ENTROU = 0x4004
    const val EV_ARMAZEM_SAIU = 0x4005

    class Aparelho(val nome: String, val modelo: String, val versao: String, val serie: String, val guid: ByteArray,
                   val icone: ByteArray? = null)

    /** Uma lista de bytes no formato do MTP: quantos, depois eles. */
    fun listaBytes(b: ByteArray): ByteArray = Escritor().u32(b.size).cru(b).bytes()

    /** Escreve números little-endian e textos do MTP num vetor de bytes. */
    class Escritor {
        private val b = ByteArrayOutputStream()
        fun u8(v: Int) = apply { b.write(v and 0xFF) }
        fun u16(v: Int) = apply { u8(v); u8(v shr 8) }
        fun u32(v: Int) = apply { u16(v); u16(v ushr 16) }
        fun u64(v: Long) = apply { u32(v.toInt()); u32((v ushr 32).toInt()) }
        fun cru(v: ByteArray) = apply { b.write(v) }
        /** Texto MTP: 1 byte com o número de letras (contando o zero final), depois UTF-16. Vazio = um byte 0. */
        fun texto(t: String) = apply {
            if (t.isEmpty()) { u8(0); return@apply }
            val c = t.take(254)
            u8(c.length + 1)
            for (ch in c) u16(ch.code)
            u16(0)
        }
        fun lista16(v: IntArray) = apply { u32(v.size); v.forEach { u16(it) } }
        fun lista32(v: List<Int>) = apply { u32(v.size); v.forEach { u32(it) } }
        fun bytes(): ByteArray = b.toByteArray()
    }

    /** Lê o que o Escritor escreve. Ler além do fim lança IOException (dados cortados ou malformados). */
    class Leitor(private val b: ByteArray, private var p: Int = 0) {
        val resto get() = b.size - p
        private fun precisa(n: Int) { if (n < 0 || resto < n) throw IOException("dados MTP cortados") }
        fun u8(): Int { precisa(1); return b[p++].toInt() and 0xFF }
        fun u16(): Int = u8() or (u8() shl 8)
        fun u32(): Int = u16() or (u16() shl 16)
        fun u64(): Long = (u32().toLong() and 0xFFFFFFFFL) or (u32().toLong() shl 32)
        fun pular(n: Int) { precisa(n); p += n }
        fun cru(n: Int): ByteArray { precisa(n); return b.copyOfRange(p, p + n).also { p += n } }
        fun texto(): String {
            val n = u8()
            if (n == 0) return ""
            val sb = StringBuilder(n)
            repeat(n) { val c = u16(); if (c != 0) sb.append(c.toChar()) }
            return sb.toString()
        }
        /** Texto UTF-16 terminado em zero (o nome do computador no começo da conexão). No máximo [max] letras. */
        fun textoAteZero(max: Int = 80): String {
            val sb = StringBuilder()
            while (resto >= 2) { val c = u16(); if (c == 0) break; if (sb.length < max) sb.append(c.toChar()) }
            return sb.toString()
        }
        /** Pula um valor do tipo [tipo] (para as propriedades que não usamos). */
        fun pularValor(tipo: Int) {
            when (tipo) {
                0x0001, 0x0002 -> pular(1)
                0x0003, T_U16 -> pular(2)
                0x0005, T_U32 -> pular(4)
                0x0007, T_U64 -> pular(8)
                0x0009, T_U128 -> pular(16)
                T_TEXTO -> texto()
                else -> throw IOException("tipo MTP não suportado: $tipo")
            }
        }
    }

    private val DATA = ThreadLocal.withInitial { SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US) }
    fun data(ms: Long): String = DATA.get()!!.format(Date(ms))
    fun lerData(t: String): Long? = try { DATA.get()!!.parse(t.take(15))?.time } catch (_: Exception) { null }

    fun infoAparelho(a: Aparelho): ByteArray = Escritor()
        .u16(100)                      // versão do padrão: 1.00
        .u32(6)                        // extensão da Microsoft: é isto que diz "sou MTP", não só uma câmera PTP
        .u16(100)
        .texto("microsoft.com: 1.0;")
        .u16(0)                        // modo de funcionamento padrão
        .lista16(OPERACOES)
        .lista16(intArrayOf(EV_ARMAZEM_ENTROU, EV_ARMAZEM_SAIU))   // eventos: só pendrive que entra ou sai
        .lista16(if (a.icone != null) intArrayOf(PA_NOME, PA_ICONE) else intArrayOf(PA_NOME))
        .lista16(intArrayOf())         // formatos de captura (não somos câmera)
        .lista16(intArrayOf(F_INDEFINIDO, F_PASTA) + FORMATOS.values.distinct().sorted().toIntArray())
        .texto(Ssdp.MARCA).texto(a.modelo).texto(a.versao).texto(a.serie)
        .bytes()

    fun infoArmazem(total: Long, livre: Long, nome: String, volume: String = VOLUME_INTERNO, removivel: Boolean = false): ByteArray = Escritor()
        .u16(if (removivel) 0x0004 else 0x0003)   // memória fixa, ou de tirar (pendrive)
        .u16(0x0002)                   // sistema de arquivos com pastas
        .u16(0x0000)                   // leitura e escrita
        .u64(total).u64(livre).u32(TODOS)
        .texto(nome).texto(volume)
        .bytes()

    class Objeto(val handle: Int, val pai: Int, val nome: String, val pasta: Boolean, val tamanho: Long, val modificado: Long, val idFixo: ByteArray, val armazem: Int = ARMAZEM) {
        val formato get() = formato(nome, pasta)
    }

    fun infoObjeto(o: Objeto): ByteArray = Escritor()
        .u32(o.armazem).u16(o.formato).u16(0)
        .u32(if (o.tamanho > 0xFFFFFFFFL) -1 else o.tamanho.toInt())   // 4 GB ou mais: o tamanho certo vai na propriedade
        .u16(0).u32(0).u32(0).u32(0)   // miniatura: não há
        .u32(0).u32(0).u32(0)          // imagem: largura, altura, bits
        .u32(o.pai)
        .u16(if (o.pasta) 1 else 0).u32(0).u32(0)
        .texto(o.nome).texto(data(o.modificado)).texto(data(o.modificado)).texto("")
        .bytes()

    fun valorProp(w: Escritor, o: Objeto, prop: Int): Boolean {
        when (prop) {
            P_ARMAZEM -> w.u32(o.armazem)
            P_FORMATO -> w.u16(o.formato)
            P_PROTECAO -> w.u16(0)
            P_TAMANHO -> w.u64(o.tamanho)
            P_ARQUIVO, P_NOME -> w.texto(o.nome)
            P_MODIFICADO -> w.texto(data(o.modificado))
            P_PAI -> w.u32(o.pai)
            P_ID_FIXO -> w.cru(o.idFixo)
            else -> return false
        }
        return true
    }

    fun descProp(prop: Int): ByteArray? {
        val tipo = PROPS[prop] ?: return null
        val w = Escritor().u16(prop).u16(tipo).u8(if (prop == P_ARQUIVO) 1 else 0)   // só o nome do arquivo pode mudar
        when (tipo) {
            T_U16 -> w.u16(0); T_U32 -> w.u32(0); T_U64 -> w.u64(0); T_U128 -> w.cru(ByteArray(16)); else -> w.texto("")
        }
        return w.u32(0).u8(if (prop == P_MODIFICADO) 3 else 0).bytes()   // 3 = "é uma data"
    }

    /** Lista de propriedades de vários objetos de uma vez (é assim que o Windows lê uma pasta inteira). */
    fun listaProps(objetos: List<Objeto>, props: List<Int>): ByteArray {
        val w = Escritor().u32(objetos.size * props.size)
        for (o in objetos) for (p in props) { w.u32(o.handle).u16(p).u16(PROPS.getValue(p)); valorProp(w, o, p) }
        return w.bytes()
    }

    /** O que um ObjectInfo vindo do computador diz do arquivo novo. */
    class Novo(val formato: Int, val tamanho: Long, val nome: String, val modificado: Long?)

    fun lerInfoObjeto(b: ByteArray): Novo {
        val l = Leitor(b)
        l.u32(); val formato = l.u16(); l.u16()
        val t = l.u32().toLong() and 0xFFFFFFFFL
        l.pular(2 + 4 * 6 + 4 + 2 + 4 + 4)   // miniatura, imagem, pai (vem no parâmetro), associação, sequência
        val nome = l.texto()
        val criado = if (l.resto > 0) l.texto() else ""
        val mod = if (l.resto > 0) l.texto() else criado
        return Novo(formato, if (t == 0xFFFFFFFFL) -1 else t, nome, lerData(mod.ifEmpty { criado }))
    }

    /** O mesmo, quando o computador manda por lista de propriedades (arquivos de 4 GB ou mais). */
    fun lerListaProps(b: ByteArray, formato: Int, tamanho: Long): Novo {
        val l = Leitor(b)
        val n = l.u32()
        if (n < 0 || n > 64) throw IOException("lista de propriedades com $n itens")
        var nome = ""; var mod: Long? = null
        repeat(n) {
            l.u32(); val prop = l.u16(); val tipo = l.u16()
            if (tipo == T_TEXTO) {
                val v = l.texto()
                if (prop == P_ARQUIVO || (prop == P_NOME && nome.isEmpty())) nome = v
                if (prop == P_MODIFICADO) mod = lerData(v)
            } else l.pularValor(tipo)
        }
        return Novo(formato, tamanho, nome, mod)
    }
}
