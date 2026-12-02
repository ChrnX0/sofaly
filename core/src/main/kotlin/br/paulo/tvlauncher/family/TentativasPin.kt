package br.paulo.tvlauncher.family

/**
 * Erros do PIN no player, em Filmes e em Séries (player-11, 10/11/2026). Antes o contador ficava na memória da janela
 * (PlayerJanelas): fechar e abrir o player zerava, e dava para tentar PINs sem fim de 5 em 5. Agora fica guardado
 * (preferência "player_pin", ver PlayerJanelas) e o bloqueio cresce: 5 erros = 1 min de espera, e cada erro a mais
 * dobra (2, 4, 8... até 1 h). Acertar zera. Um dia inteiro sem errar também zera (quem errou ontem não paga hoje).
 *
 * O tempo (revisão de 02/12/2026): a espera e o "dia sem errar" andam pelo elapsedRealtime, com a conta de boots do
 * Android, nunca pela hora da TV. Antes era a hora da TV: sem Device Owner, a criança adiantava a data e o bloqueio
 * acabava (ou os erros eram esquecidos) na hora. Depois de reiniciar a TV não se sabe ao certo quanto ela ficou
 * desligada: a espera ativa recomeça do boot com o que faltava quando o contador foi visto por último (nunca menos por
 * causa da hora da TV). Para o dia sem errar, o tempo desde a última vez visto conta pela hora da TV quando ela não
 * voltou (a regra do TempoTela.refAoSubir); hora para trás = conta só o tempo desde o boot.
 * Diferente do TempoTela (que grava a cada minuto), o contador só é visto quando uma caixa de PIN abre: o "visto" pode
 * ser de muitas horas antes de desligar, então um salto maior que 16 h vale 16 h em vez de nada. Sem isso, uma TV
 * desligada da tomada toda noite nunca esquecia os erros, e o bloqueio crescia até 1 h até para quem só errou o PIN da
 * família.
 *
 * O teto do crédito da hora da TV é por sequência de erros, não por reinício (revisão de 02/12/2026): [Estado.credito]
 * soma o que a hora da TV já deu (além do elapsedRealtime) em todos os reinícios desde o último erro, e essa soma fica
 * em [DESLIGADA_MAX_MS]; errar de novo (ou esquecer, ou acertar) zera. Antes o teto era de 16 h por reinício e só valia
 * com espera ativa: com 4 erros (sem espera) ou logo depois de cumprir a espera, dois reinícios com a data 16 h à
 * frente somavam 32 h e esqueciam os erros, e dava para chutar o PIN sem fim na velocidade de reiniciar (umas 1700
 * vezes por dia, simulado). Agora esquecer pede pelo menos [ESQUECER_MS] - [DESLIGADA_MAX_MS] (8 h) de elapsedRealtime
 * depois do último erro, com quantos reinícios forem; a TV desligada da tomada uma noite esquece depois da noite mais
 * o resto com a TV ligada. Risco que sobra (aceito, como no TempoTela; sem Device Owner a hora da TV não fica
 * travada): adiantar a data esquece os erros depois de 8 h de TV ligada em vez de 24 h, e a criança ganha 5 tentativas
 * novas a cada rodada (umas 30 por dia no total, contando as esperas; ver TentativasPinTest.ataqueComReiniciosTemTeto).
 * O custo para quem é honesto: o tempo ligada num boot anterior depois da última caixa de PIN aberta só conta dentro
 * das mesmas 16 h, então duas noites seguidas com pouco uso entre elas podem esquecer os erros algumas horas depois do
 * que antes. Com espera ativa, o crédito ainda para antes de completar o dia: o esquecimento só vem depois que a espera
 * que recomeçou acaba em tempo de verdade neste boot. A espera ativa nunca encurta nem some por causa da hora da TV.
 *
 * Só lógica pura (sem Android), testada em TentativasPinTest; quem lê e grava as preferências é o [PinCounter], que
 * grava de volta o estado normalizado ([normalizar]) a cada leitura que o muda (só "visto"/"visto_elapsed" quando
 * foi só isso que mudou, ver [soVisto]).
 */
object TentativasPin {
    const val ERROS_LIVRES = 5
    const val ESPERA_BASE_MS = 60_000L
    const val ESPERA_MAX_MS = 60 * 60_000L
    const val ESQUECER_MS = 24 * 60 * 60_000L

