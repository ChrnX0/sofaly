package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.txt
import java.util.Calendar

/**
 * Leitura da agenda do Android (CalendarContract), que o sincronizador da agenda do Google preenche.
 * Saiu da CalendarioActivity em 05/11/2026 para o "Bom dia" falado também ler os compromissos do dia.
 */
object Agenda {
    /** Um evento (uma ocorrência dele, para os que se repetem). */
    class Evento(val titulo: String, val inicio: Long, val fim: Long, val diaInteiro: Boolean, val cor: Int,
                 val dono: String = "")   // dono da agenda (OWNER_ACCOUNT), ex.: "pt-br.brazilian#holiday@group.v.calendar.google.com"

    /** Idioma de uma agenda de feriados do Google ("pt-br.brazilian#holiday@…" = "pt"), ou null se não for de feriados. */
    fun idiomaFeriados(dono: String): String? =
        if ("#holiday@" in dono) dono.substringBefore('.').substringBefore('-').lowercase().ifEmpty { null } else null

    /**
     * As contas que a agenda mostra (ideia 32): com [Extras.Chave.AGENDA_TODAS] ligada (padrão), todas as contas Google
     * da TV juntas; desligada, só a do perfil ativo (como era). Modo visita: nenhuma (a agenda fica fechada).
     * Um perfil local (sem conta Google, 01/12/2026) não tem agenda: só entra o perfil ativo que tem `@`.
     */
    fun contas(ctx: Context): List<String> = when {
        ModoVisita.ativo(ctx) -> emptyList()
        Extras.ligado(ctx, Extras.Chave.AGENDA_TODAS) -> Perfil.contas(ctx).ifEmpty { listOfNotNull(Perfil.ativa(ctx)?.takeIf { '@' in it }) }
        else -> listOfNotNull(Perfil.ativa(ctx)?.takeIf { '@' in it })
    }

    /** Os eventos das contas da agenda ([contas]) entre [de] e [ate]. */
    fun eventosDaTv(ctx: Context, de: Long, ate: Long): List<Evento> = eventos(ctx, contas(ctx), de, ate)

    fun eventos(ctx: Context, conta: String?, de: Long, ate: Long): List<Evento> = eventos(ctx, listOfNotNull(conta), de, ate)

    /**
     * Junta eventos de várias contas: o mesmo compromisso nas duas agendas (um convite da família) aparece uma vez só.
     * Mesmo título, mesmo início e mesmo fim = o mesmo. Fica em ordem de início. Pura (AgendaTest).
     */
    /**
     * País de uma agenda de feriados do Google ("pt-br.brazilian#holiday@…" = "BR"), ou null se não for de feriados ou
     * o nome não estiver na tabela [PAISES_FERIADOS] (aí ela não é descartada por país).
     */
    fun paisFeriados(dono: String): String? =
        if ("#holiday@" in dono) PAISES_FERIADOS[dono.substringBefore('#').substringAfter('.').lowercase()] else null

    /** Nome da região na agenda de feriados do Google -> país (ISO). Só os comuns; nome fora daqui = país desconhecido. */
    private val PAISES_FERIADOS = mapOf(
        "brazilian" to "BR", "usa" to "US", "uk" to "GB", "canadian" to "CA", "australian" to "AU", "irish" to "IE",
        "new_zealand" to "NZ", "portuguese" to "PT", "spain" to "ES", "mexican" to "MX", "german" to "DE", "french" to "FR",
        "italian" to "IT", "dutch" to "NL", "swedish" to "SE", "norwegian" to "NO", "danish" to "DK", "finnish" to "FI",
        "polish" to "PL", "japanese" to "JP", "indian" to "IN",
    )

