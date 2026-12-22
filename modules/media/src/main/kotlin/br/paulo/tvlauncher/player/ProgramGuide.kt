package br.paulo.tvlauncher.player

// Saiu da PlayerGuia.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento: a leitura do XMLTV ficou
// lá; aqui ficam as consultas ao guia já lido.

/**
 * Consultas rápidas no guia: "o que passa agora" e "o que vem depois" num canal.
 *
 * Desde 10/11/2026 os programas não ficam mais todos na memória: vêm de uma [FonteGuia] (na TV, o banco SQLite do
 * GuiaBanco, com índice por canal) só quando um canal é pedido, e os últimos canais consultados ficam num cache pequeno.
 * Assim trocar de canal (zapping) busca só o guia daquele canal, na hora, sem reler nada. As telas usam a mesma API de antes.
 */
class Guia(private val fonte: FonteGuia, maxCanais: Int = 300) {
    /** Guia em memória (testes, guia vazio): a mesma coisa de antes. */
    constructor(programas: List<Programa>) : this(FonteGuiaMemoria(programas))

    /**
     * Diz se quem chama está na thread da tela. A PlayerActivity liga (revisão de 10/11/2026): aí um canal que ainda não
     * está no cache NÃO vai ao disco na hora (lista, grade e faixa desenham na thread da tela, e rolar rápido virava uma
     * consulta por linha). O canal entra numa fila, é lido em bloco em segundo plano e [aoCarregar] avisa para redesenhar.
     * Fora do player (testes, HOME, Painel) fica desligado: a consulta é feita na hora, como antes.
     */
    @Volatile var naTela: () -> Boolean = { false }

    /** Chamado (em segundo plano) quando canais pedidos pela tela chegaram ao cache. Quem liga põe o redesenho na tela. */
    @Volatile var aoCarregar: (() -> Unit)? = null

    /** Onde roda a leitura em bloco. Uma thread curta por rodada (só existe enquanto há fila); os testes trocam. */
    @Volatile var emSegundoPlano: (Runnable) -> Unit = { Thread(it, "guia").start() }

    // Cache "o menos usado sai primeiro" (LinkedHashMap em ordem de acesso): a lista e a grade pedem os mesmos canais
    // muitas vezes por segundo ao desenhar; só a 1ª vez vai ao banco.
    private val cache = object : LinkedHashMap<String, List<Programa>>(64, 0.75f, true) {
        override fun removeEldestEntry(maisVelho: MutableMap.MutableEntry<String, List<Programa>>?) = size > maxCanais
    }
    private val maxFila = (maxCanais / 2).coerceAtLeast(1)
    // Fila dos canais pedidos pela tela (protegida pelo mesmo lock do cache). Passou do tamanho: sai o pedido mais velho
    // (o canal que já saiu da tela ao rolar rápido).
    private val fila = LinkedHashSet<String>()
    private var lendo = false
    private var fechado = false

    /** Todos os programas de um canal, em ordem (lista vazia se o canal não tem guia, ou ainda não chegou). Para o guia em grade. */
    fun doCanal(guiaId: String): List<Programa> {
        synchronized(cache) { cache[guiaId]?.let { return it } }
        if (naTela()) { pedir(listOf(guiaId)); return emptyList() }
        // Falha na leitura (banco fechado, disco) = null: mostra vazio agora, mas NÃO guarda, para tentar de novo depois.
        val lidos = fonte.doCanal(guiaId) ?: return emptyList()
        synchronized(cache) { cache[guiaId] = lidos }
        return lidos
    }

    /** Põe na fila os canais que logo vão aparecer (vizinhos no zapping), para chegarem antes de serem pedidos. */
    fun precarregar(ids: Collection<String>) = pedir(ids.filter { it.isNotEmpty() })

    private fun pedir(ids: Collection<String>) {
        synchronized(cache) {
            if (fechado) return
            for (id in ids) if (!cache.containsKey(id)) { fila.remove(id); fila += id }
            while (fila.size > maxFila) fila.remove(fila.first())
            if (fila.isEmpty() || lendo) return
            lendo = true
        }
        emSegundoPlano(Runnable { lerFila() })
    }

