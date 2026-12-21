package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.ClockAge

/**
 * Regras puras da rede de segurança do DNS fixo (14/12/2026, refeita a pedido do Paulo: "a solução me pareceu preguiçosa").
 * Testadas no PC em DnsFallbackTest; quem mexe no sistema é [Dns].
 *
 * Porquê: numa TV da família "DNS fora do ar" = "internet quebrada", e o Android não sai sozinho de um servidor fixo mudo.
 * Para quê: a casa continua navegando E protegida, e volta sozinha ao servidor que a pessoa escolheu assim que ele responde.
 * Como, em três partes:
 *  1. Histerese: só troca depois de [FALHAS_PARA_TROCAR] falhas dentro de [JANELA_MS]; uma queda só (Wi-Fi reconectando,
 *     roteador trocando de canal) não mexe em nada.
 *  2. Reserva protegido: troca primeiro para outro DNS criptografado com filtro de malware ([reserva]); o Automático (sem
 *     filtro) só quando o reserva também não responde.
 *  3. Volta rápida: tenta o escolhido de novo depois de [ESPERAS_MS] (1, 2, 5, 15 e 30 min, depois a cada 30), e também
 *     quando a rede muda ou fica validada ([MIN_ENTRE_TENTATIVAS_MS] entre duas tentativas forçadas).
 * Relógio: toda idade passa pelo [ClockAge] (relógio que voltou = marca velhíssima).
 */
object DnsFallback {
    const val FALHAS_PARA_TROCAR = 3
    const val JANELA_MS = 2 * 60_000L
    /** Espera entre uma conferência e a seguinte enquanto as falhas se acumulam (3 cabem em [JANELA_MS] com ~10 s de teste cada). */
    const val RECONFERIR_MS = 40_000L

    /** As falhas que ainda contam: dentro da janela. Uma marca no futuro além da folga do [ClockAge] não conta. */
    fun recentes(falhas: List<Long>, agoraMs: Long): List<Long> =
        falhas.filter { ClockAge.of(it, agoraMs) <= JANELA_MS }.takeLast(FALHAS_PARA_TROCAR)

    /** Duas falhas a menos disto uma da outra são a mesma queda (dois chamadores conferindo no mesmo instante). */
    const val MIN_ENTRE_FALHAS_MS = 20_000L

    /**
     * Soma uma falha vista em [agoraMs] às [falhas] e devolve a lista nova (só as que ainda contam). Uma falha colada à
     * anterior (menos de [MIN_ENTRE_FALHAS_MS]) não conta de novo: sem isso, HOME retomada + guardião + rede no mesmo
     * minuto fariam as 3 falhas de uma queda só.
     */
    fun registrar(falhas: List<Long>, agoraMs: Long): List<Long> {
        val vivas = falhas.filter { ClockAge.of(it, agoraMs) <= JANELA_MS }
        val ultima = vivas.lastOrNull()
        if (ultima != null && ClockAge.of(ultima, agoraMs) < MIN_ENTRE_FALHAS_MS) return vivas
        return (vivas + agoraMs).takeLast(FALHAS_PARA_TROCAR)
    }

    /** Já são falhas bastantes, e próximas o bastante, para trocar de servidor? */
    fun deveTrocar(falhas: List<Long>, agoraMs: Long): Boolean = recentes(falhas, agoraMs).size >= FALHAS_PARA_TROCAR

    // ------------------------------------------------------------------------------------------------- reserva

    const val QUAD9 = "dns.quad9.net"
    const val CLOUDFLARE_SEGURO = "security.cloudflare-dns.com"

    /**
     * O reserva de [escolhido]: Quad9 (bloqueia malware), ou Cloudflare com filtro de malware quando o escolhido já é o
     * Quad9. Os dois são DNS sobre TLS, como o escolhido; nenhum filtro de família (não há um aberto e confiável que
     * sirva de reserva para todos), mas os dois bloqueiam sites de golpe e vírus, o que o Automático não faz.
     */
    fun reserva(escolhido: String): String =
        if (escolhido.equals(QUAD9, ignoreCase = true)) CLOUDFLARE_SEGURO else QUAD9

