package br.paulo.tvlauncher.observer

/**
 * Conferência das telas pela árvore de acessibilidade (parte C do pedido do Paulo, 25/11/2026). Por quê: o teste de
 * telas do repositório (`-Ptelas`, Robolectric) acha texto cortado no PC, mas a TV de verdade tem outra fonte, outro
 * tamanho de tela e o texto que vem de dados reais (nome de app, cidade, título de filme). Para quê: a TV confere as
 * próprias telas de madrugada e trata o que achar como defeito, sem ninguém olhar.
 *
 * Esta parte é pura (sem Android): recebe as caixas do que está escrito e devolve os defeitos. [Caixa] é um nó de
 * texto da árvore: o texto e onde ele está, em pixels da tela.
 *
 * O que conta como defeito (o mesmo da régua do teste de telas):
 *  - texto que sai da tela (cortado na borda);
 *  - texto com caixa de tamanho zero (está escrito e não aparece);
 *  - dois textos por cima um do outro (acima de [SOBRA_MAX] da área do menor);
 *  - tela sem nada para focar (o controle não sai de lá).
 * NÃO é defeito: texto que termina em "…" (ellipsize é escolha nossa) e tela sem texto nenhum (vídeo, foto, jogo).
 */
object SofyScreenCheck {
    /**
     * [peca] = a classe do nó (curta, sem o pacote), para a lição dizer QUE peça se encavalou sem levar o texto (#1176).
     * [soDescricao] = o nó não tem texto, só a descrição do leitor de tela: é uma view que fala pelo que desenha ou pelo
     * que tem dentro (a cruz da HOME, a pílula da Ilha), não um texto escrito nessa caixa inteira.
     */
    data class Caixa(val texto: String, val x1: Int, val y1: Int, val x2: Int, val y2: Int,
                     val peca: String = "", val soDescricao: Boolean = false) {
        val largura get() = x2 - x1
        val altura get() = y2 - y1
        val area get() = largura.coerceAtLeast(0).toLong() * altura.coerceAtLeast(0)
    }

    /**
     * [confirmados] = os achados já conferidos em duas leituras (null = conferir agora). [janela] = de onde veio a árvore
     * lida (classe da raiz e número de nós), para o SEM_FOCO dizer o que foi lido (#620, 27/11/2026). [semNome] = quantos
     * focáveis visíveis não têm texto, descrição nem filho com texto (o TalkBack não teria o que ler, #1035).
     */
    data class Tela(val nome: String, val largura: Int, val altura: Int, val caixas: List<Caixa>, val temFoco: Boolean,
                    val confirmados: List<Achado>? = null, val janela: String = "", val semNome: Int = 0, val lidaEm: Long = 0)

    enum class Defeito { CORTADO, INVISIVEL, SOBREPOSTO, SEM_FOCO }
    /** [onde] = o começo do texto (compara duas leituras); [caixa] = onde ele estava e o tamanho da tela, para a issue. */
    data class Achado(val defeito: Defeito, val onde: String, val caixa: String = "")

    /** Dois textos encostados não são defeito; só conta quando passa de 20% da área do menor. */
    const val SOBRA_MAX = 0.20
    /** A borda da tela da TV é cortada pelos televisores antigos; 2 px de folga evitam acusar quem está na borda certa. */
    const val FOLGA = 2

    fun conferir(t: Tela): List<Achado> {
        t.confirmados?.let { return it }
        val achados = ArrayList<Achado>()
        val comTexto = t.caixas.filter { it.texto.isNotBlank() }
        for (c in comTexto) {
            if (c.largura <= 0 || c.altura <= 0) { achados += Achado(Defeito.INVISIVEL, rotulo(c)); continue }
            if (c.x1 < -FOLGA || c.y1 < -FOLGA || c.x2 > t.largura + FOLGA || c.y2 > t.altura + FOLGA)
                achados += Achado(Defeito.CORTADO, rotulo(c), "[${c.x1},${c.y1}-${c.x2},${c.y2} em ${t.largura}x${t.altura}]")
        }
        val bons = comTexto.filter { it.largura > 0 && it.altura > 0 }
        for (i in bons.indices) for (j in i + 1 until bons.size) {
            val a = bons[i]; val b = bons[j]
            val s = sobra(a, b)
            if (s > 0 && s > SOBRA_MAX * minOf(a.area, b.area) && !falaPorDentro(a, b) && !falaPorDentro(b, a))
                achados += Achado(Defeito.SOBREPOSTO, "${rotulo(a)} / ${rotulo(b)}", "[${peca(a)} × ${peca(b)}]")
        }
        // Tela sem foco só é defeito quando há algo escrito nela (uma tela de vídeo pode não ter foco nenhum).
        if (!t.temFoco && comTexto.isNotEmpty())
            achados += Achado(Defeito.SEM_FOCO, t.nome, if (t.janela.isEmpty()) "" else "[${t.janela}]")
        return achados.distinct()
    }

    /**
     * Só o que aparece nas DUAS leituras da mesma tela (#518, 26/11/2026). Por quê: a tela que ainda carrega (Armazenamento
     * lendo o pendrive, Previsão buscando os dados) não tem foco nem texto no lugar na primeira olhada; isso não é defeito.
     */
    fun confirmados(primeira: List<Achado>, segunda: List<Achado>): List<Achado> =
        primeira.filter { a -> segunda.any { it.defeito == a.defeito && it.onde == a.onde } }

