package br.paulo.tvlauncher.settings

import android.content.Context
import br.paulo.tvlauncher.BuildConfig

/**
 * Planos Básico / Pro / Ultra (degrau 1, "venda sem atrito", 15/11/2026): o PONTO ÚNICO de checagem.
 *
 * Toda tela que um dia ficar restrita pergunta aqui ([permite]); nenhuma decide sozinha. A divisão segue os docs
 * aprovados pelo Paulo ("Grátis e Premium" e "Estratégia: Básico, Pro e Ultra", 15/11/2026) e mora só na tabela
 * [MINIMO]: mudar um recurso de plano é mudar uma linha.
 *
 * Venda (16/11/2026): só no build da Play com `-Pvenda` ([VENDA_ATIVA]), pela cobrança da Play (CobrancaPlay.kt).
 * O APK do site e a Sala continuam Ultra para todo mundo. Puro (PlanosTest), menos [atual].
 */
object Planos {
    /**
     * Liga a cobrança: só no build da Play E com `-Pvenda` (03/12/2026: planos e preços ainda não decididos, então a Play
     * sai sem venda). Sem venda, todo aparelho é tratado como Ultra (nada muda para a Sala nem para o teste fechado).
     */
    val VENDA_ATIVA: Boolean get() = vendaLigada(BuildConfig.PLAY, BuildConfig.VENDA_PLAY)

    /** Pura (PlanosTest): a venda exige a build da Play e a chave `-Pvenda`. */
    fun vendaLigada(play: Boolean, venda: Boolean) = play && venda
    const val PAGINA = "https://chrnx0.github.io/sofaly/plans.html"

    enum class Plano { BASICO, PRO, ULTRA }

    enum class Recurso {
        IPTV_VARIAS_LISTAS, IPTV_TV_DE_VOLTA, IPTV_BLOQUEIO, IPTV_GRAVACAO,
        LISTAS_TRAKT_SIMKL, PAINEL_COMPLETO, FORA_DE_CASA, CLAUDE_MCP, ROTINAS, HOME_ASSISTANT, UNIDADE_DE_REDE,
        TEMAS_TODOS, BACKUP_NUVEM,
        CLIMA_3_MODELOS, FICHAS_TMDB, LEGENDA_AUTOMATICA, SUPORTE_COM_PRAZO,
        /** Degrau 3 (15/11/2026): pedido de ajuda, lembrete com aviso à família, TV que não ligou (CuidarDeLonge). */
        CUIDAR_DE_LONGE,
        // Extras (15/11/2026): emprestar o shell e o Device Owner a outros apps (ShizukuEmbutido, depois o Dhizuku).
        PODER_EMPRESTADO,
        // Degraus 3 e 4: divisão escolhida pelo Paulo em 17/11/2026 (revisão dos degraus, T2). Ficam no Básico (por isso
        // não estão aqui): receitas prontas, cenas prontas, relatar problema, hóspede, recado e foto da família DENTRO de casa.
        /** Pro: o link da família (recado e foto de fora de casa, FamiliaConectada). */
        FAMILIA_LINK,
        /** Pro: recado em vídeo, som no fone, continuar em outra TV, plugins na tela inicial. */
        RECADO_VIDEO, SOM_NO_FONE, CONTINUAR_OUTRA_TV, PLUGINS,
        /** Ultra: várias casas no app do celular, sessão junto e o que usar o servidor da Sofaly (custo recorrente). */
        VARIAS_CASAS, SESSAO_JUNTO, SERVIDOR_SOFALY,
        /** Ouvir (Paulo, 17/11/2026): podcasts no Básico; buscar e "em alta" (Podcast Index, pelo servidor nosso) no Pro. */
        PODCAST_BUSCA,
        /** Cartões próprios da tela inicial (HomeCards, Paulo 18/11/2026: "os cartões de dados são do Pro"). */
        CARTOES_HOME,
        /**
         * Fontes de dados pagas (Paulo, 19/11/2026: "o que existir de alternativa grátis hoje usa para o plano básico,
         * o que for pago começa no pro e para o ultra ficam os mais especiais"). Quem escolhe a fonte é o DataSources.kt.
         * Pro: previsão da WeatherAPI (chance de chuva de verdade e qualidade do ar) e a nota do Simkl sem conta (licença).
         */
        CLIMA_PRO, SIMKL_NOTA_TODOS,
    }