    /** O máximo que a hora da TV soma ao tempo desde o erro num reinício (o mesmo valor do TempoTela.DESLIGADA_MAX_MS). */
    const val DESLIGADA_MAX_MS = 16 * 60 * 60_000L

    /** [Estado.elapsedErro] de um estado gravado por uma versão anterior (só a hora da TV, sem a chave "elapsed"). */
    const val SEM_ELAPSED = Long.MIN_VALUE

    /**
     * O agora nos três relógios: a hora da TV ([parede], só para guardar e para medir o tempo desligada), o
     * elapsedRealtime ([elapsed], não anda para trás nem pula com a data) e a conta de boots ([boot]; 0 = o sistema não
     * informa).
     */
    data class Agora(val parede: Long, val elapsed: Long, val boot: Int)

    /**
     * Erros seguidos e o momento do último erro ([elapsedErro], no relógio do boot [boot]; fica negativo quando o erro
     * foi antes deste boot), com a espera ([esperaMs]) contada a partir dele. [bloqueadoAte] e [ultimoErro] são a hora
     * da TV, gravados como antes (chaves "ate" e "ultimo"): uma versão anterior do app lê o mesmo contador.
     * [vistoParede]/[vistoElapsed]: a última vez que o contador foi lido ou gravado (hora da TV e elapsedRealtime), de
     * onde se mede o tempo desligada depois de reiniciar. [elapsedErro] = [SEM_ELAPSED]: estado de uma versão anterior
     * (só hora da TV); a primeira leitura o converte ([normalizar]). [credito]: o tempo que a hora da TV já somou ao
     * tempo desde o erro (além do elapsedRealtime), em todos os reinícios desde o último erro; até [DESLIGADA_MAX_MS].
     */
    data class Estado(
        val erros: Int = 0,
        val bloqueadoAte: Long = 0,
        val ultimoErro: Long = 0,
        val elapsedErro: Long = SEM_ELAPSED,
        val esperaMs: Long = 0,
        val boot: Int = 0,
        val vistoParede: Long = 0,
        val vistoElapsed: Long = 0,
        val credito: Long = 0,
    )

    /** A espera depois de [n] erros seguidos: nenhuma até o 5º, então 1 min, 2, 4... até 1 h. */
    fun esperaDe(n: Int): Long = if (n < ERROS_LIVRES) 0L
        else (ESPERA_BASE_MS shl (n - ERROS_LIVRES).coerceAtMost(10)).coerceAtMost(ESPERA_MAX_MS)

    /** A TV reiniciou desde [e]? A conta de boots mudou, ou o elapsedRealtime recomeçou (voltou para trás). */
    private fun reiniciou(e: Estado, agora: Agora): Boolean =
        (e.boot > 0 && agora.boot > 0 && e.boot != agora.boot) || agora.elapsed < e.vistoElapsed

