package br.paulo.tvlauncher.settings

import android.content.Context

/**
 * Chaves liga/desliga das ideias da pesquisa de 10/11/2026 (launchers parecidos). Ficam num arquivo de preferências
 * só delas ("extras") e numa tela só delas (ExtrasActivity), para não mexer na tela de Configurações, que está em
 * vários PRs abertos ao mesmo tempo.
 *
 * Cada chave tem o padrão escolhido pelo risco: o que é invisível e reversível vem ligado; o que muda o que a família
 * vê, ou grava dados, vem desligado.
 */
object Extras {
    private const val ARQUIVO = "extras"

    enum class Chave(val padrao: Boolean) {
        /** Atualização do sistema só entre 3h e 5h (DevicePolicyManager.setSystemUpdatePolicy). */
        JANELA_OTA(true),
        /** "Forçar parada" e "Limpar dados" travados no launcher e na VPN fixa (setUserControlDisabledPackages). */
        TRAVAR_CRITICOS(true),
        /** Mexer na organização da HOME (menu do OK segurado) pede o PIN do painel. */
        PIN_HOME(false),
        /** Escurecer e esquentar a tela no horário da noite. */
        FILTRO_NOTURNO(false),
        /** Cor de destaque tirada do fundo (tema Galeria). */
        COR_DO_FUNDO(false),
        /** Diário de DNS por app (registro de rede do Device Owner). Grava na TV o que cada app acessou. */
        DIARIO_DNS(false),
        /** Reaplicar a limpeza de apps depois de uma atualização do sistema. */
        DEBLOAT_POS_OTA(true),
        // 2ª leva (10/11/2026, "faz tudo"): ver NoiteRegras.kt
        /** Hora de dormir: no horário, só os apps da lista abrem e o volume tem teto. Desligar pede o PIN. */
        HORA_DORMIR(false),
        /** Tocando agora: ver o que toca e pausar pelo painel (precisa do acesso às sessões de mídia, pelo shell). */
        TOCANDO_AGORA(false),
        /** Modo leve: animações do Android em 0,5x (desligar volta os valores de antes). */
        MODO_LEVE(false),
        /** Clique baixo a cada seta/OK nas telas do launcher. */
        SOM_NAVEGACAO(false),
        /** Recado por link (formato TvOverlay/PiPup, para o Home Assistant). Sem link criado, não faz nada. */
        RECADO_LINK(false),
        /** Ideia grande 3: o Claude pode ver a tela pelo MCP (ferramenta ver_tela). A TV avisa cada vez. */
        VER_TELA(false),
        // Ideias de 12/11/2026 (brainstorm 3)
        /** Desligar suave: nos 5 min finais do timer de sono, tela escurece e volume desce aos poucos. */
        SONO_SUAVE(true),
        /**
         * Mural da família (lista de compras, recados fixos): no painel rápido, no descanso e na Ilha. Ligado por padrão
         * desde 26/11/2026 (Brainstorm item 10: recado da família que ninguém vê não serve).
         */
        MURAL(true),
        /** Presença pelo roteador UniFi: todos os celulares saíram há 15 min e ninguém mexe no controle = TV dorme. */
        PRESENCA(false),
        /**
         * "Hoje na TV" na tela Buscar (caixa vazia): o que passa agora e nas próximas 3 h nos canais que interessam.
         * Ligado por padrão desde 15/12/2026 (vieses rodada 2, OK do Paulo): função escondida atrás de chave desligada
         * ninguém descobre (efeito padrão); sem guia ou favoritos a caixa continua só com a dica.
         */
        HOJE_NA_TV(true),
        /** Retrospectiva da semana: domingo à noite, um cartão no protetor e no painel. */
        RETROSPECTIVA(false),
        /** Modo simples (para quem tem dificuldade com o controle): HOME com 6 cards grandes e nome falado. Desligar pede o PIN. */
        MODO_SIMPLES(false),
        // Ideias do estudo de 13/11/2026 (conversa 10, relógio e família)
        /** Tempo de tela por dia (ideia 33): acabou a cota, só os apps liberados abrem. Desligar pede o PIN. */
        TEMPO_TELA(false),
        /** Agenda de todas as contas Google da TV juntas (ideia 32); desligada, só a do perfil ativo. */
        AGENDA_TODAS(true),
        // Conversa 11 (14/11/2026)
        /** Ideia 48: ler em voz alta o que ganha o foco em todas as telas do launcher (VozFoco). */
        LER_FOCO(false),
        // Card Jogos (14/11/2026)
        /** Card "Jogos" na HOME; os apps de jogo saem da linha de apps. Desligado, eles voltam para lá. */
        CARD_JOGOS(true),
        /** Modo jogo: com um jogo na frente, protetor, filtro noturno e avisos esperam. */
        MODO_JOGO(true),
        /** Ligar um controle de videogame com a HOME na tela abre a tela Jogos. */
        CONTROLE_ABRE_JOGOS(false),
        // Rodada 2 (14/11/2026)
        /** Ideia 92: "Sua TV em 2026", em dezembro, um cartão no protetor com o ano (horas, apps, canal favorito). */
        RETROSPECTIVA_ANO(true),
        // Degrau 1 contra o Projectivy (15/11/2026)
        /** Entradas HDMI/AV como cards na linha de apps (EntradasTv). Só aparecem em TV que tem entrada. */
        ENTRADAS_TV(true),
        // Elevação, onda 1 (17/11/2026)
        /** 11.4 Não perturbe: durante filme, de madrugada ou com visita, os avisos esperam e voltam num resumo. */
        NAO_PERTURBE(false),
        /** Não perturbe só durante filme: avisos comuns esperam e voltam num resumo; alarme, campainha, segurança e alerta oficial passam.
         *  Ligada de fábrica (08/12/2026, Paulo: pop-up no meio do filme atrapalha). Madrugada e visita seguem a chave NAO_PERTURBE. */
        NAO_PERTURBE_FILME(true),
        /** 6.3 Abertura pronta: nos episódios, pergunta ao IntroDB onde fica a abertura (manda o episódio e, como todo
         *  pedido, o IP da casa). Ligada de fábrica; desligada, valem só as aberturas marcadas na TV (18/11/2026). */
        ABERTURA_PRONTA(true),
        // Cartões próprios da tela inicial (HomeCards, 18/11/2026). Sem nada cadastrado, as listas não mostram nada.
        /** Próximo jogo do "Meu time" no item TV da cruz. */
        CARTAO_PLACAR(true),
        /** Cotação do dia ao lado do clima (pergunta à Frankfurter, grátis; manda o IP da casa, como todo pedido). */
        CARTAO_COTACAO(false),
        /** Contagem regressiva na pílula de cima nos últimos 7 dias (datas da pessoa ou o próximo feriado). */
        CARTAO_CONTAGEM(true),
        /** Lembretes da casa na pílula de cima no dia ("Hoje: lixo reciclável") e aviso na hora marcada. */
        CARTAO_LEMBRETE_CASA(true),
        /** Aviso na pílula de cima quando um serviço cadastrado para de responder. */
        CARTAO_SERVICO(true),
        /** Fase da lua na Previsão, no protetor e no ícone do clima à noite (já existia; agora dá para desligar). */
        CARTAO_LUA(true),
        // Avisos de segurança da casa por cima de qualquer app (lacuna 5, 08/12/2026): ver HouseAlerts.kt
        /** Campainha do Home Assistant: foto da câmera por cima do que passa. Já era assim para quem tinha o sensor. */
        AVISO_CAMPAINHA(true),
        /** Câmera detectou uma pessoa desconhecida (sensor do Home Assistant). Desligado de fábrica. */
        AVISO_PESSOA(false),
        /** O alarme da casa disparou (alarm_control_panel do Home Assistant). Desligado de fábrica. */
        AVISO_ALARME(false),
    }