    /** O plano mínimo de cada recurso. O que não está aqui é do Básico (tela inicial, protetor, despertador, player...). */
    val MINIMO: Map<Recurso, Plano> = mapOf(
        Recurso.IPTV_VARIAS_LISTAS to Plano.PRO, Recurso.IPTV_TV_DE_VOLTA to Plano.PRO,
        Recurso.IPTV_BLOQUEIO to Plano.PRO, Recurso.IPTV_GRAVACAO to Plano.PRO,
        Recurso.LISTAS_TRAKT_SIMKL to Plano.PRO, Recurso.PAINEL_COMPLETO to Plano.PRO,
        Recurso.FORA_DE_CASA to Plano.PRO, Recurso.CLAUDE_MCP to Plano.PRO, Recurso.ROTINAS to Plano.PRO,
        Recurso.HOME_ASSISTANT to Plano.PRO, Recurso.UNIDADE_DE_REDE to Plano.PRO,
        Recurso.TEMAS_TODOS to Plano.PRO, Recurso.BACKUP_NUVEM to Plano.PRO, Recurso.PODER_EMPRESTADO to Plano.PRO,
        Recurso.PODCAST_BUSCA to Plano.PRO, Recurso.CARTOES_HOME to Plano.PRO,
        Recurso.CLIMA_3_MODELOS to Plano.ULTRA, Recurso.FICHAS_TMDB to Plano.PRO,   // TMDB: pago, começa no Pro (19/11/2026)
        Recurso.CLIMA_PRO to Plano.PRO, Recurso.SIMKL_NOTA_TODOS to Plano.PRO,
        Recurso.LEGENDA_AUTOMATICA to Plano.ULTRA, Recurso.SUPORTE_COM_PRAZO to Plano.ULTRA,
        Recurso.CUIDAR_DE_LONGE to Plano.ULTRA,
        Recurso.FAMILIA_LINK to Plano.PRO, Recurso.RECADO_VIDEO to Plano.PRO, Recurso.SOM_NO_FONE to Plano.PRO,
        Recurso.CONTINUAR_OUTRA_TV to Plano.PRO, Recurso.PLUGINS to Plano.PRO,
        Recurso.VARIAS_CASAS to Plano.ULTRA, Recurso.SESSAO_JUNTO to Plano.ULTRA, Recurso.SERVIDOR_SOFALY to Plano.ULTRA,
    )

    fun permite(plano: Plano, r: Recurso) = plano.ordinal >= (MINIMO[r] ?: Plano.BASICO).ordinal

    /**
     * AINDA NÃO APLICADO (Paulo, 01/12/2026: "ainda não aplicado mesmo, porque eu não decidi como vai ser"): recursos que
     * estão na tabela [MINIMO] mas que nenhuma tela confere, então hoje ficam liberados em qualquer plano. A tabela é o
     * rascunho dos planos; quando um deles passar a ser conferido no código, sai daqui (PlanosTest.naoAplicadoBateComOCodigo).
     */
    val NAO_APLICADO: Set<Recurso> = setOf(
        Recurso.IPTV_VARIAS_LISTAS, Recurso.IPTV_TV_DE_VOLTA, Recurso.IPTV_GRAVACAO, Recurso.LISTAS_TRAKT_SIMKL,
        Recurso.PAINEL_COMPLETO, Recurso.FORA_DE_CASA, Recurso.CLAUDE_MCP, Recurso.ROTINAS, Recurso.HOME_ASSISTANT,
        Recurso.UNIDADE_DE_REDE, Recurso.TEMAS_TODOS, Recurso.BACKUP_NUVEM, Recurso.LEGENDA_AUTOMATICA,
        Recurso.SUPORTE_COM_PRAZO, Recurso.VARIAS_CASAS, Recurso.SERVIDOR_SOFALY,
    )

