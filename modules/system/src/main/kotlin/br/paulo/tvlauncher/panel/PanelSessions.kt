package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.ClockAge
import java.security.MessageDigest
import java.security.SecureRandom

// Tentativas de PIN, sessões e código de entrada do painel (fase 5 da refatoração G: saíram do PainelSeguranca.kt,
// mesmo código). Nada aqui usa o Android: os testes rodam no computador (PainelSegurancaTest).

/**
 * Contador GLOBAL de PIN errado (não por IP: na rede de casa o atacante troca de IP à vontade).
 * A cada [POR_RODADA] erros seguidos o login fica bloqueado: 1 min, depois 2, 4... (dobra a cada rodada).
 * Com [LIMITE_DESLIGAR] erros acumulados, devolve [Resultado.Desligar]: quem chama desliga o painel, que só volta
 * pelas Configurações da TV. Acertar zera tudo.
 *
 * [falhasIniciais] e [aoMudarFalhas] existem para o total sobreviver a um reinício do launcher (gravado nas
 * preferências por quem chama). O bloqueio por tempo fica só na memória: reiniciar o launcher exige estar na TV.
 */
class ControleTentativas(
    private val relogio: () -> Long,
    falhasIniciais: Int = 0,
    private val aoMudarFalhas: (Int) -> Unit = {},
) {
    companion object {
        const val POR_RODADA = 5
        const val LIMITE_DESLIGAR = 20
        const val BLOQUEIO_BASE_MS = 60_000L
    }

    sealed class Resultado {
        /** Errou, mas ainda pode tentar: faltam [restantes] tentativas até o próximo bloqueio. */
        data class Errou(val restantes: Int) : Resultado()
        /** Errou e o login ficou bloqueado por [ms]. */
        data class Bloqueou(val ms: Long) : Resultado()
        /** Errou demais: desligar o painel. */
        object Desligar : Resultado()
    }

    var falhas: Int = falhasIniciais
        private set
    private var bloqueadoAte = 0L

    /** Quanto falta de bloqueio, em ms (0 = pode tentar). Long.MAX_VALUE = esgotado (ver [esgotado]). */
    @Synchronized fun esperaMs(): Long =
        if (esgotado()) Long.MAX_VALUE else (bloqueadoAte - relogio()).coerceAtLeast(0L)

    /** Errou demais: nada mais é conferido até [zerar]. */
    @Synchronized fun esgotado(): Boolean = falhas >= LIMITE_DESLIGAR

    @Synchronized fun registrarFalha(): Resultado {
        falhas++
        aoMudarFalhas(falhas)
        if (falhas >= LIMITE_DESLIGAR) {
            // Estado final: nenhuma tentativa a mais é conferida (nem as que já estavam na fila) até zerar() nas
            // Configurações. Sem isto, pedidos já aceitos antes de o painel fechar continuavam testando PINs.
            bloqueadoAte = Long.MAX_VALUE
            return Resultado.Desligar
        }
        if (falhas % POR_RODADA == 0) {
            val rodada = falhas / POR_RODADA   // 1, 2, 3
            val ms = BLOQUEIO_BASE_MS shl (rodada - 1)   // 1 min, 2 min, 4 min
            bloqueadoAte = relogio() + ms
            return Resultado.Bloqueou(ms)
        }
        return Resultado.Errou(POR_RODADA - falhas % POR_RODADA)
    }

    @Synchronized fun registrarSucesso() {
        if (falhas != 0) { falhas = 0; aoMudarFalhas(0) }
        bloqueadoAte = 0L
    }

    /** Volta ao zero (PIN trocado ou painel religado nas Configurações). */
    @Synchronized fun zerar() = registrarSucesso()
}

