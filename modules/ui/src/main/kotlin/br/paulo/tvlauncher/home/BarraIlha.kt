package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.takeSafe

/**
 * Barra de cima "Ilha" (Paulo, 18/11/2026: a mistura A+B+D do estudo da barra). Navegando na cruz ela recolhe, e sobram:
 * no centro, a pílula com o ponto laranja e a hora, que se estica com o que está acontecendo no SISTEMA ([fila]).
 * O estado de cada item da cruz (no ar, parou em…) fica no canto de baixo à direita, com os detalhes dele ([CruzLogica.Situacao];
 * Paulo, 18/11/2026 14:59 local: "a barra inteligente fica para as coisas do sistema e o canto inferior direito para as
 * infos dos nossos apps").
 * Com ▲ a barra de sempre volta (com o véu atrás) e a pílula dá lugar a ela. Lógica pura, testada na JVM.
 *
 * Ilha completa (19/11/2026, Paulo: "completíssima, tudo o que Apple, Samsung e Fire TV fazem, melhor e mais bonito"):
 *  - [fila]: até [MAX_FILA] eventos que se revezam a cada [RODIZIO_MS] (como o Now Bar da Samsung), em vez de só o 1º;
 *    "sem internet" fica sozinho (é o que importa quando acontece);
 *  - [trilho]: ícones pequenos do que está VALENDO (como os ícones de estado da Apple TV), no máximo [MAX_TRILHO];
 *  - [ponto]: o ponto da pílula vira semáforo (calmo, atenção, alerta), para quem não lê o texto.
 */
object BarraIlha {

    /** A fila que a pílula mostra agora, para o MCP (estado_tv), já como [paraMcp]; null = pílula só com a hora. */
    @Volatile var agora: org.json.JSONArray? = null

    /** Em ordem de importância: o primeiro presente abre a fila. */
    enum class Tipo { SEM_INTERNET, CAMPAINHA, SERVICO_FORA, TIMER, ALARME, LEMBRETE, VOLTAR, COMECA, TOCANDO, SOFY, RECADO, LEMBRETE_CASA, AGENDA, CLIMA, ANIVERSARIO, JOGO, VENCIMENTO, CONTAGEM, CEU, SOL, RESUMO, AMANHA }

    data class Evento(val tipo: Tipo, val texto: String, val tocando: Boolean = false) {
        /** Pede atenção (texto em âmbar e ponto âmbar/vermelho). */
        val atencao: Boolean get() = tipo == Tipo.SEM_INTERNET || tipo == Tipo.CAMPAINHA || tipo == Tipo.SERVICO_FORA || tipo == Tipo.VENCIMENTO
    }

