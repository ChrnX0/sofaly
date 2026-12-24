package br.paulo.tvlauncher.screensaver

import br.paulo.tvlauncher.panel.HiddenApps
import android.content.Context
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.logFailure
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
    private const val TAG_ILHA = "TvLauncher.Ilha"

    /** O que o descanso mostra: o estado da fila (a música entra nela como título e artista, sem capa). */
    class Leitura(val estado: BarraIlha.Estado)

    /** [idle] = o descanso de tela (a TV parada): só ele mostra "Sua TV no ano" ([resumo]); player e painel não. */
    fun ler(ctx: Context, agora: Long = System.currentTimeMillis(), comMidia: Boolean = true, idle: Boolean = false,
            viewer: HiddenApps.Viewer? = null): Leitura {
        val visita = runCatching { ModoVisita.ativo(ctx) }.logFailure(TAG_ILHA, "visita").getOrDefault(false)
        val hm = { ms: Long -> TimeText.clock(ms) }
        // Pelo arquivo: a ilha do rádio e dos vídeos roda no ":player", onde o campo em memória fica 0 (caça r31).
        val campainhaEm = runCatching { CasaHA.campainhaEm(ctx) }.logFailure(TAG_ILHA, "campainha").getOrDefault(0L).takeIf { it > 0 }
        val alarme = runCatching { Despertador.proximo(ctx) }.logFailure(TAG_ILHA, "despertador").getOrNull()
        val lembrete = runCatching {
            LembretesTv.listar(ctx).filter { it.inicio + BarraIlha.LEMBRETE_ATRASO_MS > agora }.minByOrNull { it.inicio }
        }.logFailure(TAG_ILHA, "lembrete").getOrNull()
        val agenda = if (visita) null else runCatching {
            Agenda.eventosDaTv(ctx, agora - BarraIlha.AGENDA_ATRASO_MS, agora + BarraIlha.AGENDA_JANELA_MS)
                .filter { !it.diaInteiro && it.inicio + BarraIlha.AGENDA_ATRASO_MS > agora }.minByOrNull { it.inicio }
        }.logFailure(TAG_ILHA, "agenda").getOrNull()
        // O player é a própria mídia tocando (PlayerIsland): lá não pergunta. A nossa rádio aparece sempre, como antes; a
        // música de outro app aparece com a chave da pílula da HOME (como antes) OU com a opção do descanso ("Tocando
        // agora no descanso", SleepingHome.nowPlaying), que antes só valia no Clássico (caça r29).
        val midia = if (!comMidia) null
            else runCatching { TocandoAgoraTv.paraDescanso(ctx, exigeChave = !SleepingHome.nowPlaying(ctx)) }.logFailure(TAG_ILHA, "midia").getOrNull()
                ?.takeIf { viewer == null || viewer.shows(listOf(it.pacote)) }
        // As 3 propostas da ilha útil (03/12/2026), só no descanso e cada uma com a sua chave (ligadas por padrão desde 10/12/2026).
        fun opcao(k: String) = idle && runCatching { SleepingHome.islandOption(ctx, k) }.logFailure(TAG_ILHA, "opcao $k").getOrDefault(false)
        val contagem = opcao(SleepingHome.KEY_ISLAND_COUNTDOWN)
        val emMin = { faltaMs: Long, inicio: Long ->
            emQuanto(faltaMs)?.takeIf { contagem }?.let { ctx.getString(R.string.sh_em_min, it) } ?: hm(inicio) }
        val clima = if (!opcao(SleepingHome.KEY_ISLAND_WEATHER)) null else runCatching {
            val f = br.paulo.tvlauncher.weather.Forecast.recente(ctx) ?: return@runCatching null
            val topo = br.paulo.tvlauncher.weather.Forecast.topo(ctx)
            val e = f.entrada(topo.temp ?: Math.round(f.temp).toInt(), topo.chovendo)
            climaMudando(e)?.let { fr -> textoClima(ctx, fr) }
        }.logFailure(TAG_ILHA, "clima").getOrNull()
        val amanhaAgenda = if (visita || !opcao(SleepingHome.KEY_ISLAND_TOMORROW)) null else runCatching {
            val (de, ate) = amanha(agora) ?: return@runCatching null
            Agenda.eventosDaTv(ctx, de, ate).filter { !it.diaInteiro && it.inicio >= de }.minByOrNull { it.inicio }
                ?.let { "${ctx.getString(R.string.pr_amanha)} · ${it.titulo} · ${hm(it.inicio)}" }
        }.logFailure(TAG_ILHA, "amanhaAgenda").getOrNull()
        val estado = BarraIlha.Estado(
            campainha = campainhaEm?.let { "${ctx.getString(R.string.casa_campainha)} · ${hm(it)}" },
            campainhaHaMs = campainhaEm?.let { agora - it },
            alarme = alarme?.let { (a, ms) -> "${a.nome.ifBlank { ctx.getString(R.string.lbl_despertador) }} · ${quando(ctx, agora, ms)}" },
            alarmeFaltaMs = alarme?.let { it.second - agora },
            lembrete = lembrete?.let { "${it.titulo} · ${emMin(it.inicio - agora, it.inicio)}" },
            lembreteFaltaMs = lembrete?.let { it.inicio - agora },
            tocandoTitulo = midia?.let { tituloTocando(it.titulo, it.subtitulo) },
            tocando = midia?.tocando == true,
            agenda = agenda?.let { "${it.titulo} · ${emMin(it.inicio - agora, it.inicio)}" },
            agendaFaltaMs = agenda?.let { it.inicio - agora },
            aniversario = runCatching { Aniversarios.textos(ctx, agora) }.logFailure(TAG_ILHA, "aniversario").getOrNull()
                ?.let { aniversario(ctx.getString(R.string.an_rotulo), it) },
            jogo = runCatching {
                if (Extras.ligado(ctx, Extras.Chave.CARTAO_PLACAR)) LembretesTv.proximoJogo(ctx, agora) else null
            }.logFailure(TAG_ILHA, "jogo").getOrNull()?.let { "${ctx.getString(R.string.cpr_jogo)} · $it" },
            ceu = runCatching {
                br.paulo.tvlauncher.weather.NightSkyTv.semEsperar(ctx, agora)
                    ?.takeIf { br.paulo.tvlauncher.weather.NightSky.naIlha(it, agora) }
                    ?.let { br.paulo.tvlauncher.weather.NightSkyTv.textoIlha(ctx, it) }
            }.logFailure(TAG_ILHA, "ceu").getOrNull(),
            sofy = runCatching { br.paulo.tvlauncher.observer.SofyTv.islandLine(ctx, viewer)?.text }.logFailure(TAG_ILHA, "sofy").getOrNull(),
            recado = runCatching {
                Mural.linhaIlha(Mural.visiveis(ctx), { ctx.getString(R.string.mur_ilha_um, it) },
                    { n, u -> ctx.getString(R.string.mur_ilha_varios, n, u) })
            }.logFailure(TAG_ILHA, "recado").getOrNull(),
            resumo = runCatching { resumo(ctx, agora, idle, viewer) }.logFailure(TAG_ILHA, "resumo").getOrNull(),
            amanha = runCatching { br.paulo.tvlauncher.weather.TomorrowLine.ler(ctx, agora) }.logFailure(TAG_ILHA, "amanha").getOrNull(),
            clima = clima,
            amanhaAgenda = amanhaAgenda,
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
    fun resumo(ctx: Context, agora: Long = System.currentTimeMillis(), idle: Boolean = false, viewer: HiddenApps.Viewer? = null): String? {
        if (runCatching { ModoVisita.ativo(ctx) }.logFailure(TAG_ILHA, "visita").getOrDefault(false)) return null
        return BarraIlha.linhaResumo(
            runCatching { br.paulo.tvlauncher.Retrospectiva.cartao(ctx, agora, viewer) }.logFailure(TAG_ILHA, "retrospectiva").getOrNull()
                ?: if (idle) runCatching { br.paulo.tvlauncher.family.RetrospectivaAno.cartao(ctx, agora, viewer) }.logFailure(TAG_ILHA, "retrospectivaAno").getOrNull() else null)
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

    /** Até quanto tempo antes a ilha conta "em N min" (Blinkit/Live Activities: a contagem só na última hora). */
    const val CONTAGEM_MS = 60 * 60_000L
    /** Até quantas horas à frente a ilha avisa que a chuva começa ou para. */
    const val CLIMA_HORAS = 3

    /** Minutos que faltam (arredondados para cima) quando faltam de 1 s a [CONTAGEM_MS]; null fora disso. Pura (SleepingIslandTest). */
    fun emQuanto(faltaMs: Long): Int? = if (faltaMs in 1..CONTAGEM_MS) ((faltaMs + 59_999) / 60_000).toInt() else null

    /**
     * O tempo que muda nas próximas [ate] horas: chovendo agora, a hora em que para ([DicasClima.TipoFrase.PARA_AS]); seco,
     * a hora em que a chuva anunciada chega ([DicasClima.TipoFrase.CHUVA_AS], a mesma regra de todas as telas,
     * [DicasClima.chuvaAnunciada]). Sem mudança: null (a ilha não fala do tempo parado). Pura (SleepingIslandTest).
     */
    fun climaMudando(e: br.paulo.tvlauncher.DicasClima.Entrada, ate: Int = CLIMA_HORAS): br.paulo.tvlauncher.DicasClima.Frase? {
        val j = br.paulo.tvlauncher.DicasClima.proximas(e)
        if (e.chovendo) {
            val i = j.indexOfFirst { it.chance < br.paulo.tvlauncher.DicasClima.SECO }
            return if (i in 1..ate) br.paulo.tvlauncher.DicasClima.Frase(br.paulo.tvlauncher.DicasClima.TipoFrase.PARA_AS, j[i].hora) else null
        }
        val (i, chance) = br.paulo.tvlauncher.DicasClima.chuvaAnunciada(e) ?: return null
        return if (i in 1..ate) br.paulo.tvlauncher.DicasClima.Frase(br.paulo.tvlauncher.DicasClima.TipoFrase.CHUVA_AS, j[i].hora, chance) else null
    }

    private fun textoClima(ctx: Context, f: br.paulo.tvlauncher.DicasClima.Frase): String {
        val h = br.paulo.tvlauncher.weather.ForecastText.hora(ctx, f.a)
        return if (f.tipo == br.paulo.tvlauncher.DicasClima.TipoFrase.PARA_AS) ctx.getString(R.string.sh_chuva_para, h)
            else "${ctx.getString(R.string.sh_chuva_as, h)} · ${br.paulo.tvlauncher.weather.RainChance.texto(ctx, f.b)}"
    }

    /** O dia de amanhã (meia-noite a meia-noite, fuso da TV), só a partir das [br.paulo.tvlauncher.weather.TomorrowLine.DESDE_HORA]. */
    fun amanha(agora: Long, z: java.time.ZoneId = java.util.TimeZone.getDefault().toZoneId()): Pair<Long, Long>? {
        val t = java.time.Instant.ofEpochMilli(agora).atZone(z)
        if (t.hour < br.paulo.tvlauncher.weather.TomorrowLine.DESDE_HORA) return null
        val d = t.toLocalDate().plusDays(1)
        return d.atStartOfDay(z).toInstant().toEpochMilli() to d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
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
