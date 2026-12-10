package br.paulo.tvlauncher.player

import android.content.Context
import java.io.File

/**
 * Medição da rolagem de Filmes e Séries (10/12/2026). Na Sala, Séries rola com p90 25 / p99 29 ms e Filmes com p99 32 ms
 * (`dumpsys gfxinfo tv.sofaly.launcher:player`): acima dos 16,7 ms de um quadro a 60 Hz. Pelo código, duas peças de cada
 * pôster são candidatas, e só medindo na TV, uma ligada e outra desligada no MESMO build, dá para saber se pesam:
 * - capa_sem_recorte: o pôster (CapaCartao) sem os cantos arredondados (clipToOutline). Cada card visível é um recorte
 *   arredondado a cada quadro da rolagem (12 a 16 na tela). Muda a cara (cantos retos): só para medir.
 * - capa_na_placa: o pôster decodificado vai para a placa de vídeo já na fila de fundo (bitmap HARDWARE), em vez de subir
 *   na RenderThread no primeiro quadro em que aparece (~360x540, centenas de KB por pôster, bem no meio da rolagem).
 *   Mesma cara. Se ganhar, vira o padrão.
 * - capa_recorte_antigo (10/12/2026): volta ao recorte por contorno (clipToOutline) que era o padrão até aqui. A medida
 *   na Sala (v494255, Séries, 2 rodadas) mostrou que o recorte era o gasto: "Slow issue draw commands" 24-31 com ele e
 *   6-7 sem ele, p50 16 -> 11 ms. Agora o padrão é a capa pintada já arredondada (CapaCartao: pincel com a foto +
 *   retângulo arredondado, sem recorte), com a mesma cara. Esta chave existe só para medir o novo contra o antigo.
 * - capa_assada (10/12/2026): a capa arredondada é pintada uma vez num bitmap do tamanho do card e depois só copiada
 *   (PincelArredondado). Medido no mesmo dia (v494333, Séries): pincel 22% de quadros lentos, sem cantos 13%, recorte
 *   antigo 27%. Mesma cara; se chegar perto do "sem cantos", vira o padrão. 1ª versão (#1920) assava na thread da tela
 *   a cada card reaproveitado: 40-43% lentos (v494425). Agora assa na fila de fundo que baixa o pôster (PlayerLogos).
 *   Medido na Sala (v494497, Séries, 2 rodadas): pincel 21/14% lentos, assada 12/11% (p99 25), sem cantos 8/5%. Chegou
 *   perto: desde então a capa assada é o PADRÃO, e a chave virou o contrário:
 * - capa_pincel: volta ao pincel arredondado desenhado a cada quadro (o padrão anterior), para medir contra a assada.
 *   Custo da assada: o pôster fica em ARGB no tamanho do card (antes RGB_565 no lado 360), ~2x memória por pôster no
 *   cache de imagens (20 MB). Os primeiros cards da primeira abertura, sem tamanho conhecido, usam o pincel.
 *
 * Por que um arquivo e não a memória (como [br.paulo.tvlauncher.home.HomeDrawDebug]): Filmes e Séries rodam no processo
 * `:player`, e o comando EXTRAS roda no principal. O comando grava o arquivo; o `:player` relê ao abrir cada tela de
 * catálogo. Sobrevive ao congelamento do `:player` (freezer do Android) e não depende do cache de SharedPreferences, que
 * é por processo. Comando: `EXTRAS --es o player_pecas --es reduzir capa_na_placa` (lista com vírgula; `nenhuma` volta
 * ao normal). Vale na próxima vez que Filmes ou Séries abrir.
 */
object PlayerDrawDebug {
    const val CAPA_SEM_RECORTE = "capa_sem_recorte"
    const val CAPA_NA_PLACA = "capa_na_placa"
    const val CAPA_RECORTE_ANTIGO = "capa_recorte_antigo"
    const val CAPA_PINCEL = "capa_pincel"
    val REDUCOES = setOf(CAPA_SEM_RECORTE, CAPA_NA_PLACA, CAPA_RECORTE_ANTIGO, CAPA_PINCEL)
    // Arquivo simples, não SharedPreferences: fica fora do backup de propósito (vale só para a medição desta TV).
    private const val NOME_DO_ARQUIVO = "player_pecas"

    /** As reduções ligadas no processo que leu o arquivo por último. Vazio = o normal. */
    @Volatile var reducoes: Set<String> = emptySet()
        private set

    fun tem(r: String) = r in reducoes

    /** A capa vem assada (padrão desde 10/12/2026), salvo quando uma chave pede outro jeito de desenhar os cantos. */
    val capaAssada get() = assadaCom(reducoes)

    /** Puro, testado: só pincel, recorte antigo ou sem cantos tiram a capa assada. */
    fun assadaCom(r: Set<String>) = CAPA_PINCEL !in r && CAPA_RECORTE_ANTIGO !in r && CAPA_SEM_RECORTE !in r

    /** Texto do comando -> reduções conhecidas. "nenhuma", vazio ou nulo = nenhuma. Puro, testado. */
    fun ler(texto: String?): Set<String> =
        texto.orEmpty().split(',', ' ', '\n').map { it.trim().lowercase() }.filter { it in REDUCOES }.toSet()

    /** Nomes pedidos que não existem (para o comando avisar em vez de calar). Puro, testado. */
    fun desconhecidas(texto: String?): List<String> =
        texto.orEmpty().split(',', ' ', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() && it != "nenhuma" && it !in REDUCOES }

    private fun arquivo(ctx: Context) = File(ctx.noBackupFilesDir, NOME_DO_ARQUIVO)

    /** Processo principal (comando EXTRAS): grava o pedido para o :player e responde o estado. */
    fun comando(ctx: Context, reduzir: String?): String {
        val novas = ler(reduzir)
        val f = arquivo(ctx)
        if (novas.isEmpty()) f.delete() else f.writeText(novas.sorted().joinToString(","))
        reducoes = novas
        val erradas = desconhecidas(reduzir)
        return "player_pecas: reduzir=${if (novas.isEmpty()) "nenhuma" else novas.sorted().joinToString(",")}" +
            (if (erradas.isEmpty()) "" else "; ignoradas (não existem): ${erradas.joinToString(",")}") +
            "; vale ao abrir Filmes ou Séries de novo. Existem: ${REDUCOES.sorted().joinToString(",")}"
    }

    /**
     * :player, ao abrir uma tela de catálogo: relê o arquivo (sem ele, nada ligado). Fora da thread da tela (disco). O
     * catálogo leva bem mais que isso para carregar, então os pôsteres já nascem com a escolha nova.
     */
    fun carregar(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        br.paulo.tvlauncher.Fundo.rodar("player-pecas") {
            reducoes = runCatching { arquivo(app).takeIf { it.exists() }?.readText() }.getOrNull().let(::ler)
        }
    }
}