    /** O que as pílulas da barra mostram agora (null = escondida). */
    data class Estado(
        val semInternet: String? = null,
        /** Campainha da Casa (Home Assistant): "Campainha · 10:12"; entra nos [CAMPAINHA_JANELA_MS] depois de tocar. */
        val campainha: String? = null,
        val campainhaHaMs: Long? = null,
        val timer: String? = null,
        val alarme: String? = null,
        /** Quanto falta para o despertador (ms); só entra na pílula dentro de [ALARME_JANELA_MS]. */
        val alarmeFaltaMs: Long? = null,
        /** Programa com lembrete marcado no guia ("Jornal · 20:30"); entra dentro de [LEMBRETE_JANELA_MS]. */
        val lembrete: String? = null,
        val lembreteFaltaMs: Long? = null,
        /** "Voltar para Globo · Jornal" nos minutos depois de sair da TV ao vivo ([IlhaCanal.voltar]): OK reabre o canal. */
        val voltar: String? = null,
        /** "Começa em 8 min · Jornal · Globo" de um canal favorito ou dos mais vistos ([IlhaCanal.comeca]): OK abre o canal. */
        val comeca: String? = null,
        val tocandoTitulo: String? = null,
        val tocando: Boolean = false,
        /** Palavra "Pausado" (traduzida): com a mídia pausada, a ilha diz isso em vez de parecer que ainda toca. Null = não marca. */
        val pausadoRotulo: String? = null,
        /** Próximo compromisso da agenda de hoje ("Dentista · 15:00"); entra dentro de [AGENDA_JANELA_MS]. */
        val agenda: String? = null,
        val agendaFaltaMs: Long? = null,
        val aniversario: String? = null,
        val jogo: String? = null,
        val vencimento: String? = null,
        // Cartões próprios (HomeCards, 18/11/2026)
        val servicoFora: String? = null,
        val lembreteCasa: String? = null,
        val contagem: String? = null,
        /** Céu da noite ([br.paulo.tvlauncher.weather.NightSky]): só nas 3 h antes de um evento de verdade, com céu limpo. */
        val ceu: String? = null,
        /** Sol forte ([br.paulo.tvlauncher.weather.SunAlert]): UV ≥ 8 agora ou na próxima hora, de dia e com céu aberto. */
        val sol: String? = null,
        /** Recado da Sofy para a home ([br.paulo.tvlauncher.observer.SofyTv.islandLine], 24/11/2026). */
        val sofy: String? = null,
        /** Recado não lido do mural da família (Brainstorm item 10, 26/11/2026): fica até alguém marcar como lido. */
        val recado: String? = null,
        /**
         * Retrospectiva da semana ou "Sua TV no ano" ([linhaResumo]; caça 03/12/2026): eram linhas só da faixa do Clássico e
         * nada aparecia com o jeito padrão (ilha) nem na home que escurece. Penúltima da fila, só quando cabe.
         */
        val resumo: String? = null,
        /** Previsão de amanhã, à noite ([br.paulo.tvlauncher.weather.TomorrowLine]): a última da fila, só quando cabe. */
        val amanha: String? = null,
        /** O tempo mudando nas próximas horas ("Chuva por volta das 17h · 70%"): só no descanso, com a chave dele (03/12/2026). */
        val clima: String? = null,
        /** À noite, o 1º compromisso da agenda de amanhã ("Amanhã · Reunião · 8:30"): só no descanso, com a chave dele. */
        val amanhaAgenda: String? = null,
    )

    /** O despertador vai para a pílula nas últimas 12 h (antes disso, só na barra aberta). */
    const val ALARME_JANELA_MS = 12 * 3_600_000L
    /** Lembrete do guia: da última meia hora até 5 min depois de começar (quem chega atrasado ainda vê). */
    const val LEMBRETE_JANELA_MS = 30 * 60_000L
    const val LEMBRETE_ATRASO_MS = 5 * 60_000L
    /** Compromisso da agenda: nas 3 h antes (e enquanto acontece, até 15 min depois do início). */
    const val AGENDA_JANELA_MS = 3 * 3_600_000L
    const val AGENDA_ATRASO_MS = 15 * 60_000L
    /** A campainha fica na pílula por 3 min (quem estava na cozinha ainda vê que tocou). */
    const val CAMPAINHA_JANELA_MS = 3 * 60_000L
    /** Ao acordar a TV, a barra fica aberta por este tempo e então recolhe. */
    const val ACORDAR_ABERTA_MS = 4_000L
    /** Quantos eventos revezam na pílula, e de quanto em quanto tempo (calmo o bastante para ler em voz baixa). */
    const val MAX_FILA = 3
    const val RODIZIO_MS = 6_000L

