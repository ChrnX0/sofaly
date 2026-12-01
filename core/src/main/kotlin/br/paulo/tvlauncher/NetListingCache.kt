package br.paulo.tvlauncher

/**
 * Listagens de pastas da rede guardadas por pouco tempo (01/12/2026, Paulo: "o RetroArch acha pastas no meu PC?").
 *
 * Porquê: o provedor de documentos (TvDocumentsProvider) descobre o tamanho e o tipo de um arquivo da rede listando a
 * pasta de cima, porque SMB/FTP/SFTP não têm um "stat" comum. Um app como o RetroArch, ao ler uma pasta de ROMs,
 * pergunta por cada arquivo: com 500 ROMs eram 500 conexões e 500 listagens da mesma pasta no PC.
 * Para quê: a pasta é listada uma vez e as perguntas seguintes, nos próximos [VALIDADE_MS], saem da memória.
 * Como: chave = id da pasta; vale por [VALIDADE_MS]; no máximo [MAX] pastas (sai a mais antiga). Quem grava, cria
 * ou apaga chama [esquecer] para a pasta mudada. Pura (sem Android), com o relógio passado de fora: teste JVM em
 * NetListingCacheTest.
 */
class NetListingCache<T>(private val relogio: () -> Long, private val validadeMs: Long = VALIDADE_MS, private val max: Int = MAX) {
    companion object {
        /** Curto: se alguém muda a pasta no PC, a TV vê em até 10 s. */
        const val VALIDADE_MS = 10_000L
        const val MAX = 32
    }

    private class Entrada<T>(val em: Long, val itens: List<T>)
    private val mapa = LinkedHashMap<String, Entrada<T>>()
    /**
     * Quantas vezes alguma pasta foi esquecida: uma listagem que começou antes de um [esquecer] não é guardada. Um só
     * contador (não um por pasta) para não crescer sem fim; o custo é às vezes não guardar uma lista que valia.
     */
    private var geracao = 0L

    /** A listagem guardada de [chave], se ainda vale; senão chama [listar] (fora da trava: rede é lenta) e guarda. */
    fun obter(chave: String, listar: () -> List<T>): List<T> {
        val agora = relogio()
        val antes: Long
        synchronized(mapa) {
            mapa[chave]?.let { if (agora - it.em in 0 until validadeMs) return it.itens else mapa.remove(chave) }
            antes = geracao
        }
        val itens = listar()   // falhou = exceção sobe e nada fica guardado
        synchronized(mapa) {
            // Alguém gravou/criou/apagou enquanto a rede respondia: esta lista pode ser a de antes. Devolve, não guarda.
            if (geracao != antes) return itens
            mapa.remove(chave)
            mapa[chave] = Entrada(agora, itens)
            while (mapa.size > max) mapa.remove(mapa.keys.first())
        }
        return itens
    }

    /** A pasta mudou (gravou, criou, apagou): a próxima pergunta lista de novo. */
    fun esquecer(chave: String) { synchronized(mapa) { mapa.remove(chave); geracao++ } }

    /** A pasta [chave] foi apagada: ela e tudo dentro dela ("chave/...") listam de novo (pode ser recriada já). */
    fun esquecerArvore(chave: String) {
        synchronized(mapa) { mapa.keys.removeAll { it == chave || it.startsWith("$chave/") }; geracao++ }
    }
}
