package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

/**
 * Constantes e estado de processo da HOME (Refatoração G, 08/12/2026): eram o companion object da MainActivity.
 * Mesmos nomes e valores; só o endereço mudou (MainActivity.X -> HomeConstants.X).
 */
object HomeConstants {
    /** De quanto em quanto a barra de progresso da barra única anda (a TV ao vivo). */
    const val PROGRESSO_MS = 60_000L
    /**
     * Até a próxima virada do minuto do relógio, mais 200 ms de folga: o tique da barra anda junto com a hora da tela
     * (Revisão na Sala, 01/12/2026: com 60 s contados do onResume, "falta 1 min" ainda aparecia com o relógio já na hora seguinte).
     */
    fun ateAViradaDoMinuto(agora: Long = System.currentTimeMillis()): Long = PROGRESSO_MS - agora % PROGRESSO_MS + 200
    /** Quanto tempo a câmera da campainha fica no fundo da tela inicial (fundoDaCampainha). */
    const val CAMPAINHA_FUNDO_MS = 120_000L
    @Volatile var homeFriaMedida = false   // placar (elevação 2.1): a HOME "fria" é medida uma vez por processo
    /** A abertura com a logo do boot já foi decidida neste processo (recriar a HOME não mostra de novo). */
    @Volatile var splashBootDecidido = false
    /** Último veredito de [ultimoLiberado] (#554): chave (canal + arquivos do player) -> pode aparecer. */
    @Volatile internal var liberadoMemo: Pair<String, Boolean>? = null
    // Concorrente: cada MainActivity tem a sua filaApps, e depois de um recriar() a fila da velha ainda termina a
    // carga em curso enquanto a da nova já lê/grava aqui (caçada 27/11/2026).
    internal val cacheApps get() = HomeAppLoader.cache   // HomeAppLoader (HOME passo 1 da G)
    /** Apps cujo ícone veio de um pacote de ícones (ou foi trocado à mão): no modo banner da cruz, o ícone vence o banner. */
    val iconeDePacote: MutableSet<String> get() = HomeAppLoader.fromIconPack
    // Topo C3 (12/11/2026): cápsulas de 52 dp em 24 (até 76). Ordem pedida pelo dono (12/11 tarde): nome do card em foco
    // (36 sp) e a descrição na mesma linha em 222 (até ~266), "ASSISTIR" em 290 e os cards (do tamanho dos apps) em 316
    // (até 379), "APPS" em 397 e os apps em 429 (até 492): embaixo sobra a mesma margem das laterais (48 dp).
    const val TOPO_PALCO = 28          // onde começa a barra do topo (estilo Google TV, 12/11/2026)
    const val ILHA_VERMELHO = 0xFFFF5A4F.toInt()   // ponto e "gravando" da Ilha (alerta)
    const val ILHA_PONTO_CALMO = 0x99FFF3E6.toInt()   // ponto da Ilha sem nada a avisar: branco apagado (laranja = foco)
    const val ILHA_TEXTO_MAX = 240     // texto do evento na pílula da Ilha (a pílula não chega no canto)
    const val ALTURA_TOPO = 48         // altura das cápsulas (pílulas de 32 dp com 8 de folga em cima e embaixo)
    const val PREFS_CRUZ_APPS = "cruz_apps"   // aberturas por app (meia-vida 7 dias) e fixados no topo de Aplicativos
    const val PREFS_CRUZ = "cruz"   // cruz: o último item escolhido em cada categoria (id da categoria -> id do item)
    const val CONTINUAR_MAX = 9          // itens do Continuar da cruz (o 10º seria o "Dormir em 30 min")
    /** Foco na barra de cima vale por isto fora da HOME; depois, a volta cai na cruz. */
    const val FOCO_TOPO_VALE_MS = 5 * 60_000L
    /** Prévia ao vivo: espera as gravações de uma opção terminarem antes de refazer a HOME. */
    const val PREVIA_ESPERA_MS = 350L
    /** Quanto a HOME pausada e à vista anima antes de congelar atrás do painel (o painel entra em 250 ms). */
    const val CONGELAR_APOS_MS = 600L
    /** Prefs "cruz": o último item aberto na cruz ("categoria|item") e quando; vale [ULTIMO_ABERTO_VALE_MS] na HOME refeita. */
    const val ULTIMO_ABERTO = "ultimo_aberto"
    const val ULTIMO_ABERTO_EM = "ultimo_aberto_em"
    const val ULTIMO_ABERTO_VALE_MS = 6L * 3600 * 1000
    const val MIDIA_NO_CONTINUAR = 4     // apps de mídia (MidiaRecente) no Continuar
    const val JOGOS_NO_CONTINUAR = 3     // jogos recentes no Continuar
    const val LARGURA_ARTE = 640   // px da arte de filme/série no fundo (ver carregarArte)
    /** Frase curta embaixo do nome de cada app da HOME. Pacote novo na TV: acrescentar aqui (e nas strings). */
    val DESCRICAO_APPS = mapOf(
        "com.google.android.youtube.tv" to R.string.app_sub_youtube,
        "com.netflix.ninja" to R.string.app_sub_netflix,
        "com.amazon.amazonvideo.livingroom" to R.string.app_sub_prime,
        "com.wbd.stream" to R.string.app_sub_max,
        "com.android.vending" to R.string.app_sub_play_store,
        "com.google.android.play.games" to R.string.app_sub_play_games,
        "com.google.android.videos" to R.string.app_sub_google_tv,
        "com.android.tv.settings" to R.string.app_sub_config,
    )
    /** As fichas de fichas-apps.json para a frase do destaque (ideia 13). Lidas uma vez, na filaApps; null até lá. */
    @Volatile var fichasHome: Map<String, FrasesApps.Ficha>? = null
    const val CARTAO_TRANCA = "aa:lock"            // o cartão "N escondidos · PIN" (nenhum pacote tem esse nome)
    val COR_CONGELADOS: Int get() = Estilo.TEXTO_2   // neutro (era azul-gelo; 27/11/2026 só a paleta)
    const val COR_ESCONDIDOS = 0xFF9A9AA6.toInt()  // neutro: não é mundo nenhum
    const val DIAS_PARADO = 60                      // dica do Observador: sem abrir há 60 dias
}
