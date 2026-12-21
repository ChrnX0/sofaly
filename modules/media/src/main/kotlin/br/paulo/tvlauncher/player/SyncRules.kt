package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.player.SincronizarFilmes.AcaoFim
import br.paulo.tvlauncher.player.SincronizarFilmes.INTERVALO_MS
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.Mescla
import br.paulo.tvlauncher.player.SincronizarFilmes.Pausa
import br.paulo.tvlauncher.player.SincronizarFilmes.SEM_DONO
import br.paulo.tvlauncher.player.SincronizarFilmes.Tipo
import br.paulo.tvlauncher.player.SincronizarFilmes.Titulo

// As regras puras da sincronização com o Trakt e o Simkl (o que fazer quando o vídeo para, dono, mescla dos
// Interesses, vistos, pausas, cruzamento lista x catálogo), saídas de SincronizarFilmes.kt (Refatoração G, fase 5).
// Os tipos (AcaoFim, Mescla, Titulo) e as constantes ficam no objeto; as chamadas continuam SincronizarFilmes.x(...).

/**
 * Pela NOSSA régua (Vod.finalizado, que olha os minutos que faltam): concluído com 80% ou mais = stop (o serviço
 * marca visto); concluído abaixo de 80% (créditos longos) = adiciona ao histórico direto; não concluído = pause, que
 * nunca marca visto (o stop marcaria acima de 80%). Menos de 1% não vale nada (o Trakt recusa com 422).
 */
fun SincronizarFilmes.decidirFim(concluido: Boolean, progresso: Float): Pair<AcaoFim, Float> = when {
    concluido && progresso >= 80f -> AcaoFim.PARAR to progresso.coerceAtMost(100f)
    concluido -> AcaoFim.HISTORICO to 100f
    progresso < 1f -> AcaoFim.NADA to progresso
    else -> AcaoFim.PAUSAR to progresso.coerceAtMost(99f)
}

/** Progresso de 0 a 100 a partir da posição; sem duração, 0. */
fun SincronizarFilmes.progresso(ms: Long, duracao: Long): Float = if (duracao <= 0) 0f else (ms * 100f / duracao).coerceIn(0f, 100f)

/** Pode mandar para fora? Só com a opção ligada, e nunca em Modo visita nem no perfil infantil. */
fun SincronizarFilmes.podeEnviar(ligado: Boolean, visita: Boolean, infantil: Boolean): Boolean = ligado && !visita && !infantil

/** O perfil ativo ([chaveAtiva]) é o dono? Sem dono gravado (nunca ligada), qualquer um; com [SEM_DONO], ninguém. */
fun SincronizarFilmes.donoCerto(dono: String?, chaveAtiva: String): Boolean = dono?.let { it == chaveAtiva } ?: true

/** Gravar opções agora amarra a sincronização ao perfil ativo? Sem dono, dono apagado ou nada ligado. */
fun SincronizarFilmes.assumeDono(dono: String?, nenhumaLigada: Boolean): Boolean = dono == null || dono == SEM_DONO || nenhumaLigada

/** O dono depois de apagar o perfil [apagado]: se era ele, vira [SEM_DONO] (não null, que liberaria para todos). */
fun SincronizarFilmes.donoDepoisDeApagar(dono: String?, apagado: String): String? =
    if (apagado.isNotEmpty() && dono == apagado) SEM_DONO else dono

/**
 * Mescla de três vias, por id TMDB: [base] = como estava nos dois lados na última sincronização. Quem tirou de um
 * lado tira do outro (não ressuscita); quem pôs de um lado põe no outro. Sem base (primeira vez) é só união: nada
 * some. [enviar] = false (opção de mandar desligada ou visita/infantil): o local recebe, nada sai e a base não anda
 * para o que só existe aqui (assim, ao ligar depois, o que foi marcado na TV ainda sobe).
 * [remoto] chega só com o que o catálogo daqui tem: o resto da lista de fora nunca é mexido.
 */
fun SincronizarFilmes.mesclarInteresses(local: Set<Int>, remoto: Set<Int>, base: Set<Int>?, enviar: Boolean, universo: Set<Int>): Mescla {
    // Só mexe no que o catálogo daqui tem (ou já está nos Interesses): um título que saiu da lista de IPTV não é
    // "tirado" lá fora, e um de fora que a lista não tem fica quieto.
    val l = local intersect universo; val r = remoto intersect universo
    val b = base?.intersect(universo); val fora = base.orEmpty() - universo
    val m = mesclarTresVias(l, r, b, enviar)
    return m.copy(local = m.local + (local - universo), base = m.base + fora)
}

private fun mesclarTresVias(local: Set<Int>, remoto: Set<Int>, base: Set<Int>?, enviar: Boolean): Mescla {
    if (base == null) {
        val uniao = local + remoto
        return if (enviar) Mescla(uniao, local - remoto, emptySet(), uniao) else Mescla(uniao, emptySet(), emptySet(), remoto)
    }
    val tiradoAqui = base - local; val tiradoLa = base - remoto
    val postoAqui = local - base; val postoLa = remoto - base
    val novoLocal = (local - tiradoLa) + postoLa
    if (!enviar) return Mescla(novoLocal, emptySet(), emptySet(), remoto)
    val adicionar = postoAqui - remoto
    val tirar = (tiradoAqui intersect remoto) - postoLa
    val novoRemoto = (remoto - tirar) + adicionar
    return Mescla(novoLocal, adicionar, tirar, novoLocal intersect novoRemoto)
}