    /** Esvazia a fila em blocos de [LOTE] canais por consulta (uma só ida ao banco por bloco). */
    private fun lerFila() {
        while (true) {
            val lote = synchronized(cache) {
                if (fila.isEmpty() || fechado) { fila.clear(); lendo = false; return }
                fila.take(LOTE).also { fila.removeAll(it.toSet()) }
            }
            // Falha (banco fechado, disco): não guarda nem avisa; a tela pede de novo no próximo desenho.
            val lidos = runCatching { fonte.doCanais(lote) }.getOrNull() ?: continue
            synchronized(cache) { for (id in lote) cache[id] = lidos[id].orEmpty() }
            runCatching { aoCarregar?.invoke() }
        }
    }

    fun agora(guiaId: String, instante: Long): Programa? = GuiaConsulta.agora(doCanal(guiaId), instante)

    /** Os próximos `quantos` programas a partir de `instante` (o atual incluído, se houver). */
    fun proximos(guiaId: String, instante: Long, quantos: Int = 4): List<Programa> =
        GuiaConsulta.proximos(doCanal(guiaId), instante, quantos)

    /** Fração já assistida do programa atual (0..1), para a barrinha de progresso dos cards. */
    fun progresso(p: Programa, instante: Long): Float = GuiaConsulta.progresso(p, instante)

    /**
     * Os canais (guiaId) que têm programa passando em `instante`, numa consulta só. Para contar "N com programação agora"
     * sem fazer uma consulta por canal (com 20 mil canais isso levaria segundos).
     */
    fun comProgramaAgora(instante: Long): Set<String> = fonte.comPrograma(instante) ?: emptySet()

    /**
     * O título do que passa agora em cada canal (guiaId -> título), numa consulta só. Para a busca pelo programa: antes
     * era uma consulta por canal, na thread da tela (com milhares de canais, travava). Disco: chamar FORA da thread da tela.
     */
    fun titulosAgora(instante: Long): Map<String, String> = fonte.titulosAgora(instante) ?: emptyMap()

    /** Solta o banco. Só quando ninguém mais usa este Guia (o PlayerCarga cuida disso). */
    fun fechar() {
        synchronized(cache) { fechado = true; fila.clear() }
        fonte.fechar()
    }

    private companion object { const val LOTE = 50 }
}

/** De onde o [Guia] tira os programas. null = falhou agora (o Guia não guarda no cache). */
interface FonteGuia {
    /** Os programas do canal, em ordem de início. */
    fun doCanal(guiaId: String): List<Programa>?
    /** Os programas de vários canais de uma vez (canal sem guia pode faltar no mapa). */
    fun doCanais(ids: Collection<String>): Map<String, List<Programa>>? {
        val saida = HashMap<String, List<Programa>>()
        for (id in ids) saida[id] = doCanal(id) ?: return null
        return saida
    }
    fun comPrograma(instante: Long): Set<String>?
    /** guiaId -> título do programa no ar em `instante` (o de início mais cedo, se houver dois). */
    fun titulosAgora(instante: Long): Map<String, String>?
    /**
     * Entrega um a um os programas que começam entre [desde] e [ate] (lembretes do "Meu time", 12/11/2026). Em fluxo:
     * nada de lista inteira na memória. false = falhou (ou a fonte não sabe fazer).
     */
    fun programasEntre(desde: Long, ate: Long, aoLer: (Programa) -> Unit): Boolean = false
    /**
     * Os títulos diferentes dos programas que começam entre [desde] e [ate] e ainda não acabaram em [ate0] (busca única,
     * 12/11/2026: normalizar cada título UMA vez em vez de cada programa a cada tecla). null = a fonte não sabe fazer.
     */
    fun titulosEntre(desde: Long, ate: Long, ate0: Long): Set<String>? {
        val saida = HashSet<String>()
        return if (programasEntre(desde, ate) { if (it.fim > ate0) saida += it.titulo }) saida else null
    }
    /** Os programas entre [desde] e [ate] com um destes títulos exatos. false = falhou. */
    fun programasComTitulos(titulos: Collection<String>, desde: Long, ate: Long, aoLer: (Programa) -> Unit): Boolean {
        val quero = titulos.toHashSet()
        return programasEntre(desde, ate) { if (it.titulo in quero) aoLer(it) }
    }
    fun fechar() {}
}