/**
 * Contador de PIN errado POR ENDEREÇO (revisão de segurança 04/12/2026). O contador global de [ControleTentativas] deixava
 * qualquer aparelho da rede travar o dono: 5 erros de um convidado bloqueavam o login de todos, e 20 desligavam o painel.
 * Agora cada IP (o do socket, nunca um cabeçalho) tem a sua conta: mesmas rodadas (5 erros = 1 min, depois 2, 4...), e aos
 * [LIMITE_DIA] erros o IP fica bloqueado por [BLOQUEIO_DIA_MS], sem desligar o painel. Quem erra só trava a si mesmo.
 *
 * O global continua existindo para o ataque espalhado (muitos IPs): [registrarFalha] diz em `novo` quando o IP errou pela
 * primeira vez na janela, e só esse erro é somado ao global. Um IP sozinho nunca chega ao global; 5 IPs diferentes
 * errando dão o bloqueio de 1 min geral, 20 desligam o painel como antes.
 *
 * Memória limitada a [maxIps]: passando disso sai o IP mais antigo que não está bloqueado. Entrada parada há mais de
 * [OCIOSO_MS] é esquecida.
 */
class TentativasPorIp(private val relogio: () -> Long, private val maxIps: Int = 256) {
    companion object {
        const val LIMITE_DIA = 20
        const val BLOQUEIO_DIA_MS = 24 * 3600_000L
        const val OCIOSO_MS = 24 * 3600_000L
    }

    private class Estado(var falhas: Int = 0, var bloqueadoAte: Long = 0L, var ultimo: Long = 0L)

    class Falha(val resultado: ControleTentativas.Resultado, val novo: Boolean)

    private val ips = LinkedHashMap<String, Estado>()

    private fun limpar(agora: Long) {
        ips.entries.removeAll { ClockAge.elapsed(it.value.ultimo, agora) > OCIOSO_MS && it.value.bloqueadoAte <= agora }
    }

    /** Quanto falta para este IP poder tentar de novo, em ms (0 = pode). */
    @Synchronized fun esperaMs(ip: String): Long {
        val e = ips[ip] ?: return 0L
        return (e.bloqueadoAte - relogio()).coerceAtLeast(0L)
    }

    @Synchronized fun registrarFalha(ip: String): Falha {
        val agora = relogio()
        limpar(agora)
        val existia = ips.containsKey(ip)
        val e = ips.getOrPut(ip) { Estado() }
        e.ultimo = agora
        e.falhas++
        ips.remove(ip); ips[ip] = e   // mais recente por último
        while (ips.size > maxIps) {
            val saida = ips.entries.firstOrNull { it.value.bloqueadoAte <= agora && it.key != ip } ?: break
            ips.remove(saida.key)
        }
        val novo = !existia
        if (e.falhas % LIMITE_DIA == 0) {
            e.bloqueadoAte = agora + BLOQUEIO_DIA_MS
            return Falha(ControleTentativas.Resultado.Bloqueou(BLOQUEIO_DIA_MS), novo)
        }
        if (e.falhas % ControleTentativas.POR_RODADA == 0) {
            val rodada = (e.falhas / ControleTentativas.POR_RODADA).coerceAtMost(10)   // 1, 2, 3...
            val ms = ControleTentativas.BLOQUEIO_BASE_MS shl (rodada - 1)
            e.bloqueadoAte = agora + ms
            return Falha(ControleTentativas.Resultado.Bloqueou(ms), novo)
        }
        return Falha(ControleTentativas.Resultado.Errou(ControleTentativas.POR_RODADA - e.falhas % ControleTentativas.POR_RODADA), novo)
    }

    /** Acertou o PIN: só este IP volta ao zero. */
    @Synchronized fun registrarSucesso(ip: String) { ips.remove(ip) }

    /** PIN trocado ou painel religado nas Configurações: todos voltam ao zero. */
    @Synchronized fun zerar() = ips.clear()

    @Synchronized fun total(): Int = ips.size
}

