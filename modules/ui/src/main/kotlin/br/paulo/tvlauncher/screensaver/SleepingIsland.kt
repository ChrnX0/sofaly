package br.paulo.tvlauncher.screensaver

import android.content.Context
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras

/**
 * A fila da Ilha para o descanso (02/12/2026, pedido do Paulo: "o descanso funcionando igual à ilha"). O descanso roda
 * na própria tela (ProtetorTela), sem a MainActivity por trás, então lê as fontes direto, as mesmas da Ilha da HOME
 * ([br.paulo.tvlauncher.home] lerFontesIlha/atualizarIlha), e devolve um [BarraIlha.Estado]: a ordem de importância, as
 * janelas de tempo e o rodízio são os da própria [BarraIlha], sem cópia de regra.
 *
 * Fica de fora o que só existe nas pílulas da HOME (timer, vencimento, serviço fora, lembrete da Casa, contagem, sem
 * internet): são cartões montados pela MainActivity. Cada fonte falha sozinha (runCatching): uma agenda quebrada não
 * apaga o resto. Fora da thread da tela.
 */
object SleepingIsland {
    /** O que o descanso mostra: o estado da fila (a música entra nela como título e artista, sem capa). */
    class Leitura(val estado: BarraIlha.Estado)

    /** [idle] = o descanso de tela (a TV parada): só ele mostra "Sua TV no ano" ([resumo]); player e painel não. */
    fun ler(ctx: Context, agora: Long = System.currentTimeMillis(), comMidia: Boolean = true, idle: Boolean = false): Leitura {
        val visita = runCatching { ModoVisita.ativo(ctx) }.getOrDefault(false)
        val hm = { ms: Long -> TimeText.clock(ms) }
        // Pelo arquivo: a ilha do rádio e dos vídeos roda no ":player", onde o campo em memória fica 0 (caça r31).
        val campainhaEm = runCatching { CasaHA.campainhaEm(ctx) }.getOrDefault(0L).takeIf { it > 0 }
        val alarme = runCatching { Despertador.proximo(ctx) }.getOrNull()
        val lembrete = runCatching {
            LembretesTv.listar(ctx).filter { it.inicio + BarraIlha.LEMBRETE_ATRASO_MS > agora }.minByOrNull { it.inicio }
        }.getOrNull()
        val agenda = if (visita) null else runCatching {
            Agenda.eventosDaTv(ctx, agora - BarraIlha.AGENDA_ATRASO_MS, agora + BarraIlha.AGENDA_JANELA_MS)
                .filter { !it.diaInteiro && it.inicio + BarraIlha.AGENDA_ATRASO_MS > agora }.minByOrNull { it.inicio }
        }.getOrNull()
        // O player é a própria mídia tocando (PlayerIsland): lá não pergunta. A nossa rádio aparece sempre, como antes; a
        // música de outro app aparece com a chave da pílula da HOME (como antes) OU com a opção do descanso ("Tocando
        // agora no descanso", SleepingHome.nowPlaying), que antes só valia no Clássico (caça r29).
        val midia = if (!comMidia) null
            else runCatching { TocandoAgoraTv.paraDescanso(ctx, exigeChave = !SleepingHome.nowPlaying(ctx)) }.getOrNull()
        val estado = BarraIlha.Estado(
            campainha = campainhaEm?.let { "${ctx.getString(R.string.casa_campainha)} · ${hm(it)}" },
            campainhaHaMs = campainhaEm?.let { agora - it },
            alarme = alarme?.let { (a, ms) -> "${a.nome.ifBlank { ctx.getString(R.string.lbl_despertador) }} · ${quando(ctx, agora, ms)}" },
            alarmeFaltaMs = alarme?.let { it.second - agora },
            lembrete = lembrete?.let { "${it.titulo} · ${hm(it.inicio)}" },
            lembreteFaltaMs = lembrete?.let { it.inicio - agora },
            tocandoTitulo = midia?.let { tituloTocando(it.titulo, it.subtitulo) },
            tocando = midia?.tocando == true,
            agenda = agenda?.let { "${it.titulo} · ${hm(it.inicio)}" },
            agendaFaltaMs = agenda?.let { it.inicio - agora },
            aniversario = runCatching { Aniversarios.textos(ctx, agora) }.getOrNull()
                ?.let { aniversario(ctx.getString(R.string.an_rotulo), it) },
            jogo = runCatching {
                if (Extras.ligado(ctx, Extras.Chave.CARTAO_PLACAR)) LembretesTv.proximoJogo(ctx, agora) else null
            }.getOrNull()?.let { "${ctx.getString(R.string.cpr_jogo)} · $it" },
            ceu = runCatching {
                br.paulo.tvlauncher.weather.NightSkyTv.semEsperar(ctx, agora)
                    ?.takeIf { br.paulo.tvlauncher.weather.NightSky.naIlha(it, agora) }
                    ?.let { br.paulo.tvlauncher.weather.NightSkyTv.textoIlha(ctx, it) }
            }.getOrNull(),
            sofy = runCatching { br.paulo.tvlauncher.observer.SofyTv.islandLine(ctx)?.text }.getOrNull(),
            recado = runCatching {
                Mural.linhaIlha(Mural.visiveis(ctx), { ctx.getString(R.string.mur_ilha_um, it) },
                    { n, u -> ctx.getString(R.string.mur_ilha_varios, n, u) })
            }.getOrNull(),
            resumo = runCatching { resumo(ctx, agora, idle) }.getOrNull(),
            amanha = runCatching { br.paulo.tvlauncher.weather.TomorrowLine.ler(ctx, agora) }.getOrNull(),
        )
        return Leitura(estado)
    }