    /**
     * O estado de agora, no boot de agora, visto agora:
     * - estado de uma versão anterior (só a hora da TV): se o último erro ("ultimo") foi mais de um dia antes da hora
     *   da TV de agora, esquece (uma conversão só, na primeira leitura depois de atualizar; a criança não consegue
     *   criar um estado nesse formato). Senão, ou com "ultimo" no futuro, conservador: como se o último erro fosse
     *   agora, neste boot (a espera recomeça inteira);
     * - depois de reiniciar: a espera recomeça do boot com o que faltava quando foi visto por último; o tempo desde o
     *   erro ganha o elapsedRealtime deste boot mais o que a hora da TV diz a mais desde a última vez visto, até 16 h
     *   somando todos os reinícios desde o último erro ([Estado.credito]; ver o KDoc do objeto). Com espera ativa, o
     *   tempo até o boot fica abaixo de um dia menos o que falta da espera: só se esquece depois de cumpri-la neste boot;
     * - 24 h de elapsedRealtime (mais o tempo desligada) sem errar esquecem os erros.
     */
    fun normalizar(e: Estado, agora: Agora): Estado {
        if (e.erros <= 0) return Estado()
        if (e.elapsedErro == SEM_ELAPSED) {
            if (agora.parede >= e.ultimoErro && agora.parede - e.ultimoErro > ESQUECER_MS) return Estado()
            val ms = esperaDe(e.erros)
            return Estado(e.erros, if (ms > 0) agora.parede + ms else 0L, agora.parede, agora.elapsed, ms, agora.boot,
                agora.parede, agora.elapsed)
        }
        if (e.elapsedErro < -ESQUECER_MS) return Estado()   // o erro foi mais de um dia antes deste boot
        // Teto da espera: 1 h a partir do erro, ou do boot quando o erro foi antes dele (elapsedErro negativo).
        val teto = ESPERA_MAX_MS + (-e.elapsedErro).coerceAtLeast(0L)
        val base = e.copy(esperaMs = e.esperaMs.coerceIn(0L, teto), vistoElapsed = e.vistoElapsed.coerceAtLeast(e.elapsedErro),
            credito = e.credito.coerceIn(0L, DESLIGADA_MAX_MS))
        val n = if (reiniciou(base, agora)) {
            // Tempo do erro até a última vez visto (exato, mesmo boot, mais o crédito de reinícios anteriores) mais o de
            // lá até agora: o elapsedRealtime deste boot e, quando a hora da TV não voltou, o que ela diz a mais. Esse a
            // mais é o crédito, até 16 h somando todos os reinícios desde o último erro.
            val desdeVisto = agora.parede - base.vistoParede
            val pedido = if (desdeVisto >= 0L) (desdeVisto.coerceAtMost(DESLIGADA_MAX_MS) - agora.elapsed).coerceAtLeast(0L) else 0L
            val credito = pedido.coerceAtMost(DESLIGADA_MAX_MS - base.credito)
            // O que faltava da espera quando visto por último recomeça do boot (elapsed 0), nunca menos.
            val faltava = (base.elapsedErro + base.esperaMs - base.vistoElapsed).coerceIn(0L, ESPERA_MAX_MS)
            val antes = base.vistoElapsed - base.elapsedErro
            val bruto = antes + agora.elapsed + credito
            // Com espera ativa, o tempo do erro até o boot fica em no máximo um dia menos o que falta: o dia sem errar
            // só completa depois que a espera acaba em elapsedRealtime neste boot.
            val decorrido = if (faltava > 0) minOf(bruto, ESQUECER_MS - faltava + agora.elapsed) else bruto
            val dado = (decorrido - antes - agora.elapsed).coerceIn(0L, credito)   // o crédito que valeu de fato
            val elapsedErro = agora.elapsed - decorrido   // <= 0: o erro foi antes deste boot
            base.copy(elapsedErro = elapsedErro, esperaMs = if (faltava > 0) faltava - elapsedErro else 0L,
                bloqueadoAte = if (faltava > 0) agora.parede - agora.elapsed + faltava else 0L, boot = agora.boot,
                credito = base.credito + dado)
        } else base
        if (agora.elapsed - n.elapsedErro > ESQUECER_MS) return Estado()
        return n.copy(vistoParede = agora.parede, vistoElapsed = agora.elapsed)
    }

    /**
     * [novo] difere de [lido] só na última vez visto ([Estado.vistoParede]/[Estado.vistoElapsed])? Então basta gravar
     * essas duas chaves (PinCounter.current): regravar erros e espera a cada leitura, de outro processo, podia pôr uma
     * cópia velha por cima de um erro recém-gravado.
     */
    fun soVisto(lido: Estado, novo: Estado): Boolean =
        novo != lido && novo == lido.copy(vistoParede = novo.vistoParede, vistoElapsed = novo.vistoElapsed)

    /** O estado que vale guardar depois de ler: o normalizado, ou null quando não mudou (nada a gravar). */
    fun aGravar(lido: Estado, agora: Agora): Estado? = normalizar(lido, agora).takeIf { it != lido }

    /** Quanto falta para poder tentar de novo (0 = pode tentar já). */
    fun espera(e: Estado, agora: Agora): Long {
        val n = normalizar(e, agora)
        if (n.erros == 0) return 0L
        return (n.elapsedErro + n.esperaMs - agora.elapsed).coerceIn(0L, ESPERA_MAX_MS)
    }

    /** Registra um erro. Do 5º erro em diante, bloqueia por 1 min, 2, 4... até 1 h. */
    fun errou(e: Estado, agora: Agora): Estado {
        val n = normalizar(e, agora).erros + 1
        val ms = esperaDe(n)
        return Estado(n, if (ms > 0) agora.parede + ms else 0L, agora.parede, agora.elapsed, ms, agora.boot, agora.parede, agora.elapsed)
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