/**
 * Sessões de quem entrou com o PIN. O navegador guarda só um token aleatório de 128 bits (cookie HttpOnly); aqui
 * guardamos o SHA-256 dele (se um dia este mapa vazar num log, o token em si não vaza). Só na memória: reiniciar o
 * launcher derruba todo mundo, de propósito.
 *
 * Expira com [OCIOSO_MS] sem uso ou [MAXIMO_MS] desde o login. "Elevada" = o PIN foi redigitado há menos de
 * [ELEVADA_MS]: exigido nas ações que não têm volta (desinstalar, restaurar backup), para limitar o estrago de um
 * cookie roubado na Wi-Fi (o painel é HTTP).
 */
class Sessoes(private val relogio: () -> Long, private val maximoSessoes: Int = 8) {
    companion object {
        const val OCIOSO_MS = 30 * 60_000L
        const val MAXIMO_MS = 12 * 3600_000L
        const val ELEVADA_MS = 5 * 60_000L
    }

    private class Sessao(val criada: Long, var ultimoUso: Long, var elevadaAte: Long,
                         var papel: PapeisPainel.Papel = PapeisPainel.Papel.DONO, val venceEm: Long = Long.MAX_VALUE,
                         val aparelho: String? = null)

    private val aleatorio = SecureRandom()
    private val mapa = LinkedHashMap<String, Sessao>()

