package br.paulo.tvlauncher.observer

/**
 * A mediana "de cima" (o elemento do meio; com número par, o maior dos dois do meio), única para todas as medidas de
 * desempenho (30/11/2026, varredura de órfãos da Revisão: LevezaTv, Compatibilidade, Desempenho e Placar tinham cada
 * um a sua cópia). Uma volta lenta por acaso (o Android compilando) não puxa o número. Lista vazia = null.
 */
fun <T : Comparable<T>> upperMedian(values: List<T>): T? = values.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