    /**
     * Endereços fixos dos reservas (publicados por Quad9 e Cloudflare). Com o escolhido mudo no modo fixo, o Android não
     * resolve nome nenhum para o app, então perguntar "onde fica o reserva?" pelo DNS falharia; o certificado continua
     * conferido contra o NOME do reserva ([Dns.servidorResponde]).
     */
    fun enderecos(host: String): List<ByteArray> = when (host.lowercase()) {
        QUAD9 -> listOf(byteArrayOf(9, 9, 9, 9), byteArrayOf(149.toByte(), 112, 112, 112))
        CLOUDFLARE_SEGURO -> listOf(byteArrayOf(1, 1, 1, 2), byteArrayOf(1, 0, 0, 2))
        else -> emptyList()
    }

    /**
     * O sistema está no estado que a queda pôs? [reservaEmUso] = o reserva gravado (null = foi para o Automático).
     * Fora dele (a pessoa escolheu outro DNS, o AdGuard ligou, linha de base de fábrica) a marca de queda é velha.
     */
    fun noEstadoDaQueda(modo: Dns.Modo, host: String?, reservaEmUso: String?): Boolean =
        if (reservaEmUso == null) modo == Dns.Modo.AUTOMATICO
        else modo == Dns.Modo.HOST && host.equals(reservaEmUso, ignoreCase = true)

    // ------------------------------------------------------------------------------------------------- volta

    /** Espera antes de cada tentativa de voltar ao escolhido, contada da queda ou da tentativa anterior. */
    val ESPERAS_MS = listOf(1L, 2L, 5L, 15L, 30L).map { it * 60_000L }
    /** Duas tentativas forçadas (rede mudou ou ficou validada) nunca ficam a menos disto uma da outra. */
    const val MIN_ENTRE_TENTATIVAS_MS = 60_000L

    /** Espera antes da tentativa número [feitas] + 1 (depois da última da lista, repete a última: a cada 30 min). */
    fun espera(feitas: Int): Long = ESPERAS_MS[feitas.coerceIn(0, ESPERAS_MS.size - 1)]

    /** Quanto falta (ms, 0 = já) para a próxima tentativa, contando de [ultimaMs] (queda ou última tentativa). */
    fun faltaParaTentar(feitas: Int, agoraMs: Long, ultimaMs: Long): Long {
        if (ultimaMs <= 0L) return 0L
        val idade = ClockAge.of(ultimaMs, agoraMs)   // relógio que voltou = idade infinita: tenta já
        return (espera(feitas) - idade).coerceAtLeast(0L)
    }

    /**
     * Tenta voltar ao servidor que caiu agora? Só com TUDO isto:
     *  - há marca de queda ([caiu]) e o sistema segue no estado que a queda pôs ([noEstado]);
     *  - o Wi-Fi está validado (internet de pé; sem ela o teste falharia por outro motivo);
     *  - nenhuma pausa do AdGuard está correndo e o servidor que caiu não é o do AdGuard (o AdGuard tem a volta dele);
     *  - chegou a hora da espera crescente ([faltaParaTentar]), ou [forcar] (rede mudou/validou) e a última tentativa
     *    foi há [MIN_ENTRE_TENTATIVAS_MS] ou mais.
     */
    fun deveTentarVoltar(caiu: String?, noEstado: Boolean, wifiValidado: Boolean, pausaAdGuard: Boolean,
                         caiuEhDoAdGuard: Boolean, feitas: Int, agoraMs: Long, ultimaMs: Long, forcar: Boolean = false): Boolean {
        if (caiu.isNullOrBlank() || !noEstado) return false
        if (!wifiValidado || pausaAdGuard || caiuEhDoAdGuard) return false
        if (faltaParaTentar(feitas, agoraMs, ultimaMs) == 0L) return true
        return forcar && ClockAge.of(ultimaMs, agoraMs) >= MIN_ENTRE_TENTATIVAS_MS
    }
}