    /** O mesmo que [ligado]. No :player o valor já vem do dono, no processo principal (CrossProcessPrefs.kt). */
    fun ligadoAgora(ctx: Context, c: Chave): Boolean = ligado(ctx, c)

    /**
     * Chaves que só mudam com o PIN: segurança (OTA, travas, PIN da HOME), privacidade (diário de DNS, ver a tela) e a
     * hora de dormir. Um conjunto só, usado pelo painel (PainelExtras) E pela tela da TV (ExtrasActivity): antes ele
     * ficava só no painel, e pela TV qualquer um com o controle desligava o PIN da HOME sem PIN nenhum.
     */
    val CHAVES_COM_PIN: Set<Chave> = setOf(Chave.JANELA_OTA, Chave.TRAVAR_CRITICOS, Chave.PIN_HOME, Chave.DIARIO_DNS,
        Chave.HORA_DORMIR, Chave.RECADO_LINK, Chave.VER_TELA, Chave.MODO_SIMPLES, Chave.TEMPO_TELA)

    /** Chaves de família: na TV, o PIN das crianças (ideia 34) também muda estas; as outras pedem o do painel. */
    val CHAVES_FAMILIA: Set<Chave> = setOf(Chave.HORA_DORMIR, Chave.MODO_SIMPLES, Chave.TEMPO_TELA)

