package br.paulo.tvlauncher.family

/**
 * Recado na TV (05/11/2026): uma mensagem mandada pelo painel no navegador (ou pelo adb) aparece por cima de qualquer
 * tela da TV, ex.: "O jantar está pronto!". Quem mostra é o aviso na TV (TvNotice); aqui só a validação, sem nada do Android,
 * para o teste rodar no PC (RecadoTest).
 */
object Recado {
    const val MAX_CARACTERES = 200
    val DURACOES = listOf(30, 60, 300)   // segundos que o recado fica na tela (as opções do painel)

    /**
     * Texto pronto para a tela, ou null se não serve. Tira caracteres de controle (exceto a quebra de linha),
     * junta espaços repetidos e no máximo 3 linhas: o cartão não pode virar uma parede que tapa o filme.
     */
    fun limpar(bruto: String?): String? {
        if (bruto == null) return null
        val semControle = bruto.replace("\r\n", "\n").replace('\r', '\n').filter { it == '\n' || !it.isISOControl() }
        val linhas = semControle.split('\n').map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.take(3)
        val t = linhas.joinToString("\n")
        if (t.isEmpty() || t.length > MAX_CARACTERES) return null
        return t
    }

    const val MIN_SEGUNDOS = 5
    const val MAX_SEGUNDOS = 300

    /**
     * Duração pedida, de [MIN_SEGUNDOS] a [MAX_SEGUNDOS] (a mesma regra do link de recado, RecadoLink); sem número, 1 min.
     * Antes só 30, 60 ou 300 valiam e o resto virava 60 calado: uma cena com recado de 8 s ficava 1 min na tela
     * (Revisão, 07/12/2026). As opções do painel ([DURACOES]) continuam as mesmas.
     */
    fun duracao(segundos: Int?): Int = segundos?.coerceIn(MIN_SEGUNDOS, MAX_SEGUNDOS) ?: 60
}