    /**
     * O ícone da paleta ([br.paulo.tvlauncher.settings.IconPalette]) cuja cor o ponto da Ilha toma com este evento na vez
     * (pílula do canto da barra única, 28/11/2026: "o ponto toma a cor do evento"). Os de atenção ficam no semáforo.
     */
    fun corDoPonto(t: Tipo): String? = when (t) {
        Tipo.SEM_INTERNET, Tipo.CAMPAINHA, Tipo.SERVICO_FORA -> null
        Tipo.TIMER -> "timer"; Tipo.ALARME -> "despertador"; Tipo.LEMBRETE, Tipo.VOLTAR, Tipo.COMECA -> "tv"; Tipo.TOCANDO -> "tocando"
        Tipo.SOFY -> "ia"; Tipo.RECADO -> "recado"; Tipo.LEMBRETE_CASA -> "casa"; Tipo.AGENDA, Tipo.CONTAGEM -> "calendario"
        Tipo.ANIVERSARIO -> "estrela"; Tipo.JOGO -> "esporte"; Tipo.VENCIMENTO -> "chave"; Tipo.CEU -> "lua"; Tipo.SOL -> "sol"; Tipo.AMANHA, Tipo.CLIMA -> "clima"
        Tipo.RESUMO -> "tv"
    }

    /** "Sua semana na TV · 10 h de TV · Internet: 3 GB": o cartão (título, linha 1, linha 2) numa linha, sem partes vazias. */
    fun linhaResumo(c: Triple<String, String, String>?): String? =
        c?.toList()?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.joinToString(" · ")

    /** "Título · detalhe" do evento em duas partes (título em negrito na pílula do canto); sem "·", tudo é título. */
    fun tituloEDetalhe(texto: String): Pair<String, String> {
        val k = texto.indexOf(" · ")
        return if (k <= 0) texto.trim() to "" else texto.substring(0, k).trim() to texto.substring(k + 3).trim()
    }
    /** Ícones de estado ao lado da hora: mais que isso vira "+N" (a tela tem que continuar calma). */
    const val MAX_TRILHO = 3

    private fun ok(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() && it != "…" }
    private fun dentro(falta: Long?, janela: Long, atraso: Long = 0L) = falta != null && falta in -atraso..janela

    /** "Radio Classique" tocando; "Radio Classique · Pausado" pausada (sem isso a ilha parecia tocar, Revisão 09/12/2026). */
    fun textoTocando(e: Estado): String? {
        val t = ok(e.tocandoTitulo) ?: return null
        val r = ok(e.pausadoRotulo)
        return if (!e.tocando && r != null) "$t · $r" else t
    }

    /** Tudo o que pode ir para a pílula agora, do mais importante para o menos; no máximo [MAX_FILA]. */
    fun fila(e: Estado): List<Evento> {
        ok(e.semInternet)?.let { return listOf(Evento(Tipo.SEM_INTERNET, it)) }
        val l = ArrayList<Evento>(MAX_FILA)
        fun add(t: Tipo, s: String?, tocando: Boolean = false) { if (l.size < MAX_FILA) ok(s)?.let { l += Evento(t, it, tocando) } }
        if (dentro(e.campainhaHaMs?.let { -it }, 0L, CAMPAINHA_JANELA_MS)) add(Tipo.CAMPAINHA, e.campainha)
        add(Tipo.SERVICO_FORA, e.servicoFora)
        add(Tipo.TIMER, e.timer)
        if (dentro(e.alarmeFaltaMs, ALARME_JANELA_MS)) add(Tipo.ALARME, e.alarme)
        if (dentro(e.lembreteFaltaMs, LEMBRETE_JANELA_MS, LEMBRETE_ATRASO_MS)) add(Tipo.LEMBRETE, e.lembrete)
        add(Tipo.VOLTAR, e.voltar)
        add(Tipo.COMECA, e.comeca)
        add(Tipo.TOCANDO, textoTocando(e), e.tocando)
        add(Tipo.SOFY, e.sofy)
        add(Tipo.RECADO, e.recado)
        add(Tipo.LEMBRETE_CASA, e.lembreteCasa)
        if (dentro(e.agendaFaltaMs, AGENDA_JANELA_MS, AGENDA_ATRASO_MS)) add(Tipo.AGENDA, e.agenda)
        add(Tipo.CLIMA, e.clima)
        add(Tipo.CEU, e.ceu)
        add(Tipo.SOL, e.sol)
        add(Tipo.ANIVERSARIO, e.aniversario)
        add(Tipo.JOGO, e.jogo)
        add(Tipo.VENCIMENTO, e.vencimento)
        add(Tipo.CONTAGEM, e.contagem)
        add(Tipo.AGENDA, e.amanhaAgenda)
        add(Tipo.RESUMO, e.resumo)
        add(Tipo.AMANHA, e.amanha)
        return l
    }