/** Programas em memória: para os testes e para o guia vazio. Na TV o guia de verdade vem do banco (GuiaBanco). */
class FonteGuiaMemoria(programas: List<Programa>) : FonteGuia {
    private val porCanal: Map<String, List<Programa>> = programas.groupBy { it.guiaId }.mapValues { (_, l) -> l.sortedBy { it.inicio } }
    override fun doCanal(guiaId: String): List<Programa> = porCanal[guiaId].orEmpty()
    override fun comPrograma(instante: Long): Set<String> =
        porCanal.filterValues { l -> GuiaConsulta.agora(l, instante) != null }.keys
    override fun titulosAgora(instante: Long): Map<String, String> =
        porCanal.mapNotNull { (id, l) -> GuiaConsulta.agora(l, instante)?.let { id to it.titulo } }.toMap()
    override fun programasEntre(desde: Long, ate: Long, aoLer: (Programa) -> Unit): Boolean {
        for (l in porCanal.values) for (p in l) if (p.inicio in desde..ate) aoLer(p)
        return true
    }
}

/** A lógica das consultas, pura (sem banco), para o teste JVM conferir. A lista vem sempre em ordem de início. */
object GuiaConsulta {
    /** O programa no ar em `instante`: começou e ainda não acabou (o fim é "aberto": às 21:00 já vale o das 21:00). */
    fun agora(programas: List<Programa>, instante: Long): Programa? =
        programas.firstOrNull { instante >= it.inicio && instante < it.fim }

    /** Os próximos `quantos` a partir de `instante`, com o atual na frente. O que já acabou fica de fora. */
    fun proximos(programas: List<Programa>, instante: Long, quantos: Int): List<Programa> =
        programas.asSequence().filter { it.fim > instante }.take(quantos.coerceAtLeast(0)).toList()

    fun progresso(p: Programa, instante: Long): Float =
        ((instante - p.inicio).toFloat() / (p.fim - p.inicio)).coerceIn(0f, 1f)

    /** O mínimo à frente: a noite toda no guia em grade (PlayerGrade.ALCANCE). */
    const val HORAS_MIN = 14

    /**
     * O normal à frente. A única atualização garantida é a da madrugada, uma vez por dia, e ela pula o guia com menos de
     * 6 h (PlayerCarga.VALIDADE_GUIA): 24 + 6 h, mais 2 h de folga. Com as 14 h de antes, um guia baixado às 3 h já
     * tinha acabado às 17 h (Sala, 21/12/2026: "0 títulos" às 17:50, com o provedor mandando o guia normalmente).
     */
    const val HORAS_MAX = 32

    /**
     * A janela de tempo que o guia guarda, a partir de agora: 1 h para trás (o programa que começou antes de abrir o
     * player) e de [HORAS_MIN] a [HORAS_MAX] para a frente. Lista com muitos [canais] com guia guarda menos horas: a ~1
     * programa por hora, 32 h de todos passariam de [Xmltv.MAX_PROGRAMAS_BANCO]. É só a estimativa: guia mais picado que isso
     * perde horas durante a leitura ([LimiteGuia]), nunca canais.
     */
    fun janela(agora: Long, canais: Int): Pair<Long, Long> {
        val horas = (Xmltv.MAX_PROGRAMAS_BANCO / canais.coerceAtLeast(1) - 1).coerceIn(HORAS_MIN, HORAS_MAX)
        return (agora - 3_600_000L) to (agora + horas * 3_600_000L)
    }
}
