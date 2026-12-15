package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.Programa

/**
 * Regras puras dos dois avisos de canal da ilha (15/12/2026, análise de vieses das telas principais).
 *
 * Porquê: sair do canal por engano (BACK) custava achar o canal de novo; e o jogo/novela do canal favorito
 * começava sem ninguém lembrar. Para quê: um toque volta ao canal, e a ilha avisa 10 min antes do que a casa
 * costuma ver. Como: o player marca a saída (PlayerArmazem.marcarSaida); a HOME lê guia em cache, favoritos e
 * recentes, e mostra uma pílula na ilha. Os dois seguem o interruptor da ilha útil (SleepingHome.KEY_ISLAND_COUNTDOWN)
 * e nunca mostram canal oculto ou bloqueado pelo controle dos pais.
 */
object IlhaCanal {
    /** Por quanto tempo depois de sair do player a ilha oferece a volta. */
    const val JANELA_VOLTA_MS = 2 * 60_000L
    /** Quanto antes do início a ilha avisa do programa. */
    const val JANELA_COMECA_MS = 10 * 60_000L
    /** Quantos canais entram na busca (favoritos primeiro, depois os mais recentes): o guia em cache é por canal. */
    const val MAX_CANDIDATOS = 12

    /**
     * Releituras da saída depois que a HOME volta à frente (Revisão, v501551: a pílula não apareceu em ~1 min).
     * O Android retoma a HOME ANTES do onStop do player (A.onPause, B.onResume, A.onStop), e o player grava a saída no
     * onStop, em outro processo (":player"): a leitura do onResume chegava cedo e a próxima só vinha no tique de 60 s.
     * Duas releituras curtas pegam a gravação sem vigiar o arquivo.
     */
    val RELEITURAS_MS = longArrayOf(1_500L, 4_000L)

    /** A saída marcada ainda vale e é do mesmo canal que a HOME conhece como último. */
    fun voltaValida(saidaId: String, saidaEm: Long, ultimoId: String, agora: Long): Boolean =
        saidaId.isNotEmpty() && saidaId == ultimoId && agora - saidaEm in 0..JANELA_VOLTA_MS

    data class Aviso(val canal: Canal, val programa: Programa) {
        /** Uma vez por programa: canal + início. */
        val chave: String get() = chave(canal.id, programa.inicio)
    }

    fun chave(canalId: String, inicio: Long) = "$canalId|$inicio"

    /** Favoritos e depois recentes (sem repetir), só os que podem aparecer na HOME e têm guia. */
    fun candidatos(
        canais: List<Canal>, favoritos: Set<String>, recentes: List<String>,
        ocultas: Set<String>, parental: ControleParental.Regras, max: Int = MAX_CANDIDATOS,
    ): List<Canal> {
        if (canais.isEmpty()) return emptyList()
        val porId = canais.associateBy { it.id }
        val ordem = LinkedHashSet<String>()
        canais.forEach { if (it.id in favoritos) ordem += it.id }
        recentes.forEach { ordem += it }
        return ordem.asSequence().mapNotNull { porId[it] }
            .filter { it.guiaId.isNotEmpty() && PlayerFiltro.podeIrParaHome(it, ocultas, parental) }
            .take(max).toList()
    }

    /** O programa que começa mais cedo dentro da janela, entre os candidatos, sem os já dispensados. */
    fun proximoAviso(candidatos: List<Canal>, proximos: (Canal) -> List<Programa>, agora: Long, dispensados: Set<String>): Aviso? =
        candidatos.asSequence().flatMap { c -> proximos(c).asSequence().map { Aviso(c, it) } }
            .filter { it.programa.inicio - agora in 1..JANELA_COMECA_MS && it.programa.titulo.isNotBlank() }
            .filter { it.chave !in dispensados }
            .minByOrNull { it.programa.inicio }

    /** Minutos que faltam, arredondados para cima (9 min e 10 s = "10 min"); nunca menos de 1. */
    fun minutosFaltam(inicio: Long, agora: Long): Int = ((inicio - agora + 59_999) / 60_000).toInt().coerceAtLeast(1)

    /** Guarda a chave e descarta as que já passaram (o programa já começou faz tempo). */
    fun dispensar(atuais: Set<String>, chave: String, agora: Long): Set<String> =
        (atuais + chave).filter { k -> k.substringAfterLast('|').toLongOrNull()?.let { it > agora - 6 * 3600_000L } ?: false }.toSet()
}