    /**
     * [fora] só tem a descrição do leitor e cobre [dentro] inteira, sendo maior: é a caixa de quem fala pelo que tem dentro,
     * não texto escrito por cima (#1176, Sala v483927: a lição da HOME dizia "sobreposto 1" toda madrugada). Na HOME a cruz
     * ocupa a tela toda (MATCH x MATCH) e o leitor só vê a descrição dela (o desenho do StripLayer fica fora da árvore),
     * então QUALQUER texto da HOME (a hora da Ilha, a pílula) caía dentro dela e virava um encavalado que não existe.
     * Caixas iguais continuam contando (duas views empilhadas no mesmo lugar), e o encavalado parcial também.
     */
    private fun falaPorDentro(fora: Caixa, dentro: Caixa): Boolean =
        fora.soDescricao && fora.area > dentro.area &&
            fora.x1 <= dentro.x1 && fora.y1 <= dentro.y1 && fora.x2 >= dentro.x2 && fora.y2 >= dentro.y2

    /** A peça sem o texto: a classe e onde ela está ("TextView 884,33-1036,75"). */
    private fun peca(c: Caixa) = "${c.peca.ifEmpty { "?" }} ${c.x1},${c.y1}-${c.x2},${c.y2}"

    private fun sobra(a: Caixa, b: Caixa): Long {
        val w = (minOf(a.x2, b.x2) - maxOf(a.x1, b.x1)).coerceAtLeast(0)
        val h = (minOf(a.y2, b.y2) - maxOf(a.y1, b.y1)).coerceAtLeast(0)
        return w.toLong() * h
    }

    /** O começo do texto, para o relatório. Não vai o texto inteiro: pode ter nome de cidade, de perfil, de filme. */
    private fun rotulo(c: Caixa) = c.texto.trim().take(18).replace('\n', ' ')

    /**
     * O placar da rodada para o diário, com o MOTIVO de cada tela não lida (#621, 27/11/2026): só "li 0 de 3" não dizia
     * se era outra janela na frente, a tela que não abriu ou um erro. Até [MOTIVOS_MAX] motivos, cada um curto.
     */
    fun placar(lidas: Int, total: Int, motivos: List<String>): String =
        "conferência de telas: li $lidas de $total" +
            if (motivos.isEmpty()) "" else " (" + motivos.take(MOTIVOS_MAX).joinToString("; ") { it.take(90) } +
                (if (motivos.size > MOTIVOS_MAX) "; +${motivos.size - MOTIVOS_MAX}" else "") + ")"
    const val MOTIVOS_MAX = 6

    /**
     * A tela não lida foi culpa do MOMENTO (TV ocupada), e não da tela? Devolve o motivo, ou null se é defeito nosso
     * (#2361, 22/12: a HOME foi acusada de defeito porque outra janela estava com o foco; a nossa tela estava retomada).
     * [outroApp]: pacote da janela de app de cima, quando não é o nosso. [emFoco] e [retomada]: a nossa tela com o foco e a
     * nossa tela retomada (ScreenTrail). Retomada sem foco = alguma janela (de outro, ou um diálogo) está por cima.
     */
    fun naoConferida(telaApagada: Boolean, outroApp: String?, emFoco: String?, retomada: String?): String? = when {
        telaApagada -> "tela apagada"
        outroApp != null -> "outro app na frente (${outroApp.substringAfterLast('.')})"
        emFoco == null && retomada != null -> "outra janela com o foco"
        else -> null
    }

    /**
     * O detalhe da lição da HOME (#1176: só "sobreposto 1" não dizia o quê): os tipos e as duas peças do primeiro encavalado,
     * sem o texto (a HOME mostra nomes da casa). "sobreposto 1: TextView 40,40-300,100×TextView 50,50-310,110". O detalhe da
     * lição corta em [SofyLessons.MAX_DETAIL]: se não couber, saem os tipos e depois as classes, nunca um lugar pela metade.
     */
    fun detalheHome(achados: List<Achado>): String {
        val tipos = SofyLessons.screenDetail(achados.map { it.defeito.name })
        val pecas = achados.firstOrNull { it.defeito == Defeito.SOBREPOSTO }?.caixa?.removeSurrounding("[", "]")?.split(" × ")
        if (pecas == null || pecas.size != 2) return tipos
        val par = pecas.joinToString("×")
        return listOf("$tipos: $par", par, pecas.joinToString("×") { it.substringAfterLast(' ') })
            .firstOrNull { it.length <= SofyLessons.MAX_DETAIL } ?: par
    }

    /** Todos os achados da HOME para o registro, só com tipo e lugar (sem o texto): "SOBREPOSTO [A × B]; CORTADO [...]". */
    fun lugaresSemTexto(achados: List<Achado>): String =
        achados.joinToString("; ") { if (it.caixa.isEmpty()) it.defeito.name else "${it.defeito.name} ${it.caixa}" }

    /** Uma linha curta para a issue/o diário: "previsao: CORTADO Sexta-feira". */
    fun resumo(tela: String, achados: List<Achado>) =
        if (achados.isEmpty()) "" else "$tela: " + achados.take(3).joinToString("; ") { "${it.defeito.name} ${it.onde}" + (if (it.caixa.isEmpty()) "" else " ${it.caixa}") }
}