    /** O mais importante (o que a pílula mostra sem rodízio). */
    fun escolher(e: Estado): Evento? = fila(e).firstOrNull()

    /** O evento da vez no rodízio ([passo] cresce a cada [RODIZIO_MS]). */
    fun naVez(fila: List<Evento>, passo: Int): Evento? = if (fila.isEmpty()) null else fila[Math.floorMod(passo, fila.size)]

    /**
     * Quando a fila muda (um evento chega ou sai), em que passo continuar: o mesmo evento que estava na tela, se ele ainda
     * está na fila (a pílula não pula sozinha); senão, o começo (o mais importante).
     */
    fun passoDepois(antes: Evento?, fila: List<Evento>): Int =
        antes?.let { a -> fila.indexOfFirst { it.tipo == a.tipo }.takeIf { it >= 0 } } ?: 0

    // ------------------------------------------------------------------ trilho de estado

    /** Em ordem de importância. GRAVANDO primeiro: é o que custa caro esquecer ligado. */
    enum class Indicador { GRAVANDO, NAO_PERTURBE, VISITA, FONE }

    data class Trilho(val mostrar: List<Indicador>, val resto: Int)

    fun trilho(ativos: Set<Indicador>): Trilho {
        val l = Indicador.entries.filter { it in ativos }
        return Trilho(l.take(MAX_TRILHO), (l.size - MAX_TRILHO).coerceAtLeast(0))
    }

    // ------------------------------------------------------------------ ponto-semáforo

    enum class Ponto { CALMO, ATENCAO, ALERTA }

    fun ponto(fila: List<Evento>): Ponto = when {
        fila.any { it.tipo == Tipo.SEM_INTERNET } -> Ponto.ALERTA
        fila.any { it.atencao } -> Ponto.ATENCAO
        else -> Ponto.CALMO
    }

    // ------------------------------------------------------------------ Ilha que cresce

    /** Tipos que, ao CHEGAR, fazem a Ilha crescer por [CRESCER_MS] com a dica da ação (como a Dynamic Island). */
    private val CRESCEM = setOf(Tipo.SEM_INTERNET, Tipo.CAMPAINHA, Tipo.LEMBRETE, Tipo.VOLTAR, Tipo.COMECA, Tipo.AGENDA, Tipo.ALARME, Tipo.CEU, Tipo.SOL, Tipo.SOFY, Tipo.RECADO)
    const val CRESCER_MS = 5_000L

    /**
     * O evento que acabou de chegar e merece crescer (null = nada novo de importante). Só o que não estava na fila antes:
     * o rodízio e a fila reordenando não fazem a Ilha crescer de novo.
     */
    fun chegou(antes: List<Evento>, depois: List<Evento>): Evento? =
        depois.firstOrNull { d -> d.tipo in CRESCEM && antes.none { it.tipo == d.tipo } }

    /**
     * Resumo de chegada (como o "enquanto você esteve fora" dos concorrentes): ao acordar a TV, se há 2 ou mais coisas na
     * fila, a Ilha cresce com todas numa linha só (a HOME não gira a fila: é aqui que quem chega vê o resto). Com 0 ou 1, nada (a pílula basta).
     */
    fun resumoChegada(fila: List<Evento>): String? = if (fila.size < 2) null else fila.joinToString("  ·  ") { it.texto }

    /** Cada texto que sai para o MCP: no máximo este tamanho (títulos vêm de fora: guia, agenda, Casa). */
    const val MCP_MAX = 80