    /**
     * Junta eventos de várias contas: o mesmo compromisso nas duas agendas (um convite da família) aparece uma vez só.
     * Mesmo título, mesmo início e mesmo fim = o mesmo. Fica em ordem de início. Pura (AgendaTest).
     */
    fun juntar(l: List<Evento>, idioma: String = java.util.Locale.getDefault().language, pais: String? = null,
               agendas: Collection<String> = l.map { it.dono }): List<Evento> {
        // Feriados de outro país (25/11/2026, Sala: a conta assinava Brasil, EUA e Reino Unido e o protetor mostrou
        // "Thanksgiving Day"): se alguma agenda de feriados é do país da TV, as de país conhecido diferente saem.
        // [agendas] = as agendas ASSINADAS, não só as que têm evento na janela: na Sala a do Brasil não tinha feriado nos
        // 2 dias do protetor, e por isso os dos EUA continuaram aparecendo depois da 1ª correção (foto de 25/11, 17:22Z).
        val donos = (agendas + l.map { it.dono }).filter { "#holiday@" in it }.distinct()
        val doPais = pais?.uppercase()?.let { p -> donos.filter { paisFeriados(it) == p } }.orEmpty()
        val foraDoPais = if (doPais.isEmpty()) emptySet() else donos.filter { val q = paisFeriados(it); q != null && q != pais!!.uppercase() }.toSet()
        val l1 = l.filter { it.dono !in foraDoPais }
        // Feriados: cada conta pode assinar a agenda de feriados num idioma ("Proclamação da República" numa e
        // "Republic Proclamation Day" na outra; teste na TV, 15/11/2026). Fica só uma: a do idioma da TV, senão a 1ª.
        val idiomas = l1.mapNotNull { idiomaFeriados(it.dono) }.distinct()
        val fica = if (idiomas.size > 1) idiomas.firstOrNull { it == idioma.lowercase() } ?: idiomas.first() else null
        val l2 = l1.filter { e -> fica == null || idiomaFeriados(e.dono).let { it == null || it == fica } }
        // O mesmo feriado também na agenda pessoal, com outro nome ("Dia de Natal" ao lado de "Natal", "Véspera de Natal"
        // ao lado de "Véspera de Natal (após às 14 horas)"; agenda real da Sala, 25/11/2026): fica o da agenda de feriados.
        val feriados = l2.filter { it.diaInteiro && idiomaFeriados(it.dono) != null }
        val l3 = l2.filter { e ->
            !(e.diaInteiro && idiomaFeriados(e.dono) == null &&
                feriados.any { f -> f.inicio == e.inicio && nomeDeFeriado(f.titulo) == nomeDeFeriado(e.titulo) })
        }
        return l3.distinctBy { Triple(it.titulo.trim().lowercase(), it.inicio, it.fim) }.sortedBy { it.inicio }
    }

    /** "Dia de Natal" e "Véspera de Natal (após às 14 horas)" viram "natal" e "véspera de natal": o nome sem enfeite. */
    fun nomeDeFeriado(t: String): String =
        t.substringBefore('(').trim().lowercase().removePrefix("dia de ").removePrefix("dia do ").removePrefix("dia da ").trim()

