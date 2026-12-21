package br.paulo.tvlauncher.panel

/**
 * Regras puras do "Hoje na TV" (proposta B dos vieses, 15/12/2026), sem Android: dá para testar na JVM (TodayRulesTest).
 *
 * Porquê: o controle do celular mostra a mesma coisa que a HOME da TV (Continuar assistindo, apps, agenda, ilha); a parte
 * que escolhe, ordena e filtra fica aqui, separada de quem lê os arquivos ([TodayOnTv]).
 */
object TodayRules {
    /** O que um toque no celular pode abrir na TV. Qualquer outro id é recusado (lista fechada). */
    sealed class Alvo {
        object Tv : Alvo()
        object Serie : Alvo()
        object Filme : Alvo()
        data class App(val pacote: String) : Alvo()
    }

    /** "tv", "serie", "filme" ou "app:<pacote>"; null para qualquer outra coisa (o pacote ainda passa por pacoteValido). */
    fun alvo(id: String?): Alvo? = when {
        id == null -> null
        id == "tv" -> Alvo.Tv
        id == "serie" -> Alvo.Serie
        id == "filme" -> Alvo.Filme
        id.startsWith("app:") -> id.removePrefix("app:").takeIf { it.isNotBlank() }?.let { Alvo.App(it) }
        else -> null
    }

    /** Um item de "Continuar assistindo": [quando] só serve para ordenar (mais recente primeiro). */
    data class Continuar(val id: String, val tipo: String, val titulo: String, val detalhe: String,
                         val progresso: Float?, val quando: Long)

    /** Mais recente primeiro; empate fica na ordem de entrada (TV, série, filme, como na HOME). */
    fun ordenar(itens: List<Continuar>): List<Continuar> = itens.withIndex()
        .sortedWith(compareByDescending<IndexedValue<Continuar>> { it.value.quando }.thenBy { it.index }).map { it.value }

    /** O programa no ar agora (início ≤ agora < fim, com título). */
    fun programaAgora(programas: List<Triple<Long, Long, String>>, agora: Long): Triple<Long, Long, String>? =
        programas.firstOrNull { (ini, fim, tit) -> ini <= agora && agora < fim && tit.isNotBlank() }

    /** Progresso do programa (0..1). Programa longo demais (bloco de 6 h ou mais) não tem barra: não diz nada. */
    fun progressoPrograma(inicio: Long, fim: Long, agora: Long, longoMs: Long): Float? {
        val dur = fim - inicio
        if (dur <= 0 || dur > longoMs) return null
        return ((agora - inicio).toFloat() / dur).coerceIn(0f, 1f)
    }

    /** Na ilha, o convidado vê só o que não é da família (clima, céu, sol, o que toca, sem internet). */
    val ILHA_DO_CONVIDADO = setOf("clima", "ceu", "sol", "tocando", "sem_internet")

    fun ilhaPodeVer(tipo: String, convidado: Boolean): Boolean = !convidado || tipo in ILHA_DO_CONVIDADO

    /** Agenda e ilha pessoal somem para o convidado do painel ou quando o Modo Visita está ligado na TV. */
    fun esconderPessoal(convidado: Boolean, modoVisita: Boolean): Boolean = convidado || modoVisita

    /** Mesma visibilidade da HOME: tira apps escondidos e, no Modo Visita, os apps reservados ao dono. */
    fun filtrarApps(pacotes: Iterable<String>, ocultos: Set<String>, modoVisita: Boolean, appsDaVisita: Set<String>): List<String> =
        pacotes.filter { it !in ocultos && (!modoVisita || it !in appsDaVisita) }

    /** Abrir pelo Hoje na TV respeita o modo infantil (sem filmes/séries) e o Modo Visita (sem apps reservados). */
    fun podeAbrir(alvo: Alvo, infantil: Boolean, modoVisita: Boolean, appsDaVisita: Set<String>): Boolean = when (alvo) {
        Alvo.Serie, Alvo.Filme -> !infantil
        is Alvo.App -> !modoVisita || alvo.pacote !in appsDaVisita
        Alvo.Tv -> true
    }

    /** "pontos;desde" das prefs cruz_apps (o mesmo formato da HOME); texto estragado vira zero. */
    fun frequencia(v: String?): Pair<Double, Long> {
        val partes = v?.split(';') ?: return 0.0 to 0L
        return (partes.getOrNull(0)?.toDoubleOrNull() ?: 0.0) to (partes.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    /** Quantos apps vão para o celular (uma fileira e meia na folha; o resto fica em "Todos os apps"). */
    const val MAX_APPS = 8
}