    /**
     * A fila para o MCP (estado_tv.barra), como DADO estruturado: [{"tipo": "agenda", "texto": "…"}], com o texto sem
     * quebras/controles e cortado em [MCP_MAX], para um título de agenda ou do guia não virar um bloco de "instruções" na
     * saída da ferramenta (alertas do code scanning, #277). Visita já tira a agenda da fila; o resto é o que a tela mostra.
     */
    fun paraMcp(fila: List<Evento>): org.json.JSONArray? {
        if (fila.isEmpty()) return null
        val a = org.json.JSONArray()
        for (e in fila) {
            val t = e.texto.replace(Regex("[\\p{Cntrl}\\u2028\\u2029]+"), " ").replace(Regex("\\s+"), " ").trim()
            a.put(org.json.JSONObject().put("tipo", e.tipo.name.lowercase()).put("texto", if (t.length > MCP_MAX) t.takeSafe(MCP_MAX - 1) + "…" else t))
        }
        return a
    }

    /**
     * Mesmos eventos, na mesma ordem (só o texto pode ter mudado, como o timer contando). Nesse caso a tela só troca o texto:
     * o rodízio segue e o leitor de tela não anuncia a fila de novo a cada segundo (revisão do #277).
     */
    fun mesmaEstrutura(a: List<Evento>, b: List<Evento>): Boolean = a.map { it.tipo } == b.map { it.tipo }

    /** "2/3" quando há mais de um na fila; vazio com um só. */
    fun contador(fila: List<Evento>, passo: Int): String =
        if (fila.size < 2) "" else "${Math.floorMod(passo, fila.size) + 1}/${fila.size}"

    /**
     * Contador da HOME, que não gira mais sozinha (estudo de vieses, Paulo 10/12/2026: texto que troca sozinho no topo puxa
     * o olho sem ninguém pedir, e a ilha é uma informação só). Mostra o mais importante e "+N" diz quantos outros esperam
     * (ao acordar, na gaveta e no leitor de tela). Uma só = vazio.
     */
    fun mais(fila: List<Evento>): String = if (fila.size < 2) "" else "+${fila.size - 1}"

    /** Texto para o leitor de tela e o MCP: a hora e a fila inteira (quem ouve não espera o rodízio). */
    fun descricao(hora: String, fila: List<Evento>): String = (listOf(hora) + fila.map { it.texto }).joinToString(". ")

    /**
     * O que o leitor de tela diz da pílula na hora em que pergunta: a fila de AGORA e depois a hora ("Rádio Mar Azul. 14:50");
     * fila vazia = só a hora. Lê a fila atual, não a contentDescription gravada: essa só muda quando a fila muda de
     * estrutura, e o leitor dizia a música anterior ou o timer em 5:00 com 1:10 na tela (caça r31, 03/12/2026).
     */
    fun falaDaPilula(fila: List<Evento>, hora: String): String =
        descricao("", fila).removePrefix(". ").takeIf { it.isNotEmpty() }?.let { "$it. $hora" } ?: hora
    /**
     * Largura do texto do foco com a ilha NO CENTRO da tela (Paulo, 01/12/2026: "Por qual motivo a ilha dinâmica não
     * está centralizada?!"). Antes a ilha ia para o centro do vão entre as asas, e como a asa da esquerda (perfil, busca,
     * voz, clima) é mais larga que a da direita (câmbio, data), ela andava ~150 px para a direita. Agora fica no centro
     * e o texto usa só o espaço que cabe dos DOIS lados: 2 × o lado mais curto até uma asa, menos o resto da ilha
     * (hora, fio, folgas). O que não couber rola (marquee). Posições em px na tela; [min]/[max] também em px.
     * Menos que [min]: 0 = sem texto (forçar o mínimo fazia a ilha passar por cima da asa; Revisão, 01/12/2026).
     */
    fun larguraFocoCentrada(inicio: Int, fim: Int, centro: Int, resto: Int, min: Int, max: Int): Int {
        val meio = minOf(centro - inicio, fim - centro)
        val l = 2 * meio - resto
        return if (l < min) 0 else l.coerceAtMost(max)
    }
}
