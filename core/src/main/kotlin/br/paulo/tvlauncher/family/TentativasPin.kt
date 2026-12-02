package br.paulo.tvlauncher.family

/**
 * Erros do PIN no player, em Filmes e em Séries (player-11, 10/11/2026). Antes o contador ficava na memória da janela
 * (PlayerJanelas): fechar e abrir o player zerava, e dava para tentar PINs sem fim de 5 em 5. Agora fica guardado
 * (preferência "player_pin", ver PlayerJanelas) e o bloqueio cresce: 5 erros = 1 min de espera, e cada erro a mais
 * dobra (2, 4, 8... até 1 h). Acertar zera. Um dia inteiro sem errar também zera (quem errou ontem não paga hoje).
 *
 * O tempo (revisão de 02/12/2026): a espera e o "dia sem errar" andam pelo elapsedRealtime, com a conta de boots do
 * Android, nunca pela hora da TV. Antes era a hora da TV: sem Device Owner, a criança adiantava a data e o bloqueio
 * acabava (ou os erros eram esquecidos) na hora. Depois de reiniciar a TV não se sabe quanto ela ficou desligada:
 * conservador, a espera ativa recomeça inteira do boot, e o dia sem errar volta a contar do boot.
 *
 * Só lógica pura (sem Android), testada em TentativasPinTest; quem lê e grava as preferências é o [PinCounter].
 */
object TentativasPin {
    const val ERROS_LIVRES = 5
    const val ESPERA_BASE_MS = 60_000L
    const val ESPERA_MAX_MS = 60 * 60_000L
    const val ESQUECER_MS = 24 * 60 * 60_000L

    /**
     * O agora nos três relógios: a hora da TV ([parede], só para guardar e para o estado antigo), o elapsedRealtime
     * ([elapsed], não anda para trás nem pula com a data) e a conta de boots ([boot]; 0 = o sistema não informa).
     */
    data class Agora(val parede: Long, val elapsed: Long, val boot: Int)

    /**
     * Erros seguidos e o momento do último erro ([elapsedErro] no boot [boot]), com a espera ([esperaMs]) contada a
     * partir dele. [bloqueadoAte] e [ultimoErro] são a hora da TV, gravados como antes (chaves "ate" e "ultimo"): uma
     * versão anterior do app lê o mesmo contador. [elapsedErro] < 0 = estado gravado por uma versão anterior (só hora
     * da TV); vale como antes até o próximo erro ou acerto, que já grava o formato novo.
     */
    data class Estado(
        val erros: Int = 0,
        val bloqueadoAte: Long = 0,
        val ultimoErro: Long = 0,
        val elapsedErro: Long = -1,
        val esperaMs: Long = 0,
        val boot: Int = 0,
    )

    /** A TV reiniciou desde [e]? A conta de boots mudou, ou o elapsedRealtime recomeçou (voltou para trás). */
    private fun reiniciou(e: Estado, agora: Agora): Boolean =
        (e.boot > 0 && agora.boot > 0 && e.boot != agora.boot) || agora.elapsed < e.elapsedErro

    /**
     * O estado de agora, no boot de agora: esquece os erros velhos (24 h de elapsedRealtime sem errar) e, depois de
     * reiniciar, põe o último erro no boot (elapsed 0): a espera recomeça inteira e o dia sem errar volta a contar.
     */
    fun normalizar(e: Estado, agora: Agora): Estado {
        if (e.erros <= 0) return Estado()
        if (e.elapsedErro < 0) {
            // Estado antigo (hora da TV): como era antes, com o teto de 1 h para um relógio que voltou.
            if (agora.parede - e.ultimoErro > ESQUECER_MS) return Estado()
            val falta = (e.bloqueadoAte - agora.parede).coerceIn(0L, ESPERA_MAX_MS)
            return Estado(e.erros, agora.parede + falta, agora.parede, agora.elapsed, falta, agora.boot)
        }
        val espera = e.esperaMs.coerceIn(0L, ESPERA_MAX_MS)
        val base = if (reiniciou(e, agora)) e.copy(elapsedErro = 0L, esperaMs = espera, boot = agora.boot)
            else if (espera == e.esperaMs) e else e.copy(esperaMs = espera)
        return if (agora.elapsed - base.elapsedErro > ESQUECER_MS) Estado() else base
    }

    /** Quanto falta para poder tentar de novo (0 = pode tentar já). */
    fun espera(e: Estado, agora: Agora): Long {
        val n = normalizar(e, agora)
        if (n.erros == 0) return 0L
        return (n.elapsedErro + n.esperaMs - agora.elapsed).coerceIn(0L, ESPERA_MAX_MS)
    }

    /** Registra um erro. Do 5º erro em diante, bloqueia por 1 min, 2, 4... até 1 h. */
    fun errou(e: Estado, agora: Agora): Estado {
        val n = normalizar(e, agora).erros + 1
        val ms = if (n < ERROS_LIVRES) 0L
            else (ESPERA_BASE_MS shl (n - ERROS_LIVRES).coerceAtMost(10)).coerceAtMost(ESPERA_MAX_MS)
        return Estado(n, if (ms > 0) agora.parede + ms else 0L, agora.parede, agora.elapsed, ms, agora.boot)
    }

    /** Acertou: zera tudo. */
    fun acertou(): Estado = Estado()

    /**
     * Depois de conferir um PIN digitado na TV, num contador que também guarda o PIN dos pais (prefs "config_pin" ou
     * "player_pin"; revisão de 02/12/2026). Só o PIN dos pais zera. O das crianças passa mas deixa os erros como estão:
     * senão uma criança que sabe o PIN da família zerava a espera entre uma tentativa e outra e ia chutando o dos pais
     * sem fim. Nenhum dos dois = mais um erro. Toda caixa que aceita o PIN da família passa por aqui (PinFamiliaGateTest).
     */
    fun conferido(e: Estado, agora: Agora, pinDosPais: Boolean, pinDaFamilia: Boolean): Estado = when {
        pinDosPais -> acertou()
        pinDaFamilia -> e
        else -> errou(e, agora)
    }

    /** Minutos para mostrar na tela (arredonda para cima: 10 s de espera aparece como "1 min"). */
    fun minutos(esperaMs: Long): Int = ((esperaMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
}