    /** Os eventos das contas Google [contas] entre [de] e [ate] (ms), em ordem. Vazio sem conta ou sem READ_CALENDAR. */
    /** [cru] = sem o juntar (a conferência noturna da Sofy compara o cru com o que a tela mostra; SofyContentCheck). */
    fun eventos(ctx: Context, contas: List<String>, de: Long, ate: Long, cru: Boolean = false): List<Evento> {
        if (contas.isEmpty()) return emptyList()
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        // Pede 1 dia a mais de cada lado: a agenda filtra o dia inteiro pelo horário UTC (ver Datas.janelaConsulta).
        // O recorte certo vem depois do ajuste de fuso, no laço abaixo.
        val (deConsulta, ateConsulta) = Datas.janelaConsulta(de, ate)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, deConsulta)
            android.content.ContentUris.appendId(it, ateConsulta)
        }.build()
        val saida = mutableListOf<Evento>()
        try {
            ctx.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.OWNER_ACCOUNT),
                // + ACCOUNT_TYPE (revisão 04/11): o mesmo e-mail pode existir em outro tipo de conta (ex.: Exchange).
                "${CalendarContract.Calendars.ACCOUNT_NAME} IN (${contas.joinToString(",") { "?" }}) AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = 'com.google' AND ${CalendarContract.Instances.VISIBLE} = 1",
                contas.toTypedArray(), "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val diaInteiro = c.getInt(3) == 1
                    var inicio = c.getLong(1)
                    var fim = c.getLong(2)
                    // Evento de dia inteiro vem em UTC (meia-noite de Greenwich): ajusta para o fuso local, senão cai no dia anterior.
                    if (diaInteiro) {
                        val (i, f) = Datas.ajustarDiaInteiro(inicio, fim)
                        inicio = i; fim = f
                    }
                    // Recorta JÁ no horário local: sem isso o dia inteiro de amanhã entrava em "Hoje na agenda".
                    if (!Datas.dentro(inicio, fim, de, ate)) continue
                    saida.add(Evento(c.getString(0) ?: ctx.getString(R.string.cal_sem_titulo), inicio, fim, diaInteiro, c.getInt(4) or 0xFF000000.toInt(), c.getString(5) ?: ""))
                }
            }
        } catch (e: Exception) {
            Log.w("TvLauncher.Agenda", "erro lendo a agenda: ${e.safeSummary()}")
        }
        if (cru) return saida
        // Sempre (antes só com 2+ contas): uma conta só também pode assinar feriados de vários países e idiomas.
        return juntar(saida, pais = FeriadosTv.pais(), agendas = agendasAssinadas(ctx, contas))
    }

    /** O dono (OWNER_ACCOUNT) de cada agenda visível das [contas]: diz quais agendas de feriados a conta assina. */
    fun agendasAssinadas(ctx: Context, contas: List<String>): List<String> = try {
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars.OWNER_ACCOUNT),
            "${CalendarContract.Calendars.ACCOUNT_NAME} IN (${contas.joinToString(",") { "?" }}) AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = 'com.google' AND ${CalendarContract.Calendars.VISIBLE} = 1",
            contas.toTypedArray(), null
        )?.use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let { add(it) } } }.orEmpty()
    } catch (e: Exception) { Log.w("TvLauncher.Agenda", "erro lendo as agendas: ${e.safeSummary()}"); emptyList() }

    /**
     * Os compromissos de hoje (a partir de agora) em uma frase para a voz, ou null se não houver nenhum:
     * "Hoje na agenda: dentista às 9 e 30, e aniversário da Ana." No máximo 4, para a fala não ficar comprida.
     */
    fun resumoHoje(ctx: Context): String? {
        if (ModoVisita.ativo(ctx)) return null   // modo visita: a agenda fica fechada
        val agora = System.currentTimeMillis()
        val fimDoDia = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }.timeInMillis
        val hoje = eventosDaTv(ctx, agora, fimDoDia).filter { it.fim > agora }
        if (hoje.isEmpty()) return null
        val c = Calendar.getInstance()
        val itens = hoje.take(4).map { e ->
            if (e.diaInteiro) e.titulo else {
                c.timeInMillis = e.inicio
                val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
                // "às 9", "às 9 e 30"; quem já começou (uma reunião em curso) fica "agora".
                val quando = if (e.inicio <= agora) txt(R.string.ag_agora) else if (m == 0) txt(R.string.ag_as_h, h) else txt(R.string.ag_as_hm, h, m)
                "${e.titulo} $quando"
            }
        }
        val lista = if (itens.size == 1) itens[0] else itens.dropLast(1).joinToString(", ") + txt(R.string.dur_e) + itens.last()
        val mais = if (hoje.size > 4) txt(R.string.ag_e_mais, hoje.size - 4) else ""
        return txt(R.string.ag_hoje, lista + mais)
    }
}