/**
 * A base depois do envio, com o que o serviço CONFIRMOU (2xx). A [Mescla] supõe que tudo foi aceito; o que não foi
 * (lote acima de 100, 420 lista cheia, 429, 5xx, sem rede) não pode entrar na base como se estivesse lá:
 *  - pôr que falhou sai da base: na próxima vez ainda é "posto aqui" e sobe de novo (sem isso viraria "tirado lá"
 *    e sumiria da TV);
 *  - tirar que falhou fica na base: na próxima vez ainda é "tirado aqui" e tenta de novo (sem isso voltaria à TV).
 */
fun SincronizarFilmes.baseAposEnvio(m: Mescla, adicionadosOk: Set<Int>, tiradosOk: Set<Int>): Set<Int> =
    m.base - (m.adicionarFora - adicionadosOk) + (m.tirarFora - tiradosOk)

/** Vistos lá fora que aqui ainda não estão concluídos: marcar aqui. Visto é união, nunca desmarca. */
fun SincronizarFilmes.vistosParaTrazer(remoto: Set<Int>, localConcluidos: Set<Int>): Set<Int> = remoto - localConcluidos

/** Concluídos aqui que lá fora ainda não estão: mandar (só com "contar o que eu assisto" ligado). */
fun SincronizarFilmes.vistosParaEnviar(localConcluidos: Set<Int>, remoto: Set<Int>): Set<Int> = localConcluidos - remoto

/**
 * Uma pausa de fora vale aqui? Só se aqui não está concluído e a de fora é mais nova que a nossa (1 min de folga:
 * o relógio do celular e o da TV não batem). Sem a duração daqui não dá para converter % em minutos: o player
 * aplica ao abrir o vídeo ([posicaoDaPausa]).
 */
fun SincronizarFilmes.pausaVale(p: Pausa, local: Posicao?, concluidoAqui: Boolean): Boolean =
    !concluidoAqui && p.progresso in 1f..95f && (local == null || p.quandoMs > local.quando + 60_000)

/** A pausa de fora em milissegundos, para a duração deste vídeo. */
fun SincronizarFilmes.posicaoDaPausa(progresso: Float, duracao: Long): Long = if (duracao <= 0) 0 else (duracao * (progresso / 100.0)).toLong()

/** Sincronizar agora? No máximo a cada 20 min (a doc do Simkl pede 15 a 30), salvo quando o dono manda. */
fun SincronizarFilmes.deveSincronizar(ultimaMs: Long, agoraMs: Long, forcar: Boolean): Boolean =
    forcar || ultimaMs <= 0 || agoraMs < ultimaMs || ClockAge.of(ultimaMs, agoraMs) >= INTERVALO_MS

/**
 * Os títulos do catálogo que estão na [lista], na ordem da lista (sem repetir). Casa pelo id TMDB; sem id, pelo nome +
 * ano (InfoExterna.chaveNomeAno). Devolve as chaves e quantos itens da lista casaram ("112 de 250").
 */
fun SincronizarFilmes.cruzar(lista: List<Item>, catalogo: List<Titulo>, tipo: Tipo): Pair<List<String>, Int> {
    val porId = HashMap<Int, String>(); val porNome = HashMap<String, String>()
    for (t in catalogo) { t.tmdb?.let { porId.putIfAbsent(it, t.chave) }; porNome.putIfAbsent(t.nomeAno, t.chave) }
    val vistos = LinkedHashSet<String>()
    var casaram = 0
    for (i in lista) {
        if (i.tipo != tipo) continue
        val ch = i.ids.tmdb?.let { porId[it] } ?: i.titulo.takeIf { it.isNotBlank() }?.let { porNome[InfoExterna.chaveNomeAno(it, i.ano)] }
        if (ch != null && vistos.add(ch)) casaram++
    }
    return vistos.toList() to casaram
}

/**
 * Títulos do catálogo SEM id TMDB que casam por nome + ano com um item de fora que TEM id: chave -> id de fora.
 * Sem isso, um filme da lista do Simkl/Trakt cuja entrada no catálogo do IPTV veio sem `tmdb` (e cuja ficha nunca
 * foi aberta) nunca entrava nos Interesses (visto no teste de 18/11/2026: Oppenheimer em Plan to Watch, 3 versões
 * no catálogo, Interesses ficou em 0). Todas as versões com o mesmo nome + ano (4K, LEG) recebem o id; quem já tem
 * id não é tocado (pode ter sido escolhido à mão na ficha).
 */
fun SincronizarFilmes.idsPorNome(catalogo: List<Titulo>, remoto: List<Item>): Map<String, Int> {
    val semId = HashMap<String, MutableList<String>>()
    for (t in catalogo) if (t.tmdb == null) semId.getOrPut(t.nomeAno) { ArrayList() } += t.chave
    if (semId.isEmpty()) return emptyMap()
    val comId = catalogo.mapNotNullTo(HashSet()) { it.tmdb }
    val r = LinkedHashMap<String, Int>()
    for (i in remoto) {
        val id = i.ids.tmdb ?: continue
        if (id in comId || i.titulo.isBlank()) continue
        for (ch in semId[InfoExterna.chaveNomeAno(i.titulo, i.ano)].orEmpty()) r.putIfAbsent(ch, id)
    }
    return r
}