    /**
     * Retrospectiva da semana (quando ligada, até segunda ao meio-dia) ou, em dezembro, "Sua TV no ano", numa linha para a
     * fila (caça 03/12/2026: só a faixa do Clássico as desenhava, e o jeito padrão é a ilha). A HOME usa a mesma. O do ano
     * pode consultar o uso (uma vez por dia, guardado): FORA da thread da tela.
     *
     * Revisão (03/12/2026): o do ano só com [idle] (o descanso, a TV parada), como a chave promete ("em dezembro, no
     * descanso"), não na ilha da HOME ativa, no player ou no painel; a da semana segue a chave dela. No modo visita, nada:
     * os apps mais vistos, as horas e o canal favorito são da casa, como a agenda.
     */
    fun resumo(ctx: Context, agora: Long = System.currentTimeMillis(), idle: Boolean = false): String? {
        if (runCatching { ModoVisita.ativo(ctx) }.getOrDefault(false)) return null
        return BarraIlha.linhaResumo(
            runCatching { br.paulo.tvlauncher.Retrospectiva.cartao(ctx, agora) }.getOrNull()
                ?: if (idle) runCatching { br.paulo.tvlauncher.family.RetrospectivaAno.cartao(ctx, agora) }.getOrNull() else null)
    }

    /**
     * "Título · artista" para a fila (a pílula da HOME mostra o artista em outra linha; no descanso é uma só). Artista
     * igual ao título (rádio sem música) ou vazio: só o título. Pura (SleepingIslandTest).
     */
    fun tituloTocando(titulo: String, subtitulo: String): String? {
        val t = semSeparadorSolto(titulo).ifEmpty { return null }
        val s = semSeparadorSolto(subtitulo)
        return if (s.isEmpty() || s.equals(t, ignoreCase = true)) t else "$t · $s"
    }

    /** Tira hífen, ponto, barra ou travessão pendurado nas pontas: rádio manda "Música - Artista -" (Sala, 03/12/2026). */
    fun semSeparadorSolto(t: String): String = t.trim().trim('-', '–', '—', '·', '|', '/', ',', ' ').trim()

    /** "Aniversário · Ana faz anos hoje  +1" (como a pílula da HOME: o primeiro e quantos mais). Pura (SleepingIslandTest). */
    fun aniversario(rotulo: String, textos: List<String>): String? {
        val primeiro = textos.firstOrNull()?.trim()?.ifEmpty { null } ?: return null
        return "$rotulo · $primeiro" + if (textos.size > 1) "  +${textos.size - 1}" else ""
    }

    /**
     * A chance de chuva que o descanso mostra ao lado da temperatura (Paulo, 02/12/2026: "o tempo agora e possibilidade de
     * chuva"): a maior das próximas horas ([DicasClima.proximas], a mesma janela do guarda-chuva). Null quando não há chuva
     * por vir (abaixo de [DicasClima.SECO] e sem chover): aí só o tempo agora. Pura (SleepingIslandTest).
     */
    fun chanceDeChuva(e: br.paulo.tvlauncher.DicasClima.Entrada): Int? {
        val m = br.paulo.tvlauncher.DicasClima.proximas(e).maxOfOrNull { it.chance } ?: return null
        return if (e.chovendo || m >= br.paulo.tvlauncher.DicasClima.SECO) m else null
    }

    /** "hoje 18:30" / "amanhã 6:30" / "sáb 7:00", como a pílula do despertador da HOME. */
    private fun quando(ctx: Context, agora: Long, ms: Long): String {
        val z = java.util.TimeZone.getDefault().toZoneId()
        val dias = java.time.temporal.ChronoUnit.DAYS.between(
            java.time.Instant.ofEpochMilli(agora).atZone(z).toLocalDate(), java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDate())
        val dia = when (dias) {
            0L -> ctx.getString(R.string.home_alarme_hoje)
            1L -> ctx.getString(R.string.home_alarme_amanha)
            else -> java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(ms)).trimEnd('.')
        }
        return "$dia ${TimeText.clock(ms)}"
    }
}