    /**
     * Chaves que só agem com o Device Owner e não têm outro caminho: a janela de atualização (setSystemUpdatePolicy) e o
     * diário de DNS (setNetworkLoggingEnabled). Sem dono o ExtrasDO.aplicar volta cedo; a TV e o painel dizem isso ao
     * lado da chave (caça 03/12/2026). Travar críticos fica fora: sem dono vai pelo shell próprio (TravaSemDono).
     */
    val OWNER_ONLY: Set<Chave> = setOf(Chave.JANELA_OTA, Chave.DIARIO_DNS)

    /** A chave [c] precisa do aviso "precisa do Device Owner"? Só quando o launcher não é o dono ([owner] = false). */
    fun needsOwnerNote(c: Chave, owner: Boolean): Boolean = !owner && c in OWNER_ONLY

    /**
     * A tela da TV deve pedir o PIN para mudar [c]? Só se houver PIN no painel ([temPin]; sem PIN não há o que pedir).
     * Exceção: as [CHAVES_FAMILIA] (hora de dormir, modo simples, tempo de tela) só pedem ao DESLIGAR ([ligadoAgora] = true); ligar é a direção segura.
     */
    fun precisaPinNaTv(c: Chave, ligadoAgora: Boolean, temPin: Boolean): Boolean =
        temPin && c in CHAVES_COM_PIN && (c !in CHAVES_FAMILIA || ligadoAgora)   // as de família: só desligar pede

    fun prefs(ctx: Context) = ctx.getSharedPreferences(ARQUIVO, Context.MODE_PRIVATE)