    /** Quantas listas IPTV cabem (Básico 1; Pro e Ultra sem limite). */
    fun listasIptv(plano: Plano) = if (plano == Plano.BASICO) 1 else Int.MAX_VALUE
    /** Quantas TVs da mesma casa a compra cobre. */
    fun tvsPorCompra(plano: Plano) = if (plano == Plano.ULTRA) 3 else 1
    /**
     * Temas liberados no Básico (os outros pedem o Pro). Meu fundo (foto, GIF ou vídeo da pessoa) entrou no Básico por
     * decisão do Paulo (01/12/2026): nas avaliações dos concorrentes a queixa mais citada é "tudo é pago / o que era
     * grátis virou pago", e o exemplo número um é justamente pôr a própria foto de fundo. Junto veio a promessa pública
     * "o que é grátis continua grátis": nada sai do Básico (PlanosTest.promessaDoBasico guarda a lista). Plugin de
     * fundo segue Pro (Recurso.PLUGINS). Pelo nome de [Tema] (que mora no :ui, acima deste módulo); PlanosTest confere
     * que cada nome existe.
     */
    val TEMAS_BASICO = setOf("ESCURO", "GALERIA", "CEU",   // Céu: satélite e mapa sem custo
        "MEU")   // Meu fundo: o arquivo é da pessoa, não custa nada para nós

    /** Onde a cobrança da Play (CobrancaPlay, no app) guarda o plano comprado; aqui só se lê. */
    const val PREFS_COBRANCA = "cobranca"
    const val CHAVE_PLANO = "plano"
    /** Última vez que a Play respondeu (ms). */
    const val CHAVE_CONFERIDO = "conferido"
    /** Quanto tempo o plano guardado vale sem conseguir falar com a Play (TV sem internet, Play fora do ar). */
    const val VALIDADE_MS = 14L * 24 * 3600 * 1000

    /** O plano guardado ainda vale? [conferidoMs] = última vez que a Play respondeu. */
    fun guardadoValido(conferidoMs: Long, agoraMs: Long): Boolean = conferidoMs > 0 && agoraMs - conferidoMs in 0..VALIDADE_MS

    /** O plano que a cobrança guardou; Básico se nunca guardou ou se passou de [VALIDADE_MS] sem resposta da Play. */
    fun planoGuardado(ctx: Context): Plano {
        val p = ctx.getSharedPreferences(PREFS_COBRANCA, Context.MODE_PRIVATE)
        if (!guardadoValido(p.getLong(CHAVE_CONFERIDO, 0), System.currentTimeMillis())) return Plano.BASICO
        return runCatching { Plano.valueOf(p.getString(CHAVE_PLANO, "BASICO")!!) }.getOrDefault(Plano.BASICO)
    }

    /** O plano deste aparelho. Sem venda ativa: Ultra. Com venda: o que a cobrança da Play guardou. */
    fun atual(ctx: Context): Plano = if (!VENDA_ATIVA) Plano.ULTRA else planoGuardado(ctx)

    fun permite(ctx: Context, r: Recurso) = permite(atual(ctx), r)

    /** Para o adb e o painel: o plano e o que cada recurso exige. */
    fun texto(plano: Plano): String = buildString {
        append("plano: $plano (venda ${if (VENDA_ATIVA) "ativa" else "desligada: tudo liberado"})\n")
        Recurso.values().forEach {
            val estado = if (it in NAO_APLICADO) "ainda não aplicado" else if (permite(plano, it)) "ok" else "bloqueado"
            append("${it.name}: ${MINIMO[it]} $estado\n")
        }
    }.trimEnd()
}
