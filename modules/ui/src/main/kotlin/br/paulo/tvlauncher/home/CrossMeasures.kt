package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Estilo

/**
 * As medidas da cruz (posições, tamanhos, fontes, transparência dos vizinhos, mola e cores) para as telas que desenham
 * uma cruz fora da HOME: Ouvir (CruzOuvir), a coluna de ajustes (CrossColumn), Todos os apps, Alarmes e o player de
 * podcast (refatoração G, 02/12/2026). São as mesmas do companion da HomeCruz, que fica no :app; o CrossMeasuresTest
 * (testes do :app) confere por reflexão, em todo ritmo e com e sem alto contraste, que os dois lados têm os mesmos
 * nomes e os mesmos valores: mudar, criar ou apagar uma medida de um lado só reprova o teste.
 */
object CrossMeasures {
    // ---- posições (dp) e tamanhos: as mesmas da HomeCruz (refinar lá e aqui juntos; o CrossMeasuresTest confere)
    val LINHA get() = CrossRhythm.atual.linha          // centro vertical da linha de categorias (onde a coluna cruza)
    val COLUNA get() = CrossRhythm.atual.coluna         // centro horizontal da coluna (onde a linha cruza)
    val ICONE_L get() = CrossRhythm.atual.iconeL         // ícone do item escolhido (o grande da cruz)
    val ICONE_A get() = CrossRhythm.atual.iconeA
    val CAT_L get() = CrossRhythm.atual.catL            // ícone de categoria na linha
    val CAT_A get() = CrossRhythm.atual.catA
    val ESCALA_PEQUENO get() = CrossRhythm.atual.escalaPequeno // item fora da escolha: 112 -> 67 dp; nome 32 -> 19 sp
    val PASSO_COLUNA get() = CrossRhythm.atual.passoColuna    // distância entre itens pequenos na coluna
    val VAO_ESCOLHIDO get() = CrossRhythm.atual.vaoEscolhido   // do centro do escolhido ao centro do vizinho de baixo (o grande ocupa mais)
    val VAO_CIMA get() = CrossRhythm.atual.vaoCima        // do centro do escolhido ao centro do vizinho de cima
    // Até 4 linhas por item nas telas de Ouvir (CruzOuvir); o item tem SUB_SOBRA dp a mais embaixo do ícone para o texto.
    const val SUB_LINHAS = 4
    const val SUB_SOBRA = 76
    const val TEXTO_TOPO = 9        // do topo do ícone ao topo do nome (o nome fica na metade de cima do ícone)
    const val PONTO = CrossLook.PONTO   // ponto laranja à esquerda do nome do escolhido
    val CAT_ESQUERDA get() = CrossRhythm.atual.catEsquerda    // centro da categoria logo à esquerda da coluna
    val CAT_DIREITA get() = CrossRhythm.atual.catDireita    // centro da 1ª categoria à direita (depois do texto mais longo)
    val PASSO_CATS get() = CrossRhythm.atual.passoCats     // entre categorias à direita
    val ROTULO_Y get() = CrossRhythm.atual.rotuloY
    const val ROTULO_VAO = 12f        // ritmos novos: do pé do nome do mundo ao topo do que está logo abaixo dele        // nome da categoria em foco, acima da linha à esquerda
    const val LARGURA_ITEM = 470    // ícone + texto do item
    // Largura do nome/linha de baixo do escolhido: termina FOLGA_CAT antes do ícone da 1ª categoria à direita, em
    // qualquer ritmo (22/11/2026, Sala v468193: em Ouvir o "Programas, notícias e conversas..." de Podcasts
    // encostava a ~13 px do Jogar porque a largura era fixa em 300 dp e o ritmo A aproximou as categorias).
    const val TEXTO_TETO = 300
    const val FOLGA_CAT = 32
    val TEXTO_MAX: Int get() = CruzLogica.larguraTexto(COLUNA, ICONE_L, CrossRhythm.atual.vaoTexto, PONTO + 10,
        CAT_DIREITA, CAT_L, FOLGA_CAT, TEXTO_TETO)
    const val TELA_L = 960f
    const val TELA_A = 540f
    // ---- fontes (sp): tabela do estudo 32 / 20 / 16 / 18
    const val FONTE_ESCOLHIDO = 32f // nome do item escolhido (fora da escolha fica 0,6 x = ~19)
    const val FONTE_ROTULO = CrossLook.FONTE_ROTULO   // nome da categoria em foco
    const val FONTE_SUB = 18f       // linha de baixo do item escolhido (18 sp = texto padrão do Google para TV; era 16)
    const val FONTE_CATEGORIA = 18f // nome das categorias na linha
    // ---- transparência dos vizinhos na coluna: a régua mora em CrossLook (o Estilo também usa)
    val ALFA_COLUNA: Map<Int, Float> get() = CrossLook.alfaColuna(Estilo.altoContraste)
    /** Item escolhido de outra coluna (fora do foco): 75% normal, inteiro no alto contraste. */
    val ALFA_ESCOLHIDO_FORA: Float get() = if (Estilo.altoContraste) 1f else 0.75f
    // ---- movimento (Paulo 18/11/2026: "mais suave e orgânico"): mola em vez de tempo fixo. A mola guarda a velocidade
    // quando a tecla vem no meio do caminho (nada "freia e recomeça"), e os vizinhos saem um pouco depois (onda).
    const val ONDA_MS = 16L         // atraso por passo de distância do item escolhido
    const val ONDA_MAX_MS = 64L
    const val REPETICAO_RAPIDA = 2
    // O som, segurando a seta, toca 1 vez a cada 3 itens (não metralha).
    const val SOM_A_CADA = 3
    const val APERTO = 0.92f        // "aperto" do ícone no OK: resposta no mesmo quadro do toque
    const val APERTO_MS = 70L
    const val MOVER_AVISO_MS = 600_000L   // a dica do reordenar fica até terminar
    const val NAO_ABRIU_MS = 4000L  // "Não deu para abrir" no lugar da linha de baixo
    const val FONTE_POSICAO = 18f   // "3 de 9"
    const val COR_CATEGORIA = 0xFFE8E2DA.toInt()
    const val COR_SUB = CrossLook.COR_SUB
}