    /** Avisa quando alguma chave muda (o Android guarda o ouvinte fraco: quem chama segura a referência). */
    fun ouvir(ctx: Context, o: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(ctx).registerOnSharedPreferenceChangeListener(o)
    fun parar(ctx: Context, o: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(ctx).unregisterOnSharedPreferenceChangeListener(o)

    fun ligado(ctx: Context, c: Chave): Boolean = prefs(ctx).getBoolean(c.name, c.padrao)
    fun definir(ctx: Context, c: Chave, sim: Boolean) { prefs(ctx).edit().putBoolean(c.name, sim).apply() }

    /**
     * O efeito de mudar uma chave pela TV (filtro noturno, regras do Device Owner, o painel...). Mora no app
     * (ExtrasTv.efeitos) e é ligado no CoreHooks; sem ele (testes JVM) a chave só muda de valor.
     */
    @Volatile var onToggled: (Context, Chave) -> Unit = { _, _ -> }

    /**
     * Liga ou desliga [c] pela TV, com o efeito de cada chave ([onToggled]). Um ponto só: tela Extras, Configurações,
     * painel rápido, perfis, receitas e sugestões (era o ExtrasTv.alternar; desceu na refatoração G, 01/12/2026).
     */
    fun alternar(ctx: Context, c: Chave) {
        val app = ctx.applicationContext
        definir(app, c, !ligado(app, c))
        onToggled(app, c)
    }

    fun texto(ctx: Context, chave: String, padrao: String = ""): String = prefs(ctx).getString(chave, padrao) ?: padrao
    fun definirTexto(ctx: Context, chave: String, valor: String) { prefs(ctx).edit().putString(chave, valor).apply() }
    /**
     * No processo :player (Rádio, Podcasts, Gravações e os players) o valor vem do dono, no processo principal
     * (CrossProcessPrefs.kt): antes a cópia daquele processo não via o que a HOME mudou (jeito das telas, barra, foco)
     * até o processo morrer (Sala, 25/11/2026: Podcasts igual nos 3 jeitos).
     */
    /**
     * Watts da TV + Chromecast e tarifa (centavos por kWh), para a energia da Retrospectiva e da Sofy (ideia 30).
     * 0 = não informado. adb: EXTRAS --es o energy --ei watts 120 --ei centavos 95. Desceram do SofyHouseTv (G, 01/12/2026).
     */
    const val KEY_ENERGY_WATTS = "energy_watts"
    const val KEY_ENERGY_CENTS_KWH = "energy_cents_kwh"
    /** Faixas aceitas (adb e Configurações › Tela e energia; caça 03/12/2026: antes só o adb gravava). 0 = não informado. */
    const val ENERGY_WATTS_MAX = 2000
    const val ENERGY_CENTS_MAX = 10_000_000 // cabe won/dong/rupia em 1/100 (ex.: Rp 1444 = 144400)
    fun energyWattsOk(w: Int) = w in 0..ENERGY_WATTS_MAX
    fun energyCentsOk(c: Int) = c in 0..ENERGY_CENTS_MAX

    fun numero(ctx: Context, chave: String, padrao: Int): Int = prefs(ctx).getInt(chave, padrao)
    fun definirNumero(ctx: Context, chave: String, valor: Int) { prefs(ctx).edit().putInt(chave, valor).apply() }
    /** Tira a chave (volta a valer o padrão de quem lê). */
    fun apagar(ctx: Context, chave: String) { prefs(ctx).edit().remove(chave).apply() }

    /** O rótulo de cada chave vem de "extras_<NOME>" nas strings (pt e en). Era o ExtrasTv.rotulo (G, 02/12/2026). */
    fun label(ctx: Context, c: Chave): String {
        val id = ctx.resources.getIdentifier("extras_${c.name}", "string", ctx.packageName)
        return if (id != 0) ctx.getString(id) else c.name
    }

    /**
     * O rótulo longo em título + explicação, como as outras linhas das Configurações (teste 100%, 23/11/2026: "Pular
     * abertura (IntroDB): nos episódios…" cortava com "…" numa linha só). Corta no primeiro ": "; sem ele, num "(…)" no
     * fim. Curto, fica inteiro no título. Era o ExtrasTv.partes.
     */
    fun titleAndDetail(label: String): Pair<String, String> {
        val t = label.trim()
        val doisPontos = t.indexOf(": ")
        // ": " dentro de um "(…)" não corta ("…no dia (ex.: dia do lixo)…" virava título "…no dia (ex.", Sala 24/11/2026).
        val dentroDeParenteses = doisPontos >= 0 && t.lastIndexOf('(', doisPontos) > t.lastIndexOf(')', doisPontos)
        if (doisPontos in 3..60 && !dentroDeParenteses) return t.substring(0, doisPontos).trim() to maiuscula(t.substring(doisPontos + 2))
        // Japonês e chinês escrevem o parêntese largo "（…）", sem espaço antes, e cabem o dobro em cada letra: "1 日の視聴時間
        // （使い切ると…）" ficava inteiro no título e saía cortado (caça de defeitos 02/12/2026, TelasTest em japonês).
        val largo = t.indexOf('（')
        val abre = if (largo >= 0) largo else t.indexOf(" (")
        val pulo = if (largo >= 0) 1 else 2
        val longo = t.length > (if (largo >= 0) 16 else 32)
        if (longo && abre in 3..60 && (t.endsWith(")") || t.endsWith("）"))) return t.substring(0, abre).trim() to maiuscula(t.substring(abre + pulo, t.length - 1))
        // "(…)" no meio: título até ele, o resto vira a explicação sem os parênteses.
        val fecha = if (abre >= 0) t.indexOf(if (largo >= 0) '）' else ')', abre) else -1
        if (longo && abre in 3..60 && fecha > abre) return t.substring(0, abre).trim() to
            maiuscula((t.substring(abre + pulo, fecha) + t.substring(fecha + 1)).trim())
        return t to ""
    }

    private fun maiuscula(s: String) = s.trim().replaceFirstChar { it.uppercase() }
}