    /**
     * Cria a sessão e devolve o token (32 caracteres hex) para o cookie. Com PIN, já nasce elevada (acabou de digitar o
     * PIN); pelo QR da TV ([elevada] = false), não: desinstalar, instalar etc. continuam pedindo o PIN.
     */
    @Synchronized fun criar(elevada: Boolean = true, papel: PapeisPainel.Papel = PapeisPainel.Papel.DONO,
                            venceEm: Long = Long.MAX_VALUE, aparelho: String? = null): String {
        limpar()
        // Convidado nunca derruba o dono (rodada 15: quem tem o link do convite fazia 8 entradas e tirava a sessão do
        // dono): sessão de convidado só tira outra de convidado, e eles ficam com no máximo metade das vagas.
        if (papel != PapeisPainel.Papel.DONO) {
            val convidados = mapa.entries.filter { it.value.papel != PapeisPainel.Papel.DONO }
            if (convidados.size >= maximoSessoes / 2 || mapa.size >= maximoSessoes) convidados.firstOrNull()?.let { mapa.remove(it.key) }
        }
        while (mapa.size >= maximoSessoes) mapa.remove(mapa.keys.first())   // tira a mais antiga
        val bytes = ByteArray(16).also { aleatorio.nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it) }
        val agora = relogio()
        // Elevação 18.1: só o dono nasce elevado; o convidado de um dia cai quando o convite vence.
        val dono = papel == PapeisPainel.Papel.DONO
        mapa[chave(token)] = Sessao(agora, agora, if (elevada && dono) agora + ELEVADA_MS else 0L, papel, venceEm, aparelho)
        return token
    }

    /** O token vale? Se sim, conta como uso (renova o prazo de ociosidade). */
    @Synchronized fun valida(token: String?): Boolean {
        val s = buscar(token) ?: return false
        s.ultimoUso = relogio()
        return true
    }

    /** O token vale? Sem contar como uso: para consultas automáticas da página (que não podem manter a sessão viva). */
    @Synchronized fun existe(token: String?): Boolean = buscar(token) != null

    @Synchronized fun elevada(token: String?): Boolean {
        val s = buscar(token) ?: return false
        return s.papel == PapeisPainel.Papel.DONO && relogio() < s.elevadaAte
    }

    /** O PIN do dono foi digitado: a sessão vira do dono (quem sabe o PIN é o dono) e fica elevada. */
    @Synchronized fun elevar(token: String?): Boolean {
        val s = buscar(token) ?: return false
        s.papel = PapeisPainel.Papel.DONO
        s.elevadaAte = relogio() + ELEVADA_MS
        return true
    }

    /** O papel da sessão (null = não vale). */
    @Synchronized fun papel(token: String?): PapeisPainel.Papel? = buscar(token)?.papel

    /** Convites revogados: quem entrou por convite sai na hora (o dono continua). */
    @Synchronized fun encerrarConvidados() { mapa.values.removeAll { it.papel != PapeisPainel.Papel.DONO } }

    /** Celular revogado no painel (item 9): as sessões que ele abriu com a chave caem na hora, não só a próxima entrada. */
    /** Encerra as sessões abertas com a chave do celular [id], menos a de [exceto] (quem pediu, se for o caso). */
    @Synchronized fun encerrarAparelho(id: String, exceto: String? = null) {
        val minha = exceto?.let { chave(it) }
        mapa.entries.removeAll { it.value.aparelho == id && it.key != minha }
    }

    @Synchronized fun encerrar(token: String?) { if (token != null) mapa.remove(chave(token)) }

    @Synchronized fun encerrarTodas() = mapa.clear()

    /** PIN trocado pelo painel: só quem trocou continua dentro (as outras sessões, talvez de quem viu o PIN velho, caem). */
    @Synchronized fun encerrarOutras(token: String?) {
        val minha = token?.let { chave(it) }
        mapa.keys.retainAll { it == minha }
    }

    @Synchronized fun quantas(): Int { limpar(); return mapa.size }

    private fun buscar(token: String?): Sessao? {
        if (token == null || token.length != 32) return null
        val k = chave(token)
        val s = mapa[k] ?: return null
        if (expirou(s)) { mapa.remove(k); return null }
        return s
    }

    private fun expirou(s: Sessao): Boolean {
        val agora = relogio()
        return ClockAge.of(s.ultimoUso, agora) > OCIOSO_MS || ClockAge.of(s.criada, agora) > MAXIMO_MS || agora >= s.venceEm
    }

    private fun limpar() { mapa.values.removeAll { expirou(it) } }

    private fun chave(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * Código de entrada pelo QR da TV (10/11/2026, pedido do dono): a TV mostra um QR com um código aleatório; o celular
 * que lê entra no painel sem digitar o PIN. Quem está na frente da TV é a prova (como o código de pareamento do
 * Bluetooth). Regras:
 *  - um código por vez (gerar outro anula o anterior);
 *  - vale [VALIDADE_MS] (2 min) e UMA vez: o primeiro que usar leva, o código some na hora;
 *  - 24 bytes do SecureRandom (192 bits): adivinhar é impossível, então errar não conta tentativa;
 *  - comparação em tempo constante (MessageDigest.isEqual), para o tempo da resposta não entregar os primeiros dígitos.
 */
class CodigoEntrada(private val relogio: () -> Long, val validadeMs: Long = VALIDADE_MS) {
    companion object { const val VALIDADE_MS = 2 * 60_000L }

    private val aleatorio = SecureRandom()
    private var codigo: ByteArray? = null
    private var venceEm = 0L
    @Volatile var usadoEm = 0L   // quando foi usado pela última vez (a tela da TV fecha sozinha ao ver)
        private set

    /** Novo código (48 caracteres hex), anulando o anterior. */
    @Synchronized fun novo(): String {
        val b = ByteArray(24).also { aleatorio.nextBytes(it) }
        val texto = b.joinToString("") { "%02x".format(it) }
        codigo = texto.toByteArray()
        venceEm = relogio() + validadeMs
        return texto
    }

    /** O código confere e está no prazo? Se sim, gasta (não vale de novo). */
    @Synchronized fun usar(tentativa: String?): Boolean {
        val atual = codigo ?: return false
        if (relogio() > venceEm) { codigo = null; return false }
        if (tentativa == null || tentativa.length != atual.size) return false
        if (!MessageDigest.isEqual(atual, tentativa.toByteArray())) return false
        codigo = null
        usadoEm = relogio()
        return true
    }

    /** Há um código valendo agora? */
    @Synchronized fun ativo(): Boolean = codigo != null && relogio() <= venceEm

    @Synchronized fun cancelar() { codigo = null }
}
